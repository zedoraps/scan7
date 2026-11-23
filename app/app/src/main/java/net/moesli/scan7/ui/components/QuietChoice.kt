package net.moesli.scan7.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.unit.dp
import net.moesli.scan7.R
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.text.uiText
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/**
 * A quiet choice of a few one-word [options] (the round list's Seats | Points): 32 dp segments in a
 * 48 dp touch height, as wide as their labels; the selected one is a surface chip with a line border
 * and text colour, the others are muted text. No accent, so it doesn't compete with the view toggle
 * or the scan buttons. All labels share one text size and shrink together when the room is short.
 * [spoken] is each option for TalkBack.
 * Custom: M3's segmented button is at least 40 dp tall with an outline around every segment.
 */
@Composable
fun <T> QuietChoice(
    options: List<T>,
    selected: T,
    label: (T) -> UiText,
    spoken: (T) -> UiText,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Scan7Theme.colors
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val texts = options.map { label(it).resolve() }
    val base = Scan7Type.text12
    BoxWithConstraints(modifier) {
        val room = maxWidth / options.size
        val (segment, scale) = remember(texts, room, density) {
            val widest = texts.maxOf { measurer.measure(it, base, softWrap = false, maxLines = 1).size.width }
            with(density) {
                // 1 dp slack: rounding must not clip the last letter.
                val inset = SegmentPadding * 2 + 1.dp
                val width = maxOf(widest.toDp() + inset, Scan7Spacing.minTouch).coerceAtMost(room)
                width to ((width - inset).toPx() / widest).coerceIn(MIN_SCALE, 1f)
            }
        }
        val style = base.copy(
            fontSize = base.fontSize * scale,
            lineHeight = if (base.lineHeight.isSp) base.lineHeight * scale else base.lineHeight,
        )
        Row(Modifier.selectableGroup()) {
            options.forEachIndexed { i, option ->
                val active = option == selected
                val description = spoken(option).resolve()
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(segment)
                        .height(Scan7Spacing.minTouch)
                        .selectable(
                            selected = active,
                            interactionSource = null,
                            indication = PressDim,
                            role = Role.RadioButton,
                            onClick = { if (!active) onSelect(option) },
                        )
                        .semantics { contentDescription = description },
                ) {
                    val shape = RoundedCornerShape(Scan7Radii.toggleInner)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .width(segment)
                            .height(SegmentHeight)
                            .background(if (active) colors.surface else Color.Transparent, shape)
                            .border(1.dp, if (active) colors.line else Color.Transparent, shape),
                    ) {
                        Text(
                            texts[i],
                            color = if (active) colors.text else colors.textMuted,
                            style = style,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.clearAndSetSemantics {},
                        )
                    }
                }
            }
        }
    }
}

/** Visual height of a segment (the touch target is 48 dp) and its label's padding each side. */
private val SegmentHeight = 32.dp
private val SegmentPadding = 10.dp

private const val MIN_SCALE = 0.3f

@Preview(widthDp = 360)
@PreviewFontScale
@Composable
private fun QuietChoicePreview() {
    Scan7Theme {
        Box(Modifier.background(Scan7Theme.colors.ground)) {
            QuietChoice(
                options = listOf(R.string.list_sort_seats, R.string.list_sort_points),
                selected = R.string.list_sort_points,
                label = { uiText(it) },
                spoken = { uiText(it) },
                onSelect = {},
            )
        }
    }
}
