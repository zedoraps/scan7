package net.moesli.scan7.ui.nav

import android.content.Context
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import net.moesli.scan7.R
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.Scan7Database
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.multiplayer.nearby.Scheduler
import net.moesli.scan7.share.LinkMode
import net.moesli.scan7.share.RadioSupport
import net.moesli.scan7.share.ShareRuntime
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The real [AppNavHost] on the JVM (Robolectric) with an in-memory database: the scoreboard of an
 * abandoned game, back swipes over a closed round, and a guest's screens following the host. One
 * phone hosts and joins over the in-process network; the screens show its joined copy.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class GameNavUiTest {
    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Scan7Database.inMemory(context)
    private val repo = GameRepository(db, trainingScansAllowed = false)
    private lateinit var runtime: ShareRuntime

    private object NoRadio : RadioSupport {
        override val available = false
        override fun missingPermissions(context: Context) = emptyList<String>()
        override fun host(context: Context, link: JoinLink, scheduler: Scheduler) = null
        override fun join(context: Context, link: JoinLink, scheduler: Scheduler) = null
        override fun sessionActive(context: Context, active: Boolean) = true
    }

    /** Around [compose]: the screens are gone before the database closes. */
    @get:Rule(order = 0)
    val graph = object : ExternalResource() {
        override fun before() {
            AppGraph.radioOverride = NoRadio
            AppGraph.overrideForTests(db, repo)
            runtime = AppGraph.share(context)
        }

        override fun after() {
            runBlocking { runtime.leave().join(); runtime.stopHosting().join() }
            AppGraph.overrideForTests(null, null)
            AppGraph.radioOverride = null
            db.close()
        }
    }

    private fun <T> io(block: suspend GameRepository.() -> T): T = runBlocking { repo.block() }

    private fun str(@StringRes id: Int, vararg args: Any) = context.getString(id, *args)

    private fun launch(vararg stack: Route) {
        compose.setContent { Scan7Theme { AppNavHost(DebugLaunch(seededStack = stack.toList()), models = emptyList()) } }
        compose.waitForIdle()
    }

    /** Waits for the sessions and the database. */
    private fun await(what: String, condition: suspend () -> Boolean) = runBlocking {
        repeat(200) {
            if (runCatching { condition() }.getOrDefault(false)) return@runBlocking
            Thread.sleep(25)
        }
        throw AssertionError("Timed out waiting for: $what")
    }

    private fun shown(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(what: String, matcher: SemanticsMatcher) = waitUntil(what) { shown(matcher) }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        try {
            compose.waitUntil(10_000, condition)
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            throw AssertionError("Timed out waiting for: $what\n" + compose.onAllNodes(isRoot()).printToString(Int.MAX_VALUE), e)
        }
    }

    /** Time for the sessions, the database and the screens (real time, the test clock follows). */
    private fun settle() = repeat(15) {
        Thread.sleep(30)
        compose.waitForIdle()
    }

    private fun label(text: String) = hasText(text) or hasContentDescription(text)

    private val clickable = SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    // ---- Scoreboard: Remove in the "±" dialog ------------------------------------------------

    private val adjustmentCell get() = hasContentDescription("Anna, " + str(R.string.sheet_adjustments), substring = true)
    private val remove get() = hasText(str(R.string.action_remove)) and hasAnyAncestor(isDialog())

    private fun openAdjustments(game: Long) {
        launch(Route.Home, Route.Scoreboard(game))
        waitFor("the ± cell", adjustmentCell)
        compose.onNode(adjustmentCell).performClick()
        waitFor("the dialog", hasText(str(R.string.scoreboard_adjustments_title, "Anna")))
    }

    @Test
    fun abandonedGame_itsTotalEditsAreReadOnly() {
        val game = io { startGame(listOf(addPlayer("Anna"), addPlayer("Ben"))) }
        io {
            adjustTotal(game, loadGame(game)!!.playerIds[0], 10)
            startGame(listOf(addPlayer("Cleo"), addPlayer("Dan"))) // abandons it
        }
        assertTrue(io { loadGame(game)!!.abandoned })
        openAdjustments(game)
        assertTrue("an abandoned game can't be changed", !shown(remove))
    }

    @Test
    fun removingATotalEditTwice_isHarmless_andItsUndoStays() {
        val game = io { startGame(listOf(addPlayer("Anna"), addPlayer("Ben"))) }
        io { adjustTotal(game, loadGame(game)!!.playerIds[0], 10) }
        openAdjustments(game)
        // Two taps before the row is gone.
        val onClick = compose.onNode(remove and clickable).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        compose.runOnUiThread {
            onClick()
            onClick()
        }
        waitUntil("removed") { io { loadGame(game)!!.adjustments.isEmpty() } }
        settle()
        waitFor("Removed +10 · Undo", hasText(str(R.string.sheet_removed, "+10")))
        // Undo puts it back, and it can be removed again.
        compose.onNode(hasText(str(R.string.action_undo)) and hasAnyAncestor(isDialog())).performClick()
        waitUntil("restored") { io { loadGame(game)!!.adjustments.size == 1 } }
        waitFor("Remove", remove)
        compose.onNode(remove and clickable).performClick()
        waitUntil("removed again") { io { loadGame(game)!!.adjustments.isEmpty() } }
    }

    // ---- Back swipe over a closed round ------------------------------------------------------

    /** A back swipe as Android reports it, held while [during] runs; then it commits. */
    private fun backSwipe(during: () -> Unit) {
        val dispatcher = compose.activity.onBackPressedDispatcher
        fun event(progress: Float) = BackEventCompat(0f, 400f, progress, BackEventCompat.EDGE_LEFT)
        compose.runOnUiThread {
            dispatcher.dispatchOnBackStarted(event(0f))
            dispatcher.dispatchOnBackProgressed(event(0.3f))
        }
        compose.waitForIdle()
        during()
        compose.runOnUiThread {
            dispatcher.dispatchOnBackProgressed(event(0.8f))
            dispatcher.onBackPressed()
        }
        compose.waitForIdle()
    }

    private val scoreboard get() = hasContentDescription(str(R.string.scoreboard_total))
    private val gameOver get() = hasText(str(R.string.gameover_title, ""), substring = true, ignoreCase = true)
    private val round get() = hasContentDescription(str(R.string.action_menu))

    @Test
    fun guestSwipingBackToARoundThatIsOver_reachesGameOver() {
        val s = Shared()
        launch(Route.Home, Route.Round(s.copy), Route.Scoreboard(s.copy))
        waitFor("the scoreboard", scoreboard)
        s.endGame()
        backSwipe { settle() }
        waitFor("Game over", gameOver)
    }

    @Test
    fun hostSwipingBackToAFinishedGame_reachesGameOver() {
        val game = io { startGame(listOf(addPlayer("Anna"), addPlayer("Ben"))) }
        launch(Route.Home, Route.Round(game), Route.Scoreboard(game))
        waitFor("the scoreboard", scoreboard)
        io {
            scorePoints(game, loadGame(game)!!.playerIds[0], 250)
            closeRound(game)
        }
        assertTrue(io { loadGame(game)!!.isOver })
        backSwipe { settle() }
        waitFor("Game over", gameOver)
    }

    @Test
    fun hostSwipingBackToAClosedRound_startsTheNextOne_onlyOnceItIsBack() {
        val game = io { startGame(listOf(addPlayer("Anna"), addPlayer("Ben"))) }
        launch(Route.Home, Route.Round(game), Route.Scoreboard(game))
        waitFor("the scoreboard", scoreboard)
        io { closeRound(game) }
        backSwipe {
            settle()
            assertEquals("nothing starts under a swipe that may be cancelled", 1, io { loadGame(game)!!.rounds.size })
        }
        waitUntil("round 2") { io { loadGame(game)!!.rounds.size == 2 } }
    }

    // ---- A guest's screens -------------------------------------------------------------------

    private inner class Shared(claim: Boolean = true) {
        val ids = io { listOf(addPlayer("Anna"), addPlayer("Ben"), addPlayer("Cleo")) }
        val game = io { startGame(ids) }
        val copy: Long
        val localAnna: Long

        init {
            runtime.host(game, LinkMode.IN_PROCESS)
            await("hosting") { runtime.state.value.host != null }
            runtime.join(runtime.state.value.host!!.link, LinkMode.IN_PROCESS)
            await("joined") { runtime.state.value.guest.let { it?.localGameId != null && it.status == ClientStatus.JOINED } }
            copy = runtime.state.value.guest!!.localGameId!!
            localAnna = runtime.state.value.guest!!.players.values.single { it.name == "Anna" }.id
            if (claim) {
                runtime.claim(localAnna, listOf(localAnna), null, force = false)
                await("claim") { runtime.state.value.guest?.myScans == setOf(localAnna) }
            }
        }

        fun endGame() {
            io { endGame(game) }
            await("copy over") { repo.loadGame(copy)!!.isOver }
        }

        /** The host's Play again; returns once the guest's session is on the new copy. */
        fun playAgain(): Long {
            val next = io { playAgain(game) }
            runtime.hostMovedTo(next)
            await("new copy") { runtime.state.value.guest?.localGameId.let { it != null && it != copy } }
            return runtime.state.value.guest!!.localGameId!!
        }
    }

    /** The guest is on round 1 of the next game, and back from there leads Home. */
    private fun assertFollowed(newCopy: Long) {
        waitFor("round 1 of the next game", round)
        waitUntil("no Game over, no scoreboard") { !shown(gameOver) && !shown(scoreboard) }
        assertEquals(newCopy, runtime.state.value.guest!!.localGameId)
        assertEquals(1, io { loadGame(newCopy)!!.currentRound.number })
        back()
        waitFor("Home", label(str(R.string.home_solo)))
        assertTrue(!shown(gameOver) && !shown(label(str(R.string.gameover_take_over))))
    }

    @Test
    fun guestOnGameOver_followsTheHostToTheNextGame() {
        val s = Shared()
        s.endGame()
        launch(Route.Home, Route.GameOver(s.copy))
        waitFor("Game over", gameOver)
        assertFollowed(s.playAgain())
    }

    @Test
    fun guestOnTheScoreboard_followsTheHostToTheNextGame() {
        val s = Shared()
        s.endGame()
        launch(Route.Home, Route.GameOver(s.copy), Route.Scoreboard(s.copy))
        waitFor("the scoreboard", scoreboard)
        assertFollowed(s.playAgain())
    }

    private val manualEntry get() = hasText(str(R.string.action_cancel))

    @Test
    fun guestTypingAScoreOfTheOldGame_isNotInterrupted_andFollowsOnBack() {
        val s = Shared()
        launch(Route.Home, Route.Round(s.copy), Route.Scan(s.copy, s.localAnna, ScanStart.MANUAL))
        waitFor("manual entry", manualEntry)
        s.endGame()
        val newCopy = s.playAgain()
        settle()
        assertTrue("the entry stays open", shown(manualEntry) && !shown(round) && !shown(gameOver))
        back()
        assertFollowed(newCopy)
    }

    @Test
    fun theMoveStaysPending_whenTheScreensAreRecreatedMeanwhile() {
        val s = Shared()
        val tester = StateRestorationTester(compose)
        val stack = listOf(Route.Home, Route.Round(s.copy), Route.Scan(s.copy, s.localAnna, ScanStart.MANUAL))
        tester.setContent { Scan7Theme { AppNavHost(DebugLaunch(seededStack = stack), models = emptyList()) } }
        waitFor("manual entry", manualEntry)
        s.endGame()
        val newCopy = s.playAgain()
        settle()
        tester.emulateSavedInstanceStateRestore()
        waitFor("manual entry", manualEntry)
        back()
        assertFollowed(newCopy)
    }

    @Test
    fun aClaimRefusedForConflicts_asksAgain_once() {
        val s = Shared(claim = false)
        launch(Route.Home, Route.Round(s.copy))
        val title = hasText(str(R.string.claim_title))
        waitFor("Who are you?", title)
        back()
        waitUntil("closed") { !shown(title) }
        // The host is Anna since a moment ago; this phone still saw her free and sent its claim.
        runBlocking { runtime.hostClaim(s.ids[0], listOf(s.ids[0])).join() }
        runtime.claim(s.localAnna, listOf(s.localAnna), null, force = false)
        waitFor("Who are you? again", title)
        // The refusal stays while the screen asks; closing it without a new claim drops it.
        assertTrue(runtime.state.value.guest?.claimRejection != null)
        back()
        waitUntil("closed") { !shown(title) }
        await("rejection taken") { runtime.state.value.guest?.claimRejection == null }
        settle()
        assertTrue(!shown(title))
    }
}
