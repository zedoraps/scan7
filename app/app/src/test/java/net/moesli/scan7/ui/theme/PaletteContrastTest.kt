package net.moesli.scan7.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import net.moesli.scan7.Brand
import net.moesli.scan7.game.AvatarCatalog
import net.moesli.scan7.stats.StoryTone
import net.moesli.scan7.ui.stats.strongestBackdrop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every theme palette (light and dark) keeps the brand rules: WCAG AA for text, muted text and
 * button labels, a visible accent, and a magenta bust (never red / orange: card colours).
 */
class PaletteContrastTest {
    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun hue(c: Color): Float {
        val max = maxOf(c.red, c.green, c.blue)
        val min = minOf(c.red, c.green, c.blue)
        val d = max - min
        if (d == 0f) return 0f
        val h = when (max) {
            c.red -> 60f * (((c.green - c.blue) / d) % 6f)
            c.green -> 60f * ((c.blue - c.red) / d + 2f)
            else -> 60f * ((c.red - c.green) / d + 4f)
        }
        return if (h < 0) h + 360f else h
    }

    private fun variants() = ThemePalettes.flatMap { p -> listOf("${p.id} light" to p.light, "${p.id} dark" to p.dark) }

    private fun assertAtLeast(min: Double, fg: Color, bg: Color, what: String) {
        val ratio = contrast(fg, bg)
        assertTrue("$what: ${"%.2f".format(ratio)} < $min", ratio >= min)
    }

    @Test
    fun textReachesAaOnGroundAndSurface() {
        for ((name, c) in variants()) {
            assertAtLeast(4.5, c.text, c.ground, "$name text/ground")
            assertAtLeast(4.5, c.text, c.surface, "$name text/surface")
            assertAtLeast(4.5, c.textMuted, c.ground, "$name muted/ground")
            assertAtLeast(4.5, c.textMuted, c.surface, "$name muted/surface")
            // Finished cards are dimmed on purpose: large-text AA.
            assertAtLeast(3.0, c.textDone, c.surfaceDone, "$name textDone/surfaceDone")
        }
    }

    /** Player rows that aren't picked (SetupPlayerRow): readable, with a visible empty checkbox / radio. */
    @Test
    fun recessedPlayerRowsAreReadable() {
        for ((name, c) in variants()) {
            assertAtLeast(4.5, c.text, c.surfaceDone, "$name text/surfaceDone")
            assertAtLeast(3.0, c.textMuted, c.surfaceDone, "$name empty checkbox/row")
            assertAtLeast(3.0, c.textMuted, c.ground, "$name empty checkbox/box")
        }
    }

    @Test
    fun buttonsAndTagsAreReadable() {
        for ((name, c) in variants()) {
            assertAtLeast(4.5, c.onAccent, c.accent, "$name onAccent/accent")
            assertAtLeast(4.5, c.onBust, c.bust, "$name onBust/bust")
            assertAtLeast(4.5, c.accentText, c.accentTint, "$name accentText/accentTint")
            assertAtLeast(4.5, c.modifierInk, c.surface, "$name modifierInk/surface")
            // Accent text links, BETA tag, bust word: at least UI-component contrast.
            assertAtLeast(3.0, c.accent, c.ground, "$name accent/ground")
            assertAtLeast(3.0, c.bust, c.ground, "$name bust/ground")
            assertAtLeast(3.0, c.bust, c.surface, "$name bust/surface")
        }
    }

    @Test
    fun storyTextIsReadableOnItsTintedBackdrop() {
        for ((name, c) in variants()) {
            val bust = strongestBackdrop(c.ground, c.bust, StoryTone.BUST)
            assertAtLeast(4.5, c.text, bust, "$name text/bust backdrop")
            // Only the big number is magenta there (large text).
            assertAtLeast(3.0, c.bust, bust, "$name bust/bust backdrop")
            for (tint in AvatarCatalog.colors.map { Color(it.argb) } + c.accent) {
                assertAtLeast(4.5, c.text, strongestBackdrop(c.ground, tint, StoryTone.ACCENT), "$name text/backdrop $tint")
            }
        }
    }

    /** Home's facts: the card is the accent tint, or the plain done surface next to a Resume card. */
    @Test
    fun homeBannerIsReadable() {
        for ((name, c) in variants()) {
            for (card in listOf(c.accentTint.compositeOver(c.ground), c.surfaceDone.compositeOver(c.ground))) {
                assertAtLeast(4.5, c.text, card, "$name text/banner")
                assertAtLeast(4.5, c.accentText, card, "$name accentText/banner")
                assertAtLeast(3.0, c.bust, card, "$name bust/banner")
                // The pause glyph and the current dot.
                assertAtLeast(3.0, c.textMuted, card, "$name pause/banner")
                assertAtLeast(3.0, c.accent, card, "$name dot/banner")
            }
        }
    }

    @Test
    fun bustIsMagentaNeverRedOrOrange() {
        for ((name, c) in variants()) {
            val h = hue(c.bust)
            assertTrue("$name bust hue $h", h in 300f..345f)
        }
    }

    @Test
    fun brandPaletteIsFirstAndTheDefault() {
        assertEquals(BrandPalette.id, ThemePalettes.first().id)
        assertEquals(ThemeChoice(BrandPalette.id, Brand.DEFAULT_THEME_MODE), ThemeChoice.Default)
        assertEquals(ThemePalettes.size, ThemePalettes.map { it.id }.toSet().size)
        assertEquals(BrandPalette.id, paletteById("no-such-palette").id)
    }

    @Test
    fun scanBoxIsTheBrandsInEveryPalette() {
        for ((name, c) in variants()) {
            assertEquals(name, BrandScanBox, c.scanBox)
            assertEquals(name, Color.White, c.scanBoxOutline)
        }
    }

    @Test
    fun modeResolvesDark() {
        val choice = ThemeChoice.Default
        assertTrue(choice.copy(mode = ThemeMode.DARK).isDark(systemDark = false))
        assertTrue(!choice.copy(mode = ThemeMode.LIGHT).isDark(systemDark = true))
        assertTrue(choice.copy(mode = ThemeMode.SYSTEM).isDark(systemDark = true))
        assertTrue(!choice.copy(mode = ThemeMode.SYSTEM).isDark(systemDark = false))
    }
}
