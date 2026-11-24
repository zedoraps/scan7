package net.moesli.scan7.ui.scan

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.outlivingUi
import net.moesli.scan7.detection.DetectorModel
import net.moesli.scan7.detection.canScan
import net.moesli.scan7.detection.detectorModel
import net.moesli.scan7.game.GameState
import androidx.compose.runtime.key
import net.moesli.scan7.skyjo.toConfirmedCards
import net.moesli.scan7.skyjo.skyjoCardsOf
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.deck
import net.moesli.scan7.scoring.Deck
import net.moesli.scan7.game.flip7Cards
import net.moesli.scan7.ui.components.PlayerStatus
import net.moesli.scan7.ui.nav.ScanStart
import net.moesli.scan7.ui.players.playerUis
import net.moesli.scan7.ui.round.BustToastState
import net.moesli.scan7.ui.share.ResumeSavedSession
import net.moesli.scan7.ui.theme.Scan7Theme

private const val TAG = "ScanRoute"

/** How long the camera's full-screen bust overlay stays before the flow moves on. */
private const val BUST_OVERLAY_MS = 1_000L

/**
 * [ScanFlowContent] for one player of a stored game. The confirmed outcome is saved as the player's
 * result (cards incl. action cards, source SCAN / MANUAL; duplicates → bust with its cards).
 *
 * @param round the round to score; `null` = the running round (editing a closed round recomputes
 *   totals and game over).
 * @param onSaved called after saving (also after the camera's Bust tap): back to the table.
 * @param onLeave cancel / ← back to the table, also when the player is no longer in the game.
 * @param debugCapture DEBUG: start camera scans in Review on this capture (photo file hook).
 * @param bustToast shared bust undo toast: Back during the camera's bust overlay shows it on the
 *   round screen, and its Undo reopens the busted player.
 */
@Composable
fun ScanRoute(
    gameId: Long,
    playerId: Long,
    start: ScanStart,
    round: Int?,
    onSaved: () -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
    repository: GameRepository = AppGraph.repository(LocalContext.current),
    debugCapture: (suspend (Context, DetectorModel) -> ScanCapture)? = null,
    bustToast: BustToastState? = null,
) {
    val snapshot by remember(gameId) { repository.observeGame(gameId) }.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    // Full-screen bust overlay on the camera (player id while shown) and its Undo signal.
    var bustShown by remember { mutableStateOf<Long?>(null) }
    var bustUndo by remember { mutableStateOf<CompletableDeferred<Unit>?>(null) }
    // Brutal mode: a confirmed Flip 7 waiting for its "+15 for <name> / −15 for …" choice.
    var pendingFlip7 by remember { mutableStateOf<ScanOutcome?>(null) }
    val snap = snapshot
    val state = snap?.state
    // Everyone of the game: a scoreboard edit can open a player who left mid-game.
    val index = state?.everyoneIds?.indexOf(playerId) ?: -1
    val camera = start == ScanStart.CAMERA || start == ScanStart.NEXT
    val context = LocalContext.current
    // A fresh manual entry offers the camera too, when this build can scan the game.
    val kindNow = state?.kind
    val canScan = remember(kindNow) { kindNow?.canScan(context) == true }
    val scannable = camera || (start == ScanStart.MANUAL && canScan)
    val capture by produceState<ScanCapture?>(null, debugCapture, playerId, state?.kind, scannable) {
        val kind = state?.kind
        if (scannable && debugCapture != null && kind != null) value = debugCapture(context, kind.detectorModel)
    }
    // The host removed the player meanwhile: nothing to scan any more.
    if (state != null && index < 0) LaunchedEffect(Unit) { onLeave() }
    if (snap == null || state == null || index < 0 || (camera && debugCapture != null && capture == null)) {
        Box(modifier.fillMaxSize().background(Scan7Theme.colors.ground))
        return
    }
    ResumeSavedSession(gameId)
    // The round the screen opened in, kept (also across a recreation, like the typed cards): on a
    // shared game the host may close it meanwhile, and the confirmed scan must then be refused for
    // that round, not land in the next one.
    val roundNumber = round ?: rememberSaveable(gameId, playerId, start) { state.currentRound.number }
    val players = state.playerUis(snap.players, roundNumber, state.everyoneIds)
    val player = players[index]
    val totalBefore = state.totalWithout(roundNumber, playerId)
    val save = { what: String, block: suspend GameRepository.() -> GameState ->
        if (!saving) {
            saving = true
            scope.launch {
                // outlivingUi: leaving the screen must not roll the write back; a cancelled wait
                // (the route is gone) must not call onLeave, which would pop a second time.
                runCatching { outlivingUi { repository.block() } }.onSuccess { onSaved() }.onFailure {
                    if (it is CancellationException) throw it
                    Log.w(TAG, "$what failed", it)
                    onLeave()
                }
                saving = false
            }
        }
    }
    if (state.kind == GameKind.SKYJO) {
        // Camera with the Skyjo detector (when this build bundles it), else the tap-per-card entry
        // (also for Edit, prefilled with the stored cards).
        val editCards = remember(playerId, roundNumber) {
            if (start == ScanStart.EDIT) skyjoCardsOf(state.result(playerId, roundNumber).cards) else null
        }
        key(playerId) {
            SkyjoScanFlow(
                player = player,
                fresh = FreshEntry(if (camera && canScan) EntryWay.CAMERA else EntryWay.TYPED, canScan),
                editCards = editCards,
                mode = if (start == ScanStart.NEXT) ScanMode.ScanNext else ScanMode.Normal,
                roundNumber = roundNumber,
                totalBefore = totalBefore,
                initialCapture = capture,
                onSave = { entered, source ->
                    save("saving the cards") { scoreCards(gameId, playerId, entered.toConfirmedCards(), source, roundNumber) }
                },
                onSaveTotal = { points ->
                    save("saving the total") { scorePoints(gameId, playerId, points, roundNumber) }
                },
                onCancel = onLeave,
                modifier = modifier,
            )
        }
        return
    }
    // Bust tap on the camera: only for an open player of the running round (its undo resets to open).
    val canBust = scannable && round == null && (player.status == PlayerStatus.Open || bustShown == playerId)
    val saveOutcome = { outcome: ScanOutcome, bonusTarget: Long? ->
        save("saving the result") { scoreCards(gameId, playerId, outcome.toConfirmedCards(), outcome.resultSource, roundNumber, bonusTarget) }
    }
    // Brutal mode: a Flip 7 first asks "+15 for <name>" or "−15 for …" (Cancel stays on the review / manual screen).
    pendingFlip7?.let { outcome ->
        val targets = state.flip7BonusTargets(playerId, roundNumber).toSet()
        val others = state.everyoneIds.withIndex().filter { (_, id) -> id in targets }.map { (i, _) -> players[i] }
        Flip7BonusDialog(
            player = player,
            others = others,
            current = state.result(playerId, roundNumber).bonusTarget?.toString(),
            onPick = { target ->
                pendingFlip7 = null
                saveOutcome(outcome, target?.toLong())
            },
            onCancel = { pendingFlip7 = null },
        )
    }
    CompositionLocalProvider(LocalRowRules provides state.brutal.rowRules) {
        ScanFlowContent(
            player = player,
            onResult = { outcome ->
                // No choice without another player of the round (solo): the Flip 7 takes its +15.
                val asks = state.flip7BonusTargets(playerId, roundNumber).isNotEmpty() && state.rules.score(outcome.toConfirmedCards()).flip7
                if (asks) pendingFlip7 = outcome else saveOutcome(outcome, null)
            },
            onCancel = onLeave,
            modifier = modifier,
            mode = if (start == ScanStart.NEXT) ScanMode.ScanNext else ScanMode.Normal,
            initialCards = if (start == ScanStart.EDIT) state.result(playerId, roundNumber).cards.flip7Cards() else null,
            roundNumber = roundNumber,
            totalBefore = totalBefore,
            initialCapture = capture,
            deck = state.kind.deck ?: Deck.FLIP7,
            fresh = FreshEntry(if (camera) EntryWay.CAMERA else EntryWay.TYPED, camera || canScan),
            // Same bust / undo as the round screen (GameRepository.bust → BUST_TAP; undoBust), with
            // the full-screen overlay first: ~1 s with Undo, then back to the table as after a save (no
            // toast: the overlay was the confirmation; only Back during it shows the toast, see bustWithOverlay).
            onBust = if (canBust) {
                {
                    if (!saving && bustShown == null) {
                        saving = true
                        bustShown = playerId
                        val undo = CompletableDeferred<Unit>().also { bustUndo = it }
                        val tappedAt = SystemClock.elapsedRealtime()
                        val name = player.name
                        scope.launch {
                            val saved = runCatching {
                                bustWithOverlay(
                                    bust = { outlivingUi { repository.bust(gameId, playerId, roundNumber) } },
                                    undoBust = {
                                        runCatching { outlivingUi { repository.undoBust(gameId, playerId) } }
                                            .onFailure { if (it !is CancellationException) Log.w(TAG, "undo bust failed", it) }
                                    },
                                    undo = undo,
                                    overlayMs = { BUST_OVERLAY_MS - (SystemClock.elapsedRealtime() - tappedAt) },
                                    // Back during the overlay: the bust stays, so its Undo toast must show.
                                    onLeftBusted = { bustToast?.show(playerId.toString(), name) },
                                )
                            }.getOrElse {
                                if (it is CancellationException) throw it
                                Log.w(TAG, "bust failed", it)
                                bustShown = null
                                saving = false
                                return@launch
                            }
                            // The full overlay (with its Undo) already confirmed the bust: no toast on top.
                            if (saved != null) onSaved()
                            bustShown = null
                            bustUndo = null
                            saving = false
                        }
                    }
                }
            } else {
                null
            },
            bustToast = bustToast,
            onUndoBust = { id ->
                scope.launch {
                    runCatching { outlivingUi { repository.undoBust(gameId, id.toLong()) } }.onFailure { Log.w(TAG, "undo bust failed", it) }
                }
            },
            bustOverlay = player.name.takeIf { bustShown == playerId },
            onUndoBustOverlay = { bustUndo?.complete(Unit) },
        )
    }
}

/**
 * The camera Bust tap: [bust], then the overlay for [overlayMs] (read after the write) unless
 * [undo] completes first, which runs [undoBust].
 *
 * @return the saved state if the bust stays, `null` if it was undone.
 * @param onLeftBusted the caller was cancelled (Back during the overlay) while the bust stays:
 *   show its Undo toast. An Undo tapped just before still runs [undoBust].
 */
internal suspend fun <T : Any> bustWithOverlay(
    bust: suspend () -> T,
    undoBust: suspend () -> Unit,
    undo: Deferred<Unit>,
    overlayMs: () -> Long,
    onLeftBusted: () -> Unit,
): T? {
    var undoing = false
    try {
        val saved = bust()
        val undone = undo.isCompleted || withTimeoutOrNull(overlayMs().coerceAtLeast(1)) { undo.await() } != null
        if (!undone) return saved
        undoing = true
        undoBust()
        return null
    } catch (e: CancellationException) {
        if (!undo.isCompleted) onLeftBusted() else if (!undoing) withContext(NonCancellable) { undoBust() }
        throw e
    }
}
