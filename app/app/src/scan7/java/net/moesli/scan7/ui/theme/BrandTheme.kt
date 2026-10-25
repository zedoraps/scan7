package net.moesli.scan7.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.moesli.scan7.R

/*
 * Scan7's brand pieces for the shared theme (ui/theme/Theme.kt, Type.kt, Palettes.kt): the "Deep
 * Cyan" palette (dark = the brand look and the default, plus a light variant), Unbounded as the
 * display font, the cyan "7" icon. Scanjo's are in src/scanjo.
 */

/** Unbounded (OFL): round number, totals, primary button labels, wordmark. */
val DisplayFont = FontFamily(
    Font(R.font.unbounded_semibold, FontWeight.SemiBold),
    Font(R.font.unbounded_bold, FontWeight.Bold),
)

/** Camera overlay in every palette: cyan with the white outline (visible on the light-blue Freeze card). */
internal val BrandScanBox: Color = Scan7Accent

/** Deep Cyan, light variant (same hues, darker cyan / magenta so text and buttons reach WCAG AA on white). */
private val DeepCyanLight = Scan7Colors(
    ground = Color(0xFFEEF3F8),
    surface = Color(0xFFFFFFFF),
    surfaceDone = Color(0xFFE3EAF1),
    line = Color(0xFFB8C7D8),
    lineSubtle = Color(0xFFD3DEEA),
    lineSubtleDone = Color(0xFFDAE3EC),
    openOutline = Color(0xFF8DA1B9),
    text = Color(0xFF0A1220),
    textMuted = Color(0xFF4A5A70),
    textDone = Color(0xFF5C6B80),
    accent = Color(0xFF00758E),
    accentTint = Color(0xFFD2F0F7),
    accentText = Color(0xFF00627A),
    onAccent = Color(0xFFFFFFFF),
    bust = Color(0xFFC2206B),
    onBust = Color(0xFFFFFFFF),
    warning = Color(0xFF0A1220),
    scanBox = BrandScanBox,
    scanLabelBackground = Color(0xFFEEF3F8).copy(alpha = 0.8f),
    modifierInk = Color(0xFF9A5200),
    modifierLine = Color(0xFFE8C9A2),
)

/** Scan7's own palette (first in the theme picker, the default): dark = today's brand look. */
// Lazy: Scan7ColorScheme is declared further down (top-level vals initialise in file order).
internal val BrandPalette: ThemePalette by lazy {
    ThemePalette(
        id = "deep_cyan",
        name = R.string.theme_palette_brand,
        splashTheme = R.style.Theme_Scan7_Starting_Brand,
        light = DeepCyanLight,
        dark = Scan7Colors(),
        darkScheme = Scan7ColorScheme,
    )
}

/**
 * Material 3 roles mapped onto the dark Deep Cyan palette (hand-tuned; the light variant and the
 * shared palettes use [colorSchemeFor]). Dynamic color is off so the brand wins.
 */
private val Scan7ColorScheme = darkColorScheme(
    primary = Scan7Accent,
    onPrimary = Scan7Ground,
    primaryContainer = Scan7AccentContainer,
    onPrimaryContainer = Scan7OnAccentContainer,
    inversePrimary = Color(0xFF006879),
    secondary = Scan7TextMuted,
    onSecondary = Scan7Ground,
    secondaryContainer = Scan7SurfaceHighest,
    onSecondaryContainer = Scan7Text,
    tertiary = Scan7Accent,
    onTertiary = Scan7Ground,
    tertiaryContainer = Scan7AccentContainer,
    onTertiaryContainer = Scan7OnAccentContainer,
    background = Scan7Ground,
    onBackground = Scan7Text,
    surface = Scan7Surface,
    onSurface = Scan7Text,
    surfaceVariant = Scan7SurfaceHigh,
    onSurfaceVariant = Scan7TextMuted,
    surfaceTint = Scan7Accent,
    inverseSurface = Scan7Text,
    inverseOnSurface = Scan7Ground,
    error = Scan7Bust,
    onError = Scan7Ground,
    errorContainer = Scan7BustContainer,
    onErrorContainer = Scan7OnBustContainer,
    outline = Scan7Outline,
    outlineVariant = Scan7OutlineVariant,
    scrim = Color.Black,
    surfaceBright = Scan7SurfaceBright,
    surfaceDim = Scan7Ground,
    surfaceContainerLowest = Scan7SurfaceLowest,
    surfaceContainerLow = Scan7SurfaceLow,
    surfaceContainer = Scan7Surface,
    surfaceContainerHigh = Scan7SurfaceHigh,
    surfaceContainerHighest = Scan7SurfaceHighest,
)

/** App icon (prototype header SVG, viewBox 100): cyan tile, dark card with the "7", scan line. */
@Composable
fun AppIcon(modifier: Modifier = Modifier, size: Dp = 32.dp) {
    val c = Scan7Theme.colors
    val seven = Path().apply {
        moveTo(42f, 35f)
        relativeLineTo(16f, 0f)
        relativeLineTo(-9f, 25f)
    }
    Canvas(modifier.size(size)) {
        scale(this.size.width / 100f, pivot = Offset.Zero) {
            drawRoundRect(c.accent, size = Size(100f, 100f), cornerRadius = CornerRadius(24f))
            rotate(-8f, pivot = Offset(50f, 50f)) {
                drawRoundRect(c.ground, topLeft = Offset(30f, 20f), size = Size(40f, 60f), cornerRadius = CornerRadius(7f))
                drawPath(seven, c.accent, style = Stroke(9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawRoundRect(c.text, topLeft = Offset(12f, 66f), size = Size(76f, 10f), cornerRadius = CornerRadius(5f))
                drawRoundRect(
                    c.ground,
                    topLeft = Offset(12f, 66f),
                    size = Size(76f, 10f),
                    cornerRadius = CornerRadius(5f),
                    style = Stroke(2.5f),
                )
            }
        }
    }
}

