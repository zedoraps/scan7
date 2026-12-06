package net.moesli.scan7.ui.round

import net.moesli.scan7.share.RadioRole
import net.moesli.scan7.ui.share.OnReturnFromSettings
import net.moesli.scan7.ui.share.RadioPanel
import kotlinx.coroutines.delay
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.data.outlivingUi
import net.moesli.scan7.game.EnderPenalty
import net.moesli.scan7.game.TablePosition
import net.moesli.scan7.ui.components.LocalBustAllowed
import net.moesli.scan7.ui.components.LocalTypeEntry
import net.moesli.scan7.ui.components.RoundView
import net.moesli.scan7.ui.components.Confirmations
import net.moesli.scan7.ui.components.Scan7ConfirmDialog
import net.moesli.scan7.ui.nav.EntryMode
import net.moesli.scan7.ui.nav.ScanStart
import net.moesli.scan7.ui.players.AvatarChangeSheet
import net.moesli.scan7.ui.players.playerUis
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.sheet.AdjustActions
import net.moesli.scan7.ui.sheet.CloseRoundDialog
import net.moesli.scan7.ui.sheet.RoundEnderDialog
import net.moesli.scan7.ui.sheet.enderChoices
import net.moesli.scan7.ui.sheet.PlayerSheet
import net.moesli.scan7.ui.sheet.PlayerSheetUi
import net.moesli.scan7.ui.sheet.withBrutal
import net.moesli.scan7.game.ConfirmedCard
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.ui.theme.Scan7Theme
import androidx.compose.ui.res.stringResource
import net.moesli.scan7.BuildConfig
import net.moesli.scan7.R
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.share.LinkMode
import net.moesli.scan7.share.ShareText
import net.moesli.scan7.ui.share.ClaimScreen
import net.moesli.scan7.ui.share.RefusalDialog
import net.moesli.scan7.ui.share.ShareSheet
import net.moesli.scan7.ui.share.rememberRadioPermissionRequest
import net.moesli.scan7.ui.text.uiText

private const val TAG = "RoundRoute"

/** Where the Round screen can lead. */
interface RoundNavigator {
    /**
     * The round is the screen on top (a snapshot read): the others do nothing while it isn't, e.g.
     * while a back swipe already shows it below the page being left.
     */
    val isCurrent: Boolean get() = true

    /** Scan / manual entry for [playerId]; [round] `null` = the running round. */
    fun scan(playerId: Long, start: ScanStart, round: Int? = null)

    fun gameOver()

    fun scoreboard()

    fun home()

    /** Round menu → Players: add / remove players mid-game. */
    fun managePlayers() {}

    /** Multiplayer guest that can't reconnect: Join a game (scan the host's code again). */
    fun join() {}

    /** Header ⋮: the round menu page ([RoundMenuRoute]). */
    fun menu() {}
}

/** Transient Round screen UI (saved across rotation / process death). */
@Stable
class RoundFlags(
    arranging: Boolean = false,
    sheetPlayer: Long? = null,
    confirmClose: Boolean = false,
    shareSheet: Boolean = false,
    claimSheet: Boolean = false,
    confirmLeave: Boolean = false,
    pickEnder: Boolean = false,
    tableTurns: Int = 0,
    autoNextCancelled: Int? = null,
    /** The list view order last read from the settings, `null` = not read yet (only the next initial value, not shown from here). */
    var listSort: ListSort? = null,
) {
    var arranging by mutableStateOf(arranging)
    var sheetPlayer by mutableStateOf(sheetPlayer)
    var confirmClose by mutableStateOf(confirmClose)

    /** Multiplayer: share sheet (host), "Who are you · Who do you scan" (guest), "Leave game?" (guest). */
    var shareSheet by mutableStateOf(shareSheet)
    var claimSheet by mutableStateOf(claimSheet)
    var confirmLeave by mutableStateOf(confirmLeave)

    /** Skyjo: "Who ended round N?" before the round closes. */
    var pickEnder by mutableStateOf(pickEnder)

    /** Multiplayer guest: quarter turns of the table view (`TableTurn.kt`), this phone only. */
    var tableTurns by mutableIntStateOf(tableTurns)

    /** The round whose auto-next countdown was tapped away (`null` = none). */
    var autoNextCancelled by mutableStateOf(autoNextCancelled)

    /**
     * Anything on top of the round that holds the auto-next countdown (sheet, dialog, arrange). The
     * menu is a page of its own: while it is open the round isn't composed and its countdown stops.
     */
    val holdsAutoNext: Boolean
        get() = arranging || sheetPlayer != null || confirmClose ||
            shareSheet || claimSheet || confirmLeave || pickEnder

    companion object {
        val Saver = listSaver<RoundFlags, Any>(
            save = {
                listOf(
                    it.arranging, it.sheetPlayer ?: -1L, it.confirmClose,
                    it.shareSheet, it.claimSheet, it.confirmLeave, it.pickEnder, it.tableTurns, it.autoNextCancelled ?: -1,
                    it.listSort?.name.orEmpty(),
                )
            },
            restore = {
                RoundFlags(
                    arranging = it[0] as Boolean,
                    sheetPlayer = (it[1] as Long).takeIf { id -> id >= 0 },
                    confirmClose = it[2] as Boolean,
                    shareSheet = it[3] as Boolean,
                    claimSheet = it[4] as Boolean,
                    confirmLeave = it[5] as Boolean,
                    pickEnder = it[6] as Boolean,
                    tableTurns = it[7] as Int,
                    autoNextCancelled = (it[8] as Int).takeIf { r -> r > 0 },
                    listSort = (it[9] as String).takeIf { name -> name.isNotEmpty() }?.let(::listSortFromSetting),
                )
            },
        )
    }
}

/**
 * The Round screen's state holder: maps [RoundActions] to [GameRepository] calls and navigation.
 * The screen state itself is [GameSnapshot.toRoundUiState] of the latest snapshot.
 */
@Stable
class RoundController(
    private val repository: GameRepository,
    private val gameId: Long,
    private val scope: CoroutineScope,
    private val navigator: RoundNavigator,
    val flags: RoundFlags,
    /** Shared toast: "<name> marked bust · Undo" (in-card Bust, the sheet's Bust). */
    val toast: BustToastState,
) : RoundActions {
    /** Latest snapshot (set by the route on every composition; read only by the event handlers). */
    var snapshot: GameSnapshot? = null

    /** Entry mode setting (set by the route like [snapshot]): Type turns the card and bottom scan buttons into manual entry. */
    var entry: EntryMode = EntryMode.SCAN

    /** `false` on a multiplayer guest (set by the route like [snapshot]): only the host arranges seats. */
    var canArrange: Boolean = true

    /**
     * Repository writes run via [outlivingUi]: leaving the screen (e.g. Scan next right after an
     * in-card Bust) cancels only the waiting, never the write.
     */
    private fun run(what: String, block: suspend GameRepository.() -> Unit) {
        scope.launch {
            runCatching { outlivingUi { repository.block() } }.onFailure { Log.w(TAG, "$what failed", it) }
        }
    }

    /** A scan of the running round starts (Type entry mode: the manual entry instead of the camera). */
    private fun scanRunning(playerId: Long, start: ScanStart) = navigator.scan(playerId, entry.startFor(start))

    override fun onScan(playerId: String) = scanRunning(playerId.toLong(), ScanStart.CAMERA)

    override fun onBust(playerId: String) = run("bust") { bust(gameId, playerId.toLong()) }

    override fun onUndoBust(playerId: String) = run("undo bust") { undoBust(gameId, playerId.toLong()) }

    override fun onCardClick(playerId: String) {
        if (snapshot == null) return
        // Open card → scan / manual / bust; done card → its result.
        flags.sheetPlayer = playerId.toLong()
    }

    override fun onHome() = navigator.home()

    override fun onToggleView(view: RoundView) = run("view") { setViewMode(gameId, view.toViewMode()) }

    override fun onEnterArrange() {
        if (!canArrange) return
        flags.arranging = true
    }

    override fun onDone() {
        flags.arranging = false
    }

    override fun onRejoin() = navigator.join()

    /** `true` while this phone's guest session is live (set by the route like [snapshot]). */
    var guestLive: Boolean = false

    override fun onJoinedInfo() {
        if (guestLive) flags.claimSheet = true else navigator.join()
    }

    override fun onMoveCard(playerId: String, position: TablePosition) =
        run("move card") { movePosition(gameId, playerId.toLong(), position.x, position.y) }

    override fun onMoveRow(from: Int, to: Int) = run("swap rows") { swapSeats(gameId, from, to) }

    override fun onScanNext() {
        val next = snapshot?.toRoundUiState()?.nextOpen ?: return
        scanRunning(next.id.toLong(), ScanStart.NEXT)
    }

    override fun onCloseRound() {
        val state = snapshot?.state ?: return
        if (state.currentRound.isClosed) return
        if (state.openPlayers().isNotEmpty()) flags.confirmClose = true else closeRound()
    }

    /** Confirmed "Close round" (or nobody open): close and start the next round in one step. */
    fun closeRound() {
        flags.confirmClose = false
        flags.arranging = false
        askEnderOrFinish()
    }

    override fun onNextRound() {
        val state = snapshot?.state ?: return
        if (state.currentRound.isClosed || !state.isRoundComplete) return
        flags.arranging = false
        askEnderOrFinish()
    }

    /** Skyjo with a round-ender penalty asks who ended the round first ([RoundFlags.pickEnder]); else the round closes now. */
    private fun askEnderOrFinish() {
        val state = snapshot?.state ?: return
        if (state.rules.hasRoundEnder && state.enderPenalty != EnderPenalty.OFF) flags.pickEnder = true else finishRound()
    }

    /** "Who ended the round?" answered: store the ender, then close the round as usual. */
    fun pickEnder(playerId: Long) {
        flags.pickEnder = false
        finishRound(endedBy = playerId)
    }

    private var finishing = false

    /**
     * Closes the running round and starts the next one (one transaction), or Game over when
     * someone reached the target. No toast: the new round's screen says enough. [endedBy] (Skyjo)
     * is stored as the round ender first.
     */
    private fun finishRound(endedBy: Long? = null) {
        if (finishing) return
        finishing = true
        scope.launch {
            runCatching {
                outlivingUi {
                    if (endedBy != null) repository.setRoundEnder(gameId, endedBy)
                    repository.closeRoundAndStartNext(gameId)
                }
            }
                .onSuccess { s -> if (s.isOver) navigator.gameOver() else roundStarted() }
                .onFailure { Log.w(TAG, "close round failed", it) }
            finishing = false
        }
    }

    /** A new round runs: no sheet, and a bust toast of the closed round can't undo any more. */
    private fun roundStarted() {
        flags.sheetPlayer = null
        toast.dismiss()
    }

    /**
     * The stored game's running round is already closed (an older version's end-of-round step, or
     * a scoreboard edit took a finished game below the target again): Game over if it is over,
     * else start the next round.
     */
    fun settleClosedRound() {
        val state = snapshot?.state ?: return
        if (!state.currentRound.isClosed || finishing) return
        if (state.isOver) {
            navigator.gameOver()
            return
        }
        finishing = true
        scope.launch {
            runCatching { outlivingUi { repository.nextRound(gameId) } }
                .onSuccess { roundStarted() }
                .onFailure { Log.w(TAG, "next round failed", it) }
            finishing = false
        }
    }

    override fun onListSort(sort: ListSort) = run("list sort") { putSetting(LIST_SORT_SETTING_KEY, sort.name) }

    override fun onCancelAutoNext() {
        flags.autoNextCancelled = snapshot?.state?.currentRound?.number
    }

    /** The countdown ran out: the next round starts as if "Next round" was tapped. */
    fun autoNextDue() {
        // A bust toast came up in the last moment: its Undo window must not end with the round.
        if (flags.holdsAutoNext || toast.current != null) return
        onNextRound()
    }

    override fun onTurnTable() {
        flags.tableTurns = nextTableTurn(flags.tableTurns)
        JoinedTableTurns[gameId] = flags.tableTurns
    }

    override fun onMenu() = navigator.menu()

    /** Multiplayer host: header share icon / menu row → the share sheet (the route starts sharing). */
    override fun onShare() {
        flags.arranging = false
        flags.shareSheet = true
    }

    // Player sheet.

    fun sheetAction(playerId: Long, action: SheetAction) {
        flags.sheetPlayer = null
        val scan = { start: ScanStart -> navigator.scan(playerId, start) }
        when (action) {
            // Asked for by name: the camera also in Type entry mode (the sheet has them only if it can scan).
            SheetAction.Scan, SheetAction.Rescan -> scan(ScanStart.CAMERA)
            SheetAction.Manual -> scan(ScanStart.MANUAL)
            SheetAction.Edit -> scan(ScanStart.EDIT)
            SheetAction.Bust -> {
                run("bust") { bust(gameId, playerId) }
                snapshot?.players?.get(playerId)?.let { toast.show(playerId.toString(), it.name) }
            }
            SheetAction.Reset -> run("reset") { resetToOpen(gameId, playerId) }
        }
    }

    /** Brutal mode: the minus cards played against busted [playerId] (player sheet toggles; the sheet stays open). */
    fun setBustMinus(playerId: Long, minus: List<Card>) = run("bust minus cards") { setBustMinus(gameId, playerId, minus.map { ConfirmedCard(it) }) }

    // ---- Total adjustments (player sheet "Adjust total"; the sheet stays open) -------------

    fun adjustActions(playerId: Long) = AdjustActions(
        onAdjust = { delta, note -> run("adjust total") { adjustTotal(gameId, playerId, delta, note) } },
        onRemove = { a -> run("remove adjustment") { removeAdjustment(gameId, a.id) } },
        onRestore = { a -> run("restore adjustment") { restoreAdjustment(gameId, a) } },
    )
}

enum class SheetAction { Scan, Manual, Bust, Edit, Rescan, Reset }

/**
 * The Round screen on a stored game: [RoundScreen] on [GameSnapshot.toRoundUiState], the player
 * sheet, the close-round dialog and the header menu (scoreboard, home).
 *
 * @param toast the bust undo toast; the nav host shares it with the scan camera (its Bust tap).
 */
@Composable
fun RoundRoute(
    gameId: Long,
    navigator: RoundNavigator,
    modifier: Modifier = Modifier,
    repository: GameRepository = AppGraph.repository(LocalContext.current),
    toast: BustToastState = rememberBustToastState(),
) {
    val snapshot by remember(gameId) { repository.observeGame(gameId) }.collectAsStateWithLifecycle(initialValue = null)
    val context = LocalContext.current
    val entryChoice = rememberEntryChoice(repository, snapshot?.state?.kind)
    val entry = entryChoice.entry
    val flags = rememberSaveable(saver = RoundFlags.Saver) { RoundFlags(tableTurns = JoinedTableTurns[gameId]) }
    // Joined game: the player whose avatar this phone is changing ("Change avatar" in the sheet).
    var avatarPlayer by rememberSaveable { mutableStateOf<Long?>(null) }
    // Off while loading: the default (never set) is on, but a stored "off" must not flash a countdown.
    val autoNextSetting by remember { repository.setting(AUTO_NEXT_SETTING_KEY) }
        .collectAsStateWithLifecycle(initialValue = autoNextSettingValue(false))
    // List view order (this phone's preference). Until it is read the round isn't shown (below), so
    // the rows don't start in seating order and then move; back from a page on top, the flags have it.
    val listSort by remember { repository.setting(LIST_SORT_SETTING_KEY).map(::listSortFromSetting) }
        .collectAsStateWithLifecycle(initialValue = flags.listSort)
    SideEffect { flags.listSort = listSort }
    val scope = rememberCoroutineScope()
    val controller = remember(gameId, navigator) { RoundController(repository, gameId, scope, navigator, flags, toast) }
    val haptics = LocalHapticFeedback.current
    controller.snapshot = snapshot
    controller.entry = entry
    // Multiplayer (docs/dev/MULTI_DEVICE.md §2): this phone hosts this game, or it is a joined copy.
    val shareRuntime = remember { AppGraph.share(context) }
    val shareState by shareRuntime.state.collectAsStateWithLifecycle()
    val host = shareState.host?.takeIf { it.gameId == gameId }
    val guest = shareState.guest?.takeIf { it.localGameId == gameId }
    val permissions = rememberRadioPermissionRequest()
    // Sharing is possible with a radio (play flavor) or, in debug builds, over the in-process demo network.
    val canShare = shareRuntime.radioAvailable || BuildConfig.DEBUG

    val snap = snapshot
    val sort = listSort
    if (snap == null || sort == null) {
        Box(modifier.fillMaxSize().background(Scan7Theme.colors.ground))
        return
    }
    // A joined copy without its live session (e.g. after an app restart) is read-only like a guest:
    // no host actions; with a radio it rejoins the saved session by itself.
    val readOnly = guest != null || snap.isJoined
    controller.canArrange = !readOnly
    controller.guestLive = guest != null
    // Back from the round menu page: what it asked for (arrange mode, the share or claim sheet).
    val menuRequest = RoundMenuRequests.current
    LaunchedEffect(menuRequest) {
        when (RoundMenuRequests.take(gameId)) {
            RoundMenuRequest.ARRANGE -> controller.onEnterArrange()
            RoundMenuRequest.SHARE -> controller.onShare()
            RoundMenuRequest.WHO_SCAN -> if (guest != null) flags.claimSheet = true
            null -> Unit
        }
    }
    // Back in a joined game: its saved or paused session continues, if it is recent (SharePolicy).
    var rejoins by remember(gameId) { mutableStateOf(true) }
    LaunchedEffect(snap.isJoined, guest == null, guest?.paused) {
        if (!snap.isJoined || (guest != null && !guest.paused) || !shareRuntime.radioAvailable) return@LaunchedEffect
        rejoins = shareRuntime.canContinue(gameId)
        if (rejoins) permissions.run { shareRuntime.continueSaved(gameId) }
    }
    // The session of this joined copy ended without the menu's Leave (the notification's "Leave
    // game"): back to Home like Leave, instead of a copy that can't scan any more.
    var wasGuest by remember(gameId) { mutableStateOf(false) }
    LaunchedEffect(guest == null) {
        if (guest != null) wasGuest = true
        else if (wasGuest && snap.isJoined && repository.shareSession(gameId) == null) navigator.home()
    }
    // Back in the host's own game (Home → Resume, or the app was killed or idled here): its saved
    // session continues with the same code, if it is recent (SharePolicy), so the guests' rejoin finds
    // it. "Stop sharing" deletes that session.
    // Shared too long ago for that: offered once ("This game was shared · Share again").
    var sharedBefore by remember(gameId) { mutableStateOf<ShareNote?>(null) }
    LaunchedEffect(snap.isJoined, host == null, shareState.guest?.paused) {
        if (snap.isJoined || host != null || !shareRuntime.radioAvailable) return@LaunchedEffect
        if (permissions.missing().isEmpty()) shareRuntime.continueSaved(gameId)
        if (shareRuntime.takeSharedBefore(gameId)) sharedBefore = ShareNote.before(System.currentTimeMillis())
    }
    // Reconnecting a joined game failed for a while (host gone, radio off, permission declined):
    // say that this is only this phone's copy and offer Join again.
    var offline by remember(gameId) { mutableStateOf(false) }
    LaunchedEffect(snap.isJoined, guest?.status, guest?.paused, rejoins) {
        offline = false
        // Not after the host stopped sharing: its code is dead, the banner says so (no Join again).
        if (snap.isJoined && guest?.status != ClientStatus.JOINED && guest?.status != ClientStatus.ENDED) {
            // Too long ago to rejoin by itself: say so at once (not while it connects again: Join again).
            if (rejoins || guest?.paused == false) delay(REJOIN_WARNING_MS)
            offline = true
        }
    }
    val roundClosed = snap.state.currentRound.isClosed
    // Both wait until the round is on top: Navigation 3 composes it during a back swipe, while it is
    // still below the page being left and navigating does nothing (as in GameOverRoute).
    val onTop = navigator.isCurrent
    // Only the host settles a closed round (a guest's copy follows the host's next round).
    LaunchedEffect(roundClosed, onTop) { if (roundClosed && onTop && !snap.isJoined) controller.settleClosedRound() }
    // A guest follows the host to Game over.
    val joinedOver = snap.isJoined && snap.state.isOver
    LaunchedEffect(joinedOver, onTop) { if (joinedOver && onTop) navigator.gameOver() }
    // A guest that hasn't said who it is yet: the claim sheet opens once it is connected.
    val needsClaim = guest != null && guest.status == ClientStatus.JOINED && guest.myPlayer == null && guest.me?.helperName == null
    LaunchedEffect(needsClaim) { if (needsClaim) flags.claimSheet = true }
    // Refused because another phone took one of these players a moment earlier: the screen opens again,
    // now with that phone's mark, and its Done asks to take them over. The refusal stays until the
    // screen is closed without a new claim (a new claim clears it in the session): opened once per refusal.
    val claimConflict = guest?.claimRejection?.let { it.problem == null } ?: false
    LaunchedEffect(claimConflict) { if (claimConflict) flags.claimSheet = true }
    val typeEntry = entry == EntryMode.TYPE
    // "Start next round automatically": everyone is done → the ring counts down, then Next round.
    val countingDown = autoNextRuns(
        enabled = autoNextFromSetting(autoNextSetting),
        mayStartNext = !readOnly,
        state = snap.state,
        busy = flags.holdsAutoNext,
        cancelledRound = flags.autoNextCancelled,
        undoShowing = toast.current != null,
    )
    val autoNextLeft = remember { mutableFloatStateOf(1f) }
    val ringLeft: () -> Float = remember { { autoNextLeft.floatValue } }
    val reduceMotion = rememberReduceMotion()
    LaunchedEffect(countingDown, snap.state.currentRound.number) {
        autoNextLeft.floatValue = 1f
        if (!countingDown) return@LaunchedEffect
        val start = SystemClock.uptimeMillis()
        while (true) {
            val elapsed = SystemClock.uptimeMillis() - start
            autoNextLeft.floatValue = autoNextRemaining(elapsed, stepped = reduceMotion)
            if (elapsed >= AUTO_NEXT_MS) break
            // Reduce motion: the ring changes once a second; else about every frame. A timer, not the
            // frame clock: the ring needs no frame sync, and UI tests stay idle while it runs.
            delay(if (reduceMotion) 1_000 - elapsed % 1_000 else AUTO_NEXT_TICK_MS)
        }
        controller.autoNextDue()
    }
    // Type mode: the in-card / bottom scan buttons show the keypad / "Enter next".
    // Also around the overlays below (the player sheet's Bust button reads them).
    val roundLocals = arrayOf(LocalTypeEntry provides typeEntry, LocalBustAllowed provides snap.state.rules.hasBust)
    CompositionLocalProvider(*roundLocals) {
        val base = snap.toRoundUiState(flags.arranging, typeEntry = typeEntry).copy(
            canArrange = !readOnly,
            // Only a joined copy turns its table (this phone's view of the host's seats).
            tableTurns = if (readOnly) flags.tableTurns else 0,
            listSort = sort,
        )
        val shown = when {
            guest != null -> base.joined(guest)
            snap.isJoined -> base.copy(share = RoundShareUi(guest = true, waiting = uiText(R.string.round_mine_done), banner = uiText(R.string.banner_lost)))
            host != null || (canShare && !snap.isJoined) ->
                base.hosted(host, snap.players).let { s -> if (host == null) s.copy(share = s.share?.copy(note = sharedBefore)) else s }
            else -> base
        }
        RoundScreen(
            state = shown.copy(
                share = shown.share?.let { s ->
                    val joined = if (s.guest) s.copy(hostName = snap.joinedFrom.orEmpty(), connected = guest?.status == ClientStatus.JOINED) else s
                    if (offline) joined.copy(banner = uiText(R.string.banner_offline), rejoin = true) else joined
                },
            ),
            actions = controller,
            // The phone lies on the table during a game: keep the screen on.
            modifier = modifier.keepScreenOn(),
            toast = toast,
            autoNext = ringLeft.takeIf { countingDown },
        )
    }

    val uis = snap.state.playerIds.zip(snap.state.playerUis(snap.players)).toMap()
    flags.sheetPlayer?.let { id ->
        val round = snap.state.currentRound.number
        val player = uis[id]
        if (player != null) {
            val closed = snap.state.round(round).isClosed
            val done = snap.state.result(id, round).isDone
            // A guest only changes its own entries; others show "Scored by …" read-only.
            val scoredBy = if (guest != null && done && id !in guest.myEntries) {
                ShareText.phone(guest.scannedBy[id]?.let { guest.labels[it.deviceId] } ?: guest.host)
                    .let { uiText(R.string.sheet_scored_by, it) }
            } else {
                null
            }
            CompositionLocalProvider(*roundLocals) {
                PlayerSheet(
                    state = PlayerSheetUi(player, round, snap.state.result(id, round).cards, snap.state.adjustmentsOf(id), scoredBy)
                        .withBrutal(snap, id, round, editable = scoredBy == null && !(snap.isJoined && guest == null)),
                    onScan = { controller.sheetAction(id, SheetAction.Scan) },
                    onEnterManually = { controller.sheetAction(id, SheetAction.Manual) },
                    onBust = {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        controller.sheetAction(id, SheetAction.Bust)
                    },
                    onEdit = { controller.sheetAction(id, SheetAction.Edit) },
                    onRescan = { controller.sheetAction(id, SheetAction.Rescan) },
                    // A closed round has no open players: "Reset to open" would mean reopening the round.
                    onResetToOpen = if (closed) null else ({ controller.sheetAction(id, SheetAction.Reset) }),
                    onDismiss = { flags.sheetPlayer = null },
                    // Guests can't change totals.
                    adjust = remember(id) { controller.adjustActions(id) }.takeIf { !readOnly },
                    typeEntry = entry == EntryMode.TYPE,
                    canScan = entryChoice.canScan,
                    // Guests: their own player and the players they scan (the host stores it, not queued offline).
                    onChangeAvatar = if (guest?.status == ClientStatus.JOINED && id in guest.avatarPlayers) ({ avatarPlayer = id }) else null,
                    onBustMinus = { controller.setBustMinus(id, it) },
                )
            }
        }
    }
    if (flags.confirmClose) {
        CloseRoundDialog(
            round = snap.state.currentRound.number,
            openPlayers = snap.state.openPlayers().mapNotNull { uis[it] },
            playerCount = snap.state.playerIds.size,
            onCancel = { flags.confirmClose = false },
            onConfirm = controller::closeRound,
            stillScanning = stillScanning(host, snap.state.openPlayers(), snap.players),
            hasBust = snap.state.rules.hasBust,
        )
    }
    if (flags.pickEnder) {
        RoundEnderDialog(
            round = snap.state.currentRound.number,
            choices = snap.state.enderChoices(uis),
            onPick = { controller.pickEnder(it.toLong()) },
            onCancel = { flags.pickEnder = false },
        )
    }
    // ---- Multiplayer ------------------------------------------------------------------------
    // Host back from a settings screen the share sheet opened: one fresh radio try, same QR code
    // (not keyed on the status: that restarted the radio on every status change).
    val retryRadio = { if (host?.mode == LinkMode.RADIO) shareRuntime.retryHosting(gameId) }
    OnReturnFromSettings(permissions) { retryRadio() }
    if (flags.shareSheet) {
        // Opening the sheet starts sharing (radio after the permission, else the debug demo network).
        LaunchedEffect(Unit) {
            if (host == null) {
                if (shareRuntime.radioAvailable) permissions.run(onCancel = { flags.shareSheet = false }) { shareRuntime.host(gameId, LinkMode.RADIO) } else shareRuntime.host(gameId, LinkMode.IN_PROCESS)
            }
        }
        ShareSheet(
            host = host,
            players = snap.players,
            radioAvailable = shareRuntime.radioAvailable || BuildConfig.DEBUG,
            onRemove = { shareRuntime.removeGuest(it.deviceId) },
            onStop = { shareRuntime.stopHosting() },
            onDismiss = { flags.shareSheet = false },
            seated = snap.seatedPlayers,
            onClaimSelf = { id -> shareRuntime.hostClaim(id, listOf(id)) },
            onAllow = { permissions.run { retryRadio() } },
            radioPanel = if (host?.mode == LinkMode.RADIO) {
                {
                    RadioPanel(RadioRole.HOST, host.transport, host.radioStats, shareRuntime, permissions, onRetry = { retryRadio() }, compact = true)
                }
            } else {
                null
            },
        )
    }
    if (guest != null && flags.claimSheet) {
        // Done sends a claim (which clears an old refusal itself) and then closes; only closing without
        // one (back) drops an unanswered conflict, so it doesn't open the screen again.
        val claimSent = remember { booleanArrayOf(false) }
        ClaimScreen(
            guest = guest,
            onDone = { me, scans, helper, force ->
                claimSent[0] = true
                shareRuntime.claim(me, scans, helper, force)
            },
            onAddMe = { scans ->
                claimSent[0] = true
                shareRuntime.addMe(scans)
            },
            onDismiss = {
                if (!claimSent[0] && claimConflict) shareRuntime.clearClaimRejection()
                claimSent[0] = false
                flags.claimSheet = false
            },
            onLeave = {
                flags.claimSheet = false
                flags.confirmLeave = true
            },
        )
    }
    // "Add me to the game" refused (game over, table full, no profile, already on another phone): say so, then "Who are you?" again.
    guest?.claimRejection?.let { rejection ->
        rejection.problem?.let { ShareText.claimProblem(it, rejection.name) }?.let { text ->
            Scan7ConfirmDialog(
                title = text.resolve(),
                confirmLabel = stringResource(R.string.refusal_ok),
                onConfirm = {
                    shareRuntime.clearClaimRejection()
                    flags.claimSheet = true
                },
                onCancel = { shareRuntime.clearClaimRejection() },
            )
        }
    }
    guest?.refusal?.let { refusal ->
        RefusalDialog(refusal, roundClosed = refusal.roundClosed, onDismiss = { shareRuntime.clearRefusal() })
    }
    if (guest != null) {
        avatarPlayer?.let { id -> snap.players[id] }?.let { p ->
            AvatarChangeSheet(
                player = p,
                dotPlayers = snap.seatedPlayers,
                onSave = { shareRuntime.setAvatar(p.id, it) },
                onDismiss = { avatarPlayer = null },
            )
        }
        guest.avatarRefusal?.let { problem ->
            Scan7ConfirmDialog(
                title = ShareText.avatarRefusal(problem).resolve(),
                confirmLabel = stringResource(R.string.refusal_ok),
                onConfirm = { shareRuntime.clearAvatarRefusal() },
                onCancel = { shareRuntime.clearAvatarRefusal() },
            )
        }
    }
    if (guest != null && flags.confirmLeave) {
        LeaveGameDialog(
            onConfirm = {
                flags.confirmLeave = false
                shareRuntime.leave()
                navigator.home()
            },
            onCancel = { flags.confirmLeave = false },
        )
    }

}


/** Update step of the auto-next ring (≈ 60 fps). */
private const val AUTO_NEXT_TICK_MS = 16L


/** How long a joined game may stay unconnected before the "only a copy" warning. */
private const val REJOIN_WARNING_MS = 20_000L

/**
 * Turned tables of joined games for this app run (game id → quarter turns), so a guest's turn
 * survives leaving the round screen (camera, scoreboard, Home); the round's saved flags cover
 * process death while it is open. Never stored in the game or sent to the host. Main thread only.
 */
private object JoinedTableTurns {
    private val turns = mutableMapOf<Long, Int>()

    operator fun get(gameId: Long): Int = turns[gameId] ?: 0

    operator fun set(gameId: Long, value: Int) {
        turns[gameId] = value
    }
}

/** Reduce motion: the system's animator duration scale is 0 ("Remove animations"). */
@Composable
private fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}
