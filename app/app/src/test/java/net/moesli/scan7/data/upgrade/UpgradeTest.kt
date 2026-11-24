package net.moesli.scan7.data.upgrade

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.moesli.scan7.data.DB_SCHEMA_VERSION
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.data.MIGRATIONS
import net.moesli.scan7.data.Scan7Database
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.game.ConfirmedCard
import net.moesli.scan7.game.EnderPenalty
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.ResultSource
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.game.TablePosition
import net.moesli.scan7.game.TieRule
import net.moesli.scan7.game.ViewMode
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.stats.CardCount
import net.moesli.scan7.stats.CountRecord
import net.moesli.scan7.stats.HeadToHead
import net.moesli.scan7.stats.StatsFilter
import net.moesli.scan7.stats.StatsPeriod
import net.moesli.scan7.stats.StoryTopic
import net.moesli.scan7.stats.computeStats
import net.moesli.scan7.stats.gameHighlights
import net.moesli.scan7.stats.gameStory
import net.moesli.scan7.stats.statsStory
import net.moesli.scan7.ui.home.PastOutcome
import net.moesli.scan7.ui.home.toPastGameUi
import net.moesli.scan7.ui.home.toResumeUi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Updating the app keeps everything (docs/dev/UPGRADE.md): databases as the old versions stored them
 * ([fillFixture]) are opened by today's [Scan7Database] and read through [GameRepository]. Every
 * exported schema is a starting point, so the next schema version is covered as soon as its JSON exists.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class UpgradeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val file: File = context.getDatabasePath(Scan7Database.NAME)
    private var db: Scan7Database? = null

    @After
    fun close() {
        db?.close()
    }

    private fun install(version: Int) {
        val schema = Schema.of(version)
        schema.create(file).use { fillFixture(schema, it) }
    }

    /** Opens the stored file as the app does (migrations run) and returns its repository. */
    private fun openApp(): GameRepository {
        val opened = Scan7Database.build(context).also { db = it }
        opened.openHelper.writableDatabase
        return GameRepository(opened, clock = { T0 + 30 * DAY })
    }

    private fun closeApp() {
        db?.close()
        db = null
    }

    /** Ids (Long) and counts (Int) of one record side by side. */
    private fun nums(vararg values: Number): List<Long> = values.map { it.toLong() }

    // ---- Schemas ---------------------------------------------------------------------------

    /** The schemas that are on people's phones are history: a change would make their update fail. */
    @Test
    fun releasedSchemasAreUnchanged() {
        val released = mapOf(
            6 to "946570063ef60cb6954570d4614b949c", // v0.1.0, v0.1.1
            7 to "10173468ff4d961b8ce5af164b144a5e", // v0.2.0
        )
        for ((version, hash) in released) assertEquals("schema $version", hash, Schema.of(version).identityHash)
        assertEquals((1..DB_SCHEMA_VERSION).toList(), Schema.versions)
    }

    /** From every schema version ever exported: no row and no column of the old database changes. */
    @Test
    fun everyVersion_keepsEveryRowAndColumn() {
        val latest = Schema.of(DB_SCHEMA_VERSION)
        for (version in Schema.versions) {
            val old = Schema.of(version)
            val gone = old.tables.flatMap { (t, cols) -> (cols - latest.tables[t].orEmpty().toSet()).map { "$t.$it" } }
            // The old palette index became the avatar ids (checked in colorsBecomeAvatars).
            assertEquals("columns dropped since $version", if (version < 4) listOf("players.colorIndex") else emptyList<String>(), gone)
            val shared = old.tables.mapValues { (t, cols) -> cols.filter { it in latest.tables.getValue(t) } }

            install(version)
            val before = readDb(file) { d -> shared.mapValues { (t, cols) -> d.dump(t, cols) } }
            openApp()
            closeApp()
            readDb(file) { d ->
                for ((t, cols) in shared) assertEquals("$t from $version", before.getValue(t), d.dump(t, cols))
                assertEquals(DB_SCHEMA_VERSION, d.version)
                assertEquals("ok", d.rawQuery("PRAGMA integrity_check", null).use { it.moveToFirst(); it.getString(0) })
                assertEquals(0, d.rawQuery("PRAGMA foreign_key_check", null).use { it.count })
            }
            assertTrue("fixture of $version has data", before.filterKeys { it != "player_aliases" }.values.all { it.isNotEmpty() })
        }
    }

    /** What every column that is new since [version] says about the old rows. */
    private fun assertNewColumns(version: Int, expected: Map<String, Any?>) {
        install(version)
        openApp()
        closeApp()
        val old = Schema.of(version).tables
        val added = Schema.of(DB_SCHEMA_VERSION).tables.filterKeys { it in old }
            .flatMap { (t, cols) -> (cols - old.getValue(t).toSet()).map { t to it } }
        assertEquals("new columns since $version", expected.keys, added.map { (t, c) -> "$t.$c" }.toSet())
        readDb(file) { d ->
            for ((t, c) in added) {
                assertEquals("$t.$c", setOf(expected["$t.$c"]), d.dump(t, listOf(c)).map { it.getValue(c) }.toSet())
            }
        }
    }

    private val since7 = mapOf(
        "games.brutalNegative" to 0L,
        "games.brutalBustMinus" to 0L,
        "games.brutalStealBonus" to 0L,
        "games.onTie" to "SHARED_WIN", // a tie was a shared win in every game before this option
        "games.hostProfileId" to null,
        "games.guestProfileId" to null,
        "round_results.bonusTarget" to null,
    )

    @Test
    fun v020_newColumnsMeanWhatTheGamesPlayed() = assertNewColumns(7, since7)

    @Test
    fun v010_newColumnsMeanWhatTheGamesPlayed() = assertNewColumns(
        6,
        since7 + mapOf("games.kind" to "FLIP7", "games.enderPenalty" to "OFFICIAL", "rounds.endedBy" to null, "result_cards.slot" to null),
    )

    @Test
    fun colorsBecomeAvatars() {
        install(3)
        openApp()
        closeApp()
        readDb(file) { d ->
            for (row in d.dump("players", listOf("id", "name", "avatarColor"))) {
                val id = row.getValue("id") as Long
                assertEquals(nameOf(id), row["name"])
                assertEquals(OLD_COLORS[((id - 1) % 10).toInt()], row["avatarColor"])
            }
        }
    }

    // ---- Failing updates lose nothing ------------------------------------------------------------

    private fun dumpAll(): Pair<Int, Map<String, List<Map<String, Any?>>>> = readDb(file) { d ->
        d.version to Schema.of(d.version).tables.mapValues { (t, cols) -> d.dump(t, cols) }
    }

    /** A migration that throws half-way leaves the old database as it was; a fixed app then opens it. */
    @Test
    fun failedMigration_leavesTheOldDatabase_andTheNextUpdateOpensIt() {
        install(7)
        val before = dumpAll()
        val broken = Room.databaseBuilder(context, Scan7Database::class.java, Scan7Database.NAME)
            .addMigrations(*MIGRATIONS)
            .addMigrations(object : Migration(DB_SCHEMA_VERSION - 1, DB_SCHEMA_VERSION) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("DELETE FROM result_cards")
                    error("broken")
                }
            })
            .build()
        assertThrows(IllegalStateException::class.java) { broken.openHelper.writableDatabase }
        broken.close()
        assertEquals(before, dumpAll())

        val repo = openApp()
        assertEquals(10, runBlocking { repo.pastGames.first() }.size)
    }

    /** An older app never opens a newer database, and never replaces it (a downgrade or a restored backup). */
    @Test
    fun newerDatabase_isRefusedAndKept() {
        install(DB_SCHEMA_VERSION)
        val before = dumpAll().second
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version = DB_SCHEMA_VERSION + 1 }
        assertThrows(IllegalStateException::class.java) { openApp() }
        closeApp()
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            assertEquals(DB_SCHEMA_VERSION + 1, it.version)
            it.version = DB_SCHEMA_VERSION
        }
        assertEquals(before, dumpAll().second)
        assertNotNull(openApp())
    }

    // ---- v0.2.0 (DB 7) ---------------------------------------------------------------------------

    private class Past(val id: Long, val winners: List<String>, val points: Int, val rounds: Int, val outcome: PastOutcome, val totals: Map<Long, Int>)

    private val flip7Past = listOf(
        Past(G_JOINED, listOf("Hidden"), 33, 1, PastOutcome.ABANDONED, mapOf(HIDDEN to 33, 8L to 12)),
        Past(
            G_TEN, listOf("Ben"), 220, 3, PastOutcome.WON,
            mapOf(
                ANNA to 10, BEN to 220, ZOE to 30, LONG to 40, LI to 50, 9L to 70, 10L to 80, 11L to 90, 12L to 0, LATE to 60, GONE to 60,
            ),
        ),
        // Pins today's decided rule (2026-10-26, docs/dev/UPGRADE.md rule 4), not the old display: v0.2.0
        // said "Ben and Zoë won with 0 points".
        Past(G_NO_POINTS, emptyList(), 0, 1, PastOutcome.ENDED_EARLY, mapOf(BEN to 0, ZOE to 0)),
        Past(G_EARLY, listOf(ZOE_NAME), 70, 2, PastOutcome.ENDED_EARLY, mapOf(ZOE to 70, ANNA to 50)),
        Past(G_ABANDONED, listOf("Anna"), 30, 1, PastOutcome.ABANDONED, mapOf(ANNA to 30, ZOE to 0)),
        Past(G_TIE, listOf("Ben", "Anna"), 210, 2, PastOutcome.WON, mapOf(BEN to 210, ANNA to 210)),
        Past(G_CARDS, listOf("Anna"), 202, 5, PastOutcome.WON, mapOf(ANNA to 202, BEN to 201, ZOE to 50)),
    )

    private val laterPast = listOf(
        Past(G_CRAZY, listOf("Anna"), 60, 2, PastOutcome.ENDED_EARLY, mapOf(BEN to 63, ANNA to 60)),
        Past(G_SKYJO, listOf("Anna"), 20, 3, PastOutcome.WON, mapOf(ANNA to 20, BEN to 85, ZOE to 115)),
        Past(G_VENGEANCE, listOf(LONG_NAME), 200, 4, PastOutcome.WON, mapOf(LONG to 200, LI to 198)),
    )

    /** The history of v0.1.x / v0.2.0, newest first. */
    private val v010Past = flip7Past
    private val v020Past = flip7Past.take(1) + laterPast + flip7Past.drop(1)

    private fun assertHistory(past: List<GameSnapshot>, expected: List<Past>) {
        assertEquals(expected.map { it.id }, past.map { it.state.id })
        for ((snap, e) in past.zip(expected)) {
            val ui = snap.toPastGameUi()
            val game = "game ${e.id}"
            assertEquals(game, e.winners, ui.winners.map { it.name })
            assertEquals(game, e.points, ui.points)
            assertEquals(game, e.rounds, ui.rounds)
            assertEquals(game, e.outcome, ui.outcome)
            assertEquals(game, e.totals, snap.state.totals)
            assertEquals(game, e.totals.keys.toList(), snap.everyone.map { it.id })
            assertEquals(game, e.totals.keys.map(::nameOf), snap.everyone.map { it.name })
            // Over stays over: nothing today's rules say turns an old game back into a running one.
            assertEquals(game, snap.state.finishedAt != null && !snap.state.abandoned, snap.state.isOver)
            assertFalse(game, snap.state.isTieBreak)
            assertEquals(game, TieRule.SHARED_WIN, snap.state.onTie)
            assertEquals(game, BrutalOptions.OFF, snap.state.brutal)
            assertEquals(game, if (e.id == G_JOINED) "Gastgeber 🏠" else null, snap.joinedFrom)
        }
    }

    private suspend fun assertPlayers(repo: GameRepository) {
        // Without the deleted player and the joined game's stand-in, by name.
        val ids = (1L..PLAYER_COUNT) - GONE - HIDDEN
        val players = repo.players.first()
        assertEquals(ids.toSet(), players.map { it.id }.toSet())
        for (p in players) {
            assertEquals(nameOf(p.id), p.name)
            val (face, pattern, color) = avatarOf(p.id)
            // Ids the catalog doesn't know show the fallback avatar; the stored ids stay.
            assertEquals(if (p.id == PLAYER_COUNT) Avatar("happy", "plain", "amber") else Avatar(face, pattern, color), p.avatar)
        }
    }

    private suspend fun assertCards(past: List<GameSnapshot>) {
        val g = past.first { it.state.id == G_CARDS }.state
        val second = g.result(ANNA, 4).cards
        assertEquals(listOf("08", "08", "second_chance", "12", "11", "10"), second.map { it.card.label })
        assertEquals(listOf(false, false, true, false, false, false), second.map { it.ignored })
        assertEquals(1, g.result(ANNA, 4).breakdown!!.secondChanceUsed)
        assertEquals(15, g.result(ANNA, 2).breakdown!!.flip7Bonus)
        assertEquals(listOf("x2", "plus10"), g.result(BEN, 2).cards.takeLast(2).map { it.card.label })
        assertEquals(ResultStatus.BUST, g.result(BEN, 1).status)
        assertEquals(ResultSource.SCAN, g.result(BEN, 1).source)
        assertEquals(ResultSource.BUST_TAP, g.result(ZOE, 2).source)
        assertEquals(ResultSource.CLOSE_ROUND, g.result(ZOE, 3).source)
        assertEquals(listOf("Strafe zurück 🎲", null), g.adjustments.map { it.note })
        assertEquals(listOf(2, 4), g.adjustments.map { it.round })
        assertEquals(listOf(3, -5), g.adjustments.map { it.delta })
        assertEquals(ViewMode.TABLE, g.viewMode)
        // Scored the same today as then: each scored row's cards give its stored points.
        for (s in past) {
            for (r in s.state.rounds) {
                for ((p, res) in r.results) {
                    if (res.status != ResultStatus.SCORED || res.cards.isEmpty()) continue
                    assertEquals("game ${s.state.id} round ${r.number} player $p", res.points, s.state.rules.score(res.cards).points)
                }
            }
        }
        val ten = past.first { it.state.id == G_TEN }.state
        assertEquals(10, ten.seats.size)
        assertEquals(2, ten.leftRound(GONE))
        assertEquals(2, ten.joinedRound(LATE))
        assertFalse(ten.playedIn(LATE, 1))
        assertFalse(ten.playedIn(GONE, 2))
        assertEquals(60, ten.result(GONE, 1).points)
    }

    private suspend fun assertSettings(repo: GameRepository) {
        assertEquals(ViewMode.LIST, repo.preferredViewMode.first())
        for ((key, value) in oldSettings) assertEquals(value, repo.setting(key).first())
        assertEquals("0b1c2d3e-device", repo.deviceId())
        assertNull(repo.setting("auto_next_round").first())
        // Release builds never save training scans, whatever an old row says.
        assertFalse(GameRepository(db!!, trainingScansAllowed = false).saveScansForTraining.first())
        assertNull(repo.myProfile())
    }

    /** The running game: as left, then played on to a tie at the target, which ends it as a shared win. */
    private suspend fun assertRunningGame(repo: GameRepository) {
        val snap = repo.activeGame.first()!!
        val g = snap.state
        assertEquals(G_RUNNING, g.id)
        assertEquals(G_RUNNING, repo.resumeGame.first()!!.state.id)
        assertEquals(2, snap.toResumeUi().round)
        assertEquals(GameKind.FLIP7, g.kind)
        assertEquals(150, g.target)
        assertEquals(ViewMode.LIST, snap.viewMode)
        assertEquals(listOf(ANNA, BEN, ZOE, LONG), g.playerIds)
        assertEquals((0..3).map { TablePosition(spotX(it), spotY(it)) }, g.seats.map { it.position })
        assertEquals(mapOf(ANNA to 53, BEN to 0, ZOE to 30, LONG to 7), g.totals)
        assertEquals(listOf(ANNA), g.leaders)
        assertEquals(listOf(BEN, LONG), g.openPlayers())
        assertEquals(BEN, g.nextOpenPlayer())
        assertEquals(listOf(ResultStatus.SCORED, ResultStatus.OPEN, ResultStatus.BUST, ResultStatus.OPEN), g.playerIds.map { g.status(it) })
        assertEquals(listOf("zu spät 😴"), g.adjustmentsOf(ANNA).map { it.note })
        assertFalse(g.isTieBreak)
        assertFalse(g.closingEndsGame())

        repo.undoBust(G_RUNNING, ZOE) // the Undo of a bust tapped in the old version
        repo.scorePoints(G_RUNNING, ZOE, 5)
        repo.scoreCards(G_RUNNING, BEN, listOf(ConfirmedCard(Card.N12), ConfirmedCard(Card.N10)), ResultSource.MANUAL)
        val third = repo.closeRoundAndStartNext(G_RUNNING)
        assertEquals(3, third.currentRound.number)
        assertEquals(mapOf(ANNA to 53, BEN to 22, ZOE to 35, LONG to 7), third.totals)
        repo.scorePoints(G_RUNNING, ANNA, 97)
        repo.scorePoints(G_RUNNING, BEN, 128)
        val end = repo.closeRoundAndStartNext(G_RUNNING)
        assertTrue("a game started before \"On a tie\" existed shares the win", end.isOver)
        assertEquals(listOf(ANNA, BEN), end.winners)
        assertNull(repo.activeGame.first())
        assertEquals(G_RUNNING, repo.pastGames.first().first().state.id)
    }

    /** Saving into an old finished game (an edit on its scoreboard) leaves it finished. */
    private suspend fun assertEditedTieStaysOver(repo: GameRepository) {
        val edited = repo.scorePoints(G_TIE, BEN, 100, round = 1)
        assertTrue(edited.isOver)
        assertEquals(listOf(BEN, ANNA), edited.winners)
        assertEquals(T0 + 2 * HOUR + 20 * 60_000, edited.finishedAt)
    }

    @Test
    fun v020_everythingIsThere_andPlaysOn() = runBlocking {
        install(7)
        val repo = openApp()
        assertPlayers(repo)
        val past = repo.pastGames.first()
        assertHistory(past, v020Past)
        assertCards(past)
        val vengeance = past.first { it.state.id == G_VENGEANCE }.state
        assertEquals(GameKind.VENGEANCE, vengeance.kind)
        assertEquals(listOf("lucky13", "13", "12", "11"), vengeance.result(LONG, 1).cards.map { it.card.label })
        assertEquals(43, vengeance.roundPoints(3, LONG))
        val skyjo = past.first { it.state.id == G_SKYJO }.state
        assertEquals(GameKind.SKYJO, skyjo.kind)
        assertEquals(EnderPenalty.OFFICIAL, skyjo.enderPenalty)
        assertEquals(listOf(BEN, ANNA, ZOE), skyjo.rounds.map { it.endedBy })
        assertEquals(listOf(40, 15, 30), (1..3).map { skyjo.roundPoints(it, BEN) })
        assertEquals(listOf(0, 1, 2), skyjo.result(ANNA, 2).cards.map { it.slot })
        assertEquals(EnderPenalty.CRAZY, past.first { it.state.id == G_CRAZY }.state.enderPenalty)
        assertSettings(repo)
        assertEquals(listOf(BEN, ANNA), repo.lastLineup())
        assertEquals(TablePosition(spotX(2), spotY(2)), repo.previousPositions(listOf(LONG, ZOE, BEN, ANNA))!!.getValue(ZOE))
        assertEquals(HOST_STATE_V020, repo.shareSession(G_RUNNING)!!.stateJson)
        assertEquals(GUEST_STATE_V020, repo.shareSession(G_JOINED)!!.stateJson)
        assertEditedTieStaysOver(repo)
        assertRunningGame(repo)
    }

    @Test
    fun v020_statsAndRewindCountTheOldGames() = runBlocking {
        install(7)
        val games = openApp().pastGames.first().filter { !it.isJoined }.map { it.state }
        assertStatsV020(games)
        assertGameRewind(games)
    }

    private fun assertStatsV020(games: List<net.moesli.scan7.game.GameState>) {
        val s = computeStats(games)
        assertEquals(listOf(GameKind.FLIP7, GameKind.SKYJO, GameKind.VENGEANCE), s.kinds)
        // Everything finished with a winner: without the abandoned game and the one nobody had points in.
        assertEquals(7, s.games)
        assertEquals(5 + 2 + 1 + 2 + 1 + 3 + 4 + 3 + 2, s.rounds)
        assertEquals(4 + 0 + 1 + 1 + 2 + 18, s.busts)
        assertEquals(2, s.flip7s)
        assertEquals(listOf(ANNA, BEN, LONG, ZOE), s.players.take(4).map { it.playerId })
        assertEquals(listOf(4, 2, 1, 1), s.players.take(4).map { it.wins })
        assertEquals(listOf(6, 5, 2, 4), s.players.take(4).map { it.games })
        val anna = s.player(ANNA)!!
        assertEquals(18, anna.rounds) // 13 with busts + 5 of Skyjo
        assertEquals(13, anna.bustRounds)
        assertEquals(3, anna.busts)
        assertEquals(202 + 210 + 20 + 50 + 10, anna.points)
        assertEquals(13, anna.pointRounds)
        assertEquals(listOf(1, 1, 9, 2, 1, 1), anna.form.map { it.rank }) // newest first
        assertEquals(nums(11, 2), s.player(BEN)!!.let { nums(it.bustRounds, it.busts) })
        assertEquals(nums(12, 7), s.player(ZOE)!!.let { nums(it.bustRounds, it.busts) })
        assertEquals(1, s.player(GONE)!!.rounds) // the deleted player who left keeps the round
        assertEquals(0, s.player(GONE)!!.games)
        assertNull(s.player(HIDDEN)) // joined copies don't count

        val r = s.records
        assertEquals(listOf(CountRecord(ANNA, 4, 6)), r.mostWins)
        assertEquals(nums(LI, 160, G_VENGEANCE), r.bestRound!!.let { nums(it.playerId, it.points, it.gameId) })
        assertEquals(nums(BEN, 220, G_TEN), r.highestTotal!!.let { nums(it.playerId, it.points, it.gameId) })
        assertEquals(nums(ANNA, BEN, 1, G_CARDS), r.closestFinish!!.let { nums(it.winner, it.runnerUp, it.margin, it.gameId) })
        assertEquals(nums(LONG, 57, 3), r.biggestComeback!!.let { nums(it.playerId, it.behind, it.round) })
        assertEquals(nums(12L, 3, 1, 3), r.longestBustStreak!!.let { nums(it.playerId, it.length, it.firstRound, it.lastRound) })
        assertEquals(nums(ANNA, 5, G_CARDS), r.longestHotStreak!!.let { nums(it.playerId, it.length, it.gameId) })
        assertEquals(CountRecord(ANNA, 1, 18), r.mostFlip7s)
        assertEquals(CountRecord(ZOE, 7, 12), r.bustMagnet)
        assertEquals(CountRecord(BEN, 2, 11), r.careful)
        assertEquals(HeadToHead(ANNA, ZOE, 2, 2, 0), r.rivals)
        assertEquals(CardCount(Card.N10, 6), r.luckyCard) // 6 of ten 10s; the 12 came 7 times of twelve

        // Nights: the two games of day 0, every other day on its own, both Skyjo games together.
        assertEquals(
            listOf(listOf(G_SKYJO, G_CRAZY), listOf(G_VENGEANCE), listOf(G_TEN), listOf(G_NO_POINTS), listOf(G_EARLY), listOf(G_ABANDONED), listOf(G_CARDS, G_TIE)),
            s.nights.map { it.gameIds },
        )
        val night = computeStats(games, StatsFilter(period = StatsPeriod.LAST_NIGHT))
        assertTrue(night.lowestWins)
        assertEquals(listOf(2, 5), listOf(night.games, night.rounds))
        assertEquals(listOf(CountRecord(ANNA, 2, 2)), night.records.mostWins)
        assertEquals(nums(ANNA, -2), night.records.bestRound!!.let { nums(it.playerId, it.points) })
        val vengeance = computeStats(games, StatsFilter(kind = GameKind.VENGEANCE))
        assertEquals(listOf(1, 4, 0, 1), listOf(vengeance.games, vengeance.rounds, vengeance.busts, vengeance.flip7s))

        val cards = statsStory(s) { nameOf(it) }
        assertEquals(StoryTopic.INTRO, cards.first().topic)
        assertEquals(StoryTopic.WINNER, cards.last().topic)
        assertEquals(listOf(ANNA), cards.last().players)
        assertEquals(
            setOf(
                StoryTopic.BUST_MAGNET, StoryTopic.COMEBACK, StoryTopic.BEST_ROUND, StoryTopic.RIVALS, StoryTopic.CLOSE_FINISH,
                StoryTopic.HOT_STREAK, StoryTopic.FLIP7, StoryTopic.CAREFUL,
            ),
            cards.drop(1).dropLast(1).map { it.topic }.toSet(),
        )
    }

    /** "Rewind this game" of the card game. */
    private fun assertGameRewind(games: List<net.moesli.scan7.game.GameState>) {
        val game = games.first { it.id == G_CARDS }
        val h = gameHighlights(game, games)
        assertEquals(listOf(0, 42, 78, 121, 162, 202), h.race.totals.getValue(ANNA))
        assertEquals(listOf(0, 0, 79, 126, 168, 201), h.race.totals.getValue(BEN))
        assertEquals(listOf(0, 25, 25, 25, 50, 50), h.race.totals.getValue(ZOE))
        assertEquals(2, h.leadChanges)
        assertEquals(nums(BEN, 76, 2), h.bestRound!!.let { nums(it.playerId, it.points, it.round) })
        assertEquals(CountRecord(ZOE, 3, 5), h.mostBusts)
        assertEquals(4, h.busts)
        assertEquals(listOf(CountRecord(ANNA, 1, 5)), h.flip7s)
        assertEquals(1, h.photoFinish!!.margin)
        assertEquals(listOf(ANNA), h.winners)
        assertEquals(emptyList<Any>(), h.personalBests) // nothing is older
        val story = gameStory(h) { nameOf(it) }
        assertEquals(StoryTopic.WINNER, story.last().topic)
        assertEquals(
            setOf(StoryTopic.BEST_ROUND, StoryTopic.BUSTS, StoryTopic.HOT_STREAK, StoryTopic.FLIP7, StoryTopic.RACE, StoryTopic.CLOSE_FINISH),
            story.drop(1).dropLast(1).map { it.topic }.toSet(),
        )
        val tie = gameHighlights(games.first { it.id == G_TIE }, games)
        assertEquals(listOf(BEN, ANNA), tie.winners)
        assertNull(tie.finish)
    }

    /**
     * The database a minified v0.2.0 release build wrote itself (versionCode 255, played through its UI on
     * 2026-11-24, invented names; resources/upgrade/v0.2.0.db). Flip 7, ended early: Uma (12+11+10) × 2 =
     * 66 and a Flip 7 1…7 = 28 + 15 = 43; Viktor bust and 12+9+10 = 31. With a Vengeance, round 1 running:
     * Uma 12+11+10 = 33, Viktor 13+9 = 22, Wendelin open.
     */
    @Test
    fun v020_databaseWrittenByTheRealBuild() = runBlocking {
        file.parentFile!!.mkdirs()
        javaClass.getResourceAsStream("/upgrade/v0.2.0.db")!!.use { input -> file.outputStream().use { input.copyTo(it) } }
        val old = Schema.of(7)
        val before = readDb(file) { d ->
            assertEquals(7, d.version)
            assertEquals(old.identityHash, d.dump("room_master_table", listOf("identity_hash")).single().getValue("identity_hash"))
            old.tables.mapValues { (t, cols) -> d.dump(t, cols) }
        }
        val repo = openApp()
        val players = repo.players.first()
        assertEquals(listOf("Uma", "Viktor", "Wendelin der Lange"), players.map { it.name })
        assertEquals(
            listOf(Avatar("hearts", "waves", "amber"), Avatar("cool", "dots", "violet"), Avatar("grumpy", "grid", "lime")),
            players.map { it.avatar },
        )
        val past = repo.pastGames.first().single()
        val history = past.toPastGameUi()
        assertEquals(listOf("Uma"), history.winners.map { it.name })
        assertEquals(nums(109, 2), nums(history.points, history.rounds))
        assertEquals(PastOutcome.ENDED_EARLY, history.outcome)
        assertEquals(mapOf(1L to 109, 2L to 31), past.state.totals)
        assertEquals(ResultSource.BUST_TAP, past.state.result(2, 1).source)
        assertEquals(TieRule.SHARED_WIN, past.state.onTie)

        val running = repo.activeGame.first()!!.state
        assertEquals(GameKind.VENGEANCE, running.kind)
        assertEquals(nums(1, 200), nums(running.currentRound.number, running.target))
        assertEquals(mapOf(1L to 33, 2L to 22, 3L to 0), running.totals)
        assertEquals(listOf(3L), running.openPlayers())
        assertEquals(setOf("13", "09"), running.result(2).cards.map { it.card.label }.toSet())
        assertEquals(ViewMode.LIST, running.viewMode)
        assertEquals("TYPE", repo.setting("entry_mode").first())

        val s = computeStats(listOf(past.state))
        assertEquals(nums(1, 2, 1, 1), nums(s.games, s.rounds, s.busts, s.flip7s))
        assertEquals(listOf(CountRecord(1, 1, 1)), s.records.mostWins)
        assertEquals(nums(1, 66, 1), s.records.bestRound!!.let { nums(it.playerId, it.points, it.round) })

        closeApp()
        readDb(file) { d -> for ((t, cols) in old.tables) assertEquals(t, before.getValue(t), d.dump(t, cols)) }
        val again = openApp()
        again.bust(running.id, 3)
        assertEquals(2, again.closeRoundAndStartNext(running.id).currentRound.number)
        assertEquals(listOf("Uma"), again.pastGames.first().single().toPastGameUi().winners.map { it.name })
    }

    // ---- v0.1.0 / v0.1.1 (DB 6) ------------------------------------------------------------------

    @Test
    fun v010_everythingIsThere_andPlaysOn() = runBlocking {
        install(6)
        val repo = openApp()
        assertPlayers(repo)
        val past = repo.pastGames.first()
        assertHistory(past, v010Past)
        assertTrue(past.all { it.state.kind == GameKind.FLIP7 })
        assertCards(past)
        assertSettings(repo)
        assertEditedTieStaysOver(repo)
        assertRunningGame(repo)
    }

    @Test
    fun v010_statsAndRewindCountTheOldGames() = runBlocking {
        install(6)
        val games = openApp().pastGames.first().filter { !it.isJoined }.map { it.state }
        val s = computeStats(games)
        assertEquals(listOf(GameKind.FLIP7), s.kinds)
        assertEquals(listOf(4, 14, 26, 1), listOf(s.games, s.rounds, s.busts, s.flip7s))
        assertEquals(listOf(BEN, ANNA, ZOE), s.players.take(3).map { it.playerId }) // 2 of 3, 2 of 4, 1 of 3
        assertEquals(listOf(CountRecord(BEN, 2, 3), CountRecord(ANNA, 2, 4)), s.records.mostWins)
        assertEquals(nums(ANNA, 120, G_TIE), s.records.bestRound!!.let { nums(it.playerId, it.points, it.gameId) })
        assertEquals(nums(BEN, 220), s.records.highestTotal!!.let { nums(it.playerId, it.points) })
        assertNull(s.records.biggestComeback)
        assertEquals(CountRecord(ZOE, 7, 12), s.records.bustMagnet)
        assertEquals(CountRecord(BEN, 2, 11), s.records.careful)
        assertEquals(HeadToHead(ANNA, BEN, 1, 1, 1), s.records.rivals)
        assertEquals(CardCount(Card.N10, 6), s.records.luckyCard)
        assertGameRewind(games)
    }

    // ---- Newer databases (dev builds) ------------------------------------------------------------

    /** From DB 10 on (dev builds of 2026-10/11, the next release): the games since v0.2.0 survive too. */
    @Test
    fun newerGamesSurvive() = runBlocking {
        for (version in 10..DB_SCHEMA_VERSION) {
            install(version)
            val repo = openApp()
            val past = repo.pastGames.first()
            val brutal = past.first { it.state.id == G_BRUTAL }.state
            assertEquals(BrutalOptions.ALL, brutal.brutal)
            assertEquals(TieRule.ONE_MORE_ROUND, brutal.onTie)
            assertEquals(LI, brutal.result(LONG, 1).bonusTarget)
            assertEquals(mapOf(LONG to 108, LI to -25), brutal.totals)
            assertEquals(listOf(28, 80), (1..2).map { brutal.roundPoints(it, LONG) })
            assertEquals(listOf(-19, -6), (1..2).map { brutal.roundPoints(it, LI) })
            assertEquals(listOf(LONG), brutal.winners)
            assertEquals(setOf(BEN), repo.aliases("profile-guest"))
            assertHistory(past.filter { it.state.id != G_BRUTAL }, v020Past)
            assertStatsV020(past.filter { !it.isJoined && it.state.id != G_BRUTAL }.map { it.state })
            assertPlayers(repo)
            assertRunningGame(repo)
            closeApp()
        }
    }
}
