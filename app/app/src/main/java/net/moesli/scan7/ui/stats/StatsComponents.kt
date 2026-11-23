package net.moesli.scan7.ui.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.moesli.scan7.game.Player
import net.moesli.scan7.ui.components.FitText
import net.moesli.scan7.ui.components.LeaderBadge
import net.moesli.scan7.ui.components.PlayerAvatar
import net.moesli.scan7.ui.components.SectionLabel
import net.moesli.scan7.ui.components.avatarSizeForHeight
import net.moesli.scan7.ui.components.cappedScale
import net.moesli.scan7.ui.home.HomeDateFormat
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type
import java.util.Calendar

private const val GROW_MS = 700

/** 0 → 1 once when first shown (bars growing); stays at 1 afterwards (scrolling back, rotation). */
@Composable
internal fun rememberGrow(key: Any? = Unit): State<Float> {
    var played by rememberSaveable(key) { mutableStateOf(false) }
    val grow = remember(key) { Animatable(if (played) 1f else 0f) }
    LaunchedEffect(key) {
        grow.animateTo(1f, tween(GROW_MS, easing = FastOutSlowInEasing))
        played = true
    }
    return grow.asState()
}

/** "Sun 11 Oct", with the year once it isn't this year's. */
internal fun HomeDateFormat.day(epochMs: Long, now: Long): String {
    fun year(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.YEAR)
    return date(epochMs, withYear = year(epochMs) != year(now))
}

/** A big number over its caps label. TalkBack: "Rounds: 54". [bust] = magenta (its label names the busts). */
@Composable
internal fun StatTile(label: String, value: String, modifier: Modifier = Modifier, bust: Boolean = false) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.card)
    Column(
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
        modifier = modifier
            .background(colors.surface, shape)
            .border(1.5.dp, colors.line, shape)
            .padding(Scan7Spacing.m)
            .clearAndSetSemantics { contentDescription = "$label: $value" },
    ) {
        FitText(value, Scan7Type.roundNumberList, color = if (bust) colors.bust else colors.text)
        SectionLabel(label)
    }
}

/** Tiles two per row, equal widths. */
@Composable
internal fun TileGrid(tiles: List<@Composable (Modifier) -> Unit>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s)) {
        for (row in tiles.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.height(IntrinsicSize.Min)) {
                for (tile in row) tile(Modifier.weight(1f).fillMaxHeight())
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

/**
 * One record or highlight: caps label and names (+ detail) next to the avatars, the value right in
 * Unbounded. Without avatars (the lucky number) the text starts at the edge.
 */
@Composable
internal fun RecordRow(
    label: String,
    players: List<Player>,
    value: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    bust: Boolean = false,
) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.card)
    val names = players.joinToString(" · ") { it.name }
    val description = listOfNotNull(label, names.ifEmpty { null }, value, detail).joinToString(", ")
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .background(colors.surface, shape)
            .border(1.5.dp, colors.line, shape)
            .padding(horizontal = Scan7Spacing.l, vertical = Scan7Spacing.m)
            .clearAndSetSemantics { contentDescription = description },
    ) {
        AvatarStack(players.take(3))
        Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs), modifier = Modifier.weight(1f)) {
            SectionLabel(label)
            if (names.isNotEmpty()) Text(names, color = colors.text, style = Scan7Type.text15)
            if (detail != null) Text(detail, color = colors.textMuted, style = Scan7Type.text12)
        }
        // Wraps between words ("5 in a row") instead of squeezing the names.
        Text(
            value,
            color = if (bust) colors.bust else colors.accentText,
            style = Scan7Type.total18.cappedScale(1.3f),
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(max = 124.dp),
        )
    }
}

/** Up to three avatars, overlapping. */
@Composable
internal fun AvatarStack(players: List<Player>, modifier: Modifier = Modifier) {
    if (players.isEmpty()) return
    val size = avatarSizeForHeight(if (players.size == 1) 34.dp else 27.dp)
    Row(modifier) {
        players.forEachIndexed { i, p ->
            PlayerAvatar(p.avatar, size, if (i == 0) Modifier else Modifier.offset(x = -(size / 3) * i))
        }
    }
}

/** A bar (0–1 of the width) with a round data end over a faint track. */
@Composable
internal fun StatBar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(5.dp)
    Box(modifier.fillMaxWidth().height(10.dp).clip(shape).background(Scan7Theme.colors.lineSubtle)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(10.dp).clip(shape).background(color))
    }
}

/** A player's line in a ranking: avatar, name, [value] (+ [sub]), and a bar of [fraction]. */
@Composable
internal fun RankedBarRow(
    player: Player,
    fraction: Float,
    barColor: Color,
    value: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    crown: Boolean = false,
    valueColor: Color = Scan7Theme.colors.text,
) {
    val colors = Scan7Theme.colors
    // Large fonts: the name needs the whole line.
    val ownLine = LocalDensity.current.fontScale > 1.2f
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = Scan7Spacing.xs),
    ) {
        PlayerAvatar(player.avatar, avatarSizeForHeight(27.dp))
        Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xs), modifier = Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    FitText(player.name, Scan7Type.text15, Modifier.weight(1f, fill = false), color = colors.text)
                    if (crown) LeaderBadge(size = 20.dp)
                }
                if (sub != null && !ownLine) Text(sub, color = colors.textMuted, style = Scan7Type.text12, maxLines = 1)
            }
            StatBar(fraction, barColor)
            if (sub != null && ownLine) Text(sub, color = colors.textMuted, style = Scan7Type.text12)
        }
        Text(value, color = valueColor, style = Scan7Type.total18.cappedScale(1.3f), textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.widthIn(min = 52.dp))
    }
}

/** A column of the histogram: the count, the bar ([fraction] of the height) and its label. */
@Composable
internal fun HistogramColumn(label: String, count: Int, fraction: Float, color: Color, modifier: Modifier = Modifier, labelColor: Color = Scan7Theme.colors.textMuted) {
    val colors = Scan7Theme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs),
        modifier = modifier,
    ) {
        Text(if (count == 0) "" else count.toString(), color = colors.text, style = Scan7Type.text12.cappedScale(1.3f), maxLines = 1)
        Box(Modifier.height(96.dp).width(28.dp), contentAlignment = Alignment.BottomCenter) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(fraction.coerceIn(0f, 1f))
                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                    .background(color),
            )
        }
        // Seven narrow columns: the axis keeps its size (TalkBack reads the whole histogram as text).
        FitText(label, Scan7Type.text11.cappedScale(1f), color = labelColor, minSize = 7.dp, textAlign = TextAlign.Center)
    }
}
