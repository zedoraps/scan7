package net.moesli.scan7.ui.scan

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Deferred
import net.moesli.scan7.R
import net.moesli.scan7.camera.DetectionAnalyzer
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.detection.DetectorModel
import net.moesli.scan7.detection.KEEP_SCORE
import net.moesli.scan7.game.ResultSource
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.skyjo.SKYJO_SLOTS
import net.moesli.scan7.skyjo.SkyjoCard
import net.moesli.scan7.skyjo.skyjoSum
import net.moesli.scan7.training.SavedSample
import net.moesli.scan7.training.TrainingCapture
import net.moesli.scan7.training.TrainingSaver
import net.moesli.scan7.ui.components.PlayerAvatar
import net.moesli.scan7.ui.components.FitText
import net.moesli.scan7.ui.components.PlayerUi
import net.moesli.scan7.ui.components.SecondaryButton
import net.moesli.scan7.ui.components.cappedScale
import net.moesli.scan7.ui.components.dashedBorder
import net.moesli.scan7.ui.components.scan7Clickable
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.theme.DisplayFont
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type
import net.moesli.scan7.ui.theme.ScoreNumberStyle

/** Skyjo steps: Camera → Review → (Fix) Entry; or straight to the Entry (typed in, Edit). */
private sealed interface SkyjoStep {
    data object Camera : SkyjoStep

    /** The frozen [capture]; the left-out detections live in the flow's saveable `excluded`. */
    data class Review(val capture: ScanCapture) : SkyjoStep

    /** The tap-per-card entry from [start]; [back] is the step Cancel returns to (null = leave the flow). */
    data class Entry(val start: List<SkyjoCard>, val back: SkyjoStep?) : SkyjoStep
}

/**
 * Skyjo's scan flow for one [player]: live camera with shutter (the Skyjo detector) → review of
 * the frozen frame (boxes + value chips, tap to leave a card out) → optional Fix in the tap-per-card
 * entry ([SkyjoEntryStep]). Emits one [onSave] with the counted cards and their source when the
 * user confirms, or [onSaveTotal] for "Total only".
 *
 * @param camera false opens the entry right away with [start] (typed in, Edit of a stored result).
 * @param initialCapture non-null starts in Review on this capture (debug: review a photo file).
 */
@Composable
internal fun SkyjoScanFlow(
    player: PlayerUi,
    camera: Boolean,
    start: List<SkyjoCard>,
    mode: ScanMode,
    roundNumber: Int?,
    initialCapture: ScanCapture?,
    onSave: (List<SkyjoCard>, ResultSource) -> Unit,
    onSaveTotal: (Int) -> Unit,
    onCancel: () -> Unit,
    onBackToTable: () -> Unit,
    modifier: Modifier = Modifier,
    afterScan: AfterScanUi? = null,
) {
    val context = LocalContext.current
    val analyzer = remember { DetectionAnalyzer(context, DetectorModel.SKYJO) }
    var step by remember(player.id) {
        mutableStateOf(
            when {
                initialCapture != null -> SkyjoStep.Review(initialCapture)
                camera -> SkyjoStep.Camera
                else -> SkyjoStep.Entry(start, back = null)
            },
        )
    }
    // Left out on the review (indices), as in ScanFlowContent: a new capture starts with the
    // grouping's choice (a neighbour's grid at the edge), Retake clears them.
    var excluded by rememberSaveable(player.id, stateSaver = SkyjoIntSetSaver) {
        mutableStateOf(initialCapture?.autoExcluded ?: emptySet())
    }
    val leave = if (mode == ScanMode.ScanNext) onBackToTable else onCancel

    // "Save scans for training": as in ScanFlowContent, every shutter photo is saved when its
    // review opens; a confirm adds the outcome.
    val repository = remember { AppGraph.repository(context) }
    val saveScans by repository.saveScansForTraining.collectAsStateWithLifecycle(initialValue = false)
    var savedCapture by remember { mutableStateOf<Pair<ScanCapture, Deferred<SavedSample?>>?>(null) }
    val confirm = { cards: List<SkyjoCard>, capture: ScanCapture?, fromScan: Boolean ->
        val saved = savedCapture?.takeIf { it.first === capture }?.second
        if (capture != null && (saveScans || saved != null)) {
            val detected = skyjoDetected(capture.detections)
            val outcome = skyjoTrainingOutcome(cards, detected, excluded, capture.detections.map { it.label }, fromScan)
            TrainingSaver.saveOutcome(context, capture, outcome, excluded, saved)
        }
        onSave(cards, if (fromScan) ResultSource.SCAN else ResultSource.MANUAL)
    }

    when (val s = step) {
        SkyjoStep.Camera -> {
            BackHandler(onBack = leave)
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
                            model = DetectorModel.SKYJO,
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
                    step = SkyjoStep.Review(capture)
                },
                onTypeInstead = { step = SkyjoStep.Entry(emptyList(), back = SkyjoStep.Camera) },
                onBack = leave,
                modifier = modifier,
                cardOf = SkyjoLabels,
            )
        }
        is SkyjoStep.Review -> {
            BackHandler { step = SkyjoStep.Camera }
            val detected = remember(s.capture) { skyjoDetected(s.capture.detections) }
            SkyjoReviewStep(
                player = player,
                capture = s.capture,
                detected = detected,
                excluded = excluded,
                roundNumber = roundNumber,
                onToggleExclude = { i -> excluded = toggleExcluded(excluded, i) },
                onRetake = {
                    excluded = emptySet()
                    step = SkyjoStep.Camera
                },
                // Fix / enter manually: the counted cards, left-out ones not prefilled.
                onFix = { step = SkyjoStep.Entry(skyjoIncluded(detected, excluded), back = s) },
                onConfirm = { confirm(skyjoIncluded(detected, excluded), s.capture, true) },
                afterScan = afterScan,
                modifier = modifier,
            )
        }
        is SkyjoStep.Entry -> {
            val cancel = { s.back?.let { step = it } ?: onCancel() }
            BackHandler(onBack = cancel)
            SkyjoEntryStep(
                player = player,
                start = s.start,
                onSave = { cards -> confirm(cards, (s.back as? SkyjoStep.Review)?.capture, false) },
                onSaveTotal = onSaveTotal,
                onCancel = cancel,
                modifier = modifier,
                afterScan = afterScan,
            )
        }
    }
}

/**
 * Skyjo review: the frozen frame with boxes (values cyan, backs dashed, left-out ones crossed) and
 * the panel: the player, "Round 4 · 37 → 52" and the round's points, one status line (more cards
 * than a grid holds / cards still face down), the value chips (tap to leave out / include), then
 * Retake · Fix · OK. Nothing found: Retake or enter by hand.
 */
@Composable
private fun SkyjoReviewStep(
    player: PlayerUi,
    capture: ScanCapture,
    detected: List<SkyjoDetected>,
    excluded: Set<Int>,
    roundNumber: Int?,
    onToggleExclude: (Int) -> Unit,
    onRetake: () -> Unit,
    onFix: () -> Unit,
    onConfirm: () -> Unit,
    afterScan: AfterScanUi?,
    modifier: Modifier = Modifier,
) {
    val boxes = remember(capture, excluded) {
        scanBoxes(capture.detections, markDuplicates = false, excluded = excluded, cardOf = SkyjoLabels)
    }
    val cards = remember(detected, excluded) { skyjoIncluded(detected, excluded) }
    val chips = remember(detected, excluded) { skyjoChips(detected, excluded) }
    val overLimit = skyjoOverLimit(detected, excluded)
    val faceDown = skyjoFaceDown(detected, excluded)
    ReviewScaffold(
        modifier = modifier,
        photo = { photoModifier -> ReviewPhoto(player, capture, boxes, dim = 0.2f, onRetake, onToggleExclude, photoModifier) },
        panel = {
            if (detected.isEmpty()) {
                EmptyPanel(player, capture.error, onRetake, onFix, hint = stringResource(R.string.skyjo_review_no_cards_hint))
            } else {
                SkyjoStatus(player, cards.skyjoSum, roundNumber, overLimit, faceDown)
                PanelContent {
                    SkyjoChips(chips, onToggleExclude)
                    Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
                        RetakeButton(onRetake)
                        SecondaryButton(stringResource(R.string.review_fix), onFix, Modifier.width(80.dp))
                        ConfirmSplitButton(
                            stringResource(R.string.review_ok), { if (!overLimit) onConfirm() }, afterScan, Modifier.weight(1f),
                            enabled = !overLimit && cards.isNotEmpty(), stacked = true,
                        )
                    }
                }
            }
        },
    )
}

/**
 * Panel top, the height of the Flip 7 review's status slot: avatar, name, "Round 4 · 37 → 52",
 * the round's points big in cyan; under it one status line (over the limit / face-down cards).
 */
@Composable
private fun SkyjoStatus(player: PlayerUi, points: Int, roundNumber: Int?, overLimit: Boolean, faceDown: Int) {
    val colors = Scan7Theme.colors
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = StatusSlotHeight)
            .padding(start = Scan7Spacing.screenMargin, end = Scan7Spacing.screenMargin, top = Scan7Spacing.l, bottom = Scan7Spacing.s),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            PlayerAvatar(player.avatar, ReviewAvatar)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                FitText(player.name, Scan7Type.button.copy(fontSize = 17.sp), color = colors.text, minSize = 12.dp)
                val progress = "${player.total} → ${player.total + points}"
                Text(
                    text = roundNumber?.let { stringResource(R.string.review_round_progress, it, progress) } ?: progress,
                    color = colors.textMuted,
                    style = Scan7Type.text12,
                )
            }
            val pointsDescription = pluralStringResource(R.plurals.points, points, points)
            Text(
                text = points.toString(),
                color = colors.accent,
                style = ScoreNumberStyle.copy(fontSize = 40.sp, lineHeight = 48.sp).cappedScale(1.4f),
                maxLines = 1,
                modifier = Modifier.semantics {
                    contentDescription = pointsDescription
                    liveRegion = LiveRegionMode.Polite
                },
            )
        }
        Box(Modifier.fillMaxWidth().heightIn(min = StatusLineHeight), contentAlignment = Alignment.CenterStart) {
            val text = when {
                overLimit -> stringResource(R.string.skyjo_review_over_limit, SKYJO_SLOTS)
                faceDown > 0 -> pluralStringResource(R.plurals.skyjo_review_face_down, faceDown, faceDown)
                else -> null
            }
            if (text != null) {
                Text(
                    text,
                    color = colors.accent,
                    style = Scan7Type.text12,
                    maxLines = 2,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

/** The detected cards as chips (values ascending, then backs), each a toggle "leave out / include", plus the hint. */
@Composable
private fun SkyjoChips(chips: List<SkyjoChip>, onToggleExclude: (Int) -> Unit) {
    val backLabel = Card.BACK.chipLabel().resolve()
    Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
            modifier = Modifier.fillMaxWidth(),
        ) {
            chips.forEach { chip ->
                val label = chip.card?.value?.toString() ?: backLabel
                val action = stringResource(if (chip.excluded) R.string.review_include else R.string.review_leave_out, label)
                SkyjoReviewChip(label, back = chip.card == null, excluded = chip.excluded, action = action) { onToggleExclude(chip.index) }
            }
        }
        Text(stringResource(R.string.review_tap_hint), color = Scan7Theme.colors.textMuted, style = Scan7Type.text12)
    }
}

/** Value chip: outlined like the Flip 7 chips; a back dashed and muted; left out struck through, faint outline. */
@Composable
private fun SkyjoReviewChip(label: String, back: Boolean, excluded: Boolean, action: String, onClick: () -> Unit) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.actionRow)
    val description = when {
        excluded -> stringResource(R.string.chip_excluded, label)
        back -> stringResource(R.string.chip_ignored, label)
        else -> label
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(ChipHeight)
            .defaultMinSize(minWidth = ChipHeight)
            .clip(shape)
            .background(colors.ground)
            .then(
                when {
                    excluded -> Modifier.border(1.5.dp, colors.lineSubtle, shape)
                    back -> Modifier.dashedBorder(1.5.dp, colors.openOutline, Scan7Radii.actionRow)
                    else -> Modifier.border(1.5.dp, colors.line, shape)
                },
            )
            .scan7Clickable(onClick, onClickLabel = action)
            .clearAndSetSemantics {
                contentDescription = description
                onClick(action) { onClick(); true }
                customActions = listOf(CustomAccessibilityAction(action) { onClick(); true })
            }
            .padding(horizontal = Scan7Spacing.m),
    ) {
        Text(
            label,
            color = if (excluded || back) colors.textMuted else colors.text,
            style = (if (back) Scan7Type.tag12 else ChipLabel).cappedScale(1.3f)
                .copy(textDecoration = if (excluded) TextDecoration.LineThrough else null),
            maxLines = 1,
        )
    }
}

private val ChipHeight = 44.dp
private val ChipLabel = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)

/** [Set] of detection indices as an [IntArray] for `rememberSaveable`. */
private val SkyjoIntSetSaver = Saver<Set<Int>, IntArray>(save = { it.toIntArray() }, restore = { it.toSet() })
