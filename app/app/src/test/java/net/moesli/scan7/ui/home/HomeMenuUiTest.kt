package net.moesli.scan7.ui.home

import android.app.Application
import android.provider.Settings
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.ui.text.AppLanguage
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Home ⋮: order of the entries, Language → system screen (33+) or the app's dialog (29–32). JVM, Robolectric. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class HomeMenuUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    private fun openMenu() {
        compose.setContent { Scan7Theme { HomeMenuButton(onAbout = {}, onProfile = {}) } }
        compose.onNodeWithContentDescription("More options").performClick()
    }

    private fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top

    @Test
    @Config(sdk = [34])
    fun profileFirst_thenThemeAndLanguage_aboutLast() {
        openMenu()
        val tops = listOf("My profile", "Theme", "Language", "About & licenses").map(::top)
        assertEquals(tops.sorted(), tops)
        assertTrue("entries are distinct rows", tops.zipWithNext().all { (a, b) -> b > a })
    }

    @Test
    @Config(sdk = [34])
    fun language_opensTheSystemPerAppLanguageScreen() {
        openMenu()
        compose.onNodeWithText("Language").performClick()
        val started = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_APP_LOCALE_SETTINGS, started.action)
        assertEquals("package:${app.packageName}", started.dataString)
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    @Config(sdk = [32])
    fun language_below33_opensTheDialog() {
        openMenu()
        compose.onNodeWithText("Language").performClick()
        assertNull(shadowOf(app).nextStartedActivity)
        compose.onNode(isDialog()).assertExists()
        compose.onNodeWithText("System default").assertIsSelected()
        compose.onNodeWithText("Deutsch").assertIsNotSelected()
    }

    @Test
    @Config(sdk = [32])
    fun dialog_aTapPicksTheLanguage() {
        val picks = mutableListOf<AppLanguage>()
        compose.setContent { Scan7Theme { LanguageDialog(AppLanguage.ENGLISH, onPick = { picks += it }, onDismiss = {}) } }
        compose.onNodeWithText("English").assertIsSelected()
        compose.onNodeWithText("Deutsch").performClick()
        assertEquals(listOf(AppLanguage.GERMAN), picks)
    }
}
