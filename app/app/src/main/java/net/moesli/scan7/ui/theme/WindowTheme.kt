package net.moesli.scan7.ui.theme

import android.app.ActivityManager
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.annotation.StyleRes
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import net.moesli.scan7.R

/**
 * The theme setting (Home ⋮ → Theme) outside Compose, so it holds "all around":
 * - light / dark: the app's night mode in the system ([UiModeManager.setApplicationNightMode],
 *   API 31+, kept by the system). The system draws the splash, and resources from values-night,
 *   in that mode from the very first frame of the next start;
 * - palette: the splash theme of the palette ([ThemePalette.splashTheme], via
 *   `SplashScreen.setSplashScreenTheme`, API 33+, kept by the system for the next starts);
 * - this window: light / dark window theme, the palette's ground as window background (behind the
 *   IME and between frames), bar icons, and the recents (task) colour.
 * Both system calls only take effect from the next start; the first start after install and
 * API 29–32 (palette) / 29–30 (mode) keep the brand's launch theme (Theme.Scan7.Starting).
 */
object WindowTheme {
    /** Activity.onCreate before super.onCreate: the window theme the window will be built with. */
    fun setWindowTheme(activity: ComponentActivity) {
        activity.setTheme(windowStyle(ThemeSettings.choice(activity).isDark(activity.systemDark())))
    }

    /** Applies [choice] in its [dark] variant to [activity]'s window and to the system (see above). */
    fun apply(activity: ComponentActivity, choice: ThemeChoice, dark: Boolean) {
        val ground = choice.palette.colors(dark).ground.toArgb()
        val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        activity.enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        // Set the icons directly too: on a switch at runtime the window still carried the start
        // theme's windowLightStatusBar, and enableEdgeToEdge alone left the old icons on some devices.
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        activity.window.setBackgroundDrawable(ground.toDrawable())
        // Platform popups created from now on (text selection toolbar) take the new mode.
        activity.theme.applyStyle(windowStyle(dark), true)
        activity.setTaskDescription(taskDescription(ground))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            activity.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(nightMode(choice.mode))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.splashScreen.setSplashScreenTheme(choice.palette.splashTheme)
        }
    }

    /** The palette's accent for things the system draws in its own colours (the share notification). */
    fun accentArgb(context: Context): Int {
        val choice = ThemeSettings.choice(context)
        return choice.palette.colors(choice.isDark(context.systemDark())).accent.toArgb()
    }

    @StyleRes
    private fun windowStyle(dark: Boolean): Int = if (dark) R.style.Theme_Scan7_Window_Dark else R.style.Theme_Scan7_Window_Light

    // SYSTEM: AUTO clears the app's own night mode, so it follows the system again.
    @RequiresApi(Build.VERSION_CODES.S)
    private fun nightMode(mode: ThemeMode): Int = when (mode) {
        ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
        ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
        ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
    }

    private fun taskDescription(ground: Int): ActivityManager.TaskDescription =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityManager.TaskDescription.Builder().setPrimaryColor(ground).setBackgroundColor(ground).build()
        } else {
            @Suppress("DEPRECATION")
            ActivityManager.TaskDescription(null, 0, ground)
        }
}

/** The (app's) night mode now; the app's own one ([WindowTheme]) when set, else the system's. */
fun Context.systemDark(): Boolean =
    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
