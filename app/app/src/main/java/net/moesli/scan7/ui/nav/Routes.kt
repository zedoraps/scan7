package net.moesli.scan7.ui.nav

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import net.moesli.scan7.Brand
import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.game.EnderPenalty
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.TieRule
import net.moesli.scan7.stats.StatsPeriod
import net.moesli.scan7.ui.newgame.NewGameStep

/** How a scan route opens [net.moesli.scan7.ui.scan.ScanFlow]. */
enum class ScanStart {
    /** Camera for one player (card Scan, sheet Scan / Rescan). */
    CAMERA,

    /** Camera opened by the round screen's "Scan next": header "Next: Ben". */
    NEXT,

    /** Manual screen, empty (sheet "Enter manually", every scan button in Type entry mode); its Scan opens the camera in place. */
    MANUAL,

    /** Manual screen prefilled with the stored cards of that result (Edit, scoreboard cell). */
    EDIT,
}

/**
 * Debug screens (debug menu + the screens it opens). [SCAN_DEMO] has no menu entry: only the
 * `debug_scan_demo` / `debug_scan_photo` launch hooks open it.
 */
enum class DebugScreen { HOME, CAMERA, PHOTO, SCAN_DEMO, AVATARS, MULTIPLAYER, CONNECTION_LOG }

/**
 * One entry of the app's back stack: a Navigation 3 key. Plain `@Serializable` data, so the stack
 * survives rotation and process death (saved by AppNavHost with the sealed serializer, no reflection).
 */
@Serializable
sealed interface Route : NavKey {
    @Serializable
    data object Home : Route

    @Serializable
    data object Players : Route

    /**
     * New game; with [seating] ("New game with same players") those players are picked and it opens
     * on the game step with that game's [kind], [target], [enderPenalty], [brutal] and [onTie]
     * preselected. [step] = the step it opens on (the `debug_open seating` hook: [NewGameStep.SEATS]).
     * [shareOnStart]: a guest's "Take over as host": the started game opens with its share sheet (QR).
     */
    @Serializable
    data class NewGame(
        val seating: List<Long>? = null,
        val target: Int = Brand.games.first().rules.defaultTarget,
        val kind: GameKind = Brand.games.first(),
        val enderPenalty: EnderPenalty = EnderPenalty.OFFICIAL,
        val brutal: BrutalOptions = BrutalOptions.OFF,
        val onTie: TieRule = TieRule.ONE_MORE_ROUND,
        val step: NewGameStep = if (seating.isNullOrEmpty()) NewGameStep.PLAYERS else NewGameStep.GAME,
        val shareOnStart: Boolean = false,
        /** Game over's New game while sharing: that game's share goes on with the new one, also a paused or saved one. */
        val shareFrom: Long? = null,
    ) : Route {
        companion object {
            /** "Same players, new game" after [state]. */
            fun samePlayers(state: GameState) =
                NewGame(state.playerIds, state.target, state.kind, state.enderPenalty, state.brutal, tieChoice(state.kind, state.onTie))

            /**
             * A guest's own game after [state] (a joined copy whose host is gone) with [seating] (this
             * phone's stored players): its options; on the game step if enough players are ticked, else
             * "Who's playing?". [shareOnStart] = "Take over as host".
             */
            fun ownGame(state: GameState, seating: List<Long>, minPlayers: Int, shareOnStart: Boolean) = NewGame(
                seating = seating,
                target = state.target,
                kind = state.kind,
                enderPenalty = state.enderPenalty,
                brutal = state.brutal,
                onTie = tieChoice(state.kind, state.onTie),
                step = if (seating.size >= minPlayers) NewGameStep.GAME else NewGameStep.PLAYERS,
                shareOnStart = shareOnStart,
            )

            /** The "On a tie" choice New game starts with after a game of [kind] that played [onTie] (Skyjo has none: the default). */
            fun tieChoice(kind: GameKind, onTie: TieRule): TieRule = if (kind.rules.hasTieRule) onTie else TieRule.ONE_MORE_ROUND
        }
    }

    /**
     * Home → Solo challenge (ui/solo): one player, the game, Brutal mode, the target → Start. A solo
     * game played again (Game over / history "Same players") passes its [playerId], [kind],
     * [target] and [brutal]; `null` = the setup's defaults.
     */
    @Serializable
    data class SoloSetup(
        val playerId: Long? = null,
        val kind: GameKind? = null,
        val target: Int? = null,
        val brutal: BrutalOptions? = null,
    ) : Route {
        companion object {
            /** The solo game [state] played again. */
            fun again(state: GameState) = SoloSetup(state.everyoneIds.singleOrNull(), state.kind, state.target, state.brutal)
        }
    }

    @Serializable
    data class Round(val gameId: Long) : Route

    /** Round menu (the round screen's ⋮): a page over [Round] of the same game. */
    @Serializable
    data class RoundMenu(val gameId: Long) : Route

    /** Round menu → Players: pick who plays on (step 1), then Seats (step 2), back to the round. */
    @Serializable
    data class GamePlayers(val gameId: Long) : Route

    /** Scan / manual entry for [playerId]; [round] `null` = the running round. */
    @Serializable
    data class Scan(val gameId: Long, val playerId: Long, val start: ScanStart, val round: Int? = null) : Route

    @Serializable
    data class Scoreboard(val gameId: Long) : Route

    @Serializable
    data class GameOver(val gameId: Long) : Route

    /** Stats (Home's stats card): filters, rankings, records. */
    @Serializable
    data object Stats : Route

    /** One player's stats, with the Stats screen's filter ([kind] `null` = every game). */
    @Serializable
    data class PlayerStats(val playerId: Long, val kind: GameKind? = null, val period: StatsPeriod = StatsPeriod.ALL_TIME) : Route

    /** The Rewind story of game [gameId] (Game over, the scoreboard, Home's history), or `null` = of the stats with [kind] and [period]. */
    @Serializable
    data class Story(val gameId: Long? = null, val kind: GameKind? = null, val period: StatsPeriod = StatsPeriod.ALL_TIME) : Route

    /** About & licenses (version, AGPL source link, third-party notices); [license] = open notice. */
    @Serializable
    data class About(val license: String? = null) : Route

    @Serializable
    data class Debug(val screen: DebugScreen) : Route

    /** Multiplayer: join a game by scanning its QR code; [link] = a scanned / deep-linked `scan7://join…`. */
    @Serializable
    data class Join(val link: String? = null) : Route
}

/**
 * How results are entered (round menu "Entry", app-wide, settings key [EntryMode.SETTING_KEY]):
 * [SCAN] with the camera (default), or [TYPE]: in-card Scan, Scan next and double-tap open the
 * manual entry instead. The camera stays one tap away: its Scan button, the player sheet's Scan / Rescan.
 */
enum class EntryMode {
    SCAN,
    TYPE,
    ;

    /** The start for a scan of the running round: [TYPE] turns the camera starts into [ScanStart.MANUAL]. */
    fun startFor(start: ScanStart): ScanStart =
        if (this == TYPE && (start == ScanStart.CAMERA || start == ScanStart.NEXT)) ScanStart.MANUAL else start

    companion object {
        const val SETTING_KEY = "entry_mode"

        /** The stored value, [SCAN] if never chosen (or unreadable). */
        fun fromSetting(value: String?): EntryMode = entries.firstOrNull { it.name == value } ?: SCAN
    }
}

/**
 * Key for the screen's saved UI state: the Navigation 3 entry's content key (also its scene key,
 * so equal keys swap the screen in place, without a transition). Every route has its own: a save
 * always returns to the round screen, there is no chain of cameras sharing one.
 */
val Route.stateKey: String
    get() = toString()

/** Screens with a camera: no transition between two of them (two live previews would fight over the camera). */
val Route.hasCamera: Boolean
    get() = (this is Route.Scan && (start == ScanStart.CAMERA || start == ScanStart.NEXT)) ||
        (this is Route.Debug && screen == DebugScreen.CAMERA)

/** The game this screen belongs to (`null`: none). */
private val Route.game: Long?
    get() = when (this) {
        is Route.Round -> gameId
        is Route.RoundMenu -> gameId
        is Route.GamePlayers -> gameId
        is Route.Scan -> gameId
        is Route.Scoreboard -> gameId
        is Route.GameOver -> gameId
        is Route.Story -> gameId
        else -> null
    }

/** Screens that only show their game: leaving them for the host's next game loses no input. */
private val Route.showsGame: Boolean
    get() = this is Route.Round || this is Route.RoundMenu || this is Route.Scoreboard || this is Route.GameOver || this is Route.Story

/** What a guest's screens do about the host's next game ([Stack.guestMove]). */
enum class GuestMove {
    /** Open the next game's round now. */
    FOLLOW,

    /** The old game is still open under a screen that isn't interrupted: later. */
    WAIT,

    /** Nothing to follow: no next game, its screens aren't open, or the next game's round already is. */
    NONE,
}

/**
 * Pure back-stack operations. The stack always starts with [Route.Home], is never empty and holds
 * each [stateKey] at most once (Navigation 3 keeps one saved state per content key).
 */
object Stack {
    /** Back: drops the top entry; on Home alone returns `null` (leave the app). */
    fun pop(stack: List<Route>): List<Route>? = if (stack.size <= 1) null else stack.dropLast(1)

    /**
     * Opens [route] on top. A route already on the stack (same [stateKey], e.g. a double tap)
     * is not added twice: the stack goes back to that entry, with [route] in its place.
     */
    fun push(stack: List<Route>, route: Route): List<Route> {
        val existing = stack.indexOfFirst { it.stateKey == route.stateKey }
        return normalize(if (existing >= 0) stack.take(existing) + route else stack + route)
    }

    /** Replaces the top entry (e.g. New game → Round, Join → Round). */
    fun replaceTop(stack: List<Route>, route: Route): List<Route> = push(stack.dropLast(1), route)

    /**
     * A guest's session went on from its copy [from] to [to] (the host's next game): where its screens
     * go. A screen of the old game that only shows it is left at once; a scan or manual entry isn't
     * interrupted, the move waits until it is left.
     */
    fun guestMove(stack: List<Route>, from: Long?, to: Long?): GuestMove = when {
        from == null || to == null || from == to -> GuestMove.NONE
        stack.any { it.game == to } || stack.none { it.game == from } -> GuestMove.NONE
        stack.last().let { it.game == from && it.showsGame } -> GuestMove.FOLLOW
        else -> GuestMove.WAIT
    }

    /** Ensures Home at the bottom (restored or hand-made stacks) and no repeated [stateKey]. */
    fun normalize(stack: List<Route>): List<Route> {
        val withHome = if (stack.firstOrNull() == Route.Home) stack else listOf(Route.Home) + stack
        return withHome.distinctBy { it.stateKey }
    }
}
