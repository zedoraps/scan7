package net.moesli.scan7.stats

import net.moesli.scan7.R
import net.moesli.scan7.game.BrutalOptions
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home's banner facts (docs/dev/STATS.md "Home banner"): every fact's minimum, the choice, the order, the sentences. */
class BannerFactsTest {
    private val names = listOf("Ada", "Bo", "Cleo", "Dan", "Eva", "Finn", "Gus", "Hana", "Ivo", "Jana")
    private val name: (Long) -> String = { names[it.toInt() - 1] }
    private val hour = 3_600_000L
    private val day = 24 * hour

    private fun game(id: Long, ids: List<Long>, start: Long, target: Int, kind: GameKind) = GameState.newGame(
        ids.map { Player(it, name(it)) },
        target = target,
        startedAt = start,
        id = id,
        kind = kind,
        onTie = TieRule.SHARED_WIN,
    )

    private fun GameState.rounds(rounds: List<Map<Long, Int?>>): GameState {
        var s = this
        for ((i, pts) in rounds.withIndex()) {
            if (s.isOver) break
            val now = startedAt + (i + 1) * 60_000L
            for ((p, v) in pts) s = if (v == null) s.bust(p, now) else s.scorePoints(p, v, now)
            s = s.closeAndStartNext(now)
        }
        return s
    }

    /** Game [id] (a day after the one before it) with [rounds]; it ends when somebody reaches [target]. */
    private fun played(id: Long, vararg rounds: Map<Long, Int?>, target: Int = 200, kind: GameKind = GameKind.FLIP7, start: Long = id * day) =
        game(id, rounds[0].keys.toList(), start, target, kind).rounds(rounds.toList())

    /** A one-round game: [winner] 60, everyone else 10. */
    private fun won(id: Long, winner: Long, ids: List<Long> = listOf(1, 2), start: Long = id * day) =
        played(id, ids.associateWith { if (it == winner) 60 else 10 }, target = 50, start = start)

    /** An abandoned game with [rounds] (its rounds count, no winner). */
    private fun abandoned(id: Long, rounds: List<Map<Long, Int?>>) =
        game(id, rounds[0].keys.toList(), id * day, 10_000, GameKind.FLIP7).rounds(rounds).abandon(id * day + 2 * hour)

    private fun facts(games: List<GameState>, hidden: List<GameState> = emptyList(), eligible: (Long) -> Boolean = { true }) =
        bannerCandidates(games, seed = 7, hidden = hidden, eligible = eligible, name = name)

    private fun List<BannerFact>.of(kind: FactKind): BannerFact? = firstOrNull { it.kind == kind }

    private fun fact(kind: FactKind, vararg games: GameState) = facts(games.toList()).of(kind)

    // ---- Minimums -------------------------------------------------------------------------

    @Test
    fun noGames_noFacts() {
        assertEquals(emptyList<BannerFact>(), facts(emptyList()))
        // A game without a closed round is none.
        assertEquals(emptyList<BannerFact>(), facts(listOf(game(1, listOf(1, 2), 0, 200, GameKind.FLIP7).abandon(5))))
    }

    @Test
    fun afterOneGame_onlyTheLastNight() {
        val one = played(1, mapOf(1L to 60, 2L to 10, 3L to null), mapOf(1L to 60, 2L to 30, 3L to null), mapOf(1L to 90, 2L to 3, 3L to 1))
        assertTrue(one.isOver)
        assertEquals(listOf(FactKind.LAST_NIGHT), facts(listOf(one)).map { it.kind })
    }

    @Test
    fun hotStreak_fiveRoundsUpToNow_overGames() {
        fun rounds(n: Int) = List(n) { mapOf<Long, Int?>(1L to 20, 2L to null) }
        assertNull(facts(listOf(abandoned(1, rounds(4)))).of(FactKind.HOT_STREAK))
        val two = facts(listOf(abandoned(1, rounds(3)), abandoned(2, rounds(2)))).of(FactKind.HOT_STREAK)!!
        assertEquals(listOf(1L), two.players)
        assertEquals("5", two.value?.en)
        // The last bust ends it, however long it was before.
        assertNull(facts(listOf(abandoned(1, rounds(9) + mapOf<Long, Int?>(1L to null, 2L to null)))).of(FactKind.HOT_STREAK))
        // "Now": five newer games without that player and it isn't told any more.
        val later = (2L..6L).map { abandoned(it, listOf(mapOf<Long, Int?>(3L to null, 4L to null))) }
        assertNull(facts(listOf(abandoned(1, rounds(6))) + later).of(FactKind.HOT_STREAK))
        assertNotNull(facts(listOf(abandoned(1, rounds(6))) + later.drop(1)).of(FactKind.HOT_STREAK))
    }

    @Test
    fun winStreak_twoInARow_fromThreeGames() {
        assertNull(fact(FactKind.WIN_STREAK, won(1, 1), won(2, 1)))
        val f = fact(FactKind.WIN_STREAK, won(1, 2), won(2, 1), won(3, 1))!!
        assertEquals(listOf(1L), f.players)
        assertEquals("2", f.value?.en)
        assertNull(fact(FactKind.WIN_STREAK, won(1, 1), won(2, 1), won(3, 2)))
        // A game without that player doesn't break it; a shared win counts.
        assertEquals("3", fact(FactKind.WIN_STREAK, won(1, 1), won(2, 1), won(3, 3, listOf(3, 4)), won(4, 1))?.value?.en)
        val shared = played(3, mapOf(1L to 60, 2L to 60), target = 50)
        assertTrue(facts(listOf(won(1, 2), won(2, 1), shared)).any { it.kind == FactKind.WIN_STREAK && it.players == listOf(1L) })
    }

    @Test
    fun highScorer_lastRounds_clearlyAhead() {
        fun form(n: Int, a: Int, b: Int) = abandoned(1, List(n) { mapOf<Long, Int?>(1L to a, 2L to b) })
        assertNull(fact(FactKind.HIGH_SCORER, form(9, 30, 20)))
        val f = fact(FactKind.HIGH_SCORER, form(10, 30, 20))!!
        assertEquals(listOf(1L), f.players)
        assertEquals("30", f.value?.en)
        assertNull(fact(FactKind.HIGH_SCORER, form(10, 20, 20)))
        // Three points ahead, or ten percent.
        assertNull(fact(FactKind.HIGH_SCORER, form(10, 42, 40)))
        assertNotNull(fact(FactKind.HIGH_SCORER, form(10, 43, 40)))
        assertNotNull(fact(FactKind.HIGH_SCORER, form(10, 22, 20)))
        // "1 points" isn't much of a score.
        assertNull(fact(FactKind.HIGH_SCORER, form(10, 1, 0)))
        assertNotNull(fact(FactKind.HIGH_SCORER, form(10, 2, 1)))
        // Only the last 20 rounds: the old big ones are gone.
        val old = abandoned(1, List(20) { mapOf<Long, Int?>(1L to 90, 2L to 10) })
        val now = abandoned(2, List(20) { mapOf<Long, Int?>(1L to 10, 2L to 25) })
        assertEquals(listOf(2L), fact(FactKind.HIGH_SCORER, old, now)?.players)
        // Nobody to compare with.
        assertNull(fact(FactKind.HIGH_SCORER, abandoned(1, List(10) { mapOf<Long, Int?>(1L to 30) })))
    }

    /** Brutal mode with negative points: an average below zero is nothing to watch out for, a round below two no record. */
    @Test
    fun brutal_negativeAverages_tellNothing() {
        var s = GameState.newGame(
            listOf(Player(1, "Ada"), Player(2, "Bo")),
            target = 10_000,
            startedAt = day,
            id = 1,
            kind = GameKind.VENGEANCE,
            brutal = BrutalOptions(negativePoints = true, bustMinus = true, stealBonus = false),
        )
        repeat(22) { i ->
            val now = day + (i + 1) * 60_000L
            s = s.scorePoints(1, -2, now).scorePoints(2, -20, now).closeAndStartNext(now)
        }
        val g = s.abandon(day + 2 * hour)
        assertEquals(-2.0, computeStats(listOf(g)).player(1)!!.pointsPerRound!!, 0.001)
        assertNull(fact(FactKind.HIGH_SCORER, g))
        assertNull(fact(FactKind.BIG_ROUND, g))
    }

    /** [n] rounds; 1 busts in the first [a], 2 in the first [b]. */
    private fun busts(n: Int, a: Int, b: Int) =
        abandoned(1, List(n) { i -> mapOf(1L to (if (i < a) null else 20), 2L to (if (i < b) null else 20)) })

    @Test
    fun gambler_from30Percent_ofTenRounds() {
        assertNull(fact(FactKind.GAMBLER, busts(9, 5, 1)))
        assertNull(fact(FactKind.GAMBLER, busts(20, 5, 1))) // 25 %
        val f = fact(FactKind.GAMBLER, busts(10, 3, 1))!!
        assertEquals(listOf(1L), f.players)
        assertEquals("30 % BUST", f.value?.en)
        assertEquals("30 % RAUS", f.value?.de)
        assertTrue(f.bust)
        // The careful one's is praise.
        assertFalse(fact(FactKind.CAREFUL, busts(10, 3, 1))!!.bust)
        // A tie names nobody.
        assertNull(fact(FactKind.GAMBLER, busts(10, 4, 4)))
    }

    @Test
    fun careful_clearlyBelowTheMagnet() {
        assertEquals(listOf(2L), fact(FactKind.CAREFUL, busts(10, 3, 1))?.players)
        assertEquals(listOf(2L), fact(FactKind.CAREFUL, busts(10, 3, 2))?.players)
        assertNull(fact(FactKind.CAREFUL, busts(20, 3, 2))) // 15 % vs. 10 %
        assertNull(fact(FactKind.CAREFUL, busts(9, 3, 1)))
    }

    /** Ada wins although 60 behind after round 2. */
    private fun comebackGame(id: Long) =
        played(id, mapOf(1L to 0, 2L to 30), mapOf(1L to 0, 2L to 30), mapOf(1L to 200, 2L to 10))

    @Test
    fun comeback_recentFirst_threeGames() {
        assertNull(fact(FactKind.COMEBACK, won(1, 1), comebackGame(2)))
        val f = fact(FactKind.COMEBACK, won(1, 1), won(2, 1), comebackGame(3))!!
        assertTrue(f.recent)
        assertEquals("−60", f.value?.en)
        val old = facts(listOf(comebackGame(1)) + (2L..6L).map { won(it, 2) }).of(FactKind.COMEBACK)!!
        assertFalse(old.recent)
    }

    @Test
    fun champion_aloneWithTwoWinsOfTheNight() {
        val night = 10 * day
        fun n(id: Long, winner: Long) = won(id, winner, start = night + id * 600_000)
        assertNull(fact(FactKind.CHAMPION, n(1, 1)))
        assertEquals(listOf(1L), fact(FactKind.CHAMPION, n(1, 1), n(2, 1), n(3, 2))?.players)
        assertNull(fact(FactKind.CHAMPION, n(1, 1), n(2, 1), n(3, 2), n(4, 2)))
        // Last night only.
        assertNull(fact(FactKind.CHAMPION, n(1, 1), n(2, 1), won(30, 2, start = night + 2 * day)))
    }

    @Test
    fun rivals_threeGames_close() {
        assertNull(fact(FactKind.RIVALS, won(1, 1), won(2, 2)))
        val f = fact(FactKind.RIVALS, won(1, 1), won(2, 2), won(3, 1))!!
        assertEquals(listOf(1L, 2L), f.players)
        assertEquals("2–1", f.value?.en)
        assertNull(fact(FactKind.RIVALS, won(1, 1), won(2, 1), won(3, 1)))
    }

    @Test
    fun rivals_neckAndNeckOnlyOneGameApart() {
        fun lines(games: List<GameState>) = (0L..60L).mapNotNull { bannerCandidates(games, it, name = name).of(FactKind.RIVALS)?.line?.en }.toSet()
        val close = lines(listOf(won(1, 1), won(2, 2), won(3, 1)))
        assertEquals(3, close.size)
        assertTrue(close.any { it.startsWith("Neck and neck") })
        // 4 : 2 is a rivalry, but not neck and neck.
        val apart = lines((1L..4L).map { won(it, 1) } + (5L..6L).map { won(it, 2) })
        assertEquals(2, apart.size)
        assertTrue(apart.none { it.startsWith("Neck and neck") })
    }

    @Test
    fun bigRound_twentyRounds_nobodyElse() {
        fun g(n: Int, best: Int, other: Int) = abandoned(1, List(n) { i -> mapOf<Long, Int?>(1L to (if (i == 0) best else 10), 2L to (if (i == 1) other else 10)) })
        assertNull(fact(FactKind.BIG_ROUND, g(19, 70, 20)))
        val f = fact(FactKind.BIG_ROUND, g(20, 70, 20))!!
        assertEquals("70", f.value?.en)
        assertEquals(listOf(1L), f.players)
        assertTrue(f.recent)
        assertNull(fact(FactKind.BIG_ROUND, g(20, 70, 70)))
        assertFalse(facts(listOf(g(20, 70, 20)) + (2L..6L).map { won(it, 2) }).of(FactKind.BIG_ROUND)!!.recent)
    }

    @Test
    fun catchUp_andTiedTop() {
        assertNull(fact(FactKind.CATCH_UP, won(1, 1), won(2, 2)))
        val f = fact(FactKind.CATCH_UP, won(1, 1), won(2, 2), won(3, 1))!!
        assertEquals(listOf(2L, 1L), f.players)
        val tied = facts(listOf(won(1, 1), won(2, 2), won(3, 1), won(4, 2)))
        assertNull(tied.of(FactKind.CATCH_UP))
        assertEquals(setOf(1L, 2L), tied.of(FactKind.TIED_TOP)?.players?.toSet())
        // 2 : 0 is not on the verge, three tied are no duel.
        assertNull(fact(FactKind.CATCH_UP, won(1, 1), won(2, 1), won(3, 3, listOf(3, 4))).takeIf { it?.players?.first() == 2L })
        val three = listOf(1L, 2L, 3L).flatMap { w -> listOf(won(w, w, listOf(1, 2, 3)), won(w + 3, w, listOf(1, 2, 3))) }
        assertNull(facts(three).of(FactKind.TIED_TOP))
    }

    @Test
    fun milestones() {
        assertEquals(5, milestoneAhead(4, 1, first = 5))
        assertNull(milestoneAhead(3, 1, first = 5))
        assertNull(milestoneAhead(5, 1, first = 5))
        assertEquals(25, milestoneAhead(22, 3, first = 25))
        assertNull(milestoneAhead(21, 3, first = 25))
        assertNull(milestoneAhead(4, 3, first = 25))
        assertEquals(100, milestoneAhead(99, 3, first = 25))
        assertEquals(150, milestoneAhead(147, 3, first = 25))
        assertEquals(1_000, milestoneAhead(999, 1, first = 10))

        val four = facts((1L..4L).map { won(it, 1) })
        assertEquals(listOf(1L), four.of(FactKind.MILESTONE_WINS)?.players)
        assertNull(facts((1L..3L).map { won(it, 1) }).of(FactKind.MILESTONE_WINS))
        val nine = facts((1L..9L).map { won(it, 1) }).filter { it.kind == FactKind.MILESTONE_GAMES }
        assertEquals(listOf(listOf(1L), listOf(2L)), nine.map { it.players })
        assertEquals("10", nine[0].value?.en)
        val busts = facts(listOf(busts(30, 23, 5))).of(FactKind.MILESTONE_BUSTS)!!
        assertEquals("23× BUST", busts.value?.en)
        assertTrue(busts.bust)
    }

    @Test
    fun milestoneReached_onTheLastNight() {
        assertEquals(5, milestoneReached(4, 5, first = 5))
        assertEquals(5, milestoneReached(3, 7, first = 5))
        assertNull(milestoneReached(5, 6, first = 5))
        assertNull(milestoneReached(0, 4, first = 5))
        assertEquals(25, milestoneReached(8, 26, first = 5))
        assertEquals(150, milestoneReached(149, 150, first = 10))

        val five = facts((1L..5L).map { won(it, 1) }).of(FactKind.WINS_REACHED)!!
        assertEquals(listOf(1L), five.players)
        assertEquals("5", five.value?.en)
        assertNull(facts((1L..4L).map { won(it, 1) }).of(FactKind.WINS_REACHED))
        // The night after next it is old news.
        assertNull(facts((1L..6L).map { won(it, 1) }).of(FactKind.WINS_REACHED))
        // Passed on the same night: only what is still true.
        val past = (1L..4L).map { won(it, 1) } + listOf(won(5, 1, start = 10 * day), won(6, 1, start = 10 * day + hour))
        val lines = (0L..30L).mapNotNull { bannerCandidates(past, it, name = name).of(FactKind.WINS_REACHED)?.line?.en }.toSet()
        assertEquals(setOf("Win number 5 is in the books. Well played, Ada!"), lines)
        val ten = facts((1L..10L).map { won(it, 1) }).filter { it.kind == FactKind.GAMES_REACHED }
        assertEquals(listOf(listOf(1L), listOf(2L)), ten.map { it.players }.sortedBy { it[0] })
    }

    @Test
    fun hotStreak_notWhilePlaying() {
        val games = listOf(abandoned(1, List(6) { mapOf<Long, Int?>(1L to 20, 2L to null) }))
        assertNotNull(bannerCandidates(games, 7, name = name).of(FactKind.HOT_STREAK))
        assertNotNull(bannerCandidates(games, 7, playing = setOf(2L), name = name).of(FactKind.HOT_STREAK))
        assertNull(bannerCandidates(games, 7, playing = setOf(1L), name = name).of(FactKind.HOT_STREAK))
    }

    @Test
    fun drySpell_twiceTheTable() {
        // Five at the table: ten games.
        val ids = (1L..5L).toList()
        val games = listOf(won(1, 2, ids)) + (2L..11L).map { won(it, if (it % 2 == 0L) 1 else 3, ids) }
        assertEquals(listOf(listOf(2L)), facts(games).filter { it.kind == FactKind.DRY_SPELL }.map { it.players })
        assertNull(facts(games.dropLast(1)).of(FactKind.DRY_SPELL))
    }

    @Test
    fun drySpell_onlySomebodyWhoHasWon() {
        val games = listOf(won(1, 2)) + (2L..7L).map { won(it, 1, listOf(1, 2, 3)) }
        val f = facts(games).filter { it.kind == FactKind.DRY_SPELL }
        // Bo: six games since the win, at tables of fewer than three on average. Cleo never won: left in peace.
        assertEquals(listOf(listOf(2L)), f.map { it.players })
        assertNull(facts(games.dropLast(1)).of(FactKind.DRY_SPELL))
    }

    @Test
    fun newcomer_atATableThatPlayedBefore() {
        val before = (1L..3L).map { won(it, 1) }
        val f = facts(before + won(4, 1, listOf(1, 2, 3))).filter { it.kind == FactKind.NEWCOMER }
        assertEquals(listOf(listOf(3L)), f.map { it.players })
        // Two games before are too few to call anybody new.
        assertNull(facts(before.drop(1) + won(4, 1, listOf(1, 2, 3))).of(FactKind.NEWCOMER))
        // Not any more after three games of their own.
        assertNull(facts(before + (4L..6L).map { won(it, 1, listOf(1, 2, 3)) }).of(FactKind.NEWCOMER))
        // A new group of its own has no newcomers.
        assertNull(facts(before + won(4, 3, listOf(3, 4))).of(FactKind.NEWCOMER))
        // Known from before a statistics reset.
        assertNull(facts(before + won(5, 1, listOf(1, 2, 3)), hidden = listOf(won(0, 3, listOf(1, 3)))).of(FactKind.NEWCOMER))
    }

    @Test
    fun flip7Collector_fromThree_alone() {
        val row = listOf(Card.N1, Card.N2, Card.N3, Card.N4, Card.N5, Card.N6, Card.N7).map { ConfirmedCard(it) }
        fun g(a: Int, b: Int): GameState {
            var s = game(1, listOf(1, 2), day, 10_000, GameKind.FLIP7)
            repeat(4) { i ->
                val now = day + (i + 1) * 60_000L
                for ((p, n) in listOf(1L to a, 2L to b)) s = if (i < n) s.scoreCards(p, row, ResultSource.MANUAL, now = now) else s.scorePoints(p, 5, now)
                s = s.closeAndStartNext(now)
            }
            return s.abandon(day + hour)
        }
        assertNull(fact(FactKind.FLIP7S, g(2, 0)))
        assertEquals("3", fact(FactKind.FLIP7S, g(3, 1))?.value?.en)
        assertNull(fact(FactKind.FLIP7S, g(3, 3)))
    }

    @Test
    fun minimalist_skyjoOnly() {
        fun skyjo(n: Int, a: Int, b: Int) = game(1, listOf(1, 2), day, 10_000, GameKind.SKYJO)
            .rounds(List(n) { mapOf<Long, Int?>(1L to a, 2L to b) }).abandon(day + hour)
        assertNull(fact(FactKind.MINIMALIST, skyjo(9, 5, 20)))
        val f = fact(FactKind.MINIMALIST, skyjo(10, 5, 20))!!
        assertEquals(listOf(1L), f.players)
        assertEquals("5", f.value?.en)
        assertNull(fact(FactKind.MINIMALIST, skyjo(10, 5, 5)))
        assertNotNull(fact(FactKind.MINIMALIST, skyjo(10, 5, 6)))
        // Never "about 1 points a round".
        val lines = (0L..40L).mapNotNull { bannerCandidates(listOf(skyjo(10, 1, 9)), it, name = name).of(FactKind.MINIMALIST)?.line?.en }.toSet()
        assertEquals(setOf("Nobody collects fewer points than Ada.", "Small numbers, big plans: Ada."), lines)
        assertNull(fact(FactKind.MINIMALIST, abandoned(1, List(12) { mapOf<Long, Int?>(1L to 5, 2L to 20) })))
        // No busts, big rounds or high scorers in Skyjo.
        val kinds = facts(listOf(skyjo(25, 5, 20))).map { it.kind }
        assertFalse(kinds.any { it in setOf(FactKind.BIG_ROUND, FactKind.HIGH_SCORER, FactKind.GAMBLER, FactKind.CAREFUL, FactKind.HOT_STREAK) })
    }

    @Test
    fun regulars_onlyPlayersWithoutAnyOtherFact() {
        val games = (1L..6L).map { played(it, mapOf(1L to 60, 2L to null, 3L to if (it % 2 == 1L) 10 else null), target = 50) }
        val f = facts(games.take(5))
        // Ada has a winning streak; Bo and Cleo nothing else.
        assertEquals(listOf(listOf(2L), listOf(3L)), f.filter { it.kind == FactKind.REGULAR }.map { it.players })
        assertNull(facts(games.take(4)).of(FactKind.REGULAR))
        // Not somebody who hasn't come for five games.
        val later = (7L..11L).map { played(it, mapOf(1L to 60, 2L to 20), target = 50) }
        assertEquals(emptyList<BannerFact>(), facts(games + later).filter { it.kind == FactKind.REGULAR && it.players == listOf(3L) })
    }

    @Test
    fun deletedPlayersAreNotTalkedAbout() {
        val games = listOf(won(1, 2), won(2, 1), won(3, 1))
        assertTrue(facts(games).any { 1L in it.players })
        assertFalse(facts(games, eligible = { it != 1L }).any { 1L in it.players })
    }

    // ---- Choice and order -----------------------------------------------------------------

    /** 10 players, three nights, random but always the same. */
    private val many: List<GameState> = run {
        val random = java.util.Random(5)
        (1L..24L).map { id ->
            val ids = (1L..10L).shuffled(random).take(5)
            val rounds = List(6) { ids.associateWith { if (random.nextInt(100) < 25 + 2 * it.toInt()) null else 10 + random.nextInt(50) } }
            played(id, *rounds.toTypedArray(), target = 90, start = (id / 8) * 10 * day + id * hour)
        }
    }

    private fun deck(seed: Long) = bannerDeck(bannerCandidates(many, seed, name = name), seed)

    @Test
    fun deck_atMostEight_everyKindOnce_nobodyMoreThanTwice() {
        for (seed in 0L..200L) {
            val d = deck(seed)
            assertTrue(d.size in 2..MAX_BANNER_FACTS)
            assertEquals(d.size, d.map { it.kind }.toSet().size)
            assertTrue(d.any { it.kind == FactKind.LAST_NIGHT })
            assertTrue(d.flatMap { it.players }.groupingBy { it }.eachCount().values.all { it <= MAX_FACTS_PER_PLAYER })
            assertTrue(d.all { it.players.size <= 2 })
        }
    }

    @Test
    fun deck_everybodyGetsAChance() {
        val lately = many.takeLast(BANNER_RECENT_GAMES).flatMap { it.everyoneIds }.toSet()
        val regulars = computeStats(many).players.filter { it.games >= REGULAR_MIN_GAMES && it.playerId in lately }.map { it.playerId }.toSet()
        assertTrue(regulars.size >= 8)
        val shown = (0L..100L).flatMap { deck(it) }.flatMap { it.players }.groupingBy { it }.eachCount()
        assertTrue(shown.keys.containsAll(regulars))
        // And not just once in a blue moon.
        assertTrue(shown.toString(), regulars.all { shown.getValue(it) >= 10 })
    }

    @Test
    fun deck_variesWithTheSeed_andOnlyWithIt() {
        assertEquals(deck(3), deck(3))
        assertTrue((0L..20L).map { s -> deck(s).map { it.kind } }.toSet().size > 10)
        // Every visit starts with the last night; what comes next varies.
        assertTrue((0L..20L).all { deck(it).first().kind == FactKind.LAST_NIGHT })
        assertTrue((0L..20L).map { deck(it)[1].kind }.toSet().size > 2)
        assertNotEquals(bannerSeed(1, 20_000), bannerSeed(1, 20_001))
        assertNotEquals(bannerSeed(1, 20_000), bannerSeed(2, 20_000))
    }

    private fun f(kind: FactKind, vararg players: Long, recent: Boolean = true) =
        BannerFact(kind, players.toList(), UiText.Raw(""), UiText.Raw(""), recent = recent)

    @Test
    fun deck_playersWithoutAFactFirst_thenRecentOnes() {
        val night = BannerFact(FactKind.LAST_NIGHT, emptyList(), UiText.Raw(""), null, recent = true)
        // Nine facts of Ada's (recent) and an eternal one of Bo's: Bo's is in, Ada has two.
        val ada = listOf(
            FactKind.HOT_STREAK, FactKind.WIN_STREAK, FactKind.HIGH_SCORER, FactKind.CAREFUL, FactKind.COMEBACK,
            FactKind.BIG_ROUND, FactKind.CATCH_UP, FactKind.DRY_SPELL, FactKind.FLIP7S,
        ).map { f(it, 1) }
        val d = bannerDeck(ada + f(FactKind.GAMBLER, 2, recent = false) + night, 1)
        assertEquals(4, d.size)
        assertEquals(1, d.count { 2L in it.players })
        assertEquals(2, d.count { 1L in it.players })
        // Of two facts of a player, a recent one is kept.
        val one = bannerDeck(listOf(night, f(FactKind.CAREFUL, 1, recent = false), f(FactKind.HOT_STREAK, 1), f(FactKind.GAMBLER, 1, recent = false), f(FactKind.COMEBACK, 1)), 9)
        assertEquals(setOf(FactKind.LAST_NIGHT, FactKind.HOT_STREAK, FactKind.COMEBACK), one.map { it.kind }.toSet())
    }

    @Test
    fun deck_oneBustTeaseAndOneWinLatelyPerPlayer() {
        for (seed in 0L..40L) {
            val d = bannerDeck(listOf(f(FactKind.GAMBLER, 1), f(FactKind.MILESTONE_BUSTS, 1), f(FactKind.CAREFUL, 1, recent = false)), seed)
            // One tease; the praise for being careful may stand next to it.
            assertEquals(1, d.count { it.kind == FactKind.GAMBLER || it.kind == FactKind.MILESTONE_BUSTS })
            assertTrue(d.any { it.kind == FactKind.CAREFUL })
            // Another player may be teased too.
            assertEquals(2, bannerDeck(listOf(f(FactKind.GAMBLER, 1), f(FactKind.MILESTONE_BUSTS, 2)), seed).size)
            val wins = bannerDeck(listOf(f(FactKind.CHAMPION, 1), f(FactKind.WIN_STREAK, 1), f(FactKind.WINS_REACHED, 1)), seed)
            assertEquals(1, wins.size)
        }
        // In real decks as well.
        val teases = setOf(FactKind.GAMBLER, FactKind.MILESTONE_BUSTS)
        for (seed in 0L..100L) {
            val teased = deck(seed).filter { it.kind in teases }.flatMap { it.players }
            assertEquals(teased.size, teased.toSet().size)
        }
    }

    @Test
    fun deck_nobodyTwiceInARow() {
        val night = BannerFact(FactKind.LAST_NIGHT, emptyList(), UiText.Raw(""), null, recent = true)
        val facts = listOf(
            f(FactKind.HOT_STREAK, 1), f(FactKind.COMEBACK, 1), f(FactKind.CAREFUL, 2, recent = false), f(FactKind.GAMBLER, 3, recent = false), night,
        )
        for (seed in 0L..50L) {
            val d = bannerDeck(facts, seed)
            d.indices.forEach { i -> assertTrue(d[i].players.none { it in d[(i + 1) % d.size].players }) }
        }
    }

    // ---- Sentences ------------------------------------------------------------------------

    private val sentenceIds: List<Int> = R.string::class.java.fields
        .filter { Regex("banner_.*_[123]").matches(it.name) }
        .map { it.getInt(null) }

    /** Placeholder samples: names longer than usual, counts as the facts have them. */
    @Test
    fun sentences_threePerFact_namesAndNoPronouns() {
        assertEquals((FactKind.entries.size - 1) * 3, sentenceIds.size)
        val pronouns = Regex("\\b(he|she|his|her|him|er|sie|sein|seine|ihr|ihre)\\b", RegexOption.IGNORE_CASE)
        for (field in R.string::class.java.fields.filter { Regex("banner_.*_[123]").matches(it.name) }) {
            val two = listOf("rivals", "catch_up", "tied").any { field.name.startsWith("banner_$it") }
            val points = listOf("high_scorer", "comeback", "big_round", "minimalist").any { field.name.startsWith("banner_$it") }
            val args: List<Any> = when {
                two -> listOf("Mia", "Ben", 4)
                points -> listOf("Mia", "42")
                else -> listOf("Mia", 12)
            }
            val text = UiText.Res(field.getInt(null), args)
            for (s in listOf(text.en, text.de)) {
                assertTrue("${field.name}: $s", s.contains("Mia") && !s.contains('%'))
                if (two) assertTrue("${field.name}: $s", s.contains("Ben"))
                assertTrue("${field.name}: $s ends like a sentence", s.last() in ".!?")
                // Two lines on a 360 dp phone with a short name (31 characters a line).
                assertTrue("${field.name}: $s", lines(s, 31) <= 2)
            }
            // "Sie" / "er" for a player would guess a gender ("Wer will sie haben?" is the crown).
            if (!field.name.startsWith("banner_champion")) {
                assertNull("${field.name}: ${text.de}", pronouns.find(text.de))
                assertNull("${field.name}: ${text.en}", pronouns.find(text.en))
            }
        }
    }

    private fun lines(text: String, width: Int): Int {
        var lines = 1
        var used = 0
        for (word in text.split(' ')) {
            if (used > 0 && used + 1 + word.length > width) {
                lines++
                used = word.length
            } else {
                used += word.length + if (used > 0) 1 else 0
            }
        }
        return lines
    }

    @Test
    fun sentences_vary() {
        val lines = (0L..60L).mapNotNull { seed -> bannerCandidates(listOf(won(1, 2), won(2, 1), won(3, 1)), seed, name = name).of(FactKind.WIN_STREAK)?.line?.en }
        assertEquals(3, lines.toSet().size)
        assertTrue("2 wins in a row. Someone stop Ada!" in lines)
    }

    /** Never what Home's rows say ("Ada won"): TalkBack and the flow tests tell them apart by it. */
    @Test
    fun sentences_dontSoundLikeTheHistory() {
        for (id in sentenceIds) {
            val s = runCatching { UiText.Res(id, listOf("Ada", "Bo", 4)).en }.getOrElse { UiText.Res(id, listOf("Ada", 4)).en }
            assertFalse(s, s.contains("Ada won") || s.contains("Ada led"))
        }
    }
}
