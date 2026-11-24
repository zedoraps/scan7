package net.moesli.scan7.debug

import android.content.Context
import android.content.Intent
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import net.moesli.scan7.Brand
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.skyjo.SKYJO_TARGET
import net.moesli.scan7.skyjo.SkyjoCard
import net.moesli.scan7.skyjo.toConfirmedCards
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.game.AvatarCatalog
import net.moesli.scan7.game.ConfirmedCard
import net.moesli.scan7.game.TieRule
import net.moesli.scan7.game.ViewMode
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.stats.StatsPeriod
import net.moesli.scan7.ui.nav.Route
import net.moesli.scan7.ui.newgame.NewGameStep
import net.moesli.scan7.ui.nav.ScanStart

/*
 * DEBUG BUILDS ONLY (screenshot matrix, scripts/screen-matrix.sh):
 *   adb shell am start -n net.moesli.scan7.shots/net.moesli.scan7.MainActivity \
 *       --es debug_seed p6 --es debug_open round_table
 * WIPES the app's database, stores 10 players and one deterministic game ([SeedScenario]), then
 * opens [DebugOpen]. sheet_open / sheet_done / adjust_dialog open the table; the script taps the
 * card (uiautomator) because the sheet is the round screen's own UI state. round_joined opens a
 * joined copy of the game (as a multiplayer guest sees it, without a live session) in the table view.
 * round_menu / round_joined_menu open the round menu page over those two.
 */
private const val EXTRA_SEED = "debug_seed"
private const val EXTRA_OPEN = "debug_open"

/** Photo the `review` target scans (push it to the app's files dir first). */
const val SEED_REVIEW_PHOTO = "screen_review.jpg"

enum class SeedScenario(val players: Int) {
    /** Mid-game (round 6 running, 5 closed rounds) with 3 / 6 / 8 / 10 players. */
    P3(3),
    P6(6),
    P8(8),
    P10(10),

    /** Finished game, 6 players, Philip won. */
    GAMEOVER(6),

    /** Like [P6], plus a Home history: five past games (won, shared win, ended early, abandoned, last year). */
    HISTORY(6),

    /** Solo challenge (Flip 7, Philip alone): two past solo games (9 and 8 rounds to 200), this one in round 4. */
    SOLO(1),

    /** Like [SOLO], but this game reached 200 in 7 rounds: Game over says "New best! Before: 8 rounds". */
    SOLO_OVER(1),

    /** 3 players, "On a tie: One more round": Philip and Anna both have 210 after round 5, so round 6 is one more round. */
    TIE(3),

    /**
     * A long player list for the pickers: 40 stored players (accents, look-alike names), four past
     * games of the last weeks (so RECENT has content; the last one's 4 players are New game's
     * preselection) and a running 4-player game (round menu → Players).
     */
    MANY(4),

    /** 20 invented past games on five game nights (Flip 7 + With a Vengeance; Scanjo: Skyjo), 8 players: Stats, Rewind, highlights. */
    STATS(8),

    /** [STATS]' players in one finished game of 8 / 10 players (the race chart's worst case). */
    RACE8(8),
    RACE10(10),
}

enum class DebugOpen {
    HOME, PLAYERS, NEWGAME, NEWGAME_OPTIONS, SEATING, ROUND_TABLE, ROUND_LIST, SHEET_OPEN, SHEET_DONE, ADJUST_DIALOG,
    MANUAL, REVIEW, CAMERA, SCOREBOARD, GAMEOVER, ROUND_JOINED, ROUND_MENU, ROUND_JOINED_MENU,

    /** Stats, the first player's page, the Rewind of the last game / the last game night / all games (with `stats`). */
    STATS, PLAYER_STATS, STORY, STORY_NIGHT, STORY_ALL,

    /** Home → Solo challenge setup (with `solo_over`: Philip's best, "Your best: 7 rounds"). */
    SOLO_SETUP,

    /** Round menu → Players (the mid-game lineup picker) over the running game. */
    GAME_PLAYERS,
}

class DebugSeedLaunch(val scenario: SeedScenario, val open: DebugOpen) {
    /** Photo path for `review` (every camera scan opens the review on it). */
    fun reviewPhoto(context: Context): String? =
        if (open == DebugOpen.REVIEW) File(context.filesDir, SEED_REVIEW_PHOTO).path else null

    companion object {
        fun from(intent: Intent?): DebugSeedLaunch? {
            val seed = intent?.getStringExtra(EXTRA_SEED) ?: return null
            val scenario = SeedScenario.entries.firstOrNull { it.name.equals(seed, ignoreCase = true) } ?: return null
            val open = intent.getStringExtra(EXTRA_OPEN)
                ?.let { o -> DebugOpen.entries.firstOrNull { it.name.equals(o, ignoreCase = true) } }
                ?: DebugOpen.HOME
            return DebugSeedLaunch(scenario, open)
        }
    }
}

/** Realistic names, one long; seating order = this order. Avatar i = the kit example i. */
private val Names = listOf(
    "Philip", "Anna", "Maximilian-Alexander", "Mia", "Ben", "Lena", "Jonas", "Sophie", "Elias", "Zoë",
)

/** [SeedScenario.MANY]: 30 more names after [Names] (40 in all), with accents and look-alikes ("Anna" / "Ana" / "Hanna", "Zoë" / "Zoé"). */
private val ManyNames = listOf(
    "Ana", "Hanna", "Hannah", "Jana", "Johanna", "Anaïs", "Ann-Kathrin", "Jürgen", "Björn", "Søren",
    "Émile", "Emil", "Renée", "Zoé", "Çağla", "Lukas", "Lucas", "Luca", "Max", "Noah",
    "Noa", "Ole", "Paula", "Paul", "Rosa", "Sara", "Sarah", "Timo", "Vera", "Yasmin",
)

/** Anna's stored row in the running round: a duplicate 7 (bust) with 7 numbers, for `manual`. */
private val DuplicateRow = listOf(Card.N3, Card.N7, Card.N12, Card.N7, Card.N6, Card.N1, Card.N9, Card.TIMES_2, Card.FREEZE)

/** Wipes the database, seeds [launch]'s scenario and returns the back stack to open. */
suspend fun seedAndOpen(context: Context, launch: DebugSeedLaunch): List<Route> = withContext(Dispatchers.IO) {
    AppGraph.database(context).clearAllTables()
    val repo = AppGraph.repository(context)
    repo.setSaveScansForTraining(false)
    val ids = Names.mapIndexed { i, name -> repo.addPlayer(name, AvatarCatalog.examples[i].second) }
    if (launch.scenario == SeedScenario.HISTORY) seedHistory(context, ids)
    if (launch.scenario == SeedScenario.MANY) seedMany(context, repo, ids)
    val seated = ids.take(launch.scenario.players)
    val over = launch.scenario == SeedScenario.GAMEOVER
    val gameId = when {
        launch.scenario == SeedScenario.SOLO || launch.scenario == SeedScenario.SOLO_OVER ->
            seedSolo(context, repo, seated.single(), over = launch.scenario == SeedScenario.SOLO_OVER)
        launch.scenario == SeedScenario.STATS -> seedStats(context, seated)
        launch.scenario == SeedScenario.RACE8 || launch.scenario == SeedScenario.RACE10 -> {
            val clock = SeedClock(StatsNights.last())
            playRandomGame(GameRepository(AppGraph.database(context), clock = { clock.now }), clock, seated, seated, GameKind.VENGEANCE, Random(21))
        }
        launch.scenario == SeedScenario.TIE -> seedTie(repo, seated)
        SeedSkyjo -> seedSkyjo(repo, seated, over)
        else -> seedFlip7(repo, seated, over)
    }
    when (launch.open) {
        DebugOpen.ROUND_LIST -> repo.setViewMode(gameId, ViewMode.LIST)
        DebugOpen.ROUND_TABLE, DebugOpen.SHEET_OPEN, DebugOpen.SHEET_DONE, DebugOpen.ADJUST_DIALOG, DebugOpen.ROUND_JOINED,
        DebugOpen.ROUND_MENU, DebugOpen.ROUND_JOINED_MENU ->
            repo.setViewMode(gameId, ViewMode.TABLE)
        else -> Unit
    }
    // Open target: player 2 (the long name) is open in the running round, Anna (1) has the duplicate row.
    val open = seated.getOrElse(2) { seated.last() }
    when (launch.open) {
        DebugOpen.HOME -> listOf(Route.Home)
        DebugOpen.PLAYERS -> listOf(Route.Home, Route.Players)
        DebugOpen.NEWGAME -> listOf(Route.Home, Route.NewGame())
        DebugOpen.SOLO_SETUP -> listOf(Route.Home, Route.SoloSetup())
        DebugOpen.NEWGAME_OPTIONS -> listOf(Route.Home, Route.NewGame(seated))
        DebugOpen.SEATING -> listOf(Route.Home, Route.NewGame(seated, step = NewGameStep.SEATS))
        DebugOpen.ROUND_TABLE, DebugOpen.ROUND_LIST, DebugOpen.SHEET_OPEN, DebugOpen.SHEET_DONE, DebugOpen.ADJUST_DIALOG ->
            listOf(Route.Home, Route.Round(gameId))
        DebugOpen.MANUAL -> listOf(Route.Home, Route.Round(gameId), Route.Scan(gameId, seated[1], ScanStart.EDIT))
        DebugOpen.REVIEW, DebugOpen.CAMERA -> listOf(Route.Home, Route.Round(gameId), Route.Scan(gameId, open, ScanStart.CAMERA))
        DebugOpen.SCOREBOARD -> listOf(Route.Home, Route.Round(gameId), Route.Scoreboard(gameId))
        DebugOpen.GAMEOVER -> listOf(Route.Home, Route.GameOver(gameId))
        DebugOpen.STATS -> listOf(Route.Home, Route.Stats)
        DebugOpen.PLAYER_STATS -> listOf(Route.Home, Route.Stats, Route.PlayerStats(seated.first()))
        DebugOpen.STORY -> listOf(Route.Home, Route.GameOver(gameId), Route.Story(gameId))
        DebugOpen.STORY_NIGHT -> listOf(Route.Home, Route.Stats, Route.Story(period = StatsPeriod.LAST_NIGHT))
        DebugOpen.STORY_ALL -> listOf(Route.Home, Route.Stats, Route.Story())
        DebugOpen.ROUND_MENU -> listOf(Route.Home, Route.Round(gameId), Route.RoundMenu(gameId))
        DebugOpen.GAME_PLAYERS -> listOf(Route.Home, Route.Round(gameId), Route.GamePlayers(gameId))
        DebugOpen.ROUND_JOINED, DebugOpen.ROUND_JOINED_MENU -> {
            // The same game as a guest's joined copy ("Joined · Philip"), opened in the table view.
            val state = checkNotNull(repo.observeGame(gameId).first()).state
            val joined = repo.saveJoinedGame(null, uid = "debug-joined", hostName = Names[0], state = state)
            repo.setViewMode(joined, ViewMode.TABLE)
            listOf(Route.Home, Route.Round(joined)) + listOfNotNull(Route.RoundMenu(joined).takeIf { launch.open == DebugOpen.ROUND_JOINED_MENU })
        }
    }
}

/** The brand's game: Scanjo seeds Skyjo games, Scan7 Flip 7 ([Brand.games]). */
private val SeedSkyjo: Boolean get() = Brand.games.first() == GameKind.SKYJO

/** Flip 7: closed rounds with Philip leading at 35 a round (40 in the game-over game → over after round 5). */
private suspend fun seedFlip7(repo: GameRepository, seated: List<Long>, over: Boolean): Long {
    val gameId = repo.startGame(seated)
    for (round in 1..5) {
        seated.forEachIndexed { i, id ->
            when {
                i == 0 -> repo.scorePoints(gameId, id, if (over) 40 else 35)
                (i + round) % 4 == 0 -> repo.bust(gameId, id)
                else -> repo.scorePoints(gameId, id, (i * 7 + round * 13) % 30 + 2)
            }
        }
        repo.closeRoundAndStartNext(gameId)
    }
    if (!over) runningRound(repo, gameId, seated)
    return gameId
}

/**
 * Skyjo (official round-ender rule): Philip leads with the lowest total (3 a round), a round ender
 * per round (the one not lowest gets doubled), one negative round; in the game-over game the others
 * pass 100 in round 5.
 */
private suspend fun seedSkyjo(repo: GameRepository, seated: List<Long>, over: Boolean): Long {
    val gameId = repo.startGame(seated, target = SKYJO_TARGET, kind = GameKind.SKYJO)
    for (round in 1..5) {
        seated.forEachIndexed { i, id ->
            val points = when {
                i == 0 -> 3
                (i + round) % 5 == 0 -> -2
                else -> (i * 7 + round * 5) % 15 + if (over) 14 else 2
            }
            repo.scorePoints(gameId, id, points)
        }
        repo.setRoundEnder(gameId, seated[round % seated.size])
        repo.closeRoundAndStartNext(gameId)
    }
    if (!over) {
        seated.forEachIndexed { i, id ->
            when (i) {
                0 -> repo.scoreCards(gameId, id, SkyjoGrid.toConfirmedCards())
                1 -> repo.scoreCards(gameId, id, SkyjoClearedGrid.toConfirmedCards())
                3, 7 -> repo.scorePoints(gameId, id, 14 + i)
                5 -> repo.scorePoints(gameId, id, -4)
                else -> Unit // open
            }
        }
        repo.adjustTotal(gameId, seated[0], 5, "penalty")
    }
    return gameId
}

/** Solo rounds of this game: 30, bust, 35, … (215 after round 7; the running [SeedScenario.SOLO] game stops after round 3). */
private val SoloRounds = listOf(30, null, 35, 30, 40, 35, 45)

/**
 * Solo challenge: two past solo games of [player] to 200 (9 and 8 rounds, fake clock), then this
 * one: finished in 7 rounds ([over]) or in round 4 with 3 rounds played.
 */
private suspend fun seedSolo(context: Context, repo: GameRepository, player: Long, over: Boolean): Long {
    val now = System.currentTimeMillis()
    var t = 0L
    val past = GameRepository(AppGraph.database(context), clock = { t })
    for ((days, rounds) in listOf(9 to 9, 3 to 8)) {
        t = now - days * 86_400_000L
        val id = past.startGame(listOf(player))
        repeat(rounds) {
            t += 5 * 60_000L
            past.scorePoints(id, player, (200 + rounds - 1) / rounds)
            past.closeRoundAndStartNext(id)
        }
    }
    val gameId = repo.startGame(listOf(player))
    for (points in SoloRounds.take(if (over) SoloRounds.size else 3)) {
        if (points == null) repo.bust(gameId, player) else repo.scorePoints(gameId, player, points)
        repo.closeRoundAndStartNext(gameId)
    }
    return gameId
}

/**
 * "On a tie: One more round": Philip and Anna score 42 a round (210 after round 5), the third
 * player 30; closing round 5 doesn't end the game, round 6 runs with the third player scored.
 */
private suspend fun seedTie(repo: GameRepository, seated: List<Long>): Long {
    val gameId = repo.startGame(seated, onTie = TieRule.ONE_MORE_ROUND)
    repeat(5) {
        seated.forEachIndexed { i, id -> repo.scorePoints(gameId, id, if (i < 2) 42 else 30) }
        repo.closeRoundAndStartNext(gameId)
    }
    repo.scorePoints(gameId, seated.last(), 25)
    return gameId
}

/**
 * [SeedScenario.MANY]: the 30 [ManyNames] (avatars from a fixed seed) and six finished games of
 * the last weeks with a fake clock: 20, 19, 6, 5 and 3 days ago and yesterday (4 players: New game's
 * preselection). Two lineups played twice: New game suggests them as groups.
 */
private suspend fun seedMany(context: Context, repo: GameRepository, ids: List<Long>) {
    val random = Random(7)
    val more = ManyNames.map { name ->
        repo.addPlayer(name, AvatarCatalog.random(AvatarCatalog.colors[random.nextInt(AvatarCatalog.colors.size)].id, random))
    }
    val all = ids + more
    val now = System.currentTimeMillis()
    var t = 0L
    val past = GameRepository(AppGraph.database(context), clock = { t })
    val games = listOf(
        20 to listOf(all[12], all[15], all[25], all[30], all[33]),
        19 to listOf(all[12], all[15], all[25], all[30], all[33]),
        6 to listOf(all[1], all[10], all[11], all[13], all[16], all[20]),
        5 to listOf(all[1], all[10], all[11], all[13], all[16], all[20]),
        3 to listOf(all[3], all[17], all[22]),
        1 to listOf(all[1], all[4], all[10], all[18]),
    )
    for ((days, players) in games) {
        t = now - days * 86_400_000L
        val gameId = if (SeedSkyjo) past.startGame(players, target = SKYJO_TARGET, kind = GameKind.SKYJO) else past.startGame(players)
        repeat(4) {
            t += 9 * 60_000L
            players.forEachIndexed { i, id -> past.scorePoints(gameId, id, if (SeedSkyjo) 8 + 4 * i else 60 - i * 5) }
            past.closeRoundAndStartNext(gameId)
        }
        if (!past.observeGame(gameId).first()!!.state.isOver) past.endGame(gameId)
    }
}

/** The seeded game nights: fixed dates, so screenshots and the story don't change from day to day. */
private val StatsNights = listOf("2026-09-24", "2026-10-16", "2026-10-31", "2026-11-14", "2026-11-21")

/** The seeds' clock, starting at 20:00 (local time) of [date]. */
private class SeedClock(date: String) {
    var now = at(date)

    fun at(date: String): Long = LocalDate.parse(date).atTime(20, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

/**
 * [SeedScenario.STATS]: four games on each of [StatsNights], random but always the same (fixed seed):
 * each player has their own luck, some rows are Flip 7s with their cards. Returns the last game
 * (finished; Game over and its Rewind).
 */
private suspend fun seedStats(context: Context, ids: List<Long>): Long {
    val random = Random(21)
    val clock = SeedClock(StatsNights.first())
    val repo = GameRepository(AppGraph.database(context), clock = { clock.now })
    var last = 0L
    for ((night, date) in StatsNights.withIndex()) {
        clock.now = clock.at(date)
        repeat(4) { n ->
            val seated = ids.shuffled(random).take(3 + (night + n) % (ids.size - 2))
            val kind = if ((night + n) % 2 == 0) GameKind.FLIP7 else GameKind.VENGEANCE
            last = playRandomGame(repo, clock, ids, seated, kind, random)
            clock.now += 5 * 60_000L
        }
    }
    return last
}

/** Plays one random game of [seated] to its end ([ids] = everyone, the order of their luck; Scanjo plays Skyjo). */
private suspend fun playRandomGame(repo: GameRepository, clock: SeedClock, ids: List<Long>, seated: List<Long>, kind: GameKind, random: Random): Long {
    val flip7 = listOf(Card.N1, Card.N3, Card.N5, Card.N8, Card.N9, Card.N11, Card.N12)
    val gameId = if (SeedSkyjo) repo.startGame(seated, target = SKYJO_TARGET, kind = GameKind.SKYJO) else repo.startGame(seated, kind = kind)
    while (true) {
        clock.now += 4 * 60_000L
        for (id in seated) {
            val luck = ids.indexOf(id)
            when {
                SeedSkyjo -> repo.scorePoints(gameId, id, random.nextInt(-2, 22 + luck * 2))
                random.nextInt(100) < 22 + luck * 5 -> repo.bust(gameId, id)
                kind == GameKind.FLIP7 && random.nextInt(100) < 4 -> repo.scoreCards(gameId, id, flip7.map(::ConfirmedCard))
                random.nextInt(100) < 25 ->
                    repo.scoreCards(gameId, id, listOf(Card.N12, Card.N10, Card.N7, Card.N4).shuffled(random).take(3).map(::ConfirmedCard))
                else -> repo.scorePoints(gameId, id, random.nextInt(8, 56))
            }
        }
        if (repo.closeRoundAndStartNext(gameId).isOver) return gameId
    }
}

/** A full grid (12 cards, sum 9) and one with a column cleared (9 cards, sum 21). */
private val SkyjoGrid: List<SkyjoCard> = listOf(-2, 0, 1, 3, 2, -1, 4, 0, 1, 0, -1, 2).map(SkyjoCard::of)
private val SkyjoClearedGrid: List<SkyjoCard> = listOf(5, 2, 8, 1, 0, 3, -1, 3, 0).map(SkyjoCard::of)

/**
 * Past games for the Home history, written with a fake clock (dates relative to now). The last one
 * (same 6 players as the running game, 2 rounds) is abandoned when [seedAndOpen] starts that game.
 */
private suspend fun seedHistory(context: Context, ids: List<Long>) {
    val now = System.currentTimeMillis()
    val day = 86_400_000L
    var t = 0L
    val repo = GameRepository(AppGraph.database(context), clock = { t })

    /** [rounds] rounds; [winners] (indices into [players]) reach 200 in the last one (or lead when it is ended early). */
    suspend fun play(players: List<Long>, start: Long, rounds: Int, winners: Set<Int>, endEarly: Boolean = false) {
        t = start
        // Several winners = a shared win (one more round on a tie would keep that game going).
        val onTie = if (winners.size > 1) TieRule.SHARED_WIN else TieRule.ONE_MORE_ROUND
        val gameId = if (SeedSkyjo) repo.startGame(players, target = SKYJO_TARGET, kind = GameKind.SKYJO) else repo.startGame(players, onTie = onTie)
        val win = if (endEarly) 40 else (200 + rounds - 1) / rounds
        // Skyjo: the winners stay low, the others pass 100 only in the last round.
        val lose = 80 / rounds
        for (round in 1..rounds) {
            t += 9 * 60_000L
            players.forEachIndexed { i, id ->
                when {
                    SeedSkyjo -> repo.scorePoints(gameId, id, if (i in winners) round % 3 else if (round == rounds) 100 - lose * (rounds - 1) + i else lose)
                    i in winners -> repo.scorePoints(gameId, id, win)
                    (i + round) % 5 == 0 -> repo.bust(gameId, id)
                    else -> repo.scorePoints(gameId, id, (win - 4 - i * 3).coerceAtLeast(2))
                }
            }
            if (endEarly && round == rounds) repo.endGame(gameId) else repo.closeRoundAndStartNext(gameId)
        }
    }
    play(ids.take(4), now - 400 * day, rounds = 8, winners = setOf(3))
    play(ids, now - 12 * day, rounds = 7, winners = setOf(9))
    play(listOf(ids[1], ids[4], ids[6]), now - 5 * day, rounds = 6, winners = setOf(0, 2))
    play(ids.take(5), now - day, rounds = 3, winners = setOf(1), endEarly = true)
    // Unfinished: the running game (started below with the real clock) abandons it.
    t = now - 3 * 3_600_000L
    val abandoned = if (SeedSkyjo) repo.startGame(ids.take(6), target = SKYJO_TARGET, kind = GameKind.SKYJO) else repo.startGame(ids.take(6))
    repeat(2) {
        ids.take(6).forEachIndexed { i, id -> repo.scorePoints(abandoned, id, 10 + i * 4) }
        repo.closeRoundAndStartNext(abandoned)
    }
}

/** Round 6: Philip scored (leader, −5 adjustment), Anna bust with a duplicate row, the rest mixed. */
private suspend fun runningRound(repo: GameRepository, gameId: Long, seated: List<Long>) {
    seated.forEachIndexed { i, id ->
        when (i) {
            0 -> repo.scoreCards(gameId, id, listOf(Card.N4, Card.N8, Card.N11, Card.PLUS_4).map(::ConfirmedCard))
            1 -> repo.scoreCards(gameId, id, DuplicateRow.map(::ConfirmedCard))
            3, 7 -> repo.scorePoints(gameId, id, 22 + i)
            5 -> repo.bust(gameId, id)
            else -> Unit // open
        }
    }
    repo.adjustTotal(gameId, seated[0], -5, "penalty")
}
