package net.moesli.scan7.stats

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.data.Scan7Database
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.ui.components.Confirmations
import net.moesli.scan7.ui.stats.StatsData
import net.moesli.scan7.ui.stats.statsTeaser
import net.moesli.scan7.ui.text.de
import net.moesli.scan7.ui.text.en
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "Reset statistics": which games count since when, its undo, and what Home shows (docs/dev/STATS.md). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class StatsSinceTest {
    private val ada = Player(1, "Ada")
    private val bo = Player(2, "Bo")
    private val players = mapOf(1L to ada, 2L to bo)

    /** Ada wins a one-round game that started at [start] and finished at [end]. */
    private fun won(id: Long, start: Long, end: Long): GameState =
        GameState.newGame(listOf(ada, bo), target = 50, startedAt = start, id = id)
            .scorePoints(1, 60, end).bust(2, end).closeAndStartNext(end)

    private fun running(id: Long, start: Long, closed: Long): GameState =
        GameState.newGame(listOf(ada, bo), target = 200, startedAt = start, id = id)
            .scorePoints(1, 20, closed).bust(2, closed).closeAndStartNext(closed)

    private fun snap(state: GameState, joinedFrom: String? = null) = GameSnapshot(state, players, null, joinedFrom)

    private fun ids(vararg games: GameState, since: Long?) = games.toList().countedSince(since).map { it.id }

    @Test
    fun boundary_theMomentItselfCounts() {
        val games = arrayOf(won(1, 0, 999), won(2, 0, 1_000), won(3, 0, 1_001))
        assertEquals(listOf(2L, 3L), ids(*games, since = 1_000))
        assertEquals(listOf(1L, 2L, 3L), ids(*games, since = null))
        assertEquals(emptyList<Long>(), ids(*games, since = 2_000))
        assertEquals(emptyList<Long>(), ids(since = 5))
    }

    @Test
    fun aGameRunningAtTheReset_countsWhenItEnds() {
        // Started and half played before the reset, finished after it.
        val g = running(1, start = 0, closed = 500).scorePoints(1, 190, 2_000).scorePoints(2, 10, 2_000).closeAndStartNext(2_000)
        assertTrue(g.isOver)
        assertEquals(listOf(1L), ids(g, since = 1_000))
        // All its rounds count, not only the ones after the reset.
        assertEquals(2, computeStats(listOf(g).countedSince(1_000)).rounds)
    }

    @Test
    fun anAbandonedGameEndedWithItsLastRound() {
        // Last played before the reset; another game was started (and it became "not finished") after it.
        val old = running(1, start = 0, closed = 500).abandon(5_000)
        assertEquals(emptyList<Long>(), ids(old, since = 1_000))
        val played = running(2, start = 0, closed = 1_500).abandon(5_000)
        assertEquals(listOf(2L), ids(played, since = 1_000))
    }

    @Test
    fun editingAnOldGame_doesNotBringItBack() {
        val edited = won(1, 0, 500).scorePoints(1, 70, 9_000, round = 1)
        assertTrue(edited.isOver)
        assertEquals(emptyList<Long>(), ids(edited, since = 1_000))
    }

    @Test
    fun joinedCopiesNeverCount() {
        val data = StatsData.of(listOf(snap(won(1, 0, 500)), snap(won(2, 0, 2_000)), snap(won(3, 0, 3_000), joinedFrom = "Cleo")), since = 1_000)
        assertEquals(listOf(2L), data.games.map { it.id })
        assertEquals(listOf(1L), data.hidden.map { it.id })
        // Names and avatars still come from everybody.
        assertEquals("Bo", data.name(2))
    }

    @Test
    fun home_afterTheReset_keepsTheWayToStats() {
        val past = listOf(snap(won(1, 0, 500)))
        val before = statsTeaser(StatsData.of(past))!!
        assertNotNull(before.night)
        val after = statsTeaser(StatsData.of(past, since = 1_000))!!
        assertNull(after.night)
        assertEquals("Fresh start: your next game counts.", after.played.en)
        assertEquals("Neuanfang: Dein nächstes Spiel zählt.", after.played.de)
        // A new game: the last night again, with only that game.
        val next = statsTeaser(StatsData.of(past + snap(won(2, 2_000, 3_000)), since = 1_000))!!
        assertEquals("1 game", next.played.en)
        assertEquals("Ada won 1", next.won?.en)
        // No card without any game, reset or not; a joined copy is none.
        assertNull(statsTeaser(StatsData.of(emptyList(), since = 1_000)))
        assertNull(statsTeaser(StatsData.of(listOf(snap(won(3, 0, 500), joinedFrom = "Cleo")), since = 1_000)))
        assertFalse(StatsData.of(past + snap(won(2, 2_000, 3_000)), since = 1_000).onlyHidden)
    }

    @Test
    fun theAllGamesStory_saysSinceWhen() {
        val s = computeStats(listOf(won(2, 2_000, 3_000)))
        val name: (Long) -> String = { players.getValue(it).name }
        assertEquals("Your games", statsStory(s, name, 1_000).first().kicker.en)
        assertEquals(1_000L, statsStory(s, name, 1_000).first().since)
        assertEquals("All your games", statsStory(s, name).first().kicker.en)
        assertNull(statsStory(s, name).first().since)
        // The last night's story has its own date.
        val night = computeStats(listOf(won(2, 2_000, 3_000)), StatsFilter(period = StatsPeriod.LAST_NIGHT))
        assertNull(statsStory(night, name, 1_000).first().since)
    }

    @Test
    fun setting_unreadableOrEmptyCountsEverything() {
        assertNull(statsSinceFromSetting(null))
        assertNull(statsSinceFromSetting(""))
        assertNull(statsSinceFromSetting("x"))
        assertEquals(1_700_000_000_000L, statsSinceFromSetting("1700000000000"))
    }

    @Test
    fun repository_reset_countAll_andItsUndo() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), Scan7Database::class.java).allowMainThreadQueries().build()
        try {
            var now = 1_000L
            val repo = GameRepository(db, clock = { now })
            assertNull(repo.statsSince.first())
            now = 5_000L
            repo.resetStats()
            assertEquals(5_000L, repo.statsSince.first())
            // Again: from then on.
            now = 6_000L
            repo.resetStats()
            assertEquals(6_000L, repo.statsSince.first())
            // An app restart keeps it; the undo counts everything.
            assertEquals(6_000L, GameRepository(db).statsSince.first())
            repo.setStatsSince(null)
            assertNull(repo.statsSince.first())
            // And the undo of that: the date is the old one again.
            now = 9_000L
            repo.setStatsSince(6_000L)
            assertEquals(6_000L, repo.statsSince.first())
        } finally {
            db.close()
        }
    }

    @Test
    fun confirmation_saysNothingIsDeleted() {
        val spec = Confirmations.resetStats()
        assertTrue(spec.destructive)
        assertEquals("Reset statistics?", spec.title.en)
        assertEquals("Reset", spec.confirmLabel.en)
        assertTrue(spec.body!!.en.contains("stay in the history"))
        assertTrue(spec.body!!.de.contains("bleiben im Verlauf"))
    }
}
