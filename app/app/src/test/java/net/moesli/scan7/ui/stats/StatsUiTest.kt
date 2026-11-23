package net.moesli.scan7.ui.stats

import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.stats.gameHighlights
import net.moesli.scan7.stats.race
import net.moesli.scan7.ui.text.de
import net.moesli.scan7.ui.text.en
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Home stats card, which games count (joined copies don't), and the race chart's geometry. */
class StatsUiTest {
    private val ada = Player(1, "Ada")
    private val bo = Player(2, "Bo")
    private val players = mapOf(1L to ada, 2L to bo)

    private fun won(id: Long, start: Long = 0): GameState {
        val now = start + 60_000
        return GameState.newGame(listOf(ada, bo), target = 50, startedAt = start, id = id)
            .scorePoints(1, 60, now).bust(2, now).closeAndStartNext(now)
    }

    private fun snap(state: GameState, joinedFrom: String? = null) = GameSnapshot(state, players, null, joinedFrom)

    @Test
    fun joinedCopiesDontCount() {
        val data = StatsData.of(listOf(snap(won(1)), snap(won(2), joinedFrom = "Cleo")))
        assertEquals(listOf(1L), data.games.map { it.id })
        assertNull(statsTeaser(StatsData.of(listOf(snap(won(2), joinedFrom = "Cleo")))))
    }

    @Test
    fun joinedGame_hasHighlightsButNoPersonalBests() {
        val ui = snap(won(2), joinedFrom = "Cleo").toHighlightsUi(emptyList())
        assertEquals(setOf(1L), ui.winners)
        assertTrue(gameHighlights(won(2)).personalBests.isEmpty())
    }

    @Test
    fun teaser_lastNightAndMostWins() {
        val day = 86_400_000L
        val teaser = statsTeaser(StatsData.of(listOf(snap(won(1)), snap(won(2, day)), snap(won(3, day + 600_000)))))!!
        assertEquals(day, teaser.night)
        assertEquals("2 games", teaser.played.en)
        assertEquals("Ada won 2", teaser.won?.en)
        assertEquals("Ada hat 2 gewonnen", teaser.won?.de)
        // Spoken differently: "Ada won" is what the past games below say.
        assertEquals("Most wins: Ada, 2", teaser.wonSpoken?.en)
        assertEquals(listOf(ada), teaser.top)
    }

    @Test
    fun teaser_onlyAbandoned_countsRounds() {
        val now = 60_000L
        val abandoned = GameState.newGame(listOf(ada, bo), id = 4).scorePoints(1, 20, now).bust(2, now).closeAndStartNext(now).abandon(now)
        val teaser = statsTeaser(StatsData.of(listOf(snap(abandoned))))!!
        assertEquals("1 round", teaser.played.en)
        assertNull(teaser.won)
    }

    @Test
    fun teaser_tiesNameEveryone() {
        val boWon = GameState.newGame(listOf(ada, bo), target = 50, startedAt = 600_000, id = 2)
            .scorePoints(2, 60, 660_000).bust(1, 660_000).closeAndStartNext(660_000)
        val teaser = statsTeaser(StatsData.of(listOf(snap(won(1)), snap(boWon))))!!
        assertEquals("Ada and Bo won 1 each", teaser.won?.en)
        assertEquals("Ada und Bo haben je 1 gewonnen", teaser.won?.de)
        assertEquals(setOf(ada, bo), teaser.top.toSet())
    }

    @Test
    fun countedText_countsTheOneNumber() {
        assertEquals("0× BUST", countedText("9× BUST", 0f))
        assertEquals("5× BUST", countedText("9× BUST", 0.5f))
        assertEquals("−64", countedText("−127", 0.5f))
        assertEquals("9× BUST", countedText("9× BUST", 1f))
        // Two numbers, none, or too small to count: as they are.
        assertEquals("10–1", countedText("10–1", 0f))
        assertEquals("RAUS", countedText("RAUS", 0f))
        assertEquals("2", countedText("2", 0f))
    }

    @Test
    fun shareFiles_areUnique_andOldOnesDeleted() {
        val dir = java.nio.file.Files.createTempDirectory("story").toFile()
        try {
            val now = 10 * SHARED_KEPT_MS
            val old = newShareFile(dir, now - 3 * SHARED_KEPT_MS).apply { setLastModified(now - 3 * SHARED_KEPT_MS) }
            val recent = newShareFile(dir, now - 1_000).apply { setLastModified(now - 1_000) }
            val a = newShareFile(dir, now).apply { setLastModified(now) }
            val b = newShareFile(dir, now).apply { setLastModified(now) }
            assertTrue(!old.exists())
            assertTrue(recent.exists() && a.exists() && b.exists())
            assertEquals(3, setOf(recent.name, a.name, b.name).size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun race_lineOfALateJoinerStartsWhereTheyJoined() {
        var g = GameState.newGame(listOf(ada, bo), target = 500, id = 5)
        g = g.scorePoints(1, 20, 1).scorePoints(2, 30, 1).closeAndStartNext(1)
        g = g.addPlayer(3, 2)
        g = g.scorePoints(1, 20, 3).scorePoints(2, 30, 3).scorePoints(3, 10, 3).closeAndStartNext(3)
        val race = g.race()
        assertEquals(1..2, race.span(3))
        assertEquals(0..2, race.span(1))
        assertEquals(listOf(2L, 1L, 3L), race.ranked)
        val plot = RacePlot(race, width = 100f, height = 100f, top = 0f, bottom = 0f)
        // At the start Cleo's head waits at round 1; at the end everyone is at the right edge.
        assertEquals(50f, plot.heads(0f, 0f).getValue(3).x, 0.01f)
        assertEquals(100f, plot.heads(1f, 0f).getValue(3).x, 0.01f)
        assertEquals(40f, plot.at(1, 2f), 0.01f)
        assertEquals(30f, plot.at(1, 1.5f), 0.01f)
    }

    @Test
    fun spreadApart_keepsOrderGapAndBounds() {
        assertEquals(listOf(10f, 30f, 60f), spreadApart(listOf(10f, 12f, 60f), 20f, 0f, 100f))
        // At the bottom they move up instead of out.
        assertEquals(listOf(100f, 80f), spreadApart(listOf(100f, 99f), 20f, 0f, 100f))
        // Too many for the gap: evenly over the height.
        assertEquals(listOf(0f, 5f, 10f), spreadApart(listOf(5f, 5f, 5f), 20f, 0f, 10f))
        assertEquals(listOf(7f), spreadApart(listOf(7f), 20f, 0f, 10f))
    }
}
