package net.moesli.scan7.ui.stats

import android.app.Application
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.stats.gameHighlights
import net.moesli.scan7.stats.gameStory
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Rewind story's swipe down (docs/dev/STATS.md) closes it, also on a card that scrolls (JVM, Robolectric). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class StoryScreenUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val players = listOf(Player(1, "Ada"), Player(2, "Bo"))
    private var closed = 0

    /** Static cards: nothing moves on by itself. */
    @Before
    fun noAnimations() {
        Settings.Global.putFloat(ApplicationProvider.getApplicationContext<Application>().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private val card = SemanticsMatcher("story card") { it.config.getOrNull(SemanticsProperties.LiveRegion) != null }

    private fun spoken() = compose.onNode(card).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()

    private fun show(font: Float = 1f) {
        var g = GameState.newGame(players, startedAt = 1, id = 1)
        repeat(4) { g = g.scorePoints(1, 60, 2).scorePoints(2, 40, 2).closeAndStartNext(2) }
        val cards = gameStory(gameHighlights(g)) { id -> players.first { it.id == id }.name }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, font)) {
                Scan7Theme { StoryScreen(cards, players.associateBy { it.id }, onClose = { closed++ }) }
            }
        }
        compose.waitForIdle()
    }

    private fun touch(block: TouchInjectionScope.() -> Unit) {
        compose.onNode(card).performTouchInput(block)
        compose.waitForIdle()
    }

    private fun toTheRace() {
        repeat(12) {
            if (RACE !in spoken()) {
                touch {
                    down(centerRight.copy(x = right - 20f))
                    up()
                }
            }
        }
        assertTrue(spoken(), RACE in spoken())
    }

    /** A drag without speed at its end. */
    private fun TouchInjectionScope.drag(dp: Int) = swipe(center, center.copy(y = center.y + dp * density), durationMillis = 800)

    @Test
    fun swipeDown_closes() {
        show()
        touch { swipeDown() }
        assertEquals(1, closed)
    }

    @Test
    fun aShortDrag_orUp_staysOpen() {
        show()
        val first = spoken()
        touch { drag(60) }
        touch { drag(-300) }
        assertEquals(0, closed)
        assertEquals("and turns no page", first, spoken())
        // The next drag starts from zero.
        touch { drag(60) }
        assertEquals(0, closed)
        touch { drag(200) }
        assertEquals(1, closed)
    }

    @Test
    fun theRaceCard_closesToo() {
        show()
        toTheRace()
        touch { swipeDown() }
        assertEquals(1, closed)
    }

    /** Large text on a short phone: the race card scrolls. Scrolling back up isn't closing; from the top it closes. */
    @Test
    @Config(qualifiers = "w360dp-h480dp")
    fun overflowingCard_scrolls_andClosesFromItsTop() {
        show(font = 2f)
        toTheRace()
        touch { swipe(bottomCenter, topCenter, 800) }
        assertEquals(0, closed)
        // Back to the top in one long drag: it scrolled, so it doesn't close.
        touch { swipe(topCenter, bottomCenter, 800) }
        assertEquals(0, closed)
        touch { swipe(topCenter, bottomCenter, 800) }
        assertEquals(1, closed)
    }

    private companion object {
        const val RACE = "The race"
    }
}
