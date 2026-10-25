package net.moesli.scan7.scoring

import net.moesli.scan7.scoring.Card.DIVIDE_2
import net.moesli.scan7.scoring.Card.LUCKY_13
import net.moesli.scan7.scoring.Card.MINUS_10
import net.moesli.scan7.scoring.Card.MINUS_2
import net.moesli.scan7.scoring.Card.MINUS_4
import net.moesli.scan7.scoring.Card.MINUS_6
import net.moesli.scan7.scoring.Card.MINUS_8
import net.moesli.scan7.scoring.Card.N1
import net.moesli.scan7.scoring.Card.N13
import net.moesli.scan7.scoring.Card.N2
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.scoring.Card.N4
import net.moesli.scan7.scoring.Card.N5
import net.moesli.scan7.scoring.Card.N6
import net.moesli.scan7.scoring.Card.N8
import net.moesli.scan7.scoring.Card.THE_ZERO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** With a Vengeance's Brutal mode rules on one row ([RowRules]); the printed rules stay as they are. */
class BrutalScoreTest {
    private val noFloor = RowRules(floorAtZero = false)
    private val bustMinus = RowRules(bustKeepsMinus = true)
    private val brutal = RowRules(floorAtZero = false, bustKeepsMinus = true)

    @Test
    fun negativeRound_withoutTheFloor() {
        val row = listOf(N3, MINUS_10)
        val printed = scoreRow(row)
        assertEquals(0, printed.total)
        assertTrue(printed.floored)
        val negative = scoreRow(row, noFloor)
        assertEquals(-7, negative.total)
        assertFalse(negative.floored)
        // Only minus cards: −(their sum).
        assertEquals(-12, scoreRow(listOf(MINUS_2, MINUS_10), noFloor).total)
    }

    @Test
    fun divideTwo_thenMinusCards_goesNegative() {
        // (5 + 8) ÷ 2 = 6 (rounded down), − 10 = −4.
        assertEquals(-4, scoreRow(listOf(N5, N8, DIVIDE_2, MINUS_10), noFloor).total)
        assertEquals(0, scoreRow(listOf(N5, N8, DIVIDE_2, MINUS_10)).total)
    }

    @Test
    fun flip7_bonusAddsToTheNegativeRow() {
        // 1 + 2 + 3 + 4 + 5 + 6 + 13 = 34, ÷ 2 = 17, − 8 − 10 = −1, + 15 = 14 (printed: floor → 0 + 15).
        val row = listOf(N1, N2, N3, N4, N5, N6, N13, DIVIDE_2, MINUS_8, MINUS_10)
        assertEquals(15, scoreRow(row).total)
        val negative = scoreRow(row, noFloor)
        assertEquals(FLIP_7_BONUS, negative.flip7Bonus)
        assertEquals(14, negative.total)
    }

    @Test
    fun bust_keepsItsMinusCards() {
        val row = listOf(N5, N5, N8, MINUS_4, MINUS_6)
        assertEquals(0, scoreRow(row).total)
        assertEquals(0, scoreRow(row, noFloor).total)
        val withMinus = scoreRow(row, bustMinus)
        assertTrue(withMinus.bust)
        assertEquals(-10, withMinus.total)
        assertEquals(-10, scoreRow(row, brutal).total)
        // ÷2 has nothing to halve on a bust; a bust without minus cards stays 0.
        assertEquals(-4, scoreRow(listOf(N5, N5, DIVIDE_2, MINUS_4), bustMinus).total)
        assertEquals(0, scoreRow(listOf(N5, N5), bustMinus).total)
        // A repeated minus card is a scan artefact: counted once.
        assertEquals(-4, scoreRow(listOf(N5, N5, MINUS_4, MINUS_4), bustMinus).total)
    }

    @Test
    fun theZero_keepsMinusCardsWithoutTheFloor_lucky13Unchanged() {
        // The Zero without a Flip 7: the cards score 0; without the floor the minus cards still count (user, 2026-10-25).
        assertEquals(0, scoreRow(listOf(THE_ZERO, N5, MINUS_4)).total)
        assertEquals(-4, scoreRow(listOf(THE_ZERO, N5, MINUS_4), brutal).total)
        assertTrue(scoreRow(listOf(THE_ZERO, N5, MINUS_4), brutal).zeroed)
        assertEquals("0 + 5\n0 − 4", net.moesli.scan7.ui.scan.breakdownText(listOf(THE_ZERO, N5, MINUS_4), brutal))
        assertEquals("0 + 5\n0", net.moesli.scan7.ui.scan.breakdownText(listOf(THE_ZERO, N5, MINUS_4)))
        // Lucky 13: two 13s stand; a third busts.
        assertEquals(26, scoreRow(listOf(LUCKY_13, N13)).total)
        assertEquals(26, scoreRow(listOf(LUCKY_13, N13), brutal).total)
        assertEquals(-2, scoreRow(listOf(LUCKY_13, N13, N13, MINUS_2), brutal).total)
        assertEquals(0, scoreRow(listOf(LUCKY_13, N13, N13, MINUS_2)).total)
    }
}
