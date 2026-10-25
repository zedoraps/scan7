package net.moesli.scan7.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.moesli.scan7.R
import net.moesli.scan7.ui.components.CheckIcon
import net.moesli.scan7.ui.components.PressDim
import net.moesli.scan7.ui.components.Scan7BottomSheet
import net.moesli.scan7.ui.components.SectionLabel
import net.moesli.scan7.ui.components.SegmentedChoice
import net.moesli.scan7.ui.text.uiText
import net.moesli.scan7.ui.theme.Scan7Colors
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type
import net.moesli.scan7.ui.theme.ThemeChoice
import net.moesli.scan7.ui.theme.ThemeMode
import net.moesli.scan7.ui.theme.ThemePalette
import net.moesli.scan7.ui.theme.ThemePalettes
import net.moesli.scan7.ui.theme.ThemeSettings
import net.moesli.scan7.ui.theme.currentThemeChoice

private val ThemeMode.label: Int
    get() = when (this) {
        ThemeMode.SYSTEM -> R.string.theme_mode_system
        ThemeMode.LIGHT -> R.string.theme_mode_light
        ThemeMode.DARK -> R.string.theme_mode_dark
    }

/**
 * Home ⋮ → Theme: light / dark mode (segmented) and the colour palette (swatches in the variant
 * shown now). A choice applies at once ([ThemeSettings], the whole app recomposes) and the sheet
 * stays open, so the player sees the result before closing it.
 */
@Composable
fun ThemeSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    ThemeSheetContent(
        choice = currentThemeChoice(),
        onChoose = { ThemeSettings.set(context, it) },
        onDismiss = onDismiss,
    )
}

@Composable
private fun ThemeSheetContent(choice: ThemeChoice, onChoose: (ThemeChoice) -> Unit, onDismiss: () -> Unit) {
    val colors = Scan7Theme.colors
    val dark = Scan7Theme.isDark
    Scan7BottomSheet(onDismiss = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(vertical = Scan7Spacing.s),
        ) {
            Text(stringResource(R.string.theme_title), color = colors.text, style = Scan7Type.headline16, modifier = Modifier.semantics { heading() })
            SectionLabel(stringResource(R.string.theme_mode_label))
            SegmentedChoice(
                options = ThemeMode.entries,
                selected = choice.mode,
                label = { uiText(it.label) },
                onSelect = { onChoose(choice.copy(mode = it)) },
            )
            SectionLabel(stringResource(R.string.theme_palette_label), Modifier.padding(top = Scan7Spacing.s))
            // Two per row: the names stay on one line at large font scales.
            Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.selectableGroup()) {
                ThemePalettes.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
                        pair.forEach { palette ->
                            PaletteSwatch(
                                palette = palette,
                                dark = dark,
                                selected = palette.id == choice.paletteId,
                                onClick = { onChoose(choice.copy(paletteId = palette.id)) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/**
 * One palette: a miniature of a screen in its own colours (ground, a card with a name line, the
 * accent button and the bust tag), its name below; the chosen one gets an accent ring and ✓.
 */
@Composable
private fun PaletteSwatch(palette: ThemePalette, dark: Boolean, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.iconButton)
    val p: Scan7Colors = palette.colors(dark)
    Column(
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
        modifier = modifier
            .clip(shape)
            .border(if (selected) 2.dp else 1.5.dp, if (selected) colors.accent else colors.line, shape)
            .selectable(selected = selected, interactionSource = null, indication = PressDim, role = Role.RadioButton, onClick = onClick)
            .padding(Scan7Spacing.s),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(Scan7Radii.actionCard))
                .background(p.ground)
                .border(1.dp, p.line, RoundedCornerShape(Scan7Radii.actionCard))
                .padding(Scan7Spacing.s),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(p.surface)
                    .padding(Scan7Spacing.xs),
            ) {
                Box(Modifier.width(36.dp).height(5.dp).background(p.text, CircleShape))
                Box(Modifier.width(24.dp).height(5.dp).background(p.textMuted, CircleShape))
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
                modifier = Modifier.align(Alignment.BottomStart),
            ) {
                Box(Modifier.width(28.dp).height(10.dp).background(p.accent, CircleShape))
                Box(Modifier.width(16.dp).height(10.dp).background(p.bust, CircleShape))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(palette.name),
                color = if (selected) colors.accent else colors.text,
                style = Scan7Type.text13,
                textAlign = TextAlign.Start,
                maxLines = 2,
                modifier = Modifier.weight(1f),
            )
            if (selected) CheckIcon(colors.accent, Modifier.size(16.dp))
        }
    }
}

@Preview
@Composable
private fun ThemeSwatchesPreview() {
    Scan7Theme {
        Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.background(Scan7Theme.colors.surface).padding(16.dp)) {
            ThemePalettes.take(2).forEachIndexed { i, palette ->
                PaletteSwatch(palette, dark = true, selected = i == 0, onClick = {}, modifier = Modifier.weight(1f))
            }
        }
    }
}
