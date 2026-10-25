package net.moesli.scan7.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import net.moesli.scan7.ui.components.PressDim

/**
 * Material 3 shapes on the handoff radii, for the M3 components we restyle (sheet, menus,
 * snackbar, dialogs): tags 6, in-card actions 8, icon buttons 12, cards / sheets 18.
 */
private val Scan7Shapes = Shapes(
    extraSmall = RoundedCornerShape(Scan7Radii.tagCard),
    small = RoundedCornerShape(Scan7Radii.actionCard),
    medium = RoundedCornerShape(Scan7Radii.iconButton),
    large = RoundedCornerShape(Scan7Radii.cardLarge),
    extraLarge = RoundedCornerShape(Scan7Radii.cardLarge),
)

/** Whether the app theme is dark now (Scan7 by default always, Scanjo after the system; Home ⋮ → Theme). */
@Composable
@ReadOnlyComposable
fun brandIsDark(): Boolean = LocalScan7Dark.current

private val LocalScan7Dark = staticCompositionLocalOf { true }

/** The stored theme setting ([ThemeSettings]); the brand default in previews. */
@Composable
fun currentThemeChoice(): ThemeChoice {
    if (LocalInspectionMode.current) return ThemeChoice.Default
    return ThemeSettings.choice(LocalContext.current)
}

/**
 * The app theme: the chosen palette ([ThemePalettes]: the brand's own from src/<brand>/…/BrandTheme.kt,
 * then the shared ones) in its light or dark variant after [choice]'s mode; brand fonts and icon
 * from BrandTheme.kt; no dynamic color. No Material ripple anywhere: M3 components get none
 * (`LocalRippleConfiguration` null) and plain `clickable`s get the Scan7 [PressDim]. System bar
 * icons and the window background follow in MainActivity.
 */
@Composable
fun Scan7Theme(choice: ThemeChoice = currentThemeChoice(), content: @Composable () -> Unit) {
    val dark = choice.isDark(isSystemInDarkTheme())
    val palette = choice.palette
    CompositionLocalProvider(LocalScan7Colors provides palette.colors(dark), LocalScan7Dark provides dark) {
        MaterialTheme(
            colorScheme = palette.scheme(dark),
            typography = Scan7Typography,
            shapes = Scan7Shapes,
        ) {
            // Inside MaterialTheme: it provides its own ripple as LocalIndication.
            CompositionLocalProvider(
                LocalRippleConfiguration provides null,
                LocalIndication provides PressDim,
                content = content,
            )
        }
    }
}

/** Access to brand tokens beyond MaterialTheme, e.g. `Scan7Theme.colors.bust`. */
object Scan7Theme {
    val colors: Scan7Colors
        @Composable @ReadOnlyComposable
        get() = LocalScan7Colors.current

    /** Whether the current palette variant is the dark one. */
    val isDark: Boolean
        @Composable @ReadOnlyComposable
        get() = LocalScan7Dark.current
}
