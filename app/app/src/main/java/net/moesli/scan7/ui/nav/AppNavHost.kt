package net.moesli.scan7.ui.nav

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.moesli.scan7.BuildConfig
import net.moesli.scan7.game.ScoreAdjustment
import net.moesli.scan7.game.isSolo
import net.moesli.scan7.game.soloResult
import net.moesli.scan7.game.soloGames
import net.moesli.scan7.Brand
import net.moesli.scan7.ui.solo.SoloSetupRoute
import net.moesli.scan7.R
import net.moesli.scan7.ui.history.AdjustmentsDialog
import net.moesli.scan7.ui.history.ScoreboardRewind
import net.moesli.scan7.stats.hasRewind
import net.moesli.scan7.camera.CameraScreen
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.outlivingUi
import net.moesli.scan7.debug.AvatarGalleryScreen
import net.moesli.scan7.debug.ConnectionLogScreen
import net.moesli.scan7.debug.DebugHomeScreen
import net.moesli.scan7.debug.MultiplayerDemoScreen
import net.moesli.scan7.debug.PhotoDetectScreen
import net.moesli.scan7.detection.BundledModel
import net.moesli.scan7.detection.DetectorModel
import net.moesli.scan7.debug.ScanDemoLaunch
import net.moesli.scan7.debug.ScanFlowDemoScreen
import net.moesli.scan7.debug.rememberDebugHomeState
import net.moesli.scan7.ui.about.AboutScreen
import net.moesli.scan7.ui.about.LicenseText
import net.moesli.scan7.ui.about.LicenseTextScreen
import net.moesli.scan7.ui.components.TextLinkButton
import net.moesli.scan7.ui.gameover.GameOverScreen
import net.moesli.scan7.ui.stats.GameHighlightsUi
import net.moesli.scan7.ui.stats.PlayerStatsRoute
import net.moesli.scan7.ui.stats.StatsRoute
import net.moesli.scan7.ui.stats.StoryRoute
import net.moesli.scan7.ui.stats.toHighlightsUi
import net.moesli.scan7.stats.StatsFilter
import net.moesli.scan7.ui.gameover.toGameOverUi
import net.moesli.scan7.ui.history.ScoreboardScreen
import net.moesli.scan7.ui.history.toScoreboardUi
import net.moesli.scan7.ui.home.HomeRoute
import net.moesli.scan7.ui.newgame.GamePlayersRoute
import net.moesli.scan7.ui.newgame.NewGameRoute
import net.moesli.scan7.ui.players.PlayersRoute
import net.moesli.scan7.ui.round.BustToastState
import net.moesli.scan7.ui.round.RoundMenuNavigator
import net.moesli.scan7.ui.round.RoundMenuRoute
import net.moesli.scan7.ui.round.RoundNavigator
import net.moesli.scan7.ui.round.RoundRoute
import net.moesli.scan7.ui.round.rememberBustToastState
import net.moesli.scan7.ui.scan.ScanCapture
import net.moesli.scan7.ui.scan.ScanRoute
import net.moesli.scan7.ui.share.JoinRoute
import net.moesli.scan7.ui.share.SavePlayersDialog
import net.moesli.scan7.ui.share.StartOwnGameSheet
import net.moesli.scan7.ui.share.rememberRadioPermissionRequest
import net.moesli.scan7.ui.share.RadioPermissionRequest
import net.moesli.scan7.ui.share.ResumeSavedSession
import net.moesli.scan7.ui.gameover.GuestNextUi
import net.moesli.scan7.ui.gameover.HostNextUi
import net.moesli.scan7.ui.newgame.newGameMinPlayers
import net.moesli.scan7.ui.round.RoundMenuRequest
import net.moesli.scan7.ui.round.RoundMenuRequests
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.DeviceLabel
import net.moesli.scan7.share.GuestAfterGame
import net.moesli.scan7.share.LinkMode
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.delay
import net.moesli.scan7.ui.theme.Scan7Theme

/**
 * The app's back stack: Navigation 3's [NavBackStack] of [Route]s (Home at the bottom), changed
 * only through the pure [Stack] operations.
 */
@Stable
class BackStack(val entries: NavBackStack<Route>) {
    val top: Route get() = entries.last()

    fun push(route: Route) = set(Stack.push(entries.toList(), route))

    /** Returns false on Home alone (the system then leaves the app). */
    fun pop(): Boolean {
        set(Stack.pop(entries.toList()) ?: return false)
        return true
    }

    fun replaceTop(route: Route) = set(Stack.replaceTop(entries.toList(), route))

    fun reset(vararg routes: Route) = set(Stack.normalize(routes.toList()))

    /** Keeps the common bottom part (those entries keep their state), replaces the rest. */
    private fun set(stack: List<Route>) {
        val common = entries.zip(stack).takeWhile { (a, b) -> a == b }.size
        while (entries.size > common) entries.removeAt(entries.lastIndex)
        entries.addAll(stack.drop(common))
    }
}

/**
 * Navigation for one screen: acts only while its [route] is still the top entry. During a
 * transition the leaving screen is still drawn (and tappable); a second quick tap on its Back
 * must not pop the screen below as well.
 */
@Stable
private class EntryNav(private val stack: BackStack, private val route: Route) {
    private val current: Boolean get() = stack.top == route

    /** This screen is the top entry (a snapshot read: composition reading it follows the stack). */
    val isCurrent: Boolean get() = current

    fun push(route: Route) {
        if (current) stack.push(route)
    }

    fun pop() {
        if (current) stack.pop()
    }

    fun replaceTop(route: Route) {
        if (current) stack.replaceTop(route)
    }

    fun reset(vararg routes: Route) {
        if (current) stack.reset(*routes)
    }
}

/** DEBUG-only launch options from the activity intent (all `null` in release builds). */
class DebugLaunch(
    val photo: Uri? = null,
    val scanDemo: ScanDemoLaunch? = null,
    /** Camera scans in the real game flow start in Review on this photo (real detector). */
    val gamePhotoCapture: (suspend (Context, DetectorModel) -> ScanCapture)? = null,
    /** Stack to open after `debug_seed` seeded the database (debug/DebugSeed.kt). */
    val seededStack: List<Route>? = null,
)

/** First stack for a fresh start: Home, or a debug screen when launched with a debug hook. */
fun initialStack(debug: DebugLaunch): List<Route> = when {
    debug.seededStack != null -> debug.seededStack
    debug.scanDemo != null -> listOf(Route.Home, Route.Debug(DebugScreen.HOME), Route.Debug(DebugScreen.SCAN_DEMO))
    debug.photo != null -> listOf(Route.Home, Route.Debug(DebugScreen.HOME), Route.Debug(DebugScreen.PHOTO))
    else -> listOf(Route.Home)
}

/**
 * Hosts the app's screens with Navigation 3: a [NavDisplay] on a saveable [NavBackStack] (saved
 * with the sealed [Route] serializer, so it survives rotation and process death; screens reload
 * their game from the database). System back pops with a predictive-back preview ([NavMotion]);
 * screens with their own back handling (camera, manual entry, arrange mode, sheets, dialogs)
 * take precedence. Each entry keeps its saved UI state and its own ViewModel store while it is
 * on the stack.
 */
@Composable
fun AppNavHost(debug: DebugLaunch, models: List<BundledModel>, joinLink: String? = null) {
    val entries = rememberSerializable(serializer = NavBackStack.serializer(Route.serializer())) {
        val initial = if (joinLink != null) listOf(Route.Home, Route.Join(joinLink)) else initialStack(debug)
        NavBackStack(*Stack.normalize(initial).toTypedArray())
    }
    val stack = remember(entries) { BackStack(entries) }

    // One "<name> marked bust · Undo" toast for the round screen and the scan camera, so a camera
    // Bust tap can show it on the next player's camera or after returning to the round screen.
    val bustToast = rememberBustToastState()

    // Multiplayer guest: the host started the next game ("Same players, new game") → follow it.
    val context = LocalContext.current
    val share = remember { AppGraph.share(context) }
    val shareState by share.state.collectAsStateWithLifecycle()
    val joinedId = shareState.guest?.localGameId
    // The joined game the screens are at; the session's current one until it moves on. Saveable: a move
    // still to follow survives a recreated activity.
    var lastJoinedId by rememberSaveable { mutableStateOf(joinedId) }
    // Also on every change of the top screen: a move that waited (a scan of the old game) is made up for.
    LaunchedEffect(joinedId, stack.top) {
        when (Stack.guestMove(stack.entries, lastJoinedId, joinedId)) {
            GuestMove.FOLLOW -> {
                stack.reset(Route.Home, Route.Round(checkNotNull(joinedId)))
                lastJoinedId = joinedId
            }
            GuestMove.WAIT -> Unit
            GuestMove.NONE -> lastJoinedId = joinedId
        }
    }

    NavDisplay(
        backStack = entries,
        modifier = Modifier.fillMaxSize().background(Scan7Theme.colors.ground),
        onBack = { stack.pop() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        transitionSpec = NavMotion.forward,
        popTransitionSpec = NavMotion.pop,
        predictivePopTransitionSpec = NavMotion.predictivePop,
        entryProvider = { route ->
            NavEntry(route, contentKey = route.stateKey, metadata = NavMotion.metadata(route)) { current ->
                // Opaque per screen: during a transition the other screen must not show through.
                Box(Modifier.fillMaxSize().background(Scan7Theme.colors.ground)) {
                    val nav = remember(stack, current) { EntryNav(stack, current) }
                    Screen(current, nav, debug, models, bustToast)
                }
            }
        },
    )
}

@Composable
private fun Screen(route: Route, nav: EntryNav, debug: DebugLaunch, models: List<BundledModel>, bustToast: BustToastState) {
    val back: () -> Unit = nav::pop
    val shareRuntime = AppGraph.share(LocalContext.current)
    when (route) {
        Route.Home -> HomeRoute(
            onResume = { nav.push(Route.Round(it)) },
            onNewGame = { nav.push(Route.NewGame()) },
            onPlayers = { nav.push(Route.Players) },
            onDebug = { nav.push(Route.Debug(DebugScreen.HOME)) },
            onAbout = { nav.push(Route.About()) },
            onRewind = { nav.push(Route.Story(it)) },
            // The live joined game opens its round screen; other past games their scoreboard.
            onPastGame = { if (it == shareRuntime.state.value.guest?.localGameId) nav.push(Route.Round(it)) else nav.push(Route.Scoreboard(it)) },
            // Multiplayer: with a radio (play flavor), or the in-process demo in debug builds.
            onJoin = if (shareRuntime.radioAvailable || BuildConfig.DEBUG) ({ nav.push(Route.Join()) }) else null,
            // Like Game over's "Same players": New game opens on the game step with that game's players
            // and options; a solo game opens the Solo challenge setup with its player and game.
            onSamePlayers = { g ->
                if (g.solo) {
                    nav.push(Route.SoloSetup(g.lineup.single(), g.kind, g.target, g.brutal))
                } else {
                    nav.push(Route.NewGame(g.lineup, g.target, g.kind, g.enderPenalty, g.brutal, Route.NewGame.tieChoice(g.kind, g.onTie)))
                }
            },
            // Brands with a solo game only (Scan7: Flip 7 + With a Vengeance; Scanjo has none).
            onSolo = if (soloGames(Brand.games).isNotEmpty()) ({ nav.push(Route.SoloSetup()) }) else null,
            onStats = { nav.push(Route.Stats) },
            onPlayerStats = { nav.push(Route.PlayerStats(it)) },
        )
        Route.Players -> PlayersRoute(onBack = back)
        is Route.NewGame -> NewGameRoute(
            onBack = back,
            onGameStarted = {
                // A guest's "Take over as host": the new game opens with its share sheet (the QR).
                if (route.shareOnStart) RoundMenuRequests.send(it, RoundMenuRequest.SHARE)
                nav.replaceTop(Route.Round(it))
                // "Same players, new game" while sharing: the guests move along.
                shareRuntime.hostMovedTo(it, from = route.shareFrom)
            },
            initialSeating = route.seating,
            initialStep = route.step,
            initialTarget = route.target,
            initialKind = route.kind,
            initialPenalty = route.enderPenalty,
            initialBrutal = route.brutal,
            initialTie = route.onTie,
        )
        is Route.SoloSetup -> SoloSetupRoute(
            onBack = back,
            onGameStarted = {
                // A solo game takes no phones along: the shared game it abandoned isn't shared any more.
                shareRuntime.stopIfAbandoned()
                nav.replaceTop(Route.Round(it))
            },
            initialPlayer = route.playerId,
            initialKind = route.kind,
            initialTarget = route.target,
            initialBrutal = route.brutal,
        )
        is Route.Round -> {
            val navigator = remember(route.gameId, nav) { roundNavigator(route.gameId, nav) }
            RoundRoute(gameId = route.gameId, navigator = navigator, toast = bustToast)
        }
        is Route.RoundMenu -> {
            val navigator = remember(route.gameId, nav) { roundMenuNavigator(route.gameId, nav) }
            RoundMenuRoute(gameId = route.gameId, navigator = navigator)
        }
        is Route.GamePlayers -> GamePlayersRoute(gameId = route.gameId, onDone = back, onBack = back)
        is Route.Scan -> ScanRoute(
            gameId = route.gameId,
            playerId = route.playerId,
            start = route.start,
            round = route.round,
            onSaved = nav::pop,
            onLeave = back,
            bustToast = bustToast,
            debugCapture = debug.gamePhotoCapture,
        )
        is Route.Scoreboard -> ScoreboardRoute(route.gameId, nav)
        is Route.GameOver -> GameOverRoute(route.gameId, nav)
        Route.Stats -> StatsRoute(
            onBack = back,
            onPlayer = { id, f -> nav.push(Route.PlayerStats(id, f.kind, f.period)) },
            onRewind = { f -> nav.push(Route.Story(null, f.kind, f.period)) },
        )
        is Route.PlayerStats -> PlayerStatsRoute(route.playerId, StatsFilter(route.kind, route.period), onBack = back)
        is Route.Story -> StoryRoute(route.gameId, StatsFilter(route.kind, route.period), onClose = back)
        is Route.About -> when (val license = LicenseText.fromId(route.license)) {
            null -> AboutScreen(models = models, onBack = back, onLicense = { nav.push(Route.About(it.id)) })
            else -> LicenseTextScreen(license, onBack = back)
        }
        // Release builds have no debug menu (nothing pushes a debug route there; just in case: Home).
        is Route.Debug -> if (BuildConfig.DEBUG) DebugRoute(route.screen, nav, debug) else LaunchedEffect(Unit) { nav.reset(Route.Home) }
        is Route.Join -> JoinRoute(route.link, onBack = back, onJoined = { nav.replaceTop(Route.Round(it)) })
    }
}

private fun roundNavigator(gameId: Long, nav: EntryNav) = object : RoundNavigator {
    override val isCurrent: Boolean get() = nav.isCurrent

    override fun scan(playerId: Long, start: ScanStart, round: Int?) = nav.push(Route.Scan(gameId, playerId, start, round))

    override fun gameOver() = nav.reset(Route.Home, Route.GameOver(gameId))

    override fun scoreboard() = nav.push(Route.Scoreboard(gameId))

    override fun home() = nav.reset(Route.Home)

    override fun managePlayers() = nav.push(Route.GamePlayers(gameId))

    override fun join() = nav.push(Route.Join())

    override fun menu() = nav.push(Route.RoundMenu(gameId))
}

/** The round menu page: Scoreboard and Players take its place, so their back returns to the round. */
private fun roundMenuNavigator(gameId: Long, nav: EntryNav) = object : RoundMenuNavigator {
    override fun back() = nav.pop()

    override fun scoreboard() = nav.replaceTop(Route.Scoreboard(gameId))

    override fun players() = nav.replaceTop(Route.GamePlayers(gameId))

    override fun home() = nav.reset(Route.Home)

    override fun gameOver() = nav.reset(Route.Home, Route.GameOver(gameId))
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxSize().background(Scan7Theme.colors.ground))
}

@Composable
private fun ScoreboardRoute(gameId: Long, nav: EntryNav) {
    val repository = AppGraph.repository(LocalContext.current)
    val game by remember(gameId) { repository.observeGame(gameId) }.collectAsStateWithLifecycle(initialValue = null)
    val snap = game ?: return Loading()
    // The running game's scoreboard is inside the game; an old game's (Home history) isn't.
    ResumeSavedSession(gameId, enabled = !snap.state.isOver)
    var saving by remember { mutableStateOf(false) }
    var adjustmentsOf by remember { mutableStateOf<Long?>(null) }
    val scope = rememberCoroutineScope()
    ScoreboardScreen(
        state = snap.toScoreboardUi(),
        onAdjustments = { adjustmentsOf = it },
        // A joined game is a read-only copy.
        onEditResult = { round, playerId -> if (!snap.isJoined) nav.push(Route.Scan(gameId, playerId, ScanStart.EDIT, round)) },
        onBack = nav::pop,
        trailing = {
            if (snap.isJoined) {
                TextLinkButton(stringResource(R.string.save_players_action), { saving = true })
            } else if (snap.state.hasRewind) {
                // A finished game's story, also from the history (a joined copy: Home's long-press menu).
                ScoreboardRewind { nav.push(Route.Story(gameId)) }
            }
        },
    )
    if (saving) SavePlayersDialog(snap, onDone = { saving = false })
    // Last removed edit, for the dialog's "Removed … · Undo" line (as in the player sheet).
    var removed by remember { mutableStateOf<ScoreAdjustment?>(null) }
    var restoring by remember { mutableStateOf(false) }
    // Edits whose Remove was tapped: a second tap before the row is gone does nothing (an undone edit gets a new id).
    val removing = remember { mutableSetOf<Long>() }
    adjustmentsOf?.let { id ->
        val list = snap.state.adjustments.filter { it.playerId == id }
        val close = {
            adjustmentsOf = null
            removed = null
        }
        // An undone edit is back in the list: the "Removed … · Undo" line goes.
        if (restoring && list.isNotEmpty()) {
            restoring = false
            removed = null
        }
        // Closes by itself once the last edit is removed and its Undo is gone.
        if (list.isEmpty() && removed == null) {
            close()
        } else {
            AdjustmentsDialog(
                name = snap.players[id]?.name.orEmpty(),
                adjustments = list,
                // A joined game is a read-only copy, an abandoned one can't be changed any more.
                onRemove = if (snap.isJoined || snap.state.abandoned) null else ({ a ->
                    if (removing.add(a.id)) {
                        removed = a
                        scope.launch {
                            runCatching { outlivingUi { repository.removeAdjustment(gameId, a.id) } }.onFailure {
                                removing.remove(a.id)
                                if (removed?.id == a.id) removed = null
                            }
                        }
                    }
                }),
                onDismiss = close,
                removed = removed.takeUnless { restoring },
                onRestore = { a ->
                    // `removed` is cleared once the edit is back in the list (above), so the dialog
                    // doesn't close on the empty list meanwhile; `restoring` hides the line at once
                    // (one tap = one restore).
                    restoring = true
                    scope.launch {
                        runCatching { outlivingUi { repository.restoreAdjustment(gameId, a) } }.onFailure {
                            restoring = false
                            removed = null
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun GameOverRoute(gameId: Long, nav: EntryNav) {
    val context = LocalContext.current
    val repository = AppGraph.repository(context)
    val game by remember(gameId) { repository.observeGame(gameId) }.collectAsStateWithLifecycle(initialValue = null)
    // Back from Game over goes Home (the stack below may be gone after a reset anyway).
    BackHandler { nav.reset(Route.Home) }
    val shareRuntime = remember { AppGraph.share(context) }
    val share by shareRuntime.state.collectAsStateWithLifecycle()
    val host = share.host?.takeIf { it.gameId == gameId }
    val guest = share.guest?.takeIf { it.localGameId == gameId }
    val scope = rememberCoroutineScope()
    // Several games in a row (MULTI_DEVICE §2): after an app restart on Game over, the host shares
    // again with its saved code and a guest rejoins, so the next game still comes along.
    ResumeSavedSession(gameId)
    // The share idled or the app was killed: Play again / New game continue it (same code).
    val permissions = remember { RadioPermissionRequest(context) }
    var shareSaved by remember(gameId) { mutableStateOf(false) }
    LaunchedEffect(gameId, host == null) {
        shareSaved = host == null && permissions.missing().isEmpty() && shareRuntime.canShareOn(gameId)
    }
    // A guest whose host stays out of reach: after a while, offer to go on without it (it keeps trying).
    var unreachable by remember(gameId) { mutableStateOf(false) }
    LaunchedEffect(guest?.status) {
        unreachable = false
        if (guest?.status == ClientStatus.CONNECTING || guest?.status == ClientStatus.DISCONNECTED) {
            delay(GuestAfterGame.UNREACHABLE_AFTER_MS)
            unreachable = true
        }
    }
    val snap = game ?: return Loading()
    if (!snap.state.isOver) {
        // An edit on the scoreboard took the game below the target again: back to the round.
        // Navigation 3 may compose this entry while it is still under the Scoreboard (where the edit
        // happened), and replaceTop acts only on the top entry: wait until it is the top.
        val onTop = nav.isCurrent
        LaunchedEffect(gameId, onTop) { if (onTop) nav.replaceTop(Route.Round(gameId)) }
        return Loading()
    }
    // A solo game: its rounds and the best result so far (this phone's own past solo games).
    val past by remember(gameId, snap.state.isSolo) {
        if (snap.state.isSolo) repository.pastGames else flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = null)
    val solo = if (snap.state.isSolo) {
        val games = past ?: return Loading()
        soloResult(snap.state, games.filter { !it.isJoined }.map { it.state })
    } else {
        null
    }
    // The race chart and highlights (personal bests against this phone's own earlier games).
    val highlights by produceState<GameHighlightsUi?>(null, snap.state) {
        value = withContext(Dispatchers.Default) {
            val others = if (snap.isJoined) emptyList() else repository.pastGames.first().filter { !it.isJoined }.map { it.state }
            snap.toHighlightsUi(others)
        }
    }
    var saving by remember { mutableStateOf(false) }
    // A guest going on without its host: the players sheet (null = closed; true = take over as host).
    var ownGame by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var starting by remember { mutableStateOf(false) }
    val afterGame = if (snap.isJoined) GuestAfterGame.of(guest?.status, guest?.joinRejection, unreachable) else null
    val hostLabel = guest?.host ?: snap.joinedFrom?.takeIf { it.isNotBlank() }?.let { DeviceLabel.OfPlayer(it) }
    GameOverScreen(
        state = snap.toGameOverUi(solo),
        // A joined game: only the host starts the next one (this phone follows it).
        // A solo game plays again from the Solo challenge setup (New game is for two or more).
        onNewGameSamePlayers = when {
            snap.isJoined -> null
            snap.state.isSolo -> ({ nav.reset(Route.Home, Route.SoloSetup.again(snap.state)) })
            else -> ({ nav.reset(Route.Home, Route.NewGame.samePlayers(snap.state)) })
        },
        onHome = { nav.reset(Route.Home) },
        onScoreboard = { nav.push(Route.Scoreboard(gameId)) },
        highlights = highlights,
        onRewind = { nav.push(Route.Story(gameId)) },
        onSavePlayers = if (snap.isJoined) ({ saving = true }) else null,
        // A guest's Game over (MULTI_DEVICE §2): Leave ends the joined session; the copy stays.
        onLeave = if (snap.isJoined && guest != null) ({
            shareRuntime.leave()
            nav.reset(Route.Home)
        }) else null,
        // Sharing: the guests stay connected and come along to the next game.
        hostNext = if ((host != null || shareSaved) && !snap.state.isSolo && !snap.isJoined) {
            HostNextUi(
                phones = host?.guests.orEmpty().count { it.connected },
                paused = host == null,
                onPlayAgain = {
                    if (!starting) {
                        starting = true
                        scope.launch {
                            runCatching { outlivingUi { repository.playAgain(gameId) } }
                                .onSuccess { id ->
                                    shareRuntime.hostMovedTo(id, from = gameId)
                                    nav.reset(Route.Home, Route.Round(id))
                                }
                            starting = false
                        }
                    }
                },
                onNewGame = { nav.reset(Route.Home, Route.NewGame.samePlayers(snap.state).copy(shareFrom = gameId)) },
                onStopSharing = {
                    shareSaved = false
                    if (host != null) shareRuntime.stopHosting() else shareRuntime.forgetSaved(gameId)
                },
            )
        } else {
            null
        },
        guestNext = afterGame?.let { a ->
            val gone = a is GuestAfterGame.HostGone
            GuestNextUi(
                message = GuestAfterGame.message(a, hostLabel)?.resolve(),
                waiting = !gone,
                onStartOwn = if (gone) ({ ownGame = false }) else null,
                onTakeOver = if (gone && (shareRuntime.radioAvailable || BuildConfig.DEBUG)) ({ ownGame = true }) else null,
            )
        },
    )
    if (saving) SavePlayersDialog(snap, onDone = { saving = false })
    ownGame?.let { takeOver ->
        StartOwnGameSheet(
            players = snap.state.playerIds.mapNotNull { snap.players[it] },
            takeOver = takeOver,
            onNext = { ids ->
                scope.launch {
                    // Saving the players is what the sheet asked for; then this phone leaves the old game.
                    val seating = runCatching { outlivingUi { repository.playersForOwnGame(ids) } }.getOrNull() ?: return@launch
                    if (shareRuntime.state.value.guest?.localGameId == gameId) shareRuntime.leave()
                    nav.reset(Route.Home, Route.NewGame.ownGame(snap.state, seating, newGameMinPlayers(snap.state.kind), shareOnStart = takeOver))
                }
            },
            onDismiss = { ownGame = null },
        )
    }
}

@Composable
private fun DebugRoute(screen: DebugScreen, nav: EntryNav, debug: DebugLaunch) {
    val back: () -> Unit = nav::pop
    val open = { s: DebugScreen -> nav.push(Route.Debug(s)) }
    when (screen) {
        DebugScreen.HOME -> {
            val repository = AppGraph.repository(LocalContext.current)
            val scope = rememberCoroutineScope()
            val saveScans by repository.saveScansForTraining.collectAsStateWithLifecycle(initialValue = true)
            val skyjo by repository.skyjoPreview.collectAsStateWithLifecycle(initialValue = false)
            val home = rememberDebugHomeState()
            DebugHomeScreen(
                state = home.ui(saveScans, skyjo),
                onBack = back,
                onLiveCamera = { open(DebugScreen.CAMERA) },
                onDetectFromPhoto = { open(DebugScreen.PHOTO) },
                onSaveScansChange = { on -> scope.launch { runCatching { outlivingUi { repository.setSaveScansForTraining(on) } } } },
                onSkyjoPreviewChange = { on -> scope.launch { runCatching { outlivingUi { repository.setSkyjoPreview(on) } } } },
                onLoadDetector = home::loadDetector,
                onAvatars = { open(DebugScreen.AVATARS) },
                onMultiplayer = { open(DebugScreen.MULTIPLAYER) },
                onConnectionLog = { open(DebugScreen.CONNECTION_LOG) },
            )
        }
        DebugScreen.CAMERA -> CameraScreen(onBack = back)
        DebugScreen.PHOTO -> PhotoDetectScreen(onBack = back, initialUri = debug.photo)
        DebugScreen.SCAN_DEMO -> ScanFlowDemoScreen(onBack = back, launch = debug.scanDemo)
        DebugScreen.AVATARS -> AvatarGalleryScreen(onBack = back)
        DebugScreen.CONNECTION_LOG -> ConnectionLogScreen(onBack = back)
        DebugScreen.MULTIPLAYER -> MultiplayerDemoScreen(
            onBack = back,
            onOpenRound = { nav.push(Route.Round(it)) },
            onJoinScreen = { nav.push(Route.Join()) },
        )
    }
}
