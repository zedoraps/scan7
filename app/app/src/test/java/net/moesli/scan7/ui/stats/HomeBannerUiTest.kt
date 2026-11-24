package net.moesli.scan7.ui.stats

import android.app.Application
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.R
import net.moesli.scan7.game.Player
import net.moesli.scan7.stats.BannerFact
import net.moesli.scan7.stats.FactKind
import net.moesli.scan7.ui.home.HomeScreen
import net.moesli.scan7.ui.home.HomeUiState
import net.moesli.scan7.ui.home.rememberHomeDateFormat
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.uiPlural
import net.moesli.scan7.ui.text.uiText
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Home's rotating facts: timing, pause, swipe, taps, TalkBack, "Remove animations" (JVM, Robolectric, test clock). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class HomeBannerUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val mia = Player(1, "Mia")
    private val ben = Player(2, "Ben")
    private val night = StatsTeaserUi(0, uiPlural(R.plurals.story_games, 4), uiText(R.string.stats_teaser_won, "Mia", 2), uiText(R.string.stats_teaser_won_spoken, "Mia", 2), listOf(mia))

    private fun fact(kind: FactKind, line: UiText?, vararg players: Player) =
        BannerFactUi(BannerFact(kind, players.map { it.id }, uiText(R.string.stats_record_hot_streak), line, value = line?.let { UiText.Raw("7") }), players.toList())

    private val streak = fact(FactKind.HOT_STREAK, uiText(R.string.banner_hot_streak_1, "Mia", 7), mia)
    private val rivals = fact(FactKind.RIVALS, uiText(R.string.banner_rivals_2, "Mia", "Ben"), mia, ben)
    private val last = fact(FactKind.LAST_NIGHT, null)
    private val long = fact(
        FactKind.COMEBACK,
        uiText(R.string.banner_comeback_2, "Maximilian-Alexander von und zu Hohenstein", "140"),
        Player(3, "Maximilian-Alexander von und zu Hohenstein"),
    )

    private var paused by mutableStateOf(false)
    private var shown by mutableStateOf(true)
    private val opened = mutableListOf<Any>()

    private var current by mutableStateOf(emptyList<BannerFactUi>())

    /** The window of a dialog-free Home has the focus ([focused]). */
    private var focused by mutableStateOf(true)

    private val window = object : WindowInfo {
        override val isWindowFocused: Boolean get() = focused
    }

    /** Another lifecycle than the activity's (`null` = the activity's). */
    private var owner: LifecycleOwner? = null

    private fun show(vararg facts: BannerFactUi) {
        current = facts.toList()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalWindowInfo provides window, LocalLifecycleOwner provides (owner ?: LocalLifecycleOwner.current)) {
            Scan7Theme {
                Column(Modifier.width(360.dp)) {
                    if (shown) {
                        HomeBanner(
                            current,
                            night,
                            now = 0,
                            dates = rememberHomeDateFormat(),
                            paused = paused,
                            onPaused = { paused = it },
                            onStats = { opened += "stats" },
                            onPlayer = { opened += it },
                        )
                    }
                }
            }
            }
        }
        advance(100)
    }

    /** In steps: state written by taps reaches the composition only between them. */
    private fun advance(ms: Long) {
        for (step in 0 until ms step STEP_MS) {
            compose.mainClock.advanceTimeBy(minOf(STEP_MS, ms - step))
            compose.waitForIdle()
        }
    }

    private val card = SemanticsMatcher("banner") { n ->
        n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()?.startsWith("Stats. ") == true
    }

    private fun spoken(): String = compose.onNode(card).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()

    private fun noAnimations() =
        Settings.Global.putFloat(ApplicationProvider.getApplicationContext<Application>().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

    private val streakText = "Stats. Hot streak, 7. Mia: 7 rounds without a bust. Who stops this?"

    @Test
    fun everySixSeconds_aroundAndAround() {
        show(streak, rivals)
        assertEquals(streakText, spoken())
        advance(BANNER_FACT_MS - 500)
        assertEquals(streakText, spoken())
        advance(1_500)
        assertEquals("Stats. Hot streak, 7. Neck and neck: Mia and Ben.", spoken())
        advance(BANNER_FACT_MS + 1_000)
        assertEquals(streakText, spoken())
    }

    @Test
    fun noRepeatUntilAllWereShown() {
        show(streak, rivals, last, long)
        val seen = mutableListOf(spoken())
        repeat(4) {
            advance(BANNER_FACT_MS + 1_000)
            seen += spoken()
        }
        assertEquals(4, seen.take(4).toSet().size)
        assertEquals(seen[0], seen[4])
    }

    @Test
    fun restsAfterTwoRounds_aSwipeOrPlayStartsAgain() {
        show(streak, rivals)
        repeat(BANNER_ROUNDS * 2) { advance(BANNER_FACT_MS + 1_000) }
        val resting = spoken()
        advance(10 * BANNER_FACT_MS)
        assertEquals(resting, spoken())
        compose.onNodeWithContentDescription("Play the facts").performClick()
        assertEquals(false, paused)
        advance(BANNER_FACT_MS + 1_000)
        assertNotEquals(resting, spoken())
    }

    @Test
    fun pauseStops_playGoesOn() {
        show(streak, rivals)
        compose.onNodeWithContentDescription("Pause the facts").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        advance(100)
        assertTrue(paused)
        assertTrue(opened.isEmpty())
        advance(5 * BANNER_FACT_MS)
        assertEquals(streakText, spoken())
        compose.onNodeWithContentDescription("Play the facts").performClick()
        advance(BANNER_FACT_MS + 1_000)
        assertNotEquals(streakText, spoken())
    }

    @Test
    fun holdingItStill_pausesAndOpensNothingElse() {
        show(streak, rivals)
        compose.onNode(card).performTouchInput { down(center) }
        advance(3 * BANNER_FACT_MS)
        assertEquals(streakText, spoken())
        compose.onNode(card).performTouchInput { cancel() }
        advance(BANNER_FACT_MS + 1_000)
        assertNotEquals(streakText, spoken())
    }

    @Test
    fun swipeChangesByHand_bothWays() {
        paused = true
        show(streak, rivals, last)
        compose.onNode(card).performTouchInput { swipeLeft() }
        advance(2_000)
        assertTrue(spoken().contains("Neck and neck"))
        compose.onNode(card).performTouchInput { swipeRight() }
        advance(2_000)
        assertEquals(streakText, spoken())
        // Backwards past the first one: the last.
        compose.onNode(card).performTouchInput { swipeRight() }
        advance(2_000)
        assertTrue(spoken(), spoken().startsWith("Stats. Last game night: "))
        assertTrue(opened.isEmpty())
    }

    @Test
    fun tap_opensThePlayer_orStats() {
        paused = true
        show(streak, rivals, last)
        compose.onNode(card).assertHeightIsAtLeast(48.dp).performClick()
        advance(100)
        assertEquals(listOf<Any>(1L), opened)
        // Two players or the last night: Stats.
        next()
        compose.onNode(card).performClick()
        advance(100)
        next()
        compose.onNode(card).performClick()
        advance(100)
        assertEquals(listOf<Any>(1L, "stats", "stats"), opened)
    }

    private fun actions() = compose.onNode(card).fetchSemanticsNode().config[SemanticsActions.CustomActions]

    private fun next() {
        val action = actions().first { it.label == "Next fact" }
        compose.runOnIdle { action.action() }
        advance(200)
    }

    /** Back from another app starts with the first fact, also after the number of facts changed (a game was deleted). */
    @Test
    fun backFromAnotherApp_startsWithTheFirstFact_alsoWithOtherFacts() {
        paused = true
        val other = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }
        other.lifecycle.currentState = Lifecycle.State.RESUMED
        owner = other
        fun leaveAndReturn() {
            compose.runOnIdle { other.lifecycle.currentState = Lifecycle.State.CREATED }
            advance(200)
            compose.runOnIdle { other.lifecycle.currentState = Lifecycle.State.RESUMED }
            advance(200)
        }
        show(streak, rivals, last)
        next()
        leaveAndReturn()
        assertEquals(streakText, spoken())
        current = listOf(streak, rivals)
        advance(200)
        next()
        assertTrue(spoken().contains("Neck and neck"))
        leaveAndReturn()
        assertEquals(streakText, spoken())
    }

    @Test
    fun talkBack_oneNodeWithActions() {
        paused = true
        show(streak, rivals)
        assertEquals(listOf("Next fact", "Open stats"), actions().map { it.label })
        assertEquals("Open Mia's stats", compose.onNode(card).fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        compose.runOnIdle { actions().first { it.label == "Open stats" }.action() }
        assertEquals(listOf<Any>("stats"), opened)
        next()
        assertTrue(spoken().contains("Neck and neck"))
        assertEquals(listOf("Next fact"), actions().map { it.label })
        assertEquals("Open stats", compose.onNode(card).fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        // Nothing announces itself without a screen reader.
        assertNull(compose.onNode(card).fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion))
    }

    @Test
    fun touchExploration_nothingMovesByItself() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager).setTouchExplorationEnabled(true)
        show(streak, rivals)
        advance(3 * BANNER_FACT_MS)
        assertEquals(streakText, spoken())
        compose.onNodeWithContentDescription("Pause the facts").assertDoesNotExist()
        next()
        assertTrue(spoken().contains("Neck and neck"))
    }

    @Test
    fun removeAnimations_nothingMovesByItself_butASwipeDoes() {
        noAnimations()
        show(streak, rivals)
        advance(3 * BANNER_FACT_MS)
        assertEquals(streakText, spoken())
        compose.onNodeWithContentDescription("Pause the facts").assertDoesNotExist()
        compose.onNode(card).performTouchInput { swipeLeft() }
        advance(2_000)
        assertNotEquals(streakText, spoken())
    }

    @Test
    fun behindAMenuOrDialog_itStandsStill() {
        show(streak, rivals)
        focused = false
        advance(3 * BANNER_FACT_MS)
        assertEquals(streakText, spoken())
        focused = true
        advance(BANNER_FACT_MS + 1_000)
        assertNotEquals(streakText, spoken())
    }

    /** A new visit to Home (or a game deleted meanwhile): the number of facts changes while they are shown. */
    @Test
    fun theNumberOfFactsChangesWhileShown() {
        show(last, streak, rivals, long)
        repeat(3) { advance(BANNER_FACT_MS + 1_000) }
        current = listOf(last, streak)
        advance(500)
        // Starts again at the first, and goes on.
        assertTrue(spoken(), spoken().startsWith("Stats. Last game night: "))
        advance(BANNER_FACT_MS + 1_000)
        assertEquals(streakText, spoken())
        current = listOf(last, rivals, streak)
        advance(500)
        assertTrue(spoken(), spoken().startsWith("Stats. Last game night: "))
        advance(BANNER_FACT_MS + 1_000)
        assertTrue(spoken().contains("Neck and neck"))
    }

    @Test
    fun everyVisitStartsAtTheFirstFact() {
        paused = true
        show(last, streak, rivals)
        next()
        assertEquals(streakText, spoken())
        shown = false
        advance(200)
        shown = true
        advance(200)
        assertTrue(spoken(), spoken().startsWith("Stats. Last game night: "))
    }

    @Test
    fun everyFactHasTheSameHeight() {
        paused = true
        show(last, streak, long, rivals)
        val heights = List(4) {
            val h = compose.onNode(card).fetchSemanticsNode().size.height
            next()
            h
        }
        assertEquals(1, heights.toSet().size)
    }

    // ---- Home ---------------------------------------------------------------------------

    /** A build without a solo game and without a radio (Scanjo from F-Droid): no buttons below New game, no crash. */
    @Test
    fun home_withoutSoloAndJoin() {
        compose.setContent { Scan7Theme { HomeScreen(HomeUiState(null, 2), {}, {}, {}, {}, {}) } }
        compose.onNodeWithText("New game").assertExists()
        compose.onNodeWithText("Solo challenge").assertDoesNotExist()
        compose.onNodeWithText("Join a game").assertDoesNotExist()
    }

    private fun home(vararg facts: BannerFactUi) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Scan7Theme {
                HomeScreen(
                    HomeUiState(null, 2, stats = night, banner = facts.toList()),
                    {}, {}, {}, {}, {},
                    onSolo = {},
                    onStats = { opened += "stats" },
                    onPlayerStats = { opened += it },
                )
            }
        }
        advance(100)
    }

    @Test
    fun home_oneFactIsThePlainCard() {
        home(last)
        compose.onNodeWithContentDescription("Pause the facts").assertDoesNotExist()
        compose.onNode(card).performClick()
        advance(100)
        assertEquals(listOf<Any>("stats"), opened)
    }

    @Test
    fun home_twoFactsAreTheBanner() {
        home(streak, last)
        compose.onNodeWithContentDescription("Pause the facts").assertExists()
        compose.onNode(card).performClick()
        advance(100)
        assertEquals(listOf<Any>(1L), opened)
        compose.onNode(hasContentDescription("Stats. ", substring = true)).assertExists()
    }

    private companion object {
        // Whole frames (16 ms): a step is rounded up to them.
        const val STEP_MS = 160L
    }
}
