package net.moesli.scan7.ui.round

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max

/** Ring stroke of the auto-next countdown. */
private val RingStroke = 4.dp

/**
 * The auto-next countdown ring around the round number (`AutoNextRound.kt`): a [track] circle and
 * the part still left in [ink] (the accent) from 12 o'clock clockwise. [remaining] (1 → 0) is read
 * in the draw phase only, so the countdown redraws without recomposing the screen.
 *
 * With [side] the number is laid out in a square of at least that size ([padding] around its
 * bounds), so the ring has its own room (table center: the "ROUND" label moves out of its way;
 * the big number's glyph is taller than its trimmed line box, hence the explicit size). Without
 * it the ring is drawn [padding] around the number and may overlap its neighbours (list header).
 */
internal fun Modifier.countdownRing(remaining: () -> Float, padding: Dp, track: Color, ink: Color, side: Dp? = null): Modifier {
    val squared = if (side != null) {
        Modifier.layout { measurable, constraints ->
            val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            val s = max(max(p.width, p.height) + 2 * padding.roundToPx(), side.roundToPx())
            layout(s, s) { p.place((s - p.width) / 2, (s - p.height) / 2) }
        }
    } else {
        Modifier
    }
    // Drawn outside the square layout, so the ring gets the square's size.
    return drawBehind {
        val stroke = RingStroke.toPx()
        val radius = if (side != null) size.minDimension / 2 - stroke / 2 else max(size.width, size.height) / 2 + padding.toPx()
        val topLeft = Offset(center.x - radius, center.y - radius)
        drawCircle(track, radius, center, style = Stroke(stroke))
        drawArc(
            color = ink,
            startAngle = -90f,
            sweepAngle = 360f * remaining().coerceIn(0f, 1f),
            useCenter = false,
            topLeft = topLeft,
            size = Size(radius * 2, radius * 2),
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
    }.then(squared)
}
