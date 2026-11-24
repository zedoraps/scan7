package net.moesli.scan7.ui.flow

import android.os.Handler
import android.os.Looper
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.moesli.scan7.R
import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.ResultSource
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.multiplayer.GameAction
import net.moesli.scan7.multiplayer.ScoreCards
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.ui.nav.EntryMode
import net.moesli.scan7.ui.nav.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Entry: Type with the camera one tap away: the manual entry's Scan, the player sheet's Scan / Rescan. */
@RunWith(AndroidJUnit4::class)
class TypeScanFlowTest : FlowTest() {
    /** Permission requests are counted and left open (`null`) or answered; the system dialog never shows. */
    private var answer: Boolean? = null
    private var asked = 0
    private val permissions = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                asked++
                // Like a dialog the user reads first: an answer at once counts as "no dialog was shown".
                answer?.let { Handler(Looper.getMainLooper()).postDelayed({ dispatchResult(requestCode, it) }, 1_500) }
            }
        }
    }

    private fun typeMode() = io { putSetting(EntryMode.SETTING_KEY, EntryMode.TYPE.name) }

    private fun openRound(gameId: Long) = launch(stack = listOf(Route.Home, Route.Round(gameId)), registry = permissions)

    private fun toggle(label: String) = hasContentDescription(label) and isToggleable()
    private fun manual(name: String) = hasContentDescription(str(R.string.player_heading, str(R.string.manual_cards_for), name))
    private val scanInstead get() = hasContentDescription(str(R.string.manual_scan_description))
    private val typeInstead get() = hasContentDescription(str(R.string.camera_type_description))
    private fun review(name: String) = hasContentDescription(str(R.string.review_photo, name))
    private fun button(id: Int) = labeled(str(id)) and hasClickActionMatcher()
    private fun enterNext(name: String) = hasContentDescription(str(R.string.action_enter_next_player, name))
    private fun playerCard(name: String) = hasContentDescription("$name, ", substring = true) and hasClickActionMatcher()
    private fun exists(m: SemanticsMatcher) = rule.onAllNodes(m).fetchSemanticsNodes().isNotEmpty()
    private fun result(gameId: Long, playerId: Long) = snapshot(gameId).state.result(playerId, 1)

    /** Table → "Enter next" → 7 and 12 typed → Scan (the review of the synthetic capture). */
    private fun typeThenScan(name: String = "Anna") {
        click(enterNext(name))
        waitFor(manual(name))
        click(toggle("7"))
        click(toggle("12"))
        assertEquals("no permission dialog while typing", 0, asked)
        click(scanInstead)
        waitFor(review(name))
    }

    @Test
    fun scan_back_keepsTheTypedCards_saveIsManual() {
        val (gameId, ids) = seedGame()
        typeMode()
        openRound(gameId)
        typeThenScan()
        Espresso.pressBack() // review → camera
        waitFor(typeInstead)
        click(hasContentDescription(str(R.string.camera_back_typed)))
        waitFor(manual("Anna"))
        rule.onNode(toggle("7")).assertIsOn()
        rule.onNode(toggle("12")).assertIsOn()
        rule.onNode(toggle("5")).assertIsOff()
        click(button(R.string.action_save))
        waitForGame(gameId) { it.state.result(ids[0], 1).isDone }
        assertEquals(ResultSource.MANUAL, result(gameId, ids[0]).source)
        assertEquals(19, result(gameId, ids[0]).points)
        waitFor(enterNext("Ben"))
    }

    @Test
    fun scan_ok_savesAScan_andReturnsToTheTable() {
        val (gameId, ids) = seedGame()
        typeMode()
        openRound(gameId)
        typeThenScan()
        click(button(R.string.review_ok))
        waitForGame(gameId) { it.state.result(ids[0], 1).isDone }
        // The scanned 5 + 9 + 2, not the typed 7 + 12.
        assertEquals(ResultSource.SCAN, result(gameId, ids[0]).source)
        assertEquals(16, result(gameId, ids[0]).points)
        // Back on the table; "Enter next" still types, from empty.
        click(enterNext("Ben"))
        waitFor(manual("Ben"))
        rule.onNode(toggle("7")).assertIsOff()
    }

    @Test
    fun scan_fix_savesManually() {
        val (gameId, ids) = seedGame()
        typeMode()
        openRound(gameId)
        typeThenScan()
        click(button(R.string.review_fix))
        waitFor(manual("Anna"))
        rule.onNode(toggle("5")).assertIsOn()
        rule.onNode(toggle("7")).assertIsOff()
        assertFalse(exists(scanInstead))
        click(button(R.string.action_save))
        waitForGame(gameId) { it.state.result(ids[0], 1).isDone }
        assertEquals(ResultSource.MANUAL, result(gameId, ids[0]).source)
        assertEquals(16, result(gameId, ids[0]).points)
    }

    @Test
    fun camerasType_isTheSameEntry_backIsTheTable() {
        val (gameId, ids) = seedGame()
        typeMode()
        openRound(gameId)
        typeThenScan()
        Espresso.pressBack()
        click(typeInstead)
        waitFor(manual("Anna"))
        rule.onNode(toggle("12")).assertIsOn()
        Espresso.pressBack()
        waitFor(enterNext("Anna"))
        assertFalse(result(gameId, ids[0]).isDone)
    }

    @Test
    fun deniedPermission_returnsToTheTypedCards() {
        val (gameId, _) = seedGame()
        typeMode()
        answer = false
        launch(stack = listOf(Route.Home, Route.Round(gameId)), registry = permissions, denyCamera = true)
        typeThenScan()
        // The camera below the synthetic review asks, is denied and gives way to the entry.
        Espresso.pressBack()
        waitFor(manual("Anna"))
        assertEquals(1, asked)
        waitForText(str(R.string.camera_denied_notice))
        rule.onNode(toggle("7")).assertIsOn()
    }

    @Test
    fun camerasBust_fromTheManualEntry_returnsToTheTable() {
        val (gameId, ids) = seedGame()
        typeMode()
        openRound(gameId)
        typeThenScan()
        Espresso.pressBack()
        click(hasContentDescription(str(R.string.action_bust_player, "Anna")))
        waitForGame(gameId) { it.state.result(ids[0], 1).status == ResultStatus.BUST }
        waitFor(enterNext("Ben"))
        assertEquals(ResultSource.BUST_TAP, result(gameId, ids[0]).source)
    }

    @Test
    fun playerSheet_scansAnOpenPlayer_rescansADoneOne() {
        val (gameId, ids) = seedGame()
        typeMode()
        openRound(gameId)
        waitFor(enterNext("Anna"))
        click(playerCard("Anna"))
        waitForText(str(R.string.sheet_points_round, plural(R.plurals.points, 0), 1))
        click(hasContentDescription(str(R.string.action_scan_player, "Anna")))
        waitFor(review("Anna"))
        click(button(R.string.review_ok))
        waitForGame(gameId) { it.state.result(ids[0], 1).isDone }
        assertEquals(ResultSource.SCAN, result(gameId, ids[0]).source)

        waitFor(enterNext("Ben"))
        captureCards = listOf(Card.N3, Card.N8)
        click(playerCard("Anna"))
        click(hasContentDescription(str(R.string.sheet_rescan_player, "Anna")))
        waitFor(review("Anna"))
        click(button(R.string.review_ok))
        waitForGame(gameId) { it.state.result(ids[0], 1).points == 11 }
        // The save has returned to the table (the database closes with the test).
        waitGone(review("Anna"))
        waitFor(enterNext("Ben"))
    }

    @Test
    fun noModelBundled_noScanAnywhere() {
        val (gameId, _) = seedGame()
        // The test APK has no models, so the game is typed in whatever the setting says.
        launch(
            stack = listOf(Route.Home, Route.Round(gameId)),
            registry = permissions,
            assets = InstrumentationRegistry.getInstrumentation().context.assets,
        )
        click(enterNext("Anna"))
        waitFor(manual("Anna"))
        waitFor(button(R.string.action_save))
        assertFalse(exists(scanInstead))
        Espresso.pressBack()
        waitFor(enterNext("Anna"))
        waitGone(manual("Anna"))
        click(playerCard("Anna"))
        waitForText(str(R.string.sheet_points_round, plural(R.plurals.points, 0), 1))
        assertFalse(exists(hasContentDescription(str(R.string.action_scan_player, "Anna"))))
    }

    @Test
    fun guest_scansAndTypes_throughTheSession() {
        val (hosted, ids) = seedGame()
        val state = snapshot(hosted).state
        val joined = io { saveJoinedGame(null, uid = "test-joined", hostName = "Philip", state = state) }
        val actions = mutableListOf<GameAction>()
        repo.route(joined) { build ->
            val now = checkNotNull(repo.loadGame(joined))
            build(now).also { actions += it }.apply(now, 0, 0)
        }
        typeMode()
        openRound(joined)
        typeThenScan()
        click(button(R.string.review_ok))
        rule.waitUntil(TIMEOUT_MS) { actions.size == 1 }
        val scan = actions.single() as ScoreCards
        assertEquals(ids[0], scan.playerId)
        assertFalse(scan.manual)
        // The copy only changes with the host's event, so Anna is still open here: type her.
        waitGone(review("Anna"))
        click(enterNext("Anna"))
        waitFor(manual("Anna"))
        click(toggle("3"))
        click(button(R.string.action_save))
        rule.waitUntil(TIMEOUT_MS) { actions.size == 2 }
        assertTrue((actions[1] as ScoreCards).manual)
        waitGone(manual("Anna"))
        waitFor(enterNext("Anna"))
    }

    @Test
    fun brutalFlip7_scannedFromTheManualEntry_asksForTheBonus() {
        val ids = io { listOf("Anna", "Ben").map { addPlayer(it) } }
        val gameId = io { startGame(ids, kind = GameKind.VENGEANCE, brutal = BrutalOptions.ALL) }
        typeMode()
        captureCards = listOf(Card.N1, Card.N2, Card.N3, Card.N4, Card.N5, Card.N6, Card.N8)
        openRound(gameId)
        typeThenScan()
        click(button(R.string.review_ok))
        waitForText(str(R.string.flip7_choice_title, "Anna"))
        click(hasContentDescription(str(R.string.flip7_choice_other, "Ben") + ", ", substring = true))
        rule.onNode(hasText(str(R.string.action_save)) and hasAnyAncestor(isDialog())).performClick()
        waitForGame(gameId) { it.state.result(ids[0], 1).isDone }
        assertEquals(ResultSource.SCAN, result(gameId, ids[0]).source)
        assertEquals(ids[1], result(gameId, ids[0]).bonusTarget)
        waitFor(enterNext("Ben"))
    }
}
