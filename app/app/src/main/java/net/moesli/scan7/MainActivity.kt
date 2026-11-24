package net.moesli.scan7

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import net.moesli.scan7.ui.home.HomeLoading
import java.io.File
import net.moesli.scan7.camera.VolumeKeyShutter
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.debug.DebugSeedLaunch
import net.moesli.scan7.debug.ScanDemoLaunch
import net.moesli.scan7.debug.photoCapture
import net.moesli.scan7.debug.seedAndOpen
import net.moesli.scan7.detection.readBundledModels
import net.moesli.scan7.ui.nav.AppNavHost
import net.moesli.scan7.ui.nav.DebugLaunch
import net.moesli.scan7.ui.nav.Route
import net.moesli.scan7.ui.text.AppLocales
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.ThemeChoice
import net.moesli.scan7.ui.theme.ThemeSettings
import net.moesli.scan7.ui.theme.WindowTheme
import net.moesli.scan7.ui.theme.currentThemeChoice
import net.moesli.scan7.ui.theme.systemDark

/**
 * DEBUG BUILDS ONLY: `adb shell am start -n net.moesli.scan7/.MainActivity --es debug_photo <path>`
 * opens "Detect from photo" on that image file without going through the photo picker. The file must
 * be readable by the app, e.g. in its internal files dir:
 *   adb push x.jpg /data/local/tmp/ && adb shell run-as net.moesli.scan7 cp /data/local/tmp/x.jpg files/
 *   ... --es debug_photo /data/data/net.moesli.scan7/files/x.jpg
 */
private const val EXTRA_DEBUG_PHOTO = "debug_photo"

/** DEBUG BUILDS ONLY: `--ez debug_cpu true` runs the detector on CPU instead of GPU. */
private const val EXTRA_DEBUG_CPU = "debug_cpu"

/**
 * DEBUG BUILDS ONLY: `--es debug_game_photo <path>` makes every camera scan in the real game flow
 * (card Scan, Scan next, Rescan) open the review on that photo file (real detector) instead of the
 * live camera, e.g. on an emulator (for as long as this activity instance lives).
 */
private const val EXTRA_DEBUG_GAME_PHOTO = "debug_game_photo"

class MainActivity : ComponentActivity() {
    // API 29–32 only: applies the in-app language choice (API 33+ uses per-app locales).
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocales.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Branded splash on every API level (Theme.Scan7.Starting → Theme.Scan7; API 33+: the palette's).
        // It stays up while Home loads its data (HomeLoading), so a cold start goes splash → Home
        // with its Resume card, not splash → empty ground → Home.
        val shownAt = SystemClock.uptimeMillis()
        installSplashScreen().setKeepOnScreenCondition {
            HomeLoading.waiting && SystemClock.uptimeMillis() - shownAt < HomeLoading.MAX_SPLASH_MS
        }
        // The player's light / dark window theme, before super.onCreate builds the window.
        WindowTheme.setWindowTheme(this)
        super.onCreate(savedInstanceState)
        // Edge-to-edge, window background, night mode + splash for the next start (ThemedWindow keeps them current).
        val themeChoice = ThemeSettings.choice(this)
        applyWindowTheme(themeChoice, themeChoice.isDark(systemDark()))
        // Notification categories, visible in Android's settings before the first share; recreated with the app's language.
        AppGraph.radio.onAppStart(this)
        if (BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_DEBUG_CPU, false)) {
            net.moesli.scan7.detection.DetectorHolder.forceCpu = true
        }
        val debugPhoto: Uri? = if (BuildConfig.DEBUG) {
            intent.getStringExtra(EXTRA_DEBUG_PHOTO)?.let { Uri.fromFile(File(it)) }
        } else {
            null
        }
        // DEBUG: --es debug_scan_photo <path> / --es debug_scan_demo <variant> (see ScanFlowDemoScreen).
        val scanDemo = if (BuildConfig.DEBUG) ScanDemoLaunch.from(intent) else null
        // DEBUG: --es debug_seed <scenario> [--es debug_open <screen>] wipes + seeds the DB (DebugSeed.kt).
        val seed = if (BuildConfig.DEBUG) DebugSeedLaunch.from(intent) else null
        val gamePhoto = if (BuildConfig.DEBUG) intent.getStringExtra(EXTRA_DEBUG_GAME_PHOTO) ?: seed?.reviewPhoto(this) else null
        val debug = DebugLaunch(
            photo = debugPhoto,
            scanDemo = scanDemo,
            gamePhotoCapture = gamePhoto?.let { path -> { context, model -> photoCapture(context, path, model) } },
        )
        // Seed only on a fresh start (not on recreation: the saved back stack wins then).
        val seedNow = seed?.takeIf { savedInstanceState == null }
        // Multiplayer: the host's QR read by the system camera (scan7:// or scanjo://join, play manifest).
        val joinLink = intent?.data?.takeIf { it.scheme == Brand.JOIN_SCHEME && savedInstanceState == null }?.toString()
        setContent {
            Scan7Theme {
                ThemedWindow()
                val context = LocalContext.current
                val models = remember { readBundledModels(context) }
                // One call site for AppNavHost in every case: its saved back stack is keyed by its
                // position, so a recreated seeded launch (seedNow == null then) still restores it.
                val stack by produceState<List<Route>?>(null) { if (seedNow != null) value = seedAndOpen(context, seedNow) }
                val seeded = stack
                if (seedNow != null && seeded == null) {
                    Box(Modifier.fillMaxSize().background(Scan7Theme.colors.ground))
                } else {
                    AppNavHost(
                        debug = if (seeded == null) debug else DebugLaunch(debug.photo, debug.scanDemo, debug.gamePhotoCapture, seeded),
                        models = models,
                        joinLink = joinLink,
                    )
                }
            }
        }
    }

    // Volume down = shutter while a scan camera is open (VolumeKeyShutter); otherwise the volume as usual.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = VolumeKeyShutter.dispatch(event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = VolumeKeyShutter.dispatch(event) || super.onKeyUp(keyCode, event)

    private var appliedTheme: Pair<ThemeChoice, Boolean>? = null

    private fun applyWindowTheme(choice: ThemeChoice, dark: Boolean) {
        if (appliedTheme == choice to dark) return
        appliedTheme = choice to dark
        WindowTheme.apply(this, choice, dark)
    }

    /** Keeps the window and the system pieces ([WindowTheme]) on the theme when it changes. */
    @Composable
    private fun ThemedWindow() {
        val choice = currentThemeChoice()
        val dark = Scan7Theme.isDark
        SideEffect { applyWindowTheme(choice, dark) }
    }
}
