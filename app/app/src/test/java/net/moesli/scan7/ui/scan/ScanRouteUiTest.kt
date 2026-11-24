package net.moesli.scan7.ui.scan

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.Scan7Database
import net.moesli.scan7.detection.Box
import net.moesli.scan7.detection.Detection
import net.moesli.scan7.detection.DetectorModel
import net.moesli.scan7.detection.canScan
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.skyjo.SkyjoCard
import net.moesli.scan7.ui.nav.ScanStart
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The wired scan screen on an in-memory game: its round, its player and the review's "before → after" (JVM, Robolectric). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class ScanRouteUiTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: Scan7Database
    private lateinit var repo: GameRepository
    private lateinit var ids: List<Long>
    private var game = 0L
    private var saved = 0
    private var left = 0

    @Before
    fun setUp() {
        db = Scan7Database.inMemory(ApplicationProvider.getApplicationContext())
        repo = GameRepository(db, trainingScansAllowed = false)
        AppGraph.overrideForTests(db, repo)
        ids = runBlocking { listOf("Anna", "Ben", "Cleo").map { repo.addPlayer(it) } }
    }

    @After
    fun tearDown() {
        AppGraph.overrideForTests(null, null)
        db.close()
    }

    private val anna get() = ids[0]
    private val ben get() = ids[1]

    private fun start(kind: GameKind = GameKind.FLIP7) = runBlocking { game = repo.startGame(ids, kind = kind) }

    /** Closes the running round with these points. */
    private fun play(a: Int, b: Int, c: Int) = runBlocking {
        ids.zip(listOf(a, b, c)).forEach { (p, v) -> repo.scorePoints(game, p, v) }
        repo.closeRoundAndStartNext(game)
    }

    private fun scan(start: ScanStart, player: Long = anna, round: Int? = null, capture: ScanCapture? = null, tester: StateRestorationTester? = null) {
        val debugCapture: (suspend (Context, DetectorModel) -> ScanCapture)? = capture?.let { c -> { _, _ -> c } }
        val content: @Composable () -> Unit = {
            Scan7Theme {
                ScanRoute(
                    gameId = game,
                    playerId = player,
                    start = start,
                    round = round,
                    onSaved = { saved++ },
                    onLeave = { left++ },
                    repository = repo,
                    debugCapture = debugCapture,
                )
            }
        }
        if (tester != null) tester.setContent(content) else compose.setContent(content)
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun toggle(label: String) = compose.onNode(hasContentDescription(label) and isToggleable())

    private fun capture(vararg labels: String) = ScanCapture(
        Bitmap.createBitmap(96, 128, Bitmap.Config.ARGB_8888),
        labels.mapIndexed { i, l -> Detection(l, 0.9f, Box(0.02f + i * 0.16f, 0.2f, 0.14f + i * 0.16f, 0.5f)) },
        meta = CaptureMeta(origin = "synthetic"),
    )

    /** 12 + 11 + 10 + 9 + 8 = 50. */
    private val fifty = listOf(Card.N12, Card.N11, Card.N10, Card.N9, Card.N8).map { it.label }.toTypedArray()

    @Test
    fun review_openPlayer_addsToTheTotal() {
        start()
        play(96, 10, 10)
        scan(ScanStart.CAMERA, capture = capture(*fifty))
        waitFor("OK")
        compose.onNodeWithText("Round 2 · 96 → 146").assertExists()
    }

    @Test
    fun review_rescan_startsFromTheTotalBeforeThisRound() {
        start()
        play(96, 10, 10)
        runBlocking { repo.scorePoints(game, anna, 46) }
        scan(ScanStart.CAMERA, capture = capture(*fifty))
        waitFor("OK")
        compose.onNodeWithText("Round 2 · 96 → 146").assertExists()
        compose.onNodeWithText("OK").performClick()
        compose.waitUntil(10_000) { saved == 1 }
        assertEquals(146, runBlocking { repo.loadGame(game)!!.total(anna) })
    }

    @Test
    fun review_pastRound_isTheTotalWithoutThatRound() {
        start()
        play(30, 10, 10)
        play(66, 10, 10)
        scan(ScanStart.CAMERA, round = 1, capture = capture(*fifty))
        waitFor("OK")
        compose.onNodeWithText("Round 1 · 66 → 116").assertExists()
    }

    @Test
    fun review_skyjoRescan_startsFromTheTotalBeforeThisRound() {
        start(GameKind.SKYJO)
        assumeTrue("no Skyjo detector in this build", GameKind.SKYJO.canScan(ApplicationProvider.getApplicationContext()))
        play(25, 10, 10)
        runBlocking { repo.scorePoints(game, anna, 12) }
        scan(ScanStart.CAMERA, capture = capture(SkyjoCard.of(12).label, SkyjoCard.of(3).label))
        waitFor("OK")
        compose.onNodeWithText("Round 2 · 25 → 40").assertExists()
    }

    /** The host closes the round, then the activity is recreated: the cards typed for round 1 must not land in round 2. */
    @Test
    fun recreatedAfterTheRoundClosed_keepsItsRound() {
        start()
        val tester = StateRestorationTester(compose)
        scan(ScanStart.MANUAL, player = ben, tester = tester)
        waitFor("Save")
        toggle("7").performClick()
        runBlocking { repo.closeRoundAndStartNext(game) }
        compose.waitForIdle()
        tester.emulateSavedInstanceStateRestore()
        waitFor("Save")
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(10_000) { saved + left > 0 }
        val state = runBlocking { repo.loadGame(game)!! }
        assertEquals(2, state.currentRound.number)
        assertEquals("nothing lands in the next round", ResultStatus.OPEN, state.result(ben, 2).status)
        assertEquals("the typed cards survived", 7, state.result(ben, 1).points)
    }

    @Test
    fun playerRemovedMeanwhile_leaves() {
        start()
        val zoe = runBlocking { repo.addPlayer("Zoe").also { repo.addPlayerToGame(game, it) } }
        scan(ScanStart.MANUAL, player = zoe)
        waitFor("Save")
        assertEquals(0, left)
        runBlocking { repo.removePlayerFromGame(game, zoe) }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Save")).fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
        assertEquals(1, left)
        assertEquals(0, saved)
    }
}
