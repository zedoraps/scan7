package net.moesli.scan7.ui.theme

import android.content.Context
import android.util.TypedValue
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import androidx.core.splashscreen.R as SplashR

/**
 * Each palette's splash theme (res/values/themes.xml, colours in values / values-night) shows the
 * same ground as its Kotlin palette, in light and in dark mode ([WindowTheme]).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WindowThemeResourcesTest {
    private fun splashBackground(palette: ThemePalette): Int {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val theme = context.resources.newTheme().apply { applyStyle(palette.splashTheme, true) }
        val value = TypedValue()
        assertTrue("${palette.id}: no splash background", theme.resolveAttribute(SplashR.attr.windowSplashScreenBackground, value, true))
        return value.data
    }

    private fun assertGrounds(dark: Boolean) {
        RuntimeEnvironment.setQualifiers(if (dark) "night" else "notnight")
        for (palette in ThemePalettes) {
            assertEquals(
                "${palette.id} ${if (dark) "dark" else "light"}",
                Integer.toHexString(palette.colors(dark).ground.toArgb()),
                Integer.toHexString(splashBackground(palette)),
            )
        }
    }

    @Test
    fun lightSplashesMatchThePalettes() = assertGrounds(dark = false)

    @Test
    fun darkSplashesMatchThePalettes() = assertGrounds(dark = true)
}
