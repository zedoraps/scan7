package net.moesli.scan7.ui.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import net.moesli.scan7.R
import net.moesli.scan7.game.Player
import net.moesli.scan7.stats.RaceSeries
import net.moesli.scan7.ui.components.PlayerAvatar
import net.moesli.scan7.ui.components.colorValue
import net.moesli.scan7.ui.components.scan7Clickable
import net.moesli.scan7.ui.text.formatPoints
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type
import kotlin.math.floor
import kotlin.math.roundToInt

private const val RACE_MS = 1_800

/** Avatar at a line's end, and the least vertical distance of two of them. */
private val HeadAvatar = 26.dp
private val HeadGap = 24.dp

/** Gap between a line's end and its avatar, crossed by a connector when the avatar had to move. */
private val HeadInset = 10.dp

/**
 * The race chart: every player's total after each round as a line in their avatar color, with
 * their avatar riding its head (so lines are told apart without the color), the target dashed, the
 * winners' lines thicker. Drawn from left to right once it is on screen (Compose skips the motion
 * with "Remove animations"). [highlight] dims the others. TalkBack reads [raceDescription]. A
 * custom Canvas: Material has no charts and one line chart isn't worth a library.
 */
@Composable
fun RaceChart(
    race: RaceSeries,
    players: Map<Long, Player>,
    winners: Set<Long>,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
    highlight: Long? = null,
    /** Runs the race whenever it is composed anew (a story card); else once per visit of the screen. */
    replay: Boolean = false,
    /** Jumps to the end of the race at once (a story card about to be shared). */
    complete: Boolean = false,
    /** Target and round labels (the text color on a story's tinted backdrop). */
    axisColor: Color = Scan7Theme.colors.textMuted,
) {
    val colors = Scan7Theme.colors
    val light = !Scan7Theme.isDark
    var visible by remember { mutableStateOf(false) }
    var played by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (played && !replay) 1f else 0f) }
    LaunchedEffect(visible, complete) {
        if (complete) {
            progress.snapTo(1f)
        } else if (visible && progress.value < 1f) {
            progress.animateTo(1f, tween(RACE_MS, easing = FastOutSlowInEasing))
            played = true
        }
    }
    val description = raceDescription(race, players)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(height)
            .onGloballyPositioned { if (!visible && it.boundsInWindow().height > it.size.height * 0.4f) visible = true }
            .clearAndSetSemantics { contentDescription = description },
    ) {
        val plot = remember(race, maxWidth, maxHeight, density) {
            with(density) {
                RacePlot(
                    race,
                    width = maxWidth.toPx() - HeadAvatar.toPx() - HeadInset.toPx(),
                    height = maxHeight.toPx(),
                    top = HeadAvatar.toPx() / 2,
                    bottom = HeadAvatar.toPx() / 2 + (14 * fontScale).dp.toPx(),
                )
            }
        }
        // Whole lines, built once: a frame only moves the clip. The heads are computed once per frame, for
        // the connectors and every avatar.
        val paths = remember(plot) { race.players.associateWith(plot::path) }
        val heads by remember(plot, density) { derivedStateOf { plot.heads(progress.value, with(density) { HeadGap.toPx() }) } }
        // The winners' (and the highlighted) line and avatar on top.
        val order = race.players.filter { it in players }.sortedBy { if (it == highlight) 2 else if (it in winners) 1 else 0 }
        val axis = Scan7Type.text10.copy(color = axisColor)
        // Lowest wins (Skyjo): reaching it ends the game, it is no goal.
        val target = stringResource(if (race.lowestWins) R.string.stats_race_ends_at else R.string.stats_race_target, race.target)
        Canvas(Modifier.fillMaxSize()) {
            val zero = plot.y(0f)
            drawLine(colors.lineSubtle, Offset(0f, zero), Offset(plot.width, zero), 1.dp.toPx())
            val goal = plot.y(race.target.toFloat())
            drawLine(
                axisColor,
                Offset(0f, goal),
                Offset(plot.width, goal),
                1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
            )
            val label = measurer.measure(target, axis)
            drawText(label, topLeft = Offset(0f, goal + 2.dp.toPx()))
            // Round numbers below: the first and the last.
            for (round in setOf(1, race.rounds)) {
                val text = measurer.measure(round.toString(), axis)
                drawText(text, topLeft = Offset(plot.x(round.toFloat()) - text.size.width / 2f, size.height - text.size.height))
            }
            // From each line's end to its avatar, which may have moved up or down to make room.
            for (p in order) {
                val end = plot.lineEnd(p, progress.value)
                drawLine(
                    if (light) colors.textMuted else players.getValue(p).avatar.colorValue,
                    end,
                    Offset(end.x + HeadInset.toPx(), heads.getValue(p).y),
                    1.5.dp.toPx(),
                    StrokeCap.Round,
                    alpha = if (highlight != null && p != highlight) 0.2f else 1f,
                )
            }
            // Up to where the race is now; a little more room left and at the end for the round caps.
            val cap = 3.dp.toPx()
            clipRect(left = -cap, right = plot.x(progress.value * race.rounds) + if (progress.value < 1f) 0f else cap) {
                for (p in order) {
                    val path = paths.getValue(p)
                    val strong = p == highlight || (highlight == null && p in winners)
                    val width = (if (strong) 4.dp else 2.5.dp).toPx()
                    val alpha = if (highlight != null && p != highlight) 0.2f else 1f
                    // Light palettes: a thin dark casing, or the pale avatar colors vanish on the ground.
                    if (light) {
                        drawPath(path, colors.text.copy(alpha = 0.5f * alpha), style = Stroke(width + 1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    drawPath(path, players.getValue(p).avatar.colorValue.copy(alpha = alpha), style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        for (p in order) {
            PlayerAvatar(
                players.getValue(p).avatar,
                HeadAvatar,
                Modifier.offset {
                    val at = heads.getValue(p)
                    IntOffset((at.x + HeadInset.toPx()).roundToInt(), (at.y - HeadAvatar.toPx() / 2).roundToInt())
                },
            )
        }
    }
}

/** [RaceChart] with its legend: avatar + name per player; a tap highlights that line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RaceChartWithLegend(race: RaceSeries, players: Map<Long, Player>, winners: Set<Long>, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    var highlight by rememberSaveable { mutableStateOf<Long?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s)) {
        // Eight or more avatars need the height to stay apart.
        RaceChart(race, players, winners, height = if (race.players.size > 7) 280.dp else 220.dp, highlight = highlight)
        if (race.players.size > 1) {
            // Sighted only: TalkBack gets every total from the chart's description.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
                modifier = Modifier.fillMaxWidth().clearAndSetSemantics { },
            ) {
                for (p in race.ranked) {
                    val player = players[p] ?: continue
                    val on = highlight == p
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.heightIn(min = Scan7Spacing.minTouch).scan7Clickable({ highlight = if (on) null else p }),
                    ) {
                        val shape = RoundedCornerShape(Scan7Radii.tagRow)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(shape)
                                .background(if (on) colors.accentTint else colors.surface)
                                .border(1.5.dp, if (on) colors.accent else colors.line, shape)
                                .padding(horizontal = Scan7Spacing.s, vertical = Scan7Spacing.xs),
                        ) {
                            PlayerAvatar(player.avatar, 22.dp)
                            Text(player.name, color = colors.text, style = Scan7Type.text12, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** "Race chart over 9 rounds. 4 lead changes. Final totals: Ada 210, Bo 150." */
@Composable
fun raceDescription(race: RaceSeries, players: Map<Long, Player>): String {
    val rounds = pluralStringResource(R.plurals.rounds, race.rounds, race.rounds)
    val totals = race.ranked.joinToString(", ") { "${players[it]?.name.orEmpty()} ${formatPoints(race.final(it))}" }
    // A solo game has nobody to change the lead with.
    if (race.players.size < 2) return stringResource(R.string.stats_race_description_solo, rounds, totals)
    val lead = if (race.leadChanges == 0) {
        stringResource(R.string.stats_race_no_changes)
    } else {
        pluralStringResource(R.plurals.story_lead_changes, race.leadChanges, race.leadChanges)
    }
    return stringResource(R.string.stats_race_description, rounds, lead, totals)
}

/** Geometry of the race chart in pixels: rounds 0..n on x, the totals' range (with 0 and the target) on y. */
internal class RacePlot(private val race: RaceSeries, val width: Float, private val height: Float, private val top: Float, private val bottom: Float) {
    private val values = race.totals.values.flatten()
    private val min = minOf(0, values.minOrNull() ?: 0).toFloat()
    private val max = maxOf(race.target, values.maxOrNull() ?: 0).toFloat()

    fun x(round: Float): Float = if (race.rounds == 0) 0f else width * round / race.rounds

    fun y(total: Float): Float = top + (height - top - bottom) * (1f - (total - min) / (max - min).coerceAtLeast(1f))

    /** [player]'s line runs from the round before they joined until they left (or the end). */
    private fun end(player: Long, progress: Float): Float {
        val span = race.span(player)
        return (progress * race.rounds).coerceIn(span.first.toFloat(), span.last.toFloat())
    }

    /** [player]'s interpolated total at [round]. */
    fun at(player: Long, round: Float): Float {
        val t = race.totals.getValue(player)
        val i = floor(round).toInt().coerceIn(0, t.lastIndex)
        val next = t[(i + 1).coerceAtMost(t.lastIndex)]
        return t[i] + (next - t[i]) * (round - i)
    }

    /** [player]'s whole line. */
    fun path(player: Long): Path = Path().apply {
        val span = race.span(player)
        moveTo(x(span.first.toFloat()), y(at(player, span.first.toFloat())))
        for (r in span.first + 1..span.last) lineTo(x(r.toFloat()), y(at(player, r.toFloat())))
    }

    /** Where [player]'s line ends at [progress]. */
    fun lineEnd(player: Long, progress: Float): Offset = end(player, progress).let { Offset(x(it), y(at(player, it))) }

    /** The line heads at [progress], moved apart vertically so avatars at the same spot stay [gap] apart. */
    fun heads(progress: Float, gap: Float): Map<Long, Offset> {
        val ends = race.players.associateWith { end(it, progress) }
        val spread = spreadApart(race.players.map { y(at(it, ends.getValue(it))) }, gap, top, height - bottom)
        return race.players.mapIndexed { i, p -> p to Offset(x(ends.getValue(p)), spread[i]) }.toMap()
    }
}

/**
 * [ys] moved apart so neighbours are at least [gap] apart (less if they don't fit into [min]..[max]),
 * keeping their order; the result is in the order of [ys].
 */
internal fun spreadApart(ys: List<Float>, gap: Float, min: Float, max: Float): List<Float> {
    if (ys.size < 2) return ys
    val step = minOf(gap, (max - min) / (ys.size - 1))
    val order = ys.indices.sortedBy { ys[it] }
    val out = order.map { ys[it].coerceIn(min, max) }.toMutableList()
    for (i in 1 until out.size) out[i] = maxOf(out[i], out[i - 1] + step)
    // Pushed past the bottom: shift back up from the end.
    out[out.lastIndex] = minOf(out.last(), max)
    for (i in out.lastIndex - 1 downTo 0) out[i] = minOf(out[i], out[i + 1] - step)
    val result = FloatArray(ys.size)
    order.forEachIndexed { place, i -> result[i] = out[place] }
    return result.toList()
}
