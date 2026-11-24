package net.moesli.scan7.stats

import net.moesli.scan7.game.ConfirmedCard
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.game.ResultSource
import net.moesli.scan7.game.TieRule
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.de
import net.moesli.scan7.ui.text.en
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stats, game highlights and story cards (docs/dev/STATS.md), on invented games. */
class StatsTest {
    private val names = mapOf(1L to "Ada", 2L to "Bo", 3L to "Cleo")
    private val name: (Long) -> String = { names.getValue(it) }
    private val hour = 3_600_000L

    private fun game(
        ids: List<Long> = listOf(1, 2, 3),
        id: Long = 1,
        start: Long = 0,
        kind: GameKind = GameKind.FLIP7,
        target: Int = 200,
        onTie: TieRule = TieRule.SHARED_WIN,
    ) = GameState.newGame(ids.map { Player(it, name(it)) }, target = target, startedAt = start, id = id, kind = kind, onTie = onTie)

    /** Plays rounds: player → points (`null` = bust); closes each one minute after the last. */
    private fun GameState.rounds(vararg r: Map<Long, Int?>): GameState {
        var s = this
        for ((i, pts) in r.withIndex()) {
            val now = startedAt + (i + 1) * 60_000L
            for ((p, v) in pts) s = if (v == null) s.bust(p, now) else s.scorePoints(p, v, now)
            s = s.closeAndStartNext(now)
        }
        return s
    }

    private fun r(a: Int?, b: Int?, c: Int?) = mapOf(1L to a, 2L to b, 3L to c)

    /** Ada wins 210 : 120 (Cleo) : 90 (Bo); Cleo leads after rounds 1 and 2; Bo busts twice, Cleo once. */
    private fun finished(id: Long = 1, start: Long = 0) = game(id = id, start = start).rounds(
        r(20, 30, 60),
        r(60, null, 30),
        r(60, 60, 30),
        r(70, null, null),
    )

    @Test
    fun countsGamesRoundsAndBusts() {
        val g = finished()
        assertTrue(g.isOver)
        val s = computeStats(listOf(g))
        assertEquals(1, s.games)
        assertEquals(4, s.rounds)
        assertEquals(3, s.busts)
        val ada = s.player(1)!!
        assertEquals(1, ada.games)
        assertEquals(1, ada.wins)
        assertEquals(100, ada.winRate)
        assertEquals(4, ada.rounds)
        assertEquals(0, ada.busts)
        assertEquals(0, ada.bustRate)
        assertEquals(70, ada.bestRound?.points)
        assertEquals(4, ada.bestRound?.round)
        assertEquals(210, ada.highestTotal?.points)
        assertEquals(52.5, ada.pointsPerRound!!, 0.001)
        assertEquals(1, ada.form.size)
        assertTrue(ada.form[0].won)
        assertEquals(3, ada.form[0].players)
        val bo = s.player(2)!!
        assertEquals(2, bo.busts)
        assertEquals(50, bo.bustRate)
        assertEquals(2, bo.buckets.busts)
        // Head to head: Ada ahead of Bo and Cleo once each.
        val adaBo = ada.headToHead.first { it.opponent == 2L }
        assertEquals(1, adaBo.ahead)
        assertEquals(0, adaBo.behind)
        assertEquals(1, bo.headToHead.first { it.opponent == 1L }.behind)
        // Most wins first.
        assertEquals(1L, s.players.first().playerId)
    }

    @Test
    fun abandonedGamesCountRoundsOnly_soloRoundsButNoGame() {
        val abandoned = game(id = 2, start = 10 * hour).rounds(r(50, null, 20)).abandon(11 * hour)
        var solo = game(ids = listOf(1), id = 3, start = 20 * hour)
        repeat(4) { i -> solo = solo.scorePoints(1, 60, i.toLong()).closeAndStartNext(i.toLong()) }
        assertTrue(solo.isOver)
        val s = computeStats(listOf(finished(), abandoned, solo))
        assertEquals(1, s.games)
        assertEquals(4 + 1 + 4, s.rounds)
        val ada = s.player(1)!!
        assertEquals(1, ada.games)
        assertEquals(1, ada.wins)
        assertEquals(4 + 1 + 4, ada.rounds)
        assertEquals(1, ada.form.size)
        assertEquals(2, ada.headToHead.size)
    }

    @Test
    fun kindFilter_andKinds() {
        val v = game(id = 5, kind = GameKind.VENGEANCE).rounds(r(40, 30, 20))
        val s = computeStats(listOf(finished(), v), StatsFilter(kind = GameKind.VENGEANCE))
        assertEquals(listOf(GameKind.FLIP7, GameKind.VENGEANCE), s.kinds)
        assertEquals(0, s.games)
        assertEquals(1, s.rounds)
        assertEquals(40, s.player(1)!!.bestRound?.points)
    }

    @Test
    fun skyjo_lowestWins() {
        val g = game(id = 6, kind = GameKind.SKYJO, target = 100).rounds(
            mapOf(1L to 5, 2L to 30, 3L to 12),
            mapOf(1L to 60, 2L to 80, 3L to 0),
        )
        assertTrue(g.isOver)
        val s = computeStats(listOf(g))
        assertTrue(s.lowestWins)
        assertEquals(1, s.player(3)!!.wins)
        assertEquals(0, s.player(3)!!.bestRound?.points)
        assertEquals(12, s.player(3)!!.highestTotal?.points)
        assertNull(s.player(3)!!.bustRate)
        assertNull(s.records.bustMagnet)
        assertEquals(53, s.records.closestFinish?.margin)
        val story = gameStory(gameHighlights(g), name)
        assertTrue(story.any { it.kicker.en == "Best round" && it.value?.en == "0" })
        assertFalse(story.any { it.line.en.contains("cashed in") || it.tone == StoryTone.BUST })
        // Mixed with Flip 7, the point records ignore Skyjo.
        val mixed = computeStats(listOf(g, finished()))
        assertFalse(mixed.lowestWins)
        assertEquals(2, mixed.games)
        assertEquals(70, mixed.records.bestRound?.points)
    }

    @Test
    fun records() {
        val s = computeStats(listOf(finished()))
        val rec = s.records
        assertEquals(listOf(CountRecord(1, 1, 1)), rec.mostWins)
        assertEquals(70, rec.bestRound?.points)
        assertEquals(90, rec.closestFinish?.margin)
        assertEquals(3L, rec.closestFinish?.runnerUp)
        assertNull(rec.biggestComeback) // 40 behind, but only after round 1
        assertNull(rec.bustMagnet) // needs MIN_ROUNDS_FOR_RATE rounds
        assertNull(rec.longestBustStreak)
        assertNull(rec.rivals)
    }

    @Test
    fun bustMagnetAndStreaks() {
        val g = game(target = 400).rounds(
            *Array(12) { i -> r(if (i < 4) null else 20, 25, if (i % 2 == 0) null else 10) },
        )
        val s = computeStats(listOf(g))
        assertEquals(12, s.player(1)!!.rounds)
        assertEquals(3L, s.records.bustMagnet?.playerId)
        assertEquals(50, s.records.bustMagnet?.percent)
        assertEquals(2L, s.records.careful?.playerId)
        assertEquals(0, s.records.careful?.percent)
        assertEquals(4, s.records.longestBustStreak?.length)
        assertEquals(1L, s.records.longestBustStreak?.playerId)
        assertEquals(1, s.records.longestBustStreak?.firstRound)
        assertEquals(4, s.records.longestBustStreak?.lastRound)
        assertEquals(12, s.records.longestHotStreak?.length)
        assertEquals(2L, s.records.longestHotStreak?.playerId)
    }

    @Test
    fun flip7sFromCards_andLuckyNumber() {
        var g = game()
        g = g.scoreCards(1, listOf(Card.N1, Card.N2, Card.N3, Card.N4, Card.N5, Card.N6, Card.N7).map(::ConfirmedCard), ResultSource.MANUAL, now = 1)
        g = g.scoreCards(2, listOf(Card.N12, Card.N3).map(::ConfirmedCard), ResultSource.MANUAL, now = 1)
        g = g.scorePoints(3, 12, now = 1).closeAndStartNext(1)
        val s = computeStats(listOf(g))
        assertEquals(1, s.flip7s)
        assertEquals(1, s.player(1)!!.flip7s)
        assertEquals(1L, s.records.mostFlip7s?.playerId)
        assertNull(s.records.luckyCard) // seen twice: below LUCKY_MIN
    }

    @Test
    fun gameNights_splitByGap_lastNightFilter() {
        val a = finished(id = 1, start = 0)
        val b = finished(id = 2, start = 2 * hour)
        val c = finished(id = 3, start = 20 * hour)
        val nights = gameNights(listOf(c, a, b))
        assertEquals(2, nights.size)
        assertEquals(listOf(3L), nights[0].gameIds)
        assertEquals(listOf(1L, 2L), nights[1].gameIds)
        val s = computeStats(listOf(a, b, c), StatsFilter(period = StatsPeriod.LAST_NIGHT))
        assertEquals(1, s.games)
        assertEquals(listOf(3L), s.gameIds)
        assertEquals(nights[0], s.lastNight)
    }

    @Test
    fun emptyAndOpenRoundsOnly() {
        val running = game().scorePoints(1, 20, now = 1)
        val s = computeStats(listOf(running))
        assertTrue(s.isEmpty)
        assertEquals(0, s.players.size)
        assertTrue(computeStats(emptyList()).nights.isEmpty())
    }

    @Test
    fun highlights() {
        val h = gameHighlights(finished())
        assertEquals(listOf(1L), h.winners)
        assertEquals(210, h.winnerTotal)
        assertEquals(70, h.bestRound?.points)
        assertEquals(1, h.leadChanges) // Cleo, then Ada
        assertNull(h.wireToWire)
        assertNull(h.comeback)
        assertEquals(90, h.finish?.margin)
        assertNull(h.photoFinish)
        assertEquals(2L, h.mostBusts?.playerId)
        assertEquals(2, h.mostBusts?.count)
        assertEquals(4, h.mostBusts?.of)
        assertEquals(3, h.busts)
        assertNull(h.bustStreak)
        assertEquals(listOf(0, 20, 80, 140, 210), h.race.totals.getValue(1))
        assertEquals(4, h.race.rounds)
    }

    @Test
    fun highlights_personalBest_comparesWithEarlierGames() {
        val earlier = finished(id = 1, start = 0)
        val later = game(id = 2, start = 100 * hour).rounds(r(90, 30, 20))
        val h = gameHighlights(later, listOf(earlier))
        assertTrue(h.personalBests.any { it.playerId == 1L && it.points == 90 })
        assertFalse(h.personalBests.any { it.playerId == 3L }) // 20 < 60
        assertTrue(gameHighlights(later).personalBests.isEmpty())
    }

    @Test
    fun wireToWire_andPhotoFinish() {
        val g = game(ids = listOf(1, 2)).rounds(mapOf(1L to 50, 2L to 45), mapOf(1L to 60, 2L to 64), mapOf(1L to 95, 2L to 92))
        assertTrue(g.isOver)
        val h = gameHighlights(g)
        assertEquals(1L, h.wireToWire)
        assertEquals(4, h.photoFinish?.margin)
        assertTrue(gameStory(h, name).any { it.art == StoryArt.RACE && it.line.en.contains("Ada led from the first round") })
    }

    @Test
    fun gameStory_winnerLast_bilingual() {
        val cards = gameStory(gameHighlights(finished()), name)
        assertEquals(StoryArt.INTRO, cards.first().art)
        assertEquals(StoryArt.WINNER, cards.last().art)
        assertEquals(listOf(1L), cards.last().players)
        assertFalse(cards.any { it.topic == StoryTopic.COMEBACK })
        assertFalse(cards.any { it.topic == StoryTopic.CLOSE_FINISH }) // 90 apart
        assertBilingual(cards)
        // The same game always tells the same story.
        assertEquals(cards, gameStory(gameHighlights(finished()), name))
    }

    @Test
    fun soloStory_reachedTheTarget() {
        val g = game(ids = listOf(1)).rounds(mapOf(1L to 90), mapOf(1L to 60), mapOf(1L to 50))
        assertTrue(g.isOver)
        val end = gameStory(gameHighlights(g), name).last()
        assertEquals("Ada reached 200 in 3 rounds.", end.line.en)
        assertEquals(listOf(1L), end.players)
        assertEquals("200 points", end.value?.en)
    }

    /** Ended early below the target: nothing was reached, so no crown and no confetti (nobody on the card). */
    @Test
    fun soloStory_endedEarly_saysSo() {
        val g = game(ids = listOf(1)).rounds(mapOf(1L to 50), mapOf(1L to 40)).scorePoints(1, 0, 1).endGame(2)
        assertTrue(g.isOver)
        val end = gameStory(gameHighlights(g), name).last()
        assertEquals(StoryArt.WINNER, end.art)
        assertEquals("Ended after 3 rounds", end.line.en)
        assertEquals("Beendet nach 3 Runden", end.line.de)
        assertEquals("90 points", end.value?.en)
        assertEquals(emptyList<Long>(), end.players)
    }

    @Test
    fun flip7Card_namesOnlyThePlayersWithThatMany() {
        val row = listOf(Card.N1, Card.N2, Card.N3, Card.N4, Card.N5, Card.N6, Card.N7).map(::ConfirmedCard)
        fun card(g: GameState) = gameStory(gameHighlights(g), name).first { it.topic == StoryTopic.FLIP7 }
        val both = game(ids = listOf(1, 2))
            .scoreCards(1, row, ResultSource.MANUAL, now = 1).scoreCards(2, row, ResultSource.MANUAL, now = 1).closeAndStartNext(1)
        assertEquals(listOf(1L, 2L), card(both).players)
        val ahead = card(both.scoreCards(1, row, ResultSource.MANUAL, now = 2).scorePoints(2, 5, now = 2).closeAndStartNext(2))
        assertEquals("2 Flip 7s", ahead.value?.en)
        assertEquals(listOf(1L), ahead.players)
    }

    @Test
    fun nightStory_endsWithTheChampion() {
        val s = computeStats(listOf(finished(id = 1), finished(id = 2, start = 2 * hour)), StatsFilter(period = StatsPeriod.LAST_NIGHT))
        val cards = statsStory(s, name)
        assertEquals("Game night", cards.first().kicker.en)
        assertEquals("Spieleabend", cards.first().kicker.de)
        assertEquals("2 games", cards.first().value?.en)
        assertEquals(StoryArt.WINNER, cards.last().art)
        assertEquals(listOf(1L), cards.last().players)
        assertBilingual(cards)
        assertNotNull(cards.first().at)
        assertNull(statsStory(computeStats(listOf(finished())), name).first().at)
    }

    private fun assertBilingual(cards: List<StoryCard>) {
        for (c in cards) for (t in listOfNotNull(c.kicker, c.line, c.value, c.detail)) {
            assertTrue(t.en.isNotBlank())
            assertTrue(t.de.isNotBlank())
        }
    }

    @Test
    fun tie_sharedWin_countsForBoth() {
        val g = game(ids = listOf(1, 2)).rounds(mapOf(1L to 200, 2L to 200))
        assertTrue(g.isOver)
        val s = computeStats(listOf(g))
        assertEquals(1, s.player(1)!!.wins)
        assertEquals(1, s.player(2)!!.wins)
        assertEquals(1, s.player(1)!!.headToHead.single().even)
        assertNull(s.records.closestFinish)
        assertEquals("Ada and Bo share the crown.", gameStory(gameHighlights(g), name).last().line.en)
    }

    @Test
    fun departedPlayer_countsRoundsButNotGames() {
        var g = game()
        g = g.scorePoints(1, 50, 1).scorePoints(2, 50, 1).scorePoints(3, 50, 1).closeAndStartNext(1)
        g = g.removePlayer(3, 1)
        g = g.scorePoints(1, 160, 1).scorePoints(2, 60, 1).closeAndStartNext(1)
        assertTrue(g.isOver)
        val s = computeStats(listOf(g))
        assertEquals(0, s.player(3)!!.games)
        assertEquals(1, s.player(3)!!.rounds)
        assertEquals(1, s.player(1)!!.games)
        assertEquals(1, s.player(1)!!.headToHead.size)
    }

    @Test
    fun adjustmentsCountInTotals() {
        var g = game(ids = listOf(1, 2)).scorePoints(1, 150, 1L).scorePoints(2, 100, 1L).closeAndStartNext(1L)
        g = g.adjustTotal(2, 120, "bonus", 2L).scorePoints(1, 40, 3L).scorePoints(2, 0, 3L).closeAndStartNext(3L)
        assertTrue(g.isOver)
        val s = computeStats(listOf(g))
        assertEquals(220, s.player(2)!!.highestTotal?.points)
        assertEquals(1, s.player(2)!!.wins)
    }

    // ---- Review fixes ------------------------------------------------------------------

    /** Ada is 70 behind Cleo after round 2 and wins 205 : 110. */
    private fun comebackGame(id: Long = 1, start: Long = 0) = game(id = id, start = start).rounds(
        r(10, 20, 30),
        r(10, 20, 60),
        r(90, 20, 20),
        r(95, 20, null),
    )

    @Test
    fun comeback_ignoresRoundOne_andNeedsAQuarterOfTheTarget() {
        val c = comebackGame().comeback()!!
        assertEquals(70, c.behind)
        assertEquals(2, c.round)
        assertEquals(50, comebackGame().comebackMin) // 200 / 4
        assertEquals(COMEBACK_MIN, game(target = 100).comebackMin)
        // 45 behind after round 2: enough for a target of 100, not for 200.
        val short = game(target = 200).rounds(r(10, 0, 30), r(10, 0, 35), r(100, 0, 0), r(90, 0, 0))
        assertTrue(short.isOver)
        assertNull(short.comeback())
        assertEquals(45, short.comeback(min = 40)?.behind)
    }

    @Test
    fun photoFinishCard_onlyForCloseGames() {
        val close = computeStats(listOf(game(ids = listOf(1, 2)).rounds(mapOf(1L to 200, 2L to 195))))
        assertTrue(statsStory(close, name).any { it.topic == StoryTopic.CLOSE_FINISH })
        val wide = computeStats(listOf(finished()))
        // Still a record on the Stats screen, but nothing "by a hair".
        assertEquals(90, wide.records.closestFinish?.margin)
        assertFalse(statsStory(wide, name).any { it.topic == StoryTopic.CLOSE_FINISH })
    }

    @Test
    fun luckyNumber_isRelativeToTheDeck_flip7Only() {
        fun rows(kind: GameKind): GameState {
            var g = game(ids = listOf(1), target = 5000, kind = kind)
            // Every row: 12 and 5; the first five also a 2.
            repeat(12) { i ->
                val row = listOfNotNull(Card.N12, Card.N5, Card.N2.takeIf { i < 5 })
                g = g.scoreCards(1, row.map(::ConfirmedCard), ResultSource.MANUAL, now = 1).closeAndStartNext(1)
            }
            return g
        }
        // 12: 12 of 12 copies, 5: 12 of 5, 2: 5 of 2 → the 2 is the luckiest for its two copies.
        assertEquals(CardCount(Card.N2, 5), computeStats(listOf(rows(GameKind.FLIP7))).records.luckyCard)
        assertNull(computeStats(listOf(rows(GameKind.VENGEANCE))).records.luckyCard)
        assertEquals(1, flip7Copies(0))
    }

    @Test
    fun bustStreakAndMostBusts_ofOnePlayer_areOneCard() {
        val g = game(target = 400).rounds(r(null, 20, 100), r(null, 20, 100), r(null, 20, 100), r(20, 20, 100))
        val cards = gameStory(gameHighlights(g), name)
        assertEquals(1, cards.count { it.tone == StoryTone.BUST })
        val bust = cards.first { it.topic == StoryTopic.BUSTS }
        assertEquals("3× BUST", bust.value?.en)
        assertEquals("3 in a row", bust.detail?.en)
        assertEquals(listOf(true, true, true, false), bust.marks)
        // All games: the magnet's streak is on the magnet's card.
        val many = game(target = 4000).rounds(*Array(12) { i -> r(if (i < 6) null else 20, 25, 10) })
        val story = statsStory(computeStats(listOf(many)), name)
        assertFalse(story.any { it.topic == StoryTopic.BUST_STREAK })
        assertEquals("Bust rate · 6 in a row", story.first { it.topic == StoryTopic.BUST_MAGNET }.detail?.en)
    }

    @Test
    fun noPlayerOnTwoCardsInARow_whenItCanBeHelped() {
        fun card(id: Long, vararg more: Long) =
            StoryCard(StoryTopic.BEST_ROUND, StoryArt.NUMBER, UiText.Raw("k$id"), UiText.Raw("l"), players = listOf(id, *more.toTypedArray()))
        val last = card(1)
        fun clash(order: List<StoryCard>) = (order + last).zipWithNext().count { (a, b) -> a.players.any { it in b.players } }
        val cards = listOf(card(1), card(1), card(2), card(3))
        val out = varied(cards, last)
        assertEquals(0, clash(out))
        assertEquals(cards.map { it.players }.toSet(), out.map { it.players }.toSet())
        assertEquals(4, out.size)
        // Nothing to fix: unchanged. Only one player: it can't be helped.
        assertEquals(listOf(card(2), card(3)), varied(listOf(card(2), card(3)), last))
        assertEquals(2, varied(listOf(card(1), card(1)), last).size)
        // A crowd doesn't clash.
        assertEquals(listOf(card(1, 2, 3), card(1)), varied(listOf(card(1, 2, 3), card(1)), null))
    }

    @Test
    fun noLeadChange_saysSo_insteadOfZero() {
        // Level after round 1, then Ada alone: no change, but not from the first round.
        val g = game(ids = listOf(1, 2)).rounds(mapOf(1L to 50, 2L to 50), mapOf(1L to 150, 2L to 20))
        val h = gameHighlights(g)
        assertEquals(0, h.leadChanges)
        assertNull(h.wireToWire)
        val race = gameStory(h, name).first { it.topic == StoryTopic.RACE }
        assertNull(race.value)
        assertEquals("The lead never changed hands.", race.line.en)
        assertEquals("Die Führung hat nie gewechselt.", race.line.de)
    }

    @Test
    fun rivals_areClosePairsThatMetOften() {
        fun duel(id: Long, a: Long, b: Long, aWins: Boolean) =
            game(ids = listOf(a, b), id = id, start = id * hour).rounds(mapOf(a to (if (aWins) 200 else 10), b to (if (aWins) 10 else 200)))
        // Ada–Bo 5:0 (lopsided), Ada–Cleo 2:2, Bo–Cleo 2:1.
        val games = List(5) { duel(1L + it, 1, 2, true) } + List(4) { duel(10L + it, 1, 3, it % 2 == 0) } + List(3) { duel(20L + it, 2, 3, it < 2) }
        val s = computeStats(games)
        val rivals = s.records.rivals!!
        assertEquals(setOf(1L, 3L), setOf(rivals.player, rivals.opponent))
        assertEquals(2, rivals.ahead)
        assertEquals("Ada and Cleo are dead even after 4 games.", statsStory(s, name).first { it.topic == StoryTopic.RIVALS }.line.en)
        // Without the even pair: 2:1 is close, 5:0 is not.
        assertEquals(setOf(2L, 3L), computeStats(games.filterNot { it.id in 10L..13L }).records.rivals!!.let { setOf(it.player, it.opponent) })
    }

    @Test
    fun tiedWins_everyoneCounts() {
        fun won(id: Long, by: Long, start: Long) = game(ids = listOf(1, 2), id = id, start = start).rounds(mapOf(1L to (if (by == 1L) 200 else 0), 2L to (if (by == 2L) 200 else 0)))
        val s = computeStats(listOf(won(1, 1, 0), won(2, 2, hour)))
        assertEquals(setOf(1L, 2L), s.records.mostWins.map { it.playerId }.toSet())
        val champion = statsStory(s, name).last()
        assertEquals(StoryTopic.WINNER, champion.topic)
        assertEquals(2, champion.players.size)
        assertEquals("1 win", champion.value?.en)
        assertTrue(champion.line.en.endsWith("share the top spot."))
    }

    @Test
    fun gameWithoutAWinner_doesNotCount() {
        val none = game().endGame(1)
        assertTrue(none.isOver)
        assertTrue(none.winners.isEmpty())
        assertFalse(none.isFinished)
        val s = computeStats(listOf(none))
        assertEquals(0, s.games)
        assertEquals(1, s.rounds)
        assertTrue(s.records.mostWins.isEmpty())
        // Its own Rewind says so.
        assertEquals("No winner this time.", gameStory(gameHighlights(none), name).last().line.en)
    }

    @Test
    fun mostCareful_isStrictlyBelowTheMagnet() {
        // Everybody busts in exactly 5 of 10 rounds: no careful one.
        val even = game(target = 4000).rounds(*Array(10) { i -> r(if (i < 5) null else 20, if (i % 2 == 0) null else 20, if (i >= 5) null else 20) })
        val rec = computeStats(listOf(even)).records
        assertNotNull(rec.bustMagnet)
        assertNull(rec.careful)
    }

    @Test
    fun lastNight_ofAGameKind_isThatKindsNight() {
        val flip = finished(id = 1, start = 0)
        val veng = game(id = 2, start = 30 * hour, kind = GameKind.VENGEANCE).rounds(r(40, 30, 20))
        val s = computeStats(listOf(flip, veng), StatsFilter(GameKind.FLIP7, StatsPeriod.LAST_NIGHT))
        assertEquals(listOf(1L), s.gameIds)
        assertEquals(0L, s.lastNight?.start)
        assertEquals(0L, statsStory(s, name).first().at)
        // Any kind: the newest one; two nights in all.
        assertEquals(30 * hour, computeStats(listOf(flip, veng)).lastNight?.start)
        assertEquals(2, s.nights.size)
    }

    @Test
    fun templates_dependOnSeedAndCard() {
        val ids = intArrayOf(1, 2, 3)
        // All are used, and one story's cards don't all pick the same place.
        assertEquals(setOf(1, 2, 3), (0L..50L).map { pick(it, 1, *ids) }.toSet())
        assertTrue((0L..50L).count { pick(it, 1, *ids) == pick(it, 2, *ids) } in 5..35)
        assertEquals(pick(7, 3, *ids), pick(7, 3, *ids))
    }

    @Test
    fun highlights_atMostThree_inStoryOrder() {
        val cards = gameStory(gameHighlights(comebackGame()), name)
        val top = topHighlights(cards)
        assertTrue(top.size <= MAX_HIGHLIGHTS)
        assertTrue(top.any { it.topic == StoryTopic.COMEBACK })
        assertEquals(cards.filter { it in top }, top)
    }

    @Test
    fun allTimeStory_hasAtMostTenCards() {
        // A long history with everything in it.
        val games = List(14) { i ->
            val at = i * hour
            if (i % 2 == 0) comebackGame(id = i + 1L, start = at) else game(id = i + 1L, start = at).rounds(r(60, null, 30), r(60, null, 100), r(60, null, 73))
        }
        val cards = statsStory(computeStats(games), name)
        assertTrue("${cards.size} cards", cards.size <= MAX_STATS_CARDS)
        assertEquals(StoryTopic.INTRO, cards.first().topic)
        assertEquals(StoryTopic.WINNER, cards.last().topic)
        assertBilingual(cards)
    }

    @Test
    fun brutal_movedBonusCountsInStats() {
        var g = GameState.newGame(
            listOf(1L, 2L).map { Player(it, name(it)) }, target = 400, id = 1, kind = GameKind.VENGEANCE,
            brutal = net.moesli.scan7.game.BrutalOptions(negativePoints = true, stealBonus = true),
        )
        val flip7 = listOf(Card.N1, Card.N2, Card.N3, Card.N4, Card.N5, Card.N6, Card.N7).map(::ConfirmedCard)
        g = g.scoreCards(1, flip7, ResultSource.MANUAL, now = 1, bonusTarget = 2).scorePoints(2, 10, 1).closeAndStartNext(1)
        val s = computeStats(listOf(g))
        // 28 without the +15 it gave away; Bo's 10 − 15.
        assertEquals(28, s.player(1)!!.bestRound?.points)
        assertEquals(-5, s.player(2)!!.points)
        assertEquals(1, s.flip7s)
    }
}
