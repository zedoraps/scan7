package net.moesli.scan7.ui.theme

import androidx.annotation.StringRes
import androidx.annotation.StyleRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import net.moesli.scan7.R

/** Light or dark: follow the system, or always one of them (Home ⋮ → Theme). */
enum class ThemeMode(val id: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
    ;

    companion object {
        fun fromId(id: String?): ThemeMode? = entries.firstOrNull { it.id == id }
    }
}

/**
 * A colour palette with a light and a dark variant (Home ⋮ → Theme). [id] is stored in prefs, so
 * never rename one. [lightScheme] / [darkScheme] override the Material roles derived by
 * [colorSchemeFor] (Deep Cyan dark keeps its hand-tuned scheme). [splashTheme] is its launch
 * splash (res/values/themes.xml, background = its ground in light / values-night; [WindowTheme]).
 */
@Immutable
class ThemePalette(
    val id: String,
    @StringRes val name: Int,
    @StyleRes val splashTheme: Int,
    val light: Scan7Colors,
    val dark: Scan7Colors,
    private val lightScheme: ColorScheme? = null,
    private val darkScheme: ColorScheme? = null,
) {
    fun colors(dark: Boolean): Scan7Colors = if (dark) this.dark else light

    fun scheme(dark: Boolean): ColorScheme =
        (if (dark) darkScheme else lightScheme) ?: colorSchemeFor(colors(dark), dark)
}

/** Every palette of this app: the brand's own first (the default), then the shared ones. */
val ThemePalettes: List<ThemePalette> by lazy { listOf(BrandPalette) + sharedPalettes(BrandScanBox) }

fun paletteById(id: String?): ThemePalette = ThemePalettes.firstOrNull { it.id == id } ?: BrandPalette

/**
 * Material roles for the restyled M3 components (sheets, menus, dialogs, segmented buttons) from
 * the brand tokens. Containers are all [Scan7Colors.surface]: the app draws its own cards.
 */
fun colorSchemeFor(c: Scan7Colors, dark: Boolean): ColorScheme = with(c) {
    if (dark) {
        darkColorScheme(
            primary = accent, onPrimary = onAccent, primaryContainer = accentTint, onPrimaryContainer = accentText,
            secondary = textMuted, onSecondary = ground, tertiary = accent, onTertiary = onAccent,
            background = ground, onBackground = text, surface = surface, onSurface = text,
            surfaceVariant = surface, onSurfaceVariant = textMuted, surfaceTint = accent,
            inverseSurface = text, inverseOnSurface = ground, error = bust, onError = onBust,
            outline = line, outlineVariant = lineSubtle, scrim = Color.Black,
            surfaceBright = surface, surfaceDim = ground, surfaceContainerLowest = ground, surfaceContainerLow = surfaceDone,
            surfaceContainer = surface, surfaceContainerHigh = surface, surfaceContainerHighest = surface,
        )
    } else {
        lightColorScheme(
            primary = accent, onPrimary = onAccent, primaryContainer = accentTint, onPrimaryContainer = accentText,
            secondary = textMuted, onSecondary = surface, tertiary = accent, onTertiary = onAccent,
            background = ground, onBackground = text, surface = surface, onSurface = text,
            surfaceVariant = ground, onSurfaceVariant = textMuted, surfaceTint = accent,
            inverseSurface = text, inverseOnSurface = ground, error = bust, onError = onBust,
            outline = line, outlineVariant = lineSubtle, scrim = Color.Black,
            surfaceBright = surface, surfaceDim = ground, surfaceContainerLowest = surface, surfaceContainerLow = ground,
            surfaceContainer = surface, surfaceContainerHigh = surface, surfaceContainerHighest = surface,
        )
    }
}

/*
 * Shared palettes (both apps). Rules for every palette (brand/BRAND.md): text and muted text reach
 * WCAG AA (≥ 4.5:1) on ground and surface; bust is a magenta (never red/orange: card colours) and
 * is always shown with its word / icon; the camera's scan box is the brand's ([scanBox], with the
 * white outline) in every palette. Contrast checks: PaletteContrastTest.
 */

/** Light-mode ink of the orange modifier cards (the dark-mode orange is too light on white). */
private val ModifierInkLight = Color(0xFF9A5200)
private val ModifierLineLight = Color(0xFFE8C9A2)

internal fun sharedPalettes(scanBox: Color): List<ThemePalette> = listOf(
    ThemePalette(
        id = "forest",
        name = R.string.theme_palette_forest,
        splashTheme = R.style.Theme_Scan7_Starting_Forest,
        light = Scan7Colors(
            ground = Color(0xFFEEF5F0), surface = Color(0xFFFFFFFF), surfaceDone = Color(0xFFE2ECE5),
            line = Color(0xFFB9CFC1), lineSubtle = Color(0xFFD3E2D8), lineSubtleDone = Color(0xFFD9E5DD),
            openOutline = Color(0xFF8AA595),
            text = Color(0xFF0D2117), textMuted = Color(0xFF45604F), textDone = Color(0xFF546B5D),
            accent = Color(0xFF1A7A4A), accentTint = Color(0xFFD4EEDE), accentText = Color(0xFF14663D),
            onAccent = Color(0xFFFFFFFF), bust = Color(0xFFC2206B), onBust = Color(0xFFFFFFFF),
            warning = Color(0xFF0D2117), scanBox = scanBox,
            scanLabelBackground = Color(0xFFEEF5F0).copy(alpha = 0.8f),
            modifierInk = ModifierInkLight, modifierLine = ModifierLineLight,
        ),
        dark = Scan7Colors(
            ground = Color(0xFF0B1912), surface = Color(0xFF14281E), surfaceDone = Color(0xFF0F1F17),
            line = Color(0xFF2A4A3A), lineSubtle = Color(0xFF20392D), lineSubtleDone = Color(0xFF132A20),
            openOutline = Color(0xFF3B5E4C),
            text = Color(0xFFEAF5EE), textMuted = Color(0xFF98B4A4), textDone = Color(0xFF809C8C),
            accent = Color(0xFF5EDB9B), accentTint = Color(0xFF123D29), accentText = Color(0xFF5EDB9B),
            onAccent = Color(0xFF0B1912), bust = Color(0xFFFF5CA8), onBust = Color(0xFF0B1912),
            warning = Color(0xFFEAF5EE), scanBox = scanBox,
            scanLabelBackground = Color(0xFF0B1912).copy(alpha = 0.75f),
        ),
    ),
    ThemePalette(
        id = "sunset",
        name = R.string.theme_palette_sunset,
        splashTheme = R.style.Theme_Scan7_Starting_Sunset,
        light = Scan7Colors(
            ground = Color(0xFFFBF3EE), surface = Color(0xFFFFFFFF), surfaceDone = Color(0xFFF3E6DF),
            line = Color(0xFFE2CCC2), lineSubtle = Color(0xFFEEDFD8), lineSubtleDone = Color(0xFFF0E4DE),
            openOutline = Color(0xFFB89B95),
            text = Color(0xFF2A1420), textMuted = Color(0xFF6B4F5D), textDone = Color(0xFF775D6A),
            accent = Color(0xFF8A5A00), accentTint = Color(0xFFF8E8C4), accentText = Color(0xFF744B00),
            onAccent = Color(0xFFFFFFFF), bust = Color(0xFFC2206B), onBust = Color(0xFFFFFFFF),
            warning = Color(0xFF2A1420), scanBox = scanBox,
            scanLabelBackground = Color(0xFFFBF3EE).copy(alpha = 0.8f),
            modifierInk = Color(0xFF9A4E00), modifierLine = ModifierLineLight,
        ),
        dark = Scan7Colors(
            ground = Color(0xFF1A0F1F), surface = Color(0xFF2A1A33), surfaceDone = Color(0xFF201427),
            line = Color(0xFF4A3354), lineSubtle = Color(0xFF3A2844), lineSubtleDone = Color(0xFF261A2E),
            openOutline = Color(0xFF5C4468),
            text = Color(0xFFFBF0EC), textMuted = Color(0xFFC6AEBB), textDone = Color(0xFFA48D9A),
            accent = Color(0xFFFFC857), accentTint = Color(0xFF45331C), accentText = Color(0xFFFFC857),
            onAccent = Color(0xFF1A0F1F), bust = Color(0xFFFF5CA8), onBust = Color(0xFF1A0F1F),
            warning = Color(0xFFFBF0EC), scanBox = scanBox,
            scanLabelBackground = Color(0xFF1A0F1F).copy(alpha = 0.75f),
        ),
    ),
    ThemePalette(
        id = "graphite",
        name = R.string.theme_palette_graphite,
        splashTheme = R.style.Theme_Scan7_Starting_Graphite,
        light = Scan7Colors(
            ground = Color(0xFFF2F3F4), surface = Color(0xFFFFFFFF), surfaceDone = Color(0xFFE7E9EB),
            line = Color(0xFFC9CDD2), lineSubtle = Color(0xFFDDE0E3), lineSubtleDone = Color(0xFFE1E3E6),
            openOutline = Color(0xFF979CA3),
            text = Color(0xFF15171A), textMuted = Color(0xFF555A61), textDone = Color(0xFF61666D),
            accent = Color(0xFF4E6B00), accentTint = Color(0xFFE3F2C2), accentText = Color(0xFF425A00),
            onAccent = Color(0xFFFFFFFF), bust = Color(0xFFC2206B), onBust = Color(0xFFFFFFFF),
            warning = Color(0xFF15171A), scanBox = scanBox,
            scanLabelBackground = Color(0xFFF2F3F4).copy(alpha = 0.8f),
            modifierInk = ModifierInkLight, modifierLine = ModifierLineLight,
        ),
        dark = Scan7Colors(
            ground = Color(0xFF111214), surface = Color(0xFF1C1E21), surfaceDone = Color(0xFF16181A),
            line = Color(0xFF34373C), lineSubtle = Color(0xFF2A2C30), lineSubtleDone = Color(0xFF1E2023),
            openOutline = Color(0xFF474B51),
            text = Color(0xFFECEEF0), textMuted = Color(0xFF9CA1A8), textDone = Color(0xFF868B92),
            accent = Color(0xFFC6F432), accentTint = Color(0xFF2F3A12), accentText = Color(0xFFC6F432),
            onAccent = Color(0xFF111214), bust = Color(0xFFFF5CA8), onBust = Color(0xFF111214),
            warning = Color(0xFFECEEF0), scanBox = scanBox,
            scanLabelBackground = Color(0xFF111214).copy(alpha = 0.75f),
        ),
    ),
    ThemePalette(
        id = "lagoon",
        name = R.string.theme_palette_lagoon,
        splashTheme = R.style.Theme_Scan7_Starting_Lagoon,
        light = Scan7Colors(
            ground = Color(0xFFECF6F5), surface = Color(0xFFFFFFFF), surfaceDone = Color(0xFFDFEEEC),
            line = Color(0xFFB5D3D0), lineSubtle = Color(0xFFD0E4E2), lineSubtleDone = Color(0xFFD6E8E6),
            openOutline = Color(0xFF86A9A6),
            text = Color(0xFF0B2324), textMuted = Color(0xFF466664), textDone = Color(0xFF557371),
            accent = Color(0xFF00706A), accentTint = Color(0xFFCDEDEA), accentText = Color(0xFF005E59),
            onAccent = Color(0xFFFFFFFF), bust = Color(0xFFC2206B), onBust = Color(0xFFFFFFFF),
            warning = Color(0xFF0B2324), scanBox = scanBox,
            scanLabelBackground = Color(0xFFECF6F5).copy(alpha = 0.8f),
            modifierInk = ModifierInkLight, modifierLine = ModifierLineLight,
        ),
        dark = Scan7Colors(
            ground = Color(0xFF071A1C), surface = Color(0xFF0E2A2D), surfaceDone = Color(0xFF0A2023),
            line = Color(0xFF22474B), lineSubtle = Color(0xFF1A3A3D), lineSubtleDone = Color(0xFF102B2E),
            openOutline = Color(0xFF335D61),
            text = Color(0xFFE6F6F4), textMuted = Color(0xFF93B9B5), textDone = Color(0xFF7DA19D),
            accent = Color(0xFF3FE0C5), accentTint = Color(0xFF0E3D38), accentText = Color(0xFF3FE0C5),
            onAccent = Color(0xFF071A1C), bust = Color(0xFFFF5CA8), onBust = Color(0xFF071A1C),
            warning = Color(0xFFE6F6F4), scanBox = scanBox,
            scanLabelBackground = Color(0xFF071A1C).copy(alpha = 0.75f),
        ),
    ),
    ThemePalette(
        id = "contrast",
        name = R.string.theme_palette_contrast,
        splashTheme = R.style.Theme_Scan7_Starting_Contrast,
        light = Scan7Colors(
            ground = Color(0xFFFFFFFF), surface = Color(0xFFF2F2F2), surfaceDone = Color(0xFFE8E8E8),
            line = Color(0xFF595959), lineSubtle = Color(0xFF8C8C8C), lineSubtleDone = Color(0xFF8C8C8C),
            openOutline = Color(0xFF595959),
            text = Color(0xFF000000), textMuted = Color(0xFF2E2E2E), textDone = Color(0xFF404040),
            accent = Color(0xFF005468), accentTint = Color(0xFFCCF1F8), accentText = Color(0xFF00414F),
            onAccent = Color(0xFFFFFFFF), bust = Color(0xFFA3004F), onBust = Color(0xFFFFFFFF),
            warning = Color(0xFF000000), scanBox = scanBox,
            scanLabelBackground = Color(0xFFFFFFFF).copy(alpha = 0.85f),
            modifierInk = Color(0xFF7A3E00), modifierLine = Color(0xFF7A3E00),
        ),
        dark = Scan7Colors(
            ground = Color(0xFF000000), surface = Color(0xFF121212), surfaceDone = Color(0xFF0A0A0A),
            line = Color(0xFF8C8C8C), lineSubtle = Color(0xFF5C5C5C), lineSubtleDone = Color(0xFF5C5C5C),
            openOutline = Color(0xFF8C8C8C),
            text = Color(0xFFFFFFFF), textMuted = Color(0xFFD6D6D6), textDone = Color(0xFFC2C2C2),
            accent = Color(0xFF4DE8FF), accentTint = Color(0xFF003840), accentText = Color(0xFF7FEEFF),
            onAccent = Color(0xFF000000), bust = Color(0xFFFF6EB8), onBust = Color(0xFF000000),
            warning = Color(0xFFFFFFFF), scanBox = scanBox,
            scanLabelBackground = Color(0xFF000000).copy(alpha = 0.8f),
            modifierInk = Color(0xFFFFC27A), modifierLine = Color(0xFFFFC27A),
        ),
    ),
)
