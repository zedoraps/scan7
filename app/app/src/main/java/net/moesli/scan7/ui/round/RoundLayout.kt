package net.moesli.scan7.ui.round

import androidx.compose.ui.geometry.Offset
import kotlin.math.roundToInt
import net.moesli.scan7.game.TablePosition
import net.moesli.scan7.game.clockwiseAngle
import net.moesli.scan7.game.defaultPositions
import kotlin.math.abs
import net.moesli.scan7.ui.components.CardSize
import net.moesli.scan7.ui.components.PlayerStatus
import net.moesli.scan7.ui.components.RowSize
import net.moesli.scan7.ui.components.PlayerUi
import net.moesli.scan7.ui.components.isDone

/*
 * Pure layout and ordering logic of the Round screen (no Compose UI): pixel geometry of the table
 * area (default positions: `game.defaultPositions`), list reorder, next open player, round ranks. JVM unit tested.
 */

/**
 * Pixel geometry of the table area (prototype: x 8 … width − 8, y 112 … 704 of 844) for cards of
 * [cardWidth] × [cardHeight]. A normalized position maps the card's top-left linearly over the
 * range where the card stays fully inside the area, so every position in 0–1 is a valid spot.
 */
data class TableGeometry(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val cardWidth: Float,
    val cardHeight: Float,
) {
    private val rangeX: Float get() = (width - cardWidth).coerceAtLeast(0f)
    private val rangeY: Float get() = (height - cardHeight).coerceAtLeast(0f)

    /** Card top-left for a normalized [position] (clamped to 0–1). */
    fun topLeftOf(position: TablePosition): Offset {
        val p = position.clamped()
        return Offset(left + p.x * rangeX, top + p.y * rangeY)
    }

    /** Keeps a dragged card's top-left inside the area. */
    fun clampTopLeft(topLeft: Offset): Offset = Offset(
        topLeft.x.coerceIn(left, left + rangeX),
        topLeft.y.coerceIn(top, top + rangeY),
    )

    /** Normalized position (0–1) of a card whose top-left is at [topLeft] (clamped). */
    fun positionOf(topLeft: Offset): TablePosition {
        val c = clampTopLeft(topLeft)
        return TablePosition(
            x = if (rangeX > 0f) (c.x - left) / rangeX else 0.5f,
            y = if (rangeY > 0f) (c.y - top) / rangeY else 0.5f,
        ).clamped()
    }
}

/** Smallest table card scale [tableCardScale] goes down to (compact 72 × 96 → 54 × 72). */
const val MIN_TABLE_CARD_SCALE = 0.75f

/**
 * Scale (1 or less) for table cards of [cardWidth] × [cardHeight] in an area of [width] × [height]
 * so that [count] cards on their default seats (`game.defaultPositions`) don't overlap, at least
 * [gap] apart in x or y. 1 on regular phones; short screens (16:9, 360 × 640 dp) get smaller cards
 * instead of overlapping seats. Based on the default seats, so it doesn't change while dragging;
 * [turns] = the guest's turned table ([turned]): its turned default seats.
 */
fun tableCardScale(
    count: Int,
    width: Float,
    height: Float,
    cardWidth: Float,
    cardHeight: Float,
    gap: Float = 0f,
    turns: Int = 0,
): Float {
    if (count < 2) return 1f
    fun fits(scale: Float, minGap: Float) = seatsFit(count, width, height, cardWidth * scale, cardHeight * scale, minGap, turns)
    // Cards that only touch keep their full size; [gap] applies once they have to shrink anyway.
    if (fits(1f, 0f)) return 1f
    var scale = 1f
    while (scale > MIN_TABLE_CARD_SCALE && !fits(scale, gap)) scale -= 0.01f
    return scale.coerceAtLeast(MIN_TABLE_CARD_SCALE)
}

/**
 * True when [count] cards of [cardWidth] × [cardHeight] on their default seats in an area of
 * [width] × [height] are pairwise at least [gap] apart in x or y (no overlap). [turns]: the default
 * seats turned by that many quarter turns ([turned]; a turned odd count sits differently).
 */
fun seatsFit(count: Int, width: Float, height: Float, cardWidth: Float, cardHeight: Float, gap: Float = 0f, turns: Int = 0): Boolean {
    val g = TableGeometry(0f, 0f, width, height, cardWidth, cardHeight)
    val tl = defaultPositions(count).map { g.topLeftOf(it.turned(turns)) }
    for (i in tl.indices) for (j in i + 1 until tl.size) {
        val dx = abs(tl[i].x - tl[j].x)
        val dy = abs(tl[i].y - tl[j].y)
        if (dx < cardWidth + gap && dy < cardHeight + gap) return false
    }
    return true
}

/**
 * Table card size class for [count] players in a table area of [width] × [height] dp: the largest
 * of Large → Medium → Compact whose default seats are [gap] dp apart. Compact when none fits
 * ([tableCardScale] then shrinks it). By space, not by player count, so a tall phone gives 8 players
 * Medium cards and a 16:9 phone gives 6 players Compact ones. [turns]: the guest's turned table.
 */
fun tableCardSize(count: Int, width: Float, height: Float, gap: Float, turns: Int = 0): CardSize =
    CardSize.entries.firstOrNull { seatsFit(count, width, height, it.width.value, it.height.value, gap, turns) } ?: CardSize.Compact

/**
 * List row size class for [count] rows in a viewport of [viewportHeight] dp (incl. the badge room
 * [topRoom] above the first row): Regular when all rows fit, else Compact (fewer rows to scroll).
 */
fun listRowSize(count: Int, viewportHeight: Float, topRoom: Float): RowSize =
    if (listContentHeight(RowSize.Regular, count, topRoom) <= viewportHeight) RowSize.Regular else RowSize.Compact

/** Height of [count] rows of [size] (dp) plus [topRoom] above the first one. */
fun listContentHeight(size: RowSize, count: Int, topRoom: Float): Float =
    topRoom + size.height.value * count + size.gap.value * (count - 1).coerceAtLeast(0)

/** Seating order re-derived from table positions: clockwise from 12 o'clock (stable for ties). */
fun <T> List<T>.sortedClockwiseBy(position: (T) -> TablePosition): List<T> = sortedBy { clockwiseAngle(position(it)) }

/**
 * List-view drop: the item at [from] and the item at [to] swap places (prototype `swap`).
 * Out-of-range indices are clamped; from == to returns the list unchanged.
 */
fun <T> List<T>.swapped(from: Int, to: Int): List<T> {
    if (isEmpty()) return this
    val f = from.coerceIn(indices)
    val t = to.coerceIn(indices)
    if (f == t) return this
    return toMutableList().apply {
        val tmp = this[f]
        this[f] = this[t]
        this[t] = tmp
    }
}

/** Target seat for a row dropped with its top at [offsetY] (relative to the first row), rows [pitch] apart. */
fun dropIndex(offsetY: Float, pitch: Float, count: Int): Int {
    if (count <= 0 || pitch <= 0f) return 0
    return (offsetY / pitch).roundToInt().coerceIn(0, count - 1)
}

/** Dragged row top (relative to the first row): at most 20 dp (prototype) beyond the first/last row. */
fun clampRowDrag(offsetY: Float, pitch: Float, count: Int, overshoot: Float): Float =
    offsetY.coerceIn(-overshoot, (count - 1).coerceAtLeast(0) * pitch + overshoot)

/**
 * Edge auto-scroll while a list row is dragged: pixels to scroll this frame for a row at
 * [rowTop]..[rowTop] + [rowHeight] in a viewport of [viewport] px. Inside [edge] px of the top or
 * bottom it scrolls up (negative) or down (positive), faster the deeper the row is in the edge zone,
 * at most [maxStep]; 0 elsewhere (and when the row is taller than the space between both zones).
 */
fun autoScrollStep(rowTop: Float, rowHeight: Float, viewport: Float, edge: Float, maxStep: Float): Float {
    if (edge <= 0f || viewport <= 0f) return 0f
    val intoTop = edge - rowTop
    val intoBottom = rowTop + rowHeight - (viewport - edge)
    val depth = when {
        intoTop > 0f && intoBottom > 0f -> return 0f
        intoTop > 0f -> -intoTop
        intoBottom > 0f -> intoBottom
        else -> return 0f
    }
    return (depth / edge).coerceIn(-1f, 1f) * maxStep
}

/** First open player in seating order ("Scan next" default), or null when everyone is done. */
fun firstOpenId(players: List<RoundPlayer>): String? = players.firstOrNull { !it.player.status.isDone }?.id

/**
 * Next open player after [afterId] in seating order, wrapping around (same rule as
 * `GameState.nextOpenPlayer`); [afterId] itself only if it is the sole open player.
 */
fun nextOpenIdAfter(players: List<RoundPlayer>, afterId: String?): String? {
    val start = players.indexOfFirst { it.id == afterId }
    if (start < 0) return firstOpenId(players)
    return (1..players.size)
        .map { players[(start + it) % players.size] }
        .firstOrNull { !it.player.status.isDone }
        ?.id
}
