package net.moesli.scan7.game

import net.moesli.scan7.scoring.Card
import net.moesli.scan7.scoring.Card.MINUS_10
import net.moesli.scan7.scoring.Card.MINUS_2
import net.moesli.scan7.scoring.Card.MINUS_4
import net.moesli.scan7.scoring.Card.MINUS_6
import net.moesli.scan7.scoring.Card.N1
import net.moesli.scan7.scoring.Card.N13
import net.moesli.scan7.scoring.Card.N2
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.scoring.Card.N4
import net.moesli.scan7.scoring.Card.N5
import net.moesli.scan7.scoring.Card.N6
import net.moesli.scan7.scoring.Card.N8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** With a Vengeance's Brutal mode in the game: options, negative rounds / totals, minus cards on a bust, the Flip 7 choice. */
class BrutalGameTest {
    private val players = listOf(Player(1, "Anna"), Player(2, "Ben"), Player(3, "Cleo"))

    private fun game(brutal: BrutalOptions = BrutalOptions.ALL) = GameState.newGame(players, kind = GameKind.VENGEANCE, brutal = brutal)

    private fun cards(vararg c: Card) = c.map { ConfirmedCard(it) }

    /** 1 + 2 + 3 + 4 + 5 + 6 + 13 = 34, + 15 = 49. */
    private val flip7 = cards(N1, N2, N3, N4, N5, N6, N13)

    @Test
    fun options_onlyForVengeance() {
        assertEquals(BrutalOptions.OFF, GameState.newGame(players, brutal = BrutalOptions.ALL).brutal)
        assertEquals(BrutalOptions.OFF, GameState.newGame(players, kind = GameKind.SKYJO, brutal = BrutalOptions.ALL).brutal)
        assertEquals(BrutalOptions.ALL, game().brutal)
        assertThrows(IllegalArgumentException::class.java) { GameState.newGame(players).copy(brutal = BrutalOptions.ALL) }
        assertTrue(BrutalOptions.ALL.any)
        assertFalse(BrutalOptions.OFF.any)
        // Without Brutal mode the game uses the printed rules (the same object).
        assertSame(VengeanceRules, game(BrutalOptions.OFF).rules)
        assertSame(Flip7Rules, GameState.newGame(players).rules)
        assertEquals(0, game(BrutalOptions.OFF).rules.minPoints)
        assertTrue(game(BrutalOptions(negativePoints = true)).rules.minPoints < 0)
        assertEquals(0, game(BrutalOptions(stealBonus = true)).rules.minPoints)
    }

    @Test
    fun negativeRound_andNegativeTotal() {
        val g = game(BrutalOptions(negativePoints = true))
            .scoreCards(1, cards(N3, MINUS_10), ResultSource.MANUAL, now = 1)
            .scoreCards(2, cards(N8, MINUS_2), ResultSource.MANUAL, now = 1)
            .bust(3, now = 1)
            .closeAndStartNext(2)
            .scoreCards(1, cards(N1, MINUS_6), ResultSource.MANUAL, now = 3)
        assertEquals(ResultStatus.SCORED, g.result(1, 1).status)
        assertEquals(-7, g.result(1, 1).points)
        assertEquals(-12, g.total(1))
        assertEquals(6, g.total(2))
        assertEquals(listOf(2L), g.leaders)
        // Typed-in points may be negative too.
        assertEquals(1, g.scorePoints(2, -5, now = 4).total(2))
        // The printed rules keep the floor.
        assertEquals(0, game(BrutalOptions.OFF).scoreCards(1, cards(N3, MINUS_10), ResultSource.MANUAL, 1).result(1).points)
        assertThrows(IllegalArgumentException::class.java) { game(BrutalOptions.OFF).scorePoints(1, -1, 1) }
    }

    @Test
    fun scannedBust_keepsItsMinusCards() {
        val row = cards(N5, N5, N8, MINUS_4)
        val brutal = game(BrutalOptions(bustMinus = true)).scoreCards(1, row, ResultSource.SCAN, now = 1)
        assertEquals(ResultStatus.BUST, brutal.result(1).status)
        assertEquals(-4, brutal.result(1).points)
        assertEquals(-4, brutal.total(1))
        // Without the option a bust is 0 (also with negative points on).
        val printed = game(BrutalOptions(negativePoints = true)).scoreCards(1, row, ResultSource.SCAN, now = 1)
        assertEquals(ResultStatus.BUST, printed.result(1).status)
        assertEquals(0, printed.result(1).points)
    }

    @Test
    fun tapBust_withMinusCards_staysABust_andUndoes() {
        var g = game().bust(1, now = 1)
        g = g.withBustMinus(1, cards(MINUS_2, MINUS_4), now = 2)
        assertEquals(ResultStatus.BUST, g.result(1).status)
        assertEquals(ResultSource.BUST_TAP, g.result(1).source)
        assertEquals(-6, g.result(1).points)
        assertEquals(-6, g.total(1))
        // Replaces the minus cards (a toggle off removes one); a repeat counts once.
        g = g.withBustMinus(1, cards(MINUS_10, MINUS_10), now = 3)
        assertEquals(-10, g.result(1).points)
        assertEquals(listOf(MINUS_10), g.result(1).cards.map { it.card })
        g = g.withBustMinus(1, emptyList(), now = 4)
        assertEquals(0, g.result(1).points)
        // A scanned bust keeps its numbers, only the minus cards change.
        val scanned = game().scoreCards(2, cards(N5, N5, MINUS_4), ResultSource.SCAN, 1).withBustMinus(2, cards(MINUS_6), 2)
        assertEquals(listOf(N5, N5, MINUS_6), scanned.result(2).cards.map { it.card })
        assertEquals(-6, scanned.result(2).points)
        // Undo of the one-tap bust still works.
        assertTrue(game().bust(1, 1).withBustMinus(1, cards(MINUS_2), 2).undoBust(1, 3).result(1).isOpen)
        // Only on a bust, only minus cards, only with the option.
        assertThrows(IllegalStateException::class.java) { game().withBustMinus(1, cards(MINUS_2), 1) }
        assertThrows(IllegalArgumentException::class.java) { game().bust(1, 1).withBustMinus(1, cards(N5), 2) }
        assertThrows(IllegalStateException::class.java) { game(BrutalOptions(negativePoints = true)).bust(1, 1).withBustMinus(1, cards(MINUS_2), 2) }
    }

    @Test
    fun flip7_plus15ForMe_orMinus15ForSomeoneElse() {
        val mine = game().scoreCards(1, flip7, ResultSource.SCAN, now = 1)
        assertEquals(49, mine.result(1).points)
        assertEquals(49, mine.total(1))
        assertEquals(0, mine.total(2))

        val given = game().scoreCards(2, cards(N8), ResultSource.SCAN, 1).scoreCards(1, flip7, ResultSource.SCAN, now = 2, bonusTarget = 2)
        val r = given.currentRound
        assertEquals(49, given.result(1).points)
        assertEquals(34, given.result(1).ownPoints)
        assertEquals(34, given.roundPoints(r, 1))
        assertEquals(8 - 15, given.roundPoints(r, 2))
        assertEquals(mapOf(1L to 34, 2L to -7, 3L to 0), given.totals)
        assertEquals(-15, given.bonusPenalty(r, 2))
        assertEquals(listOf(1L), given.bonusGivers(r, 2))
        assertEquals(0, given.bonusPenalty(r, 1))
        // An open target already counts the −15 (the round's totals).
        val open = game().scoreCards(1, flip7, ResultSource.SCAN, now = 1, bonusTarget = 3)
        assertEquals(-15, open.total(3))
        // Kept through the round close and into the next rounds' totals.
        val closed = given.closeAndStartNext(3)
        assertEquals(-7, closed.total(2))
        assertEquals(2L, closed.result(1, 1).bonusTarget)
    }

    /** The review's "before" while another's Flip 7 has named the player: their −15 counts already, scored or not. */
    @Test
    fun totalWithout_keepsTheMinus15FromOthers() {
        val named = game().scoreCards(1, flip7, ResultSource.SCAN, now = 1, bonusTarget = 2)
        assertEquals(-15, named.totalWithout(1, 2))
        val scored = named.scoreCards(2, cards(N8), ResultSource.SCAN, now = 2)
        assertEquals(-7, scored.total(2))
        assertEquals(-15, scored.totalWithout(1, 2))
    }

    @Test
    fun flip7Choice_goesWithTheResult() {
        val given = game().scoreCards(1, flip7, ResultSource.SCAN, now = 1, bonusTarget = 2)
        // Reset, rescan, an edit without the choice: +15 for me again, Ben's −15 is gone.
        assertEquals(0, given.resetToOpen(1, 2).total(2))
        val rescanned = given.scoreCards(1, flip7, ResultSource.SCAN, now = 2)
        assertNull(rescanned.result(1).bonusTarget)
        assertEquals(49, rescanned.total(1))
        assertEquals(0, rescanned.total(2))
        // Changed by editing: now Cleo.
        val changed = given.scoreCards(1, flip7, ResultSource.MANUAL, now = 3, bonusTarget = 3)
        assertEquals(mapOf(1L to 34, 2L to 0, 3L to -15), changed.totals)
        // Not a Flip 7 any more: no −15.
        val edited = given.scoreCards(1, cards(N1, N2), ResultSource.MANUAL, now = 4)
        assertEquals(0, edited.total(2))
        // A Flip 7 that busts gives nothing away.
        assertFalse(game().bust(1, 1).result(1).givesBonusAway)
    }

    @Test
    fun flip7Choice_isValidated() {
        assertThrows(IllegalArgumentException::class.java) {
            game(BrutalOptions(negativePoints = true)).scoreCards(1, flip7, ResultSource.SCAN, 1, bonusTarget = 2)
        }
        assertThrows(IllegalArgumentException::class.java) { game().scoreCards(1, cards(N1, N2), ResultSource.SCAN, 1, bonusTarget = 2) }
        assertThrows(IllegalArgumentException::class.java) { game().scoreCards(1, flip7, ResultSource.SCAN, 1, bonusTarget = 1) }
        assertThrows(IllegalArgumentException::class.java) { game().scoreCards(1, flip7, ResultSource.SCAN, 1, bonusTarget = 99) }
    }

    @Test
    fun targetLeaves_flip7TakesThe15Again() {
        val given = game().scoreCards(1, flip7, ResultSource.SCAN, now = 1, bonusTarget = 3)
        val left = given.removePlayer(3, now = 2)
        assertNull(left.result(1).bonusTarget)
        assertEquals(49, left.total(1))
    }

    @Test
    fun printedRules_unchanged() {
        val g = game(BrutalOptions.OFF)
            .scoreCards(1, cards(Card.THE_ZERO, N5, MINUS_4), ResultSource.MANUAL, 1)
            .scoreCards(2, cards(Card.LUCKY_13, N13), ResultSource.MANUAL, 1)
            .scoreCards(3, flip7 + cards(Card.DIVIDE_2, MINUS_10, Card.MINUS_8), ResultSource.MANUAL, 1)
        assertEquals(listOf(0, 26, 15), players.map { g.total(it.id) })
    }

    @Test
    fun soloGame_neverGivesTheBonusAway() {
        val solo = GameState.newGame(players.take(1), kind = GameKind.VENGEANCE, brutal = BrutalOptions.ALL)
        assertEquals(BrutalOptions(negativePoints = true, bustMinus = true), solo.brutal)
        assertEquals(BrutalOptions(bustMinus = true), BrutalOptions(bustMinus = true, stealBonus = true).forPlayers(1))
        assertEquals(BrutalOptions.ALL, BrutalOptions.ALL.forPlayers(2))
        // No other player of the round: no choice is asked, the Flip 7 takes its +15.
        assertEquals(emptyList<Long>(), solo.flip7BonusTargets(1))
        assertEquals(49, solo.scoreCards(1, flip7, ResultSource.MANUAL, now = 1).result(1, 1).points)
        // Stored with the rule anyway (older data): still no one to give it to.
        assertEquals(emptyList<Long>(), solo.copy(brutal = BrutalOptions.ALL).flip7BonusTargets(1))
    }

    @Test
    fun flip7BonusTargets_othersOfTheRound() {
        assertEquals(listOf(2L, 3L), game().flip7BonusTargets(1))
        assertEquals(listOf(1L, 3L), game().flip7BonusTargets(2))
        assertEquals(emptyList<Long>(), game(BrutalOptions(negativePoints = true)).flip7BonusTargets(1))
    }

    // GQ-2 (decided 2026-10-26): "−15 for someone else" without "Allow negative points".

    @Test
    fun minus15_withoutNegativePoints_stopsTheTotalAt0() {
        val steal = BrutalOptions(stealBonus = true)
        // Ben 8, Anna's Flip 7 gives him −15: the total stops at 0 (8 − 8), the choice stays −15.
        val given = game(steal).scoreCards(2, cards(N8), ResultSource.SCAN, 1).scoreCards(1, flip7, ResultSource.SCAN, now = 2, bonusTarget = 2)
        val r = given.currentRound
        assertEquals(0, given.total(2))
        assertEquals(0, given.roundPoints(r, 2))
        assertEquals(-15, given.bonusPenalty(r, 2))
        assertEquals(2L, given.result(1).bonusTarget)
        assertEquals(34, given.total(1))
        // An open target at 0 stays at 0.
        assertEquals(0, game(steal).scoreCards(1, flip7, ResultSource.SCAN, now = 1, bonusTarget = 3).total(3))
        // Next round: Ben 20 before the −15 (0 + 20) → 5; the earlier rounds count as they were.
        val round2 = given.closeAndStartNext(3)
            .scoreCards(2, cards(N8, N6, N5, N1), ResultSource.SCAN, 4)
            .scoreCards(1, flip7, ResultSource.SCAN, now = 5, bonusTarget = 2)
        assertEquals(5, round2.total(2))
        assertEquals(listOf(0, 5), (1..2).map { round2.totalsThrough(it).getValue(2) })
        assertEquals(5, round2.roundPoints(2, 2))
        // An adjustment of the same round counts before the −15: +10 → 0, not −5.
        val adjusted = game(steal).adjustTotal(3, 10, null, now = 1).scoreCards(1, flip7, ResultSource.SCAN, now = 2, bonusTarget = 3)
        assertEquals(0, adjusted.total(3))
        // With "Allow negative points" the full −15 counts.
        val negative = game(BrutalOptions(negativePoints = true, stealBonus = true))
            .scoreCards(2, cards(N8), ResultSource.SCAN, 1).scoreCards(1, flip7, ResultSource.SCAN, now = 2, bonusTarget = 2)
        assertEquals(-7, negative.total(2))
    }

    // F-3: the best total leads once anybody has points, also when every total is ≤ 0.

    @Test
    fun allNegative_theHighestLeads_andWinsAtEndGame() {
        val g = GameState.newGame(players.take(2), kind = GameKind.VENGEANCE, brutal = BrutalOptions(negativePoints = true))
            .scoreCards(1, cards(N3, MINUS_10), ResultSource.MANUAL, now = 1)
            .scoreCards(2, cards(N2, MINUS_4), ResultSource.MANUAL, now = 1)
        assertEquals(mapOf(1L to -7, 2L to -2), g.totals)
        assertTrue(g.hasPoints)
        assertEquals(listOf(2L), g.leaders)
        assertEquals(listOf(2L), g.endGame(now = 2).winners)
    }
}
