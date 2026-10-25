package net.moesli.scan7.ui.theme

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import net.moesli.scan7.Brand

/** The chosen palette ([ThemePalette.id]) and light / dark mode. */
@Immutable
data class ThemeChoice(val paletteId: String, val mode: ThemeMode) {
    val palette: ThemePalette get() = paletteById(paletteId)

    /** Dark now? [systemDark] = the system's night mode. */
    fun isDark(systemDark: Boolean): Boolean = when (mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    companion object {
        /** The brand's look: Scan7 = Deep Cyan, always dark; Scanjo = Sky after the system ([Brand]). */
        val Default: ThemeChoice get() = ThemeChoice(BrandPalette.id, Brand.DEFAULT_THEME_MODE)
    }
}

/**
 * The app theme setting (Home ⋮ → Theme), kept in prefs like the language on API 29–32
 * ([net.moesli.scan7.ui.text.AppLocales]). [choice] is snapshot state, so a change recomposes
 * [Scan7Theme] at once (no activity recreate).
 */
object ThemeSettings {
    private const val PREFS = "app_theme"
    private const val KEY_PALETTE = "palette"
    private const val KEY_MODE = "mode"

    private var loaded by mutableStateOf<ThemeChoice?>(null)

    fun choice(context: Context): ThemeChoice = loaded ?: load(context).also { loaded = it }

    fun set(context: Context, choice: ThemeChoice) {
        loaded = choice
        prefs(context).edit {
            putString(KEY_PALETTE, choice.paletteId)
            putString(KEY_MODE, choice.mode.id)
        }
    }

    private fun load(context: Context): ThemeChoice {
        val prefs = prefs(context)
        val default = ThemeChoice.Default
        return ThemeChoice(
            // An unknown id (a palette removed later) falls back to the brand palette.
            paletteId = paletteById(prefs.getString(KEY_PALETTE, null)).id,
            mode = ThemeMode.fromId(prefs.getString(KEY_MODE, null)) ?: default.mode,
        )
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
