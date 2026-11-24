package net.moesli.scan7.ui.scan

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import net.moesli.scan7.scoring.RowRules
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.moesli.scan7.R
import net.moesli.scan7.camera.DetectionAnalyzer
import net.moesli.scan7.data.AppGraph
import kotlinx.coroutines.Deferred
import net.moesli.scan7.detection.DetectorModel
import net.moesli.scan7.detection.KEEP_SCORE
import net.moesli.scan7.training.SavedSample
import net.moesli.scan7.training.TrainingCapture
import net.moesli.scan7.training.TrainingSaver
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.scoring.Deck
import net.moesli.scan7.ui.components.PlayerUi
import net.moesli.scan7.ui.round.BustToastState

/**
 * How a row scores in the game on screen (With a Vengeance's Brutal mode: no floor at 0, minus
 * cards on a bust): the review, manual entry and player sheet score with it. Provided by the scan
 * and round routes from [net.moesli.scan7.game.BrutalOptions.rowRules]; the printed rules elsewhere.
 */
val LocalRowRules = staticCompositionLocalOf { RowRules.DEFAULT }

/** How the scan was started. */
sealed interface ScanMode {
    /** From a card's Scan button / the player sheet: banner "SCANNING · Mia". */
    data object Normal : ScanMode

    /** From the round screen's "Scan next": banner "NEXT · Ben". After OK the caller returns to the table. */
    data object ScanNext : ScanMode
}

/**
 * Internal steps: Camera ⇄ Typed, Camera → Review → (Fix) Manual; an Edit starts in Manual. The step
 * is not saved (a review's frame can't be): after process death the flow is back on its first
 * screen, the camera or the manual entry. The fresh manual entry's cards are saved either way; a
 * flow that started on the camera has them again behind Type.
 */
private sealed interface Step {
    data object Camera : Step

    /** The manual entry of a fresh result (opened first, or by the camera's Type). */
    data object Typed : Step

    /** The frozen [capture]; the left-out detections live in the flow's saveable `excluded`. */
    data class Review(val capture: ScanCapture) : Step

    /** Fix / Edit: manual entry starting from [start]; [back] is the review Cancel returns to (null = leave the flow). */
    data class Manual(val start: SplitCards, val back: Review?) : Step
}

/**
 * Scan flow for one [player]: live camera with shutter → review of the frozen frame → optional
 * manual fix. The camera and a fresh manual entry switch to each other in place ([FreshEntry]):
 * the manual entry keeps its cards meanwhile, a confirmed scan replaces them. Emits exactly one
 * [onResult] when the user confirms (OK, Confirm bust or Save).
 *
 * @param fresh what a fresh result opens on (camera or manual entry) and whether it can be scanned.
 * @param initialCards non-null opens the manual screen prefilled with these cards (Fix/Edit of an
 *   existing result; action cards / backs in it are shown as ignored). Cancel then calls [onCancel].
 * @param roundNumber shown in the review panel ("Round 4 · 96 → 198") when known.
 * @param totalBefore the player's total without this round's result, the review's "before" (a
 *   Rescan's stored result is already in [PlayerUi.total]).
 * @param onCancel the player was not scored (← on the camera, system back).
 * @param onBust non-null shows **Bust** next to the shutter: the caller marks the player busted
 *   (no cards, like the in-card Bust) and moves on. Not a scan result: no training outcome is saved.
 * @param bustToast the shared "<name> marked bust · Undo" toast, shown on the camera when set;
 *   [onUndoBust] reopens that player (its player id).
 * @param bustOverlay the busted player's name while the camera shows the full-screen bust overlay
 *   (after a Bust tap, ~1 s); its Undo calls [onUndoBustOverlay].
 * @param initialCapture non-null starts in Review on this capture (debug: review a photo file); a
 *   flow that opens on the manual entry goes there by its Scan button.
 * @param deck the game's cards: the manual keypad (Flip 7 or With a Vengeance).
 */
@Composable
internal fun ScanFlowContent(
    player: PlayerUi,
    onResult: (ScanOutcome) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier,
    mode: ScanMode,
    initialCards: List<Card>?,
    roundNumber: Int?,
    initialCapture: ScanCapture?,
    onBust: (() -> Unit)? = null,
    bustToast: BustToastState? = null,
    onUndoBust: (String) -> Unit = {},
    bustOverlay: String? = null,
    onUndoBustOverlay: () -> Unit = {},
    deck: Deck = Deck.FLIP7,
    totalBefore: Int = player.total,
    fresh: FreshEntry = FreshEntry(EntryWay.CAMERA, canScan = true),
) {
    val context = LocalContext.current
    // One analyzer for the whole flow: it buffers the recent frames for the best-frame shutter.
    val analyzer = remember(deck) { DetectionAnalyzer(context, DetectorModel.of(deck)) }
    var step by remember(player.id) {
        mutableStateOf(
            when {
                initialCards == null && fresh.first == EntryWay.TYPED -> Step.Typed
                initialCapture != null -> Step.Review(initialCapture)
                initialCards != null -> Step.Manual(manualStart(initialCards), back = null)
                else -> Step.Camera
            },
        )
    }
    // Detections left out on the review (indices; kept when coming back from Fix). A new capture
    // starts with the row grouping's choice (ScanCapture.autoExcluded: a neighbour's cards at the
    // edge), the user can bring each back. Saved, so a review restored after process death (same
    // capture, e.g. the debug photo) keeps the user's choice. Retake clears them.
    var excluded by rememberSaveable(player.id, stateSaver = IntSetSaver) {
        mutableStateOf(initialCapture?.autoExcluded ?: emptySet())
    }
    // The fresh manual entry keeps its cards while the camera / review is shown (also saved).
    val typedState = rememberSaveableStateHolder()
    // Returns after a declined permission dialog: each shows one snackbar on the manual entry.
    var deniedNotices by rememberSaveable { mutableIntStateOf(0) }
    val go = { way: EntryWay? ->
        when (way) {
            EntryWay.CAMERA -> step = Step.Camera
            EntryWay.TYPED -> step = Step.Typed
            null -> onCancel()
        }
    }

    // "Save scans for training" (on by default): every shutter photo is saved (outcome null) as
    // its review opens, also if it ends in Retake / Cancel; a confirm then adds the outcome.
    val repository = remember { AppGraph.repository(context) }
    val saveScans by repository.saveScansForTraining.collectAsStateWithLifecycle(initialValue = false)
    var savedCapture by remember { mutableStateOf<Pair<ScanCapture, Deferred<SavedSample?>>?>(null) }
    val confirm = { outcome: ScanOutcome, capture: ScanCapture? ->
        val saved = savedCapture?.takeIf { it.first === capture }?.second
        if (capture != null && (saveScans || saved != null)) {
            TrainingSaver.saveOutcome(context, capture, outcome, saved)
        }
        onResult(outcome)
    }

    when (val s = step) {
        Step.Camera -> {
            val back = { go(fresh.back(EntryWay.CAMERA)) }
            BackHandler(onBack = back)
            ScanCameraStep(
                player = player,
                mode = mode,
                analyzer = analyzer,
                onCaptured = { frame ->
                    val capture = ScanCapture(
                        bitmap = frame.bitmap,
                        detections = frame.detections,
                        meta = CaptureMeta(
                            origin = "camera",
                            rotationDegrees = frame.rotationDegrees,
                            zoomRatio = frame.zoomRatio,
                            backend = frame.backend,
                            threshold = frame.threshold,
                            model = DetectorModel.of(deck),
                            choice = TrainingCapture(
                                bestOf = frame.choice.bestOf,
                                chosenOffsetMs = frame.choice.chosenOffsetMs,
                                selectionScore = frame.choice.selectionScore,
                                sharpness = frame.choice.sharpness,
                                keepThreshold = KEEP_SCORE,
                            ),
                        ),
                    )
                    if (saveScans) savedCapture = capture to TrainingSaver.saveCapture(context, capture)
                    excluded = capture.autoExcluded
                    step = Step.Review(capture)
                },
                onTypeInstead = { step = Step.Typed },
                onBack = back,
                backDescription = cameraBackDescription(fresh),
                onPermissionDenied = {
                    fresh.afterDenied?.let {
                        deniedNotices++
                        go(it)
                    }
                },
                // A bust tap is no scan: a frame saved before (Retake) keeps its outcome null.
                onBust = onBust,
                bustToast = bustToast,
                onUndoBust = onUndoBust,
                bustOverlay = bustOverlay,
                onUndoBustOverlay = onUndoBustOverlay,
                modifier = modifier,
            )
        }
        Step.Typed -> {
            val cancel = {
                if (fresh.backDiscardsTyped) typedState.removeState(TYPED_STATE)
                go(fresh.back(EntryWay.TYPED))
            }
            BackHandler(onBack = cancel)
            typedState.SaveableStateProvider(TYPED_STATE) {
                WithPermissionNotice(deniedNotices) {
                    ManualEntryStep(
                        player = player,
                        start = NoCards,
                        onSave = { confirm(it, null) },
                        onCancel = cancel,
                        modifier = modifier,
                        deck = deck,
                        onScan = if (fresh.canScan) {
                            {
                                if (fresh.first == EntryWay.TYPED && initialCapture != null) {
                                    excluded = initialCapture.autoExcluded
                                    step = Step.Review(initialCapture)
                                } else {
                                    step = Step.Camera
                                }
                            }
                        } else {
                            null
                        },
                    )
                }
            }
        }
        is Step.Review -> {
            BackHandler { step = Step.Camera }
            ScanReviewStep(
                player = player,
                capture = s.capture,
                roundNumber = roundNumber,
                totalBefore = totalBefore,
                onRetake = {
                    excluded = emptySet()
                    step = Step.Camera
                },
                // Fix: left-out cards are not prefilled.
                onFix = { step = Step.Manual(manualStart(includedCards(s.capture.detectedCards, excluded)), back = s) },
                onEnterManually = { step = Step.Manual(manualStart(includedCards(s.capture.detectedCards, excluded)), back = s) },
                onConfirm = { confirm(it, s.capture) },
                modifier = modifier.pane(stringResource(R.string.review_pane), player.name),
                excluded = excluded,
                onToggleExclude = { i -> excluded = toggleExcluded(excluded, i) },
            )
        }
        is Step.Manual -> {
            val cancel = { s.back?.let { step = it } ?: onCancel() }
            BackHandler(onBack = cancel)
            ManualEntryStep(
                player = player,
                start = s.start,
                // Fix after a scan: the capture is the review this manual step came from.
                onSave = { outcome ->
                    confirm(if (s.back != null) outcome.withExcluded(excluded) else outcome, s.back?.capture)
                },
                onCancel = cancel,
                modifier = modifier,
                deck = deck,
            )
        }
    }
}

private val NoCards = SplitCards(emptyList(), emptyList())

/** Saved-state key of a flow's fresh manual entry. */
internal const val TYPED_STATE = "typed"

/** The camera's ←: to the table, or back to the manual entry the flow started with. */
@Composable
internal fun cameraBackDescription(fresh: FreshEntry): String =
    stringResource(if (fresh.back(EntryWay.CAMERA) == null) R.string.camera_back else R.string.camera_back_typed)

/** [Set] of detection indices as an [IntArray] for `rememberSaveable`. */
private val IntSetSaver = Saver<Set<Int>, IntArray>(save = { it.toIntArray() }, restore = { it.toSet() })
