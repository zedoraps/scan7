package net.moesli.scan7.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/**
 * One choice of a few [options]: an M3 `SingleChoiceSegmentedButtonRow` in the Scan7 colors (selected
 * = cyan). [spoken] replaces a label for TalkBack (no arrow glyphs). All segments share one text
 * size ([fitButtonRow]): labels shrink together and wrap only between words ("Nächster / Spieler"),
 * never inside one; a label may carry its own break ("↺ Gegen-\nuhrzeigersinn"). [fitOneLine]
 * never wraps (one-word tabs like "Pattern"). Four or more options that would get too small in one
 * row (large text, German) split into rows of two. Used by the round menu settings, New game's game
 * options, the avatar editor and the theme sheet.
 */
@Composable
fun <T> SegmentedChoice(
    options: List<T>,
    selected: T,
    label: (T) -> UiText,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    spoken: ((T) -> UiText)? = null,
    fitOneLine: Boolean = false,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val texts = options.map { label(it).resolve() }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = maxWidth
        val layout = remember(texts, width, density, fitOneLine) {
            val widthAt1 = { text: String ->
                text.lines().maxOf { measurer.measure(it, Scan7Type.text13, softWrap = false, maxLines = 1).size.width }.toFloat()
            }
            fun fit(perRow: Int) = fitButtonRow(
                texts.map { ButtonLabelSpec(it, with(density) { (width / perRow - SegmentLabelInset).toPx() }) },
                widthAt1,
                allowBreak = !fitOneLine,
            )
            val one = fit(texts.size)
            // Two rows of two at a readable size rather than four tiny segments.
            if (texts.size >= 4 && one.scale < GRID_BELOW_SCALE) SegmentLayout(fit(2), perRow = 2) else SegmentLayout(one, perRow = texts.size)
        }
        val full = Scan7Type.text13.fontSize
        val size = (full * layout.fit.scale).let { if (it.value < MIN_SEGMENT_TEXT) MIN_SEGMENT_TEXT.sp else it }
        val base = Scan7Type.text13
        val style = base.copy(fontSize = size, lineHeight = if (base.lineHeight.isSp) base.lineHeight * layout.fit.scale else base.lineHeight)
        val rows = options.indices.chunked(layout.perRow)
        Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s)) {
            rows.forEach { row ->
                SegmentedRow(
                    options = row.map { options[it] },
                    texts = row.map { layout.fit.texts[it] },
                    selected = selected,
                    onSelect = onSelect,
                    spoken = spoken,
                    style = style,
                )
            }
        }
    }
}

private data class SegmentLayout(val fit: ButtonRowFit, val perRow: Int)

/** The label's room inside a segment: its 12 dp padding each side, the borders and a little slack. */
private val SegmentLabelInset = 30.dp

private const val MIN_SEGMENT_TEXT = 6f

/** Four or more segments go into rows of two once one row would shrink their labels below this. */
private const val GRID_BELOW_SCALE = 0.85f

/** One row of segments with their fitted [texts] ("\n" = a break between words) at the common [style]. */
@Composable
private fun <T> SegmentedRow(
    options: List<T>,
    texts: List<String>,
    selected: T,
    onSelect: (T) -> Unit,
    spoken: ((T) -> UiText)?,
    style: TextStyle,
) {
    val colors = Scan7Theme.colors
    SingleChoiceSegmentedButtonRow(
        Modifier
            .fillMaxWidth()
            // Equal segment heights when one label wraps to two lines.
            .height(IntrinsicSize.Min),
    ) {
        options.forEachIndexed { i, option ->
            val text = texts[i]
            val description = spoken?.invoke(option)?.resolve() ?: text.replace('\n', ' ')
            SegmentedButton(
                selected = option == selected,
                onClick = { if (option != selected) onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size, RoundedCornerShape(Scan7Radii.iconButton)),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.accent,
                    activeContentColor = colors.onAccent,
                    activeBorderColor = colors.accent,
                    inactiveContainerColor = Color.Transparent,
                    inactiveContentColor = colors.text,
                    inactiveBorderColor = colors.line,
                ),
                icon = {},
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .fillMaxHeight()
                    .semantics { contentDescription = description },
            ) {
                Text(
                    text,
                    style = style,
                    maxLines = text.count { it == '\n' } + 1,
                    // Only the fitted breaks: soft wrapping would break inside a word.
                    softWrap = false,
                    // Safety net only: the common size already fits.
                    autoSize = TextAutoSize.StepBased(minFontSize = MIN_SEGMENT_TEXT.sp, maxFontSize = style.fontSize),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
        }
    }
}
