package net.moesli.scan7.ui.round

import androidx.compose.ui.geometry.Offset
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.DEFAULT_ELLIPSE_RX
import net.moesli.scan7.game.TablePosition
import net.moesli.scan7.game.clockwiseAngle
import net.moesli.scan7.game.defaultPositions
import net.moesli.scan7.ui.components.CardSize
import net.moesli.scan7.ui.components.PlayerStatus
import net.moesli.scan7.ui.components.RowSize
import net.moesli.scan7.ui.components.PlayerUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundLayoutTest {
    private val eps = 1e-3f

    // ---- Default ellipse ----

    @Test
    fun defaultPositionsStartAtTopAndGoClockwise() {
        val p = defaultPositions(4)
        assertNear(TablePosition(0.5f, 0f), p[0]) // top
        assertNear(TablePosition(0.5f + DEFAULT_ELLIPSE_RX, 0.5f), p[1]) // right
        assertNear(TablePosition(0.5f, 1f), p[2]) // bottom
        assertNear(TablePosition(0.5f - DEFAULT_ELLIPSE_RX, 0.5f), p[3]) // left
    }

    @Test
    fun defaultPositionsAreEvenlySpacedAndInsideTheArea() {
        for (n in 1..10) {
            val p = defaultPositions(n)
            assertEquals(n, p.size)
            p.forEach { assertTrue(it.x in 0f..1f && it.y in 0f..1f) }
            val angles = p.map { clockwiseAngle(it) }
            assertEquals(angles.sorted(), angles) // clockwise in seating order
        }
    }

    @Test
    fun defaultEllipseMatchesThePrototypeOnTheReferenceFrame() {
        // 390 wide, area 112–704, Large card 112×140: prototype seat 1 of 4 at left 195+RX−W/2.
        val g = TableGeometry(left = 8f, top = 112f, width = 374f, height = 592f, cardWidth = 112f, cardHeight = 140f)
        val p = defaultPositions(4).map { g.topLeftOf(it) }
        val rx = 195f - 112f / 2 - 12f
        assertEquals(195f - 56f, p[0].x, 0.5f)
        assertEquals(112f, p[0].y, eps)
        assertEquals(195f + rx - 56f, p[1].x, 1f)
        assertEquals(408f - 70f, p[1].y, eps)
        assertEquals(704f - 140f, p[2].y, eps)
    }

    // ---- Geometry / clamping ----

    private val geometry = TableGeometry(left = 8f, top = 112f, width = 374f, height = 592f, cardWidth = 72f, cardHeight = 96f)

    @Test
    fun clampKeepsCardsInsideTheArea() {
        assertEquals(Offset(8f, 112f), geometry.clampTopLeft(Offset(-50f, 0f)))
        assertEquals(Offset(8f + 374f - 72f, 112f + 592f - 96f), geometry.clampTopLeft(Offset(999f, 999f)))
        assertEquals(Offset(100f, 300f), geometry.clampTopLeft(Offset(100f, 300f)))
    }

    @Test
    fun positionRoundTripsAndIsClamped() {
        val p = TablePosition(0.25f, 0.8f)
        val back = geometry.positionOf(geometry.topLeftOf(p))
        assertEquals(p.x, back.x, eps)
        assertEquals(p.y, back.y, eps)
        assertEquals(TablePosition(0f, 1f), geometry.positionOf(Offset(-100f, 5000f)))
        assertEquals(geometry.topLeftOf(TablePosition(1f, 0f)), geometry.topLeftOf(TablePosition(3f, -2f)))
    }

    // ---- List reorder ----

    @Test
    fun swappedExchangesTwoItems() {
        val l = listOf("a", "b", "c", "d")
        assertEquals(listOf("c", "b", "a", "d"), l.swapped(0, 2))
        assertEquals(listOf("a", "c", "b", "d"), l.swapped(2, 1))
        assertEquals(l, l.swapped(1, 1))
        assertEquals(listOf("d", "b", "c", "a"), l.swapped(0, 99)) // clamped
    }

    @Test
    fun dropIndexRoundsToNearestSlot() {
        assertEquals(0, dropIndex(-20f, 80f, 4))
        assertEquals(1, dropIndex(41f, 80f, 4))
        assertEquals(0, dropIndex(39f, 80f, 4))
        assertEquals(3, dropIndex(400f, 80f, 4))
        assertEquals(-20f, clampRowDrag(-100f, 80f, 4, 20f), eps)
        assertEquals(260f, clampRowDrag(999f, 80f, 4, 20f), eps)
    }

    @Test
    fun clockwiseSortDerivesSeatingFromPositions() {
        val seats = listOf("left" to TablePosition(0f, 0.5f), "top" to TablePosition(0.5f, 0f), "right" to TablePosition(1f, 0.5f))
        assertEquals(listOf("top", "right", "left"), seats.sortedClockwiseBy { it.second }.map { it.first })
    }

    // ---- Next open / ranks ----

    private fun rp(id: String, status: PlayerStatus) = RoundPlayer(PlayerUi(id, Avatar.DEFAULT, 0, status), TablePosition(0.5f, 0.5f))

    @Test
    fun nextOpen() {
        val players = listOf(rp("a", PlayerStatus.Scored(3)), rp("b", PlayerStatus.Open), rp("c", PlayerStatus.Bust()), rp("d", PlayerStatus.Open))
        assertEquals("b", firstOpenId(players))
        assertEquals("d", nextOpenIdAfter(players, "b"))
        assertEquals("b", nextOpenIdAfter(players, "d")) // wraps
        assertEquals("b", nextOpenIdAfter(players, null))
        assertNull(firstOpenId(players.map { rp(it.id, PlayerStatus.Bust()) }))
        assertEquals("b", RoundUiState(1, 200, players).nextOpen?.id)
        assertNull(RoundUiState(1, 200, players, nextOpenId = "a").nextOpen) // done players never
    }

    @Test
    fun autoScrollOnlyNearTheEdges() {
        // Viewport 1000, edge 100, max 10 per frame, row 80 high.
        assertEquals(0f, autoScrollStep(400f, 80f, 1000f, 100f, 10f), 1e-4f)
        assertEquals(-5f, autoScrollStep(50f, 80f, 1000f, 100f, 10f), 1e-4f)
        assertEquals(-10f, autoScrollStep(-200f, 80f, 1000f, 100f, 10f), 1e-4f)
        assertEquals(5f, autoScrollStep(870f, 80f, 1000f, 100f, 10f), 1e-4f)
        assertEquals(10f, autoScrollStep(1200f, 80f, 1000f, 100f, 10f), 1e-4f)
        // Row taller than the space between both zones: no scrolling.
        assertEquals(0f, autoScrollStep(50f, 900f, 1000f, 100f, 10f), 1e-4f)
    }

    // ---- Table card scale ----

    @Test
    fun tableCardScaleIsOneOnRegularPhones() {
        // 411 × 914 dp (1080 × 2400 @ 420): area 395 × 662 for every player count.
        for (n in 1..10) {
            val (w, h) = cardSizeFor(n)
            assertEquals(1f, tableCardScale(n, 395f, 662f, w, h, gap = 4f), 0f)
        }
    }

    @Test
    fun tableCardScaleShrinksTenCompactCardsOnA16by9Phone() {
        // 360 × 640 dp (720 × 1280 @ 320): area 344 × 388; 10 compact cards overlap at full size.
        val s = tableCardScale(10, 344f, 388f, 72f, 96f, gap = 4f)
        assertTrue(s < 1f && s >= MIN_TABLE_CARD_SCALE)
        val g = TableGeometry(0f, 0f, 344f, 388f, 72f * s, 96f * s)
        val tl = defaultPositions(10).map { g.topLeftOf(it) }
        for (i in tl.indices) for (j in i + 1 until tl.size) {
            val apart = kotlin.math.abs(tl[i].x - tl[j].x) >= g.cardWidth || kotlin.math.abs(tl[i].y - tl[j].y) >= g.cardHeight
            assertTrue("seats $i and $j overlap", apart)
        }
    }

    @Test
    fun tableCardScaleNeverGoesBelowTheMinimum() {
        assertEquals(MIN_TABLE_CARD_SCALE, tableCardScale(10, 200f, 200f, 72f, 96f), 0f)
    }

    // ---- Size classes by space (areas: table 8 dp margins, strip + buttons 36 dp above the bottom) ----

    // 411 × 914 dp (1080 × 2400 @ 420, Pixel Pro class): table area 395 × 650, list viewport 602.
    private val tallW = 395f
    private val tallH = 650f
    private val tallList = 602f

    // 360 × 640 dp (720 × 1280 @ 320, 16:9): table area 344 × 376, list viewport 328.
    private val shortW = 344f
    private val shortH = 376f
    private val shortList = 328f

    @Test
    fun tableCardSizeOnATallPhone() {
        val pick = (2..10).associateWith { tableCardSize(it, tallW, tallH, gap = 4f) }
        (2..6).forEach { assertEquals("$it players", CardSize.Large, pick[it]) }
        (7..8).forEach { assertEquals("$it players", CardSize.Medium, pick[it]) }
        (9..10).forEach { assertEquals("$it players", CardSize.Compact, pick[it]) }
    }

    @Test
    fun tableCardSizeOnA16by9Phone() {
        val pick = (2..10).associateWith { tableCardSize(it, shortW, shortH, gap = 4f) }
        (2..3).forEach { assertEquals("$it players", CardSize.Large, pick[it]) }
        (4..5).forEach { assertEquals("$it players", CardSize.Medium, pick[it]) }
        (6..10).forEach { assertEquals("$it players", CardSize.Compact, pick[it]) }
        // Compact still overlaps from 7 players: the scale shrinks it.
        assertEquals(1f, tableCardScale(6, shortW, shortH, 72f, 96f, gap = 4f), 0f)
        assertTrue(tableCardScale(10, shortW, shortH, 72f, 96f, gap = 4f) < 1f)
    }

    @Test
    fun pickedTableSizeNeverOverlapsWhenItFits() {
        for (n in 2..10) {
            val s = tableCardSize(n, tallW, tallH, gap = 4f)
            assertTrue("$n players", seatsFit(n, tallW, tallH, s.width.value, s.height.value, gap = 4f))
        }
    }

    @Test
    fun listRowSizeByViewport() {
        // Regular while all rows fit (8 dp badge room + 72 per row + 8 between).
        assertEquals(RowSize.Regular, listRowSize(7, tallList, 8f)) // 560
        assertEquals(RowSize.Compact, listRowSize(8, tallList, 8f)) // 640 > 602
        assertEquals(RowSize.Regular, listRowSize(4, shortList, 8f)) // 320
        assertEquals(RowSize.Compact, listRowSize(5, shortList, 8f)) // 400 > 328
        assertEquals(560f, listContentHeight(RowSize.Regular, 7, 8f), 0f)
    }

    private fun cardSizeFor(n: Int): Pair<Float, Float> = when {
        n <= 4 -> 112f to 140f
        n <= 6 -> 96f to 124f
        else -> 72f to 96f
    }

    private fun assertNear(expected: TablePosition, actual: TablePosition) {
        assertEquals(expected.x, actual.x, eps)
        assertEquals(expected.y, actual.y, eps)
    }
}
