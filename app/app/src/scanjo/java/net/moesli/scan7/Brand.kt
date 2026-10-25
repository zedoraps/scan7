package net.moesli.scan7

import net.moesli.scan7.game.GameKind
import net.moesli.scan7.ui.theme.ThemeMode

/**
 * Scanjo, the Skyjo score counter (-Pscan7.brand=scanjo, app/build.gradle.kts "Brand";
 * brand/scanjo/BRAND.md). Scan7's copy is in src/scan7.
 */
object Brand {
    /** Scheme of the QR join link (`scanjo://join…`), same as the manifest placeholder. */
    const val JOIN_SCHEME = "scanjo"

    /** Skyjo only. */
    val games: List<GameKind> = listOf(GameKind.SKYJO)

    /** Theme mode until the player picks one (Home ⋮ → Theme): Sky Day, Sky Night when the system is dark. */
    val DEFAULT_THEME_MODE: ThemeMode = ThemeMode.SYSTEM

    /** Display font (ui/theme/BrandTheme.kt), named for the About notices. */
    const val DISPLAY_FONT = "Fredoka"

    /** Wordmark: "scan" + this in the accent color. */
    const val WORDMARK_ACCENT = "jo"
}
