package net.moesli.scan7.data.upgrade

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.moesli.scan7.data.DB_SCHEMA_VERSION
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.data.Scan7Database
import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.TieRule
import net.moesli.scan7.stats.computeStats
import net.moesli.scan7.ui.home.toPastGameUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Optional (skipped unless `SCAN7_UPGRADE_DB` is set): upgrades a copy of a real database, e.g. one
 * pulled from a phone. Prints and compares **counts only**, no name or value ever reaches the output.
 *
 * ```sh
 * SCAN7_UPGRADE_DB=/private/copy/dir ./gradlew testDebugUnitTest --tests '*RealDbUpgradeTest*' --rerun
 * ```
 * The directory (or several, `:` between them) holds `scan7.db` (+ -wal, -shm) and is only read. An older
 * database is migrated and compared with itself; one of today's version is first written back into each older schema from 6
 * (v0.1.0) on, then migrated up again and compared with the original.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RealDbUpgradeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val file: File = context.getDatabasePath(Scan7Database.NAME)

    private class Opened(val past: List<GameSnapshot>, val active: GameSnapshot?, val players: Int) {
        val states: Map<Long, GameState> = (past + listOfNotNull(active)).associate { it.state.id to it.state }
    }

    private fun openApp(): Opened {
        val db = Scan7Database.build(context)
        try {
            val repo = GameRepository(db)
            return runBlocking { Opened(repo.pastGames.first(), repo.activeGame.first(), repo.players.first().size) }
        } finally {
            db.close()
        }
    }

    private fun dump(file: File, schema: Schema): Map<String, List<Map<String, Any?>>> =
        readDb(file) { d -> schema.tables.mapValues { (t, cols) -> d.dump(t, cols) } }

    /** Compares by count, so a failing assertion shows no data. */
    private fun assertSameRows(from: String, shared: Map<String, List<String>>, before: Map<String, List<Map<String, Any?>>>, after: Map<String, List<Map<String, Any?>>>) {
        for ((table, columns) in shared) {
            val keep = { rows: List<Map<String, Any?>> -> rows.map { r -> r.filterKeys { it in columns } }.sortedBy { it.toString() } }
            val old = keep(before.getValue(table))
            val new = keep(after.getValue(table))
            val different = old.zip(new).count { (a, b) -> a != b } + maxOf(old.size, new.size) - minOf(old.size, new.size)
            println("$from: $table ${old.size} rows, ${columns.size} columns, $different different")
            assertEquals("$from: rows of $table", old.size, new.size)
            assertEquals("$from: different rows of $table", 0, different)
        }
    }

    private fun copySource(source: File): File {
        file.parentFile!!.mkdirs()
        SQLiteDatabase.deleteDatabase(file)
        for (suffix in listOf("", "-wal", "-shm")) File(source, "scan7.db$suffix").takeIf { it.exists() }?.copyTo(File(file.path + suffix), overwrite = true)
        // Folds the WAL in, so the copy is one file.
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { d ->
            d.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        }
        return file
    }

    @Test
    fun realDatabase() {
        val sources = System.getenv("SCAN7_UPGRADE_DB").orEmpty().split(File.pathSeparator).filter { it.isNotBlank() }.map(::File)
        assumeTrue("SCAN7_UPGRADE_DB not set", sources.isNotEmpty())
        sources.forEach(::upgrade)
    }

    private fun upgrade(source: File) {
        copySource(source)
        val version = readDb(file) { it.version }
        println("real database of version $version")
        val schema = Schema.of(version)
        val before = dump(file, schema)
        if (version < DB_SCHEMA_VERSION) {
            val opened = openApp()
            val shared = schema.tables.mapValues { (t, cols) -> cols.filter { it in Schema.of(DB_SCHEMA_VERSION).tables.getValue(t) } }
            assertSameRows("$version → $DB_SCHEMA_VERSION", shared, before, dump(file, Schema.of(DB_SCHEMA_VERSION)))
            assertGames(opened, before.getValue("games").size)
            return
        }
        val original = openApp()
        assertGames(original, before.getValue("games").size)
        for (old in 6 until version) {
            val oldSchema = Schema.of(old)
            val shared = oldSchema.tables.mapValues { (t, cols) -> cols.filter { it in schema.tables.getValue(t) } }
            // Rows an old app could not have: games of kinds it didn't know (and what hangs on them).
            val games = before.getValue("games").filter { old >= 7 || it["kind"] == "FLIP7" }.map { it["id"] }.toSet()
            val rounds = before.getValue("rounds").filter { it["gameId"] in games }.map { it["id"] }.toSet()
            val results = before.getValue("round_results").filter { it["roundId"] in rounds }.map { it["id"] }.toSet()
            fun fits(table: String, r: Map<String, Any?>) = when (table) {
                "games" -> r["id"] in games
                "game_players", "rounds", "score_adjustments", "share_sessions" -> r["gameId"] in games
                "round_results" -> r["roundId"] in rounds
                "result_cards" -> r["resultId"] in results
                else -> true
            }
            val rows = oldSchema.tables.keys.associateWith { t -> before.getValue(t).filter { fits(t, it) } }
            oldSchema.create(file).use { d ->
                for (table in INSERT_ORDER.filter { it in oldSchema.tables }) {
                    for (row in rows.getValue(table)) d.insertOrThrow(table, null, row.filterKeys { it in shared.getValue(table) }.toValues())
                }
            }
            val migrated = openApp()
            assertSameRows("$old → $version", shared, rows, dump(file, schema))
            assertSameGames(old, "$old → $version", original, migrated, games.filterIsInstance<Long>().toSet())
        }
    }

    private fun assertGames(opened: Opened, games: Int) {
        val all = opened.states.values
        println(
            "games $games: ${opened.past.size} past (${opened.past.count { it.isJoined }} joined, ${all.count { it.abandoned }} abandoned, " +
                "${all.count { it.endedEarly }} ended early, ${all.count { it.isOver }} over), ${if (opened.active == null) 0 else 1} running; ${opened.players} players",
        )
        // Finished = over under today's rules (joined copies follow their host).
        val odd = opened.past.filter { !it.isJoined }.map { it.state }.count { it.finishedAt != null && !it.abandoned && !it.isOver }
        assertEquals("finished games that are not over under today's rules", 0, odd)
        val stats = computeStats(opened.past.filter { !it.isJoined }.map { it.state })
        println("stats: ${stats.games} games, ${stats.rounds} rounds, ${stats.busts} busts, ${stats.flip7s} Flip 7s, ${stats.players.size} players")
        assertEquals(opened.past.filter { !it.isJoined }.sumOf { s -> s.state.rounds.count { it.isClosed } }, stats.rounds)
        assertTrue(opened.past.map { it.toPastGameUi().headline }.size == opened.past.size)
    }

    /**
     * Every game is the original without what the old version didn't know (Brutal mode, one more round on a
     * tie). Totals and winners are compared for the games without a moved Flip 7 bonus it couldn't store.
     */
    private fun assertSameGames(old: Int, what: String, original: Opened, migrated: Opened, ids: Set<Long>) {
        assertEquals("$what: past games", original.past.map { it.state.id }.filter { it in ids }, migrated.past.map { it.state.id })
        assertEquals("$what: running game", original.active?.state?.id?.takeIf { it in ids }, migrated.active?.state?.id)
        fun GameState.asIn(version: Int) = copy(
            brutal = if (version >= 8) brutal else BrutalOptions.OFF,
            onTie = if (version >= 9) onTie else TieRule.SHARED_WIN,
            rounds = if (version >= 8) rounds else rounds.map { r -> r.copy(results = r.results.mapValues { it.value.copy(bonusTarget = null) }) },
        )
        val plain = ids.filter { id -> old >= 8 || original.states.getValue(id).let { it.rounds.none { r -> r.results.values.any { p -> p.bonusTarget != null } } } }
        val differentStates = ids.count { original.states.getValue(it).asIn(old) != migrated.states.getValue(it) }
        val differentTotals = plain.count { original.states.getValue(it).totals != migrated.states.getValue(it).totals }
        val differentWinners = plain.count { original.states.getValue(it).let { s -> s.winners to s.isOver } != migrated.states.getValue(it).let { s -> s.winners to s.isOver } }
        val historyById = { o: Opened -> o.past.associate { it.state.id to it.toPastGameUi().copy(brutal = BrutalOptions.OFF, onTie = TieRule.SHARED_WIN) } }
        val originalHistory = historyById(original)
        val migratedHistory = historyById(migrated)
        val differentRows = plain.count { originalHistory[it] != migratedHistory[it] }
        println(
            "$what: ${ids.size} games, ${ids.size - plain.size} with moved bonuses; different: states $differentStates, totals $differentTotals, " +
                "winners $differentWinners, history rows $differentRows; players ${original.players} / ${migrated.players}",
        )
        assertEquals("$what: states", 0, differentStates)
        assertEquals("$what: totals", 0, differentTotals)
        assertEquals("$what: winners", 0, differentWinners)
        assertEquals("$what: history rows", 0, differentRows)
        assertEquals("$what: players", original.players, migrated.players)
    }

    private fun Map<String, Any?>.toValues() = ContentValues().also { v ->
        for ((name, value) in this) {
            when (value) {
                null -> v.putNull(name)
                is Long -> v.put(name, value)
                is Double -> v.put(name, value)
                else -> v.put(name, value as String)
            }
        }
    }

    private companion object {
        val INSERT_ORDER = listOf(
            "players", "games", "game_players", "rounds", "round_results", "result_cards", "score_adjustments", "settings", "share_sessions",
        )
    }
}
