package net.moesli.scan7.ui.components

import net.moesli.scan7.ui.text.uiPlural
import net.moesli.scan7.ui.text.uiText
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import net.moesli.scan7.game.AvatarCatalog
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.tan
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/** Segment skew (CSS skewX(−20deg)). */
private const val SKEW_DEGREES = 20.0

/**
 * "2 of 4 scored · to 200" (finished = scored or bust); [lowestWins] (Skyjo): "2/4 · lowest wins ·
 * ends at 100"; a round played because of a tie ([tieBreak]): "Tie! One more round · 2/4".
 */
fun progressText(players: List<PlayerUi>, target: Int, lowestWins: Boolean = false, tieBreak: Boolean = false): UiText {
    val done = players.count { it.status.isDone }
    return when {
        tieBreak -> uiText(R.string.progress_tie, done, players.size)
        lowestWins -> uiText(R.string.progress_scored_lowest, done, players.size, target)
        else -> uiPlural(R.plurals.progress_scored, done, done, players.size, target)
    }
}

/**
 * Progress strip above the bottom buttons (24 high): one skewed segment per player in seating
 * order (scored = player color, bust = magenta, open = outline) and "2 of 4 scored · to 200" on
 * the right. Segment width: clamp(120 / n, 8, 24) dp, 8 dp high, 4 dp apart, radius 2.
 */
@Composable
fun ProgressStrip(
    players: List<PlayerUi>,
    target: Int,
    modifier: Modifier = Modifier,
    lowestWins: Boolean = false,
    tieBreak: Boolean = false,
) {
    val colors = Scan7Theme.colors
    val text = progressText(players, target, lowestWins, tieBreak).resolve()
    val n = players.size.coerceAtLeast(1)
    val segment = (120 / n).coerceIn(8, 24).dp
    val gap = Scan7Spacing.xxs
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(Scan7Spacing.xl)
            .clearAndSetSemantics { contentDescription = text },
    ) {
        Spacer(
            Modifier
                .size(segment * players.size + gap * (players.size - 1).coerceAtLeast(0), 8.dp)
                .drawWithCache {
                    // Paths + patterns are rebuilt only when the players / size change, not per frame.
                    val w = segment.toPx()
                    val h = size.height
                    val shift = (tan(Math.toRadians(SKEW_DEGREES)) * h / 2).toFloat()
                    val stroke = 1.5.dp.toPx()
                    val outline = Stroke(stroke, pathEffect = PathEffect.cornerPathEffect(2.dp.toPx()))
                    val segments = players.mapIndexed { i, p ->
                        val x = i * (w + gap.toPx())
                        // skewX(-20deg) around the center: top edge shifts right, bottom edge left.
                        val inset = if (p.status == PlayerStatus.Open) stroke / 2 else 0f
                        val path = Path().apply {
                            moveTo(x + shift + inset, inset)
                            lineTo(x + w + shift - inset, inset)
                            lineTo(x + w - shift - inset, h - inset)
                            lineTo(x - shift + inset, h - inset)
                            close()
                        }
                        // Scored segments carry the avatar pattern along their horizontal centre line.
                        val band = if (p.status is PlayerStatus.Scored) {
                            BandPattern.create(AvatarCatalog.pattern(p.avatar.pattern), h, w + 2 * shift, colors.ground)
                        } else null
                        val centre = Path().apply {
                            moveTo(x - shift, h / 2)
                            lineTo(x + w + shift, h / 2)
                        }
                        Segment(p.status, p.color, path, band, centre, Rect(x - shift, 0f, x + w + shift, h))
                    }
                    onDrawBehind {
                        segments.forEach { s ->
                            when (s.status) {
                                PlayerStatus.Open -> drawPath(s.path, colors.openOutline, style = outline)
                                is PlayerStatus.Bust -> drawPath(s.path, colors.bust, style = Fill)
                                is PlayerStatus.Scored -> if (s.band == null) {
                                    drawPath(s.path, s.color, style = Fill)
                                } else {
                                    drawIntoCanvas { canvas ->
                                        canvas.saveLayer(s.bounds, BandPattern.layerPaint)
                                        drawPath(s.path, s.color, style = Fill)
                                        s.band.drawStamps(this, s.centre)
                                        canvas.restore()
                                    }
                                }
                            }
                        }
                    }
                },
        )
        // Large font scales / narrow phones: shrink to fit the 24 dp strip next to the segments.
        BasicText(
            text,
            // A tie round stands out in the accent colour.
            style = Scan7Type.text12.copy(color = if (tieBreak) colors.accent else colors.textMuted, textAlign = TextAlign.End),
            maxLines = 1,
            softWrap = false,
            // Low floor: at font scale 2, 5 sp is still 10 dp, and "10 of 10 scored · to 200" fits on 360 dp.
            autoSize = TextAutoSize.StepBased(minFontSize = 5.sp, maxFontSize = Scan7Type.text12.fontSize),
            modifier = Modifier
                .weight(1f)
                .padding(start = Scan7Spacing.s),
        )
    }
}

@Preview(widthDp = 390)
@Composable
private fun ProgressStripPreview() {
    Scan7Theme {
        Column(
            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
            modifier = Modifier
                .background(Scan7Theme.colors.ground)
                .padding(Scan7Spacing.screenMargin),
        ) {
            ProgressStrip(samplePlayers(4), 200)
            ProgressStrip(samplePlayers(10), 200)
        }
    }
}

/** One cached progress strip segment. */
private class Segment(
    val status: PlayerStatus,
    val color: Color,
    val path: Path,
    val band: BandPattern?,
    val centre: Path,
    val bounds: Rect,
)
