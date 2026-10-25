package net.moesli.scan7.ui.round

import net.moesli.scan7.game.TablePosition
import net.moesli.scan7.game.clockwiseAngle
import net.moesli.scan7.game.defaultPositions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TableTurnTest {
    private val eps = 1e-4f

    private fun assertNear(expected: TablePosition, actual: TablePosition) {
        assertEquals("x", expected.x, actual.x, eps)
        assertEquals("y", expected.y, actual.y, eps)
    }

    @Test
    fun nextTurn_cyclesThroughFourQuarterTurns() {
        assertEquals(listOf(1, 2, 3, 0), (0..3).map(::nextTableTurn))
        assertEquals(listOf(0, 90, 180, 270), (0..3).map(::tableTurnDegrees))
        assertEquals(90, tableTurnDegrees(5))
    }

    @Test
    fun oneTurn_isClockwise_topGoesRight() {
        val top = TablePosition(0.5f, 0f)
        assertNear(TablePosition(1f, 0.5f), top.turned(1)) // right
        assertNear(TablePosition(0.5f, 1f), top.turned(2)) // bottom
        assertNear(TablePosition(0f, 0.5f), top.turned(3)) // left
        assertNear(top, top.turned(4))
        assertNear(top, top.turned(0))
    }

    @Test
    fun turns_composeAndInvert() {
        val p = TablePosition(0.2f, 0.85f)
        for (t in 0..3) {
            assertNear(p, p.turned(t).turned(-t)) // a drop maps back to the stored position
            assertNear(p.turned(t + 1), p.turned(t).turned(1))
        }
        assertNear(p.turned(3), p.turned(-1))
    }

    @Test
    fun turnedPositions_stayInsideTheArea() {
        for (n in 1..10) for (t in 0..3) {
            defaultPositions(n).map { it.turned(t) }.forEach { assertTrue(it.x in 0f..1f && it.y in 0f..1f) }
        }
    }

    @Test
    fun turnedTable_keepsTheClockwiseOrder() {
        // Only the start moves: the player after seat 0 is still the next one clockwise.
        val turned = defaultPositions(5).map { it.turned(1) }
        val order = turned.indices.sortedBy { clockwiseAngle(turned[it]) }
        val start = order.indexOf(0)
        assertEquals(listOf(0, 1, 2, 3, 4), (0 until 5).map { order[(start + it) % 5] })
    }

    @Test
    fun cardSize_fitsTheTurnedSeats() {
        // A tall phone's table area (411 × 914 dp → 395 × 662) and a 16:9 one (360 × 640 → 344 × 388):
        // every count and turn picks a size whose turned default seats don't overlap (or scales it down).
        for ((w, h) in listOf(395f to 662f, 344f to 388f)) for (n in 2..10) for (t in 0..3) {
            val s = tableCardSize(n, w, h, gap = 4f, turns = t)
            val scale = tableCardScale(n, w, h, s.width.value, s.height.value, gap = 4f, turns = t)
            if (scale > MIN_TABLE_CARD_SCALE) {
                assertTrue("$n players, $t turns", seatsFit(n, w, h, s.width.value * scale, s.height.value * scale, turns = t))
            }
        }
    }

    @Test
    fun cardSize_evenCountsAreTheSameAtAHalfTurn() {
        // A half turn of an even ring lands on the same seats.
        for (n in listOf(2, 4, 6, 8, 10)) {
            assertEquals(tableCardSize(n, 395f, 662f, 4f), tableCardSize(n, 395f, 662f, 4f, turns = 2))
        }
    }

    @Test
    fun seatsFit_usesTheTurnedSeats() {
        // 2 players in a wide, flat area: top + bottom overlap, turned a quarter (left + right) they fit.
        val w = 400f
        val h = 120f
        assertFalse(seatsFit(2, w, h, 100f, 100f))
        assertTrue(seatsFit(2, w, h, 100f, 100f, turns = 1))
        assertTrue(seatsFit(2, w, h, 100f, 100f, turns = 3))
    }
}
