package net.moesli.scan7.ui.scan

import android.Manifest
import android.graphics.Bitmap
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Duration
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.Scan7Database
import net.moesli.scan7.detection.Box
import net.moesli.scan7.detection.Detection
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.ResultSource
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.skyjo.SkyjoCard
import net.moesli.scan7.ui.components.PlayerUi
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/**
 * Switching between the manual entry and the camera inside the scan flow (JVM, Robolectric): the
 * camera permission isn't granted, its dialog is recorded and answered by [registry].
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class ScanTypeSwitchUiTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: Scan7Database

    @Before
    fun setUp() {
        db = Scan7Database.inMemory(ApplicationProvider.getApplicationContext())
        AppGraph.overrideForTests(db, GameRepository(db, trainingScansAllowed = false))
    }

    @After
    fun tearDown() {
        AppGraph.overrideForTests(null, null)
        db.close()
    }

    /** The answer to the system's permission dialog (`null` = it stays open). */
    private var answer: Boolean? = null
    private var answerAfterMs = 2_000L
    private var lastRequest = 0
    private val asked = mutableListOf<Any?>()
    private val registry = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                asked += input
                lastRequest = requestCode
                answer?.let {
                    ShadowSystemClock.advanceBy(Duration.ofMillis(answerAfterMs))
                    dispatchResult(requestCode, it)
                }
            }
        }
    }

    private val anna = PlayerUi("Anna", Avatar("happy", "dots", "violet"), total = 88, id = "1")
    private val results = mutableListOf<ScanOutcome>()
    private val skyjoResults = mutableListOf<Pair<List<SkyjoCard>, ResultSource>>()
    private var cancelled = 0

    private var dispatcher: OnBackPressedDispatcher? = null

    private fun show(tester: StateRestorationTester? = null, content: @Composable () -> Unit) {
        val all: @Composable () -> Unit = {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registry) { Scan7Theme { content() } }
        }
        if (tester != null) tester.setContent(all) else compose.setContent(all)
    }

    private fun flow(fresh: FreshEntry, capture: ScanCapture? = null, edit: List<Card>? = null, tester: StateRestorationTester? = null) = show(tester) {
        ScanFlowContent(
            player = anna,
            onResult = { results += it },
            onCancel = { cancelled++ },
            modifier = Modifier,
            mode = ScanMode.Normal,
            initialCards = edit,
            roundNumber = 1,
            initialCapture = capture,
            fresh = fresh,
        )
    }

    private fun skyjo(fresh: FreshEntry, tester: StateRestorationTester? = null) = show(tester) {
        SkyjoScanFlow(
            player = anna,
            fresh = fresh,
            editCards = null,
            mode = ScanMode.Normal,
            roundNumber = 1,
            initialCapture = null,
            onSave = { cards, source -> skyjoResults += cards to source },
            onSaveTotal = {},
            onCancel = { cancelled++ },
        )
    }

    private val typed = FreshEntry(EntryWay.TYPED, canScan = true)
    private val camera = FreshEntry(EntryWay.CAMERA, canScan = true)
    private fun toggle(label: String) = compose.onNode(hasContentDescription(label) and isToggleable())
    private fun tap(description: String) = compose.onNodeWithContentDescription(description).performClick()
    private fun count(description: String) = compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().size

    private fun back() {
        compose.runOnIdle { checkNotNull(dispatcher).onBackPressed() }
        compose.waitForIdle()
    }

    @Test
    fun typed_scan_back_keepsTheCards_andAsksForTheCameraOnlyThen() {
        flow(typed)
        toggle("7").performClick()
        assertEquals("no permission dialog while typing", emptyList<Any?>(), asked)
        tap(SCAN)
        compose.waitForIdle()
        assertEquals(listOf<Any?>(Manifest.permission.CAMERA), asked)
        assertEquals("the manual entry is gone", 0, count(SCAN))
        tap("Back to the typed cards")
        toggle("7").assertIsOn()
        // System back does the same.
        tap(SCAN)
        back()
        toggle("7").assertIsOn()
        assertEquals(0, cancelled)
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf(Card.N7), (results.single() as ScanOutcome.Scored).cards)
        assertEquals(ResultSource.MANUAL, results.single().resultSource)
    }

    @Test
    fun typed_scan_type_isTheSameEntry_andBackLeaves() {
        flow(typed)
        toggle("7").performClick()
        tap(SCAN)
        tap(TYPE)
        toggle("7").assertIsOn()
        back()
        assertEquals("no second entry and no camera below it", 1, cancelled)
    }

    @Test
    fun typed_denied_returnsWithTheCards_everyTime() {
        answer = false
        flow(typed)
        toggle("7").performClick()
        tap(SCAN)
        compose.waitForIdle()
        toggle("7").assertIsOn()
        assertEquals(1, asked.size)
        compose.onNodeWithText(NOTICE).assertExists()
        // Asking again is one tap on Scan.
        tap(SCAN)
        compose.waitForIdle()
        toggle("7").assertIsOn()
        assertEquals(2, asked.size)
    }

    /** Denied for good without our flag, or by a device policy: bouncing back would make Scan look dead. */
    @Test
    fun typed_deniedWithoutADialog_staysOnThePanelWithSettings_typeGoesBack() {
        answer = false
        answerAfterMs = 100
        flow(typed)
        toggle("7").performClick()
        tap(SCAN)
        compose.waitForIdle()
        compose.onNodeWithText("Open app settings").assertExists()
        assertEquals("asking again can't help", 0, compose.onAllNodes(hasText("Allow camera")).fetchSemanticsNodes().size)
        tap(TYPE)
        toggle("7").assertIsOn()
        assertEquals(0, compose.onAllNodes(hasText(NOTICE)).fetchSemanticsNodes().size)
    }

    @Test
    fun skyjo_typed_denied_returns_withoutADialogStays() {
        answer = false
        skyjo(typed)
        tap("12")
        tap(SCAN)
        compose.waitForIdle()
        compose.onNodeWithText("Save").assertExists()
        compose.onNodeWithText(NOTICE).assertExists()
        answerAfterMs = 100
        tap(SCAN)
        compose.waitForIdle()
        compose.onNodeWithText("Open app settings").assertExists()
    }

    /** The app was killed while the dialog was up: its late "denied" must not throw the user off the camera. */
    @Test
    fun typed_lateDenialAfterRecreation_staysOnThePanel() {
        val tester = StateRestorationTester(compose)
        flow(typed, tester = tester)
        toggle("7").performClick()
        tap(SCAN)
        compose.waitForIdle()
        tester.emulateSavedInstanceStateRestore()
        toggle("7").assertIsOn()
        compose.runOnIdle { registry.activityResultRegistry.dispatchResult(lastRequest, false) }
        tap(SCAN)
        compose.waitForIdle()
        assertEquals("on the camera screen", 1, count(TYPE))
        assertEquals("the late result was delivered, nothing new asked", 1, asked.size)
        compose.onNodeWithText("Open app settings").assertExists()
    }

    @Test
    fun typed_scan_recreate_keepsTheCards() {
        val tester = StateRestorationTester(compose)
        flow(typed, tester = tester)
        toggle("7").performClick()
        toggle("12").performClick()
        tap(SCAN)
        compose.waitForIdle()
        tester.emulateSavedInstanceStateRestore()
        // The step isn't saved: back on the first screen, with the cards.
        toggle("7").assertIsOn()
        tap(SCAN)
        back()
        toggle("7").assertIsOn()
        toggle("12").assertIsOn()
        toggle("5").assertIsOff()
        assertEquals(0, cancelled)
    }

    @Test
    fun skyjo_typed_scan_recreate_keepsTheCards() {
        val tester = StateRestorationTester(compose)
        skyjo(typed, tester)
        tap("12")
        tap(SCAN)
        compose.waitForIdle()
        tester.emulateSavedInstanceStateRestore()
        tap(SCAN)
        back()
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf(listOf(SkyjoCard.of(12)) to ResultSource.MANUAL), skyjoResults)
    }

    @Test
    fun everyStep_hasAPaneTitle() {
        flow(typed, capture(Card.N5))
        fun pane(title: String) = compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)).assertExists()
        pane("Cards for: Anna")
        tap(SCAN)
        pane("Scanned cards: Anna")
        back()
        pane("Scanning: Anna")
    }

    @Test
    fun camera_denied_staysOnTheCamerasPanel() {
        answer = false
        flow(camera)
        compose.waitForIdle()
        compose.onNodeWithText("Allow camera").assertExists()
        assertEquals(1, count(TYPE))
    }

    @Test
    fun typed_scan_ok_isAScan_andReplacesTheTypedCards() {
        flow(typed, capture(Card.N5, Card.N9))
        toggle("12").performClick()
        tap(SCAN)
        compose.onNodeWithText("OK").performClick()
        val result = results.single() as ScanOutcome.Scored
        assertEquals(listOf(Card.N5, Card.N9), result.cards.sortedBy { it.value })
        assertEquals(ResultSource.SCAN, result.resultSource)
    }

    @Test
    fun typed_scan_fix_isPrefilledFromTheScan_withoutAScanButton() {
        flow(typed, capture(Card.N5, Card.N9))
        toggle("12").performClick()
        tap(SCAN)
        compose.onNodeWithText("Fix").performClick()
        toggle("5").assertIsOn()
        toggle("12").assertIsOff()
        assertEquals("the review's Retake does that", 0, count(SCAN))
        compose.onNodeWithText("Save").performClick()
        assertEquals(ResultSource.MANUAL, results.single().resultSource)
    }

    @Test
    fun typed_reviewBackTwice_isTheTypedEntry() {
        flow(typed, capture(Card.N5))
        toggle("12").performClick()
        tap(SCAN)
        back() // review → camera
        assertEquals(1, count(TYPE))
        back() // camera → typed
        toggle("12").assertIsOn()
        toggle("5").assertIsOff()
    }

    @Test
    fun camera_type_cancelDiscards_scanKeeps() {
        flow(camera)
        tap(TYPE)
        toggle("7").performClick()
        tap(SCAN)
        tap(TYPE)
        toggle("7").assertIsOn()
        // Cancel goes back to the camera and drops the cards, as before.
        compose.onNodeWithText("Cancel").performClick()
        tap(TYPE)
        toggle("7").assertIsOff()
        back()
        assertEquals(0, cancelled)
        tap("Back to table")
        assertEquals(1, cancelled)
    }

    @Test
    fun noScan_whenItCantScan() {
        flow(FreshEntry(EntryWay.TYPED, canScan = false))
        compose.onNodeWithText("Save").assertExists()
        assertEquals(0, count(SCAN))
    }

    @Test
    fun noScan_onEdit() {
        flow(typed, edit = listOf(Card.N3))
        toggle("3").assertIsOn()
        assertEquals(0, count(SCAN))
    }

    @Test
    fun skyjo_typed_scan_type_keepsTheCards() {
        skyjo(typed)
        tap("12")
        compose.onNode(hasContentDescription("12, ", substring = true)).performClick()
        tap(SCAN)
        assertEquals(0, compose.onAllNodes(hasText("Save")).fetchSemanticsNodes().size)
        tap(TYPE)
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf(listOf(SkyjoCard.of(12), SkyjoCard.of(12)) to ResultSource.MANUAL), skyjoResults)
        back()
        assertEquals(1, cancelled)
    }

    @Test
    fun skyjo_noScan_whenItCantScan() {
        skyjo(FreshEntry(EntryWay.TYPED, canScan = false))
        compose.onNodeWithText("Save").assertExists()
        assertEquals(0, count(SCAN))
        assertTrue(asked.isEmpty())
    }

    private fun capture(vararg cards: Card): ScanCapture {
        val detections = cards.mapIndexed { i, c -> Detection(c.label, 0.9f, Box(0.1f + i * 0.25f, 0.2f, 0.3f + i * 0.25f, 0.5f)) }
        return ScanCapture(Bitmap.createBitmap(96, 128, Bitmap.Config.ARGB_8888), detections, meta = CaptureMeta(origin = "synthetic"))
    }

    private companion object {
        const val SCAN = "Scan the cards instead"
        const val TYPE = "Type the cards instead"
        const val NOTICE = "Camera access needed to scan"
    }
}
