package net.moesli.scan7.ui.round

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.moesli.scan7.BuildConfig
import net.moesli.scan7.R
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.outlivingUi
import net.moesli.scan7.detection.detectorModel
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.ui.components.Confirmations
import net.moesli.scan7.ui.components.Scan7ConfirmDialog
import net.moesli.scan7.ui.nav.EntryMode
import net.moesli.scan7.ui.share.ResumeSavedSession
import net.moesli.scan7.ui.share.SavePlayersDialog
import net.moesli.scan7.ui.text.summary
import net.moesli.scan7.ui.theme.Scan7Theme

private const val TAG = "RoundMenuRoute"

/** Where the round menu page leads. */
interface RoundMenuNavigator {
    /** Back to the round screen below (← / system back, and the items the round itself handles). */
    fun back()

    /** Instead of the menu (back from there = the round). */
    fun scoreboard()

    /** "Players": the players picker instead of the menu (it returns to the round). */
    fun players()

    fun home()

    fun gameOver()
}

/** What the menu asks the round screen below it to do once it is back on top. */
enum class RoundMenuRequest {
    /** "Rearrange seats / order": arrange mode. */
    ARRANGE,

    /** "Share this game": the share sheet (it starts sharing). */
    SHARE,

    /** Guest "Who do you scan?": the claim sheet. */
    WHO_SCAN,
}

/**
 * The menu's request to the round screen: a one-shot event the menu sets right before it pops
 * (Navigation 3 has no result API; an event holder is its documented pattern). The round takes
 * it once it is composed again. Main thread only.
 */
internal object RoundMenuRequests {
    private var pending by mutableStateOf<Pair<Long, RoundMenuRequest>?>(null)

    /** The pending request (read in composition, so the round's effect sees a change). */
    val current: Pair<Long, RoundMenuRequest>? get() = pending

    fun send(gameId: Long, request: RoundMenuRequest) {
        pending = gameId to request
    }

    /** The request for [gameId], once (`null` = none). */
    fun take(gameId: Long): RoundMenuRequest? =
        pending?.takeIf { it.first == gameId }?.second?.also { pending = null }
}

/** Scan | Type for a game of [kind]: [canScan] = it has a detector in this build, else it is always typed in. */
internal data class EntryChoice(val canScan: Boolean, val entry: EntryMode)

/** The app-wide entry setting for a game of [kind] (`null` = still loading: as if it can scan). */
@Composable
internal fun rememberEntryChoice(repository: GameRepository, kind: GameKind?): EntryChoice {
    val context = LocalContext.current
    val setting by remember { repository.setting(EntryMode.SETTING_KEY) }.collectAsStateWithLifecycle(initialValue = null)
    // Games without a detector (Skyjo), or whose model this build lacks, always type their cards in.
    val canScan = remember(kind) { kind == null || kind.rules.hasDetector && kind.detectorModel.isBundled(context) }
    return EntryChoice(canScan, if (canScan) EntryMode.fromSetting(setting) else EntryMode.TYPE)
}

/**
 * The round menu page on a stored game ([RoundMenuScreen] + [RoundMenuContent]): settings are
 * stored in place (lowering the target to the leader asks first), End game and the guest's Leave
 * game confirm here, Scoreboard / Players / Home navigate, and Rearrange / Share / Who do you scan
 * go back to the round, which then opens arrange mode or its sheet ([RoundMenuRequests]).
 */
@Composable
fun RoundMenuRoute(
    gameId: Long,
    navigator: RoundMenuNavigator,
    modifier: Modifier = Modifier,
    repository: GameRepository = AppGraph.repository(LocalContext.current),
) {
    val context = LocalContext.current
    val snapshot by remember(gameId) { repository.observeGame(gameId) }.collectAsStateWithLifecycle(initialValue = null)
    val entry = rememberEntryChoice(repository, snapshot?.state?.kind)
    val autoNextSetting by remember { repository.setting(AUTO_NEXT_SETTING_KEY) }
        .collectAsStateWithLifecycle(initialValue = autoNextSettingValue(false))
    val shareRuntime = remember { AppGraph.share(context) }
    val shareState by shareRuntime.state.collectAsStateWithLifecycle()
    var confirmTarget by rememberSaveable { mutableStateOf<Int?>(null) }
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    var savingPlayers by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val snap = snapshot
    if (snap == null) {
        Box(modifier.fillMaxSize().background(Scan7Theme.colors.ground))
        return
    }
    val state = snap.state
    val guest = shareState.guest?.takeIf { it.localGameId == gameId }
    // A joined copy (live or not) is read-only: no host actions, no game settings.
    val readOnly = guest != null || snap.isJoined
    val canShare = shareRuntime.radioAvailable || BuildConfig.DEBUG
    ResumeSavedSession(gameId)
    // A guest follows the host to Game over (as the round screen does).
    val joinedOver = snap.isJoined && state.isOver
    LaunchedEffect(joinedOver) { if (joinedOver) navigator.gameOver() }

    // Repository writes outlive the page (leaving it cancels only the waiting, never the write).
    fun store(what: String, block: suspend GameRepository.() -> Unit) {
        scope.launch { runCatching { outlivingUi { repository.block() } }.onFailure { Log.w(TAG, "$what failed", it) } }
    }

    fun setTarget(target: Int) {
        confirmTarget = null
        store("set target") { setTarget(gameId, target) }
    }
    val toRound = { request: RoundMenuRequest ->
        RoundMenuRequests.send(gameId, request)
        navigator.back()
    }

    RoundMenuScreen(
        // A finished game has no running round to name.
        title = if (state.isOver) stringResource(R.string.menu_title_game) else stringResource(R.string.round_number, state.currentRound.number),
        onBack = navigator::back,
        modifier = modifier,
    ) {
        RoundMenuContent(
            settings = RoundMenuSettings(
                // A finished game keeps its target: changing it would reopen / end it. Guests don't change game settings.
                target = state.target.takeUnless { state.isOver || readOnly },
                entry = entry.entry.takeIf { entry.canScan },
                brutal = state.brutal.summary(),
                // Guests never start rounds.
                autoNext = autoNextFromSetting(autoNextSetting).takeUnless { readOnly || state.isOver },
            ),
            onScoreboard = navigator::scoreboard,
            onArrange = if (readOnly) null else ({ toRound(RoundMenuRequest.ARRANGE) }),
            onHome = navigator::home,
            onEndGame = if (state.isOver || readOnly) null else ({ confirmEnd = true }),
            onTarget = { target ->
                // Lowering it to or below the leader's total asks first ("The game ends after this round").
                if (target != state.target) {
                    if (Confirmations.lowerTarget(target, crossesTarget(state, target)) != null) confirmTarget = target else setTarget(target)
                }
            },
            onEntry = { mode -> store("entry mode") { putSetting(EntryMode.SETTING_KEY, mode.name) } },
            onPlayers = if (state.canChangePlayers && !readOnly) navigator::players else null,
            onShare = if (guest == null && !snap.isJoined && canShare) ({ toRound(RoundMenuRequest.SHARE) }) else null,
            onWhoScan = if (guest != null) ({ toRound(RoundMenuRequest.WHO_SCAN) }) else null,
            onLeave = if (guest != null) ({ confirmLeave = true }) else null,
            onSavePlayers = if (snap.isJoined) ({ savingPlayers = true }) else null,
            onAutoNext = { on -> store("auto next") { putSetting(AUTO_NEXT_SETTING_KEY, autoNextSettingValue(on)) } },
        )
    }

    confirmTarget?.let { t ->
        Confirmations.lowerTarget(t, reachesIt = true)?.let { spec ->
            Scan7ConfirmDialog(spec, onConfirm = { setTarget(t) }, onCancel = { confirmTarget = null })
        }
    }
    if (confirmEnd) {
        Scan7ConfirmDialog(
            Confirmations.endGame(),
            onConfirm = {
                confirmEnd = false
                // Closes the round as it is, finishes the game, then Game over.
                scope.launch {
                    runCatching { outlivingUi { repository.endGame(gameId) } }
                        .onSuccess { navigator.gameOver() }
                        .onFailure { Log.w(TAG, "end game failed", it) }
                }
            },
            onCancel = { confirmEnd = false },
        )
    }
    if (guest != null && confirmLeave) {
        LeaveGameDialog(
            onConfirm = {
                confirmLeave = false
                shareRuntime.leave()
                navigator.home()
            },
            onCancel = { confirmLeave = false },
        )
    }
    if (savingPlayers) SavePlayersDialog(snap, onDone = { savingPlayers = false })
}

/** Guest "Leave game?" (the menu's Leave game and the claim sheet's Leave). */
@Composable
internal fun LeaveGameDialog(onConfirm: () -> Unit, onCancel: () -> Unit) {
    Scan7ConfirmDialog(
        title = stringResource(R.string.leave_title),
        confirmLabel = stringResource(R.string.leave_action),
        body = stringResource(R.string.leave_body),
        destructive = true,
        onConfirm = onConfirm,
        onCancel = onCancel,
    )
}
