package net.moesli.scan7.ui.stats

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.Scan7Database
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Stats' reset and its undo in the real route (in-memory database, JVM, Robolectric). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class StatsRouteUiTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: Scan7Database
    private lateinit var repo: GameRepository
    private var time = 1_000_000L
    private val rewinds = mutableListOf<GameKind?>()

    @Before
    fun setUp() {
        db = Scan7Database.inMemory(ApplicationProvider.getApplicationContext())
        repo = GameRepository(db, trainingScansAllowed = false, clock = { time++ })
        AppGraph.overrideForTests(db, repo)
    }

    @After
    fun tearDown() {
        AppGraph.overrideForTests(null, null)
        db.close()
    }

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun tap(matcher: SemanticsMatcher) {
        compose.waitUntil(10_000) { exists(matcher and hasClickAction()) }
        compose.onNode(matcher and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    /** Undoing "Count all games" hides the game filter again (one game left): nothing may stay filtered by it. */
    @Test
    fun undoOfCountAllGames_dropsAFilterItHides() {
        val ids = runBlocking { listOf(repo.addPlayer("Anna"), repo.addPlayer("Ben")) }
        fun play(kind: GameKind) = runBlocking {
            val g = repo.startGame(ids, target = 20, kind = kind)
            repo.scorePoints(g, ids[0], 25)
            repo.scorePoints(g, ids[1], 5)
            repo.closeRoundAndStartNext(g)
        }
        play(GameKind.VENGEANCE)
        val since = time++
        runBlocking { repo.setStatsSince(since) }
        play(GameKind.FLIP7)
        compose.setContent { Scan7Theme { StatsRoute(onBack = {}, onPlayer = { _, _ -> }, onRewind = { rewinds += it.kind }) } }
        tap(hasText("Count all games"))
        tap(hasContentDescription("With a Vengeance"))
        tap(hasContentDescription("Undo"))
        compose.waitUntil(10_000) { runBlocking { repo.statsSince.first() } == since && exists(hasText("Count all games")) }
        compose.waitUntil(10_000) { !exists(hasContentDescription("With a Vengeance")) }
        compose.onNodeWithContentDescription("Games: 1").assertExists()
        tap(hasText("Rewind your games"))
        assertEquals(listOf<GameKind?>(null), rewinds)
    }
}
