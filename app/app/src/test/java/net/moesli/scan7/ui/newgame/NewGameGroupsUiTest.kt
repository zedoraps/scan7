package net.moesli.scan7.ui.newgame

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.Scan7Database
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** New game's suggested groups in the real route (in-memory database), also on a short phone with large text. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp")
class NewGameGroupsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), Scan7Database::class.java)
        .allowMainThreadQueries()
        .build()
    private val repo = GameRepository(db)
    private val names = listOf("Anna", "Ben", "Cleo", "Dan", "Eva", "Finn", "Gus", "Hana", "Ivo", "Jana", "Kai", "Zoë")

    @After
    fun close() = db.close()

    /** Two groups: eight of them, and three; the last lineup (preselected) is another two. */
    private fun seed() = runBlocking {
        val ids = names.map { repo.addPlayer(it) }
        suspend fun play(vararg who: Int) {
            val game = repo.startGame(who.map { ids[it] }, target = 100)
            who.forEachIndexed { i, p -> repo.scorePoints(game, ids[p], 100 - i) }
            repo.closeRound(game)
        }
        repeat(3) { play(0, 1, 2, 3, 4, 5, 6, 7) }
        repeat(2) { play(5, 11, 2) }
        play(8, 9)
    }

    private fun show(font: Float) {
        seed()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, font)) {
                Scan7Theme { NewGameRoute(onBack = {}, onGameStarted = {}, repository = repo) }
            }
        }
        waitFor(eight)
    }

    private val eight = hasContentDescription("Anna, Ben, Cleo, Dan, Eva, Finn, Gus and Hana, 3 games as this group")
    private val trio = hasContentDescription("Finn, Zoë and Cleo, 2 games as this group")
    private val undo = hasContentDescription("Undo, back to the players picked before")

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    /** Rows that are completely between the search field and the snackbar. */
    private fun rowsFullyVisible(): Int {
        val top = compose.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot.bottom
        val bottom = compose.onNode(undo).fetchSemanticsNode().boundsInRoot.top
        return compose.onAllNodes(isToggleable()).fetchSemanticsNodes().count { n ->
            n.positionInRoot.y >= top && n.positionInRoot.y + n.size.height <= bottom
        }
    }

    private fun tapGroup(font: Float) {
        show(font)
        compose.onNode(trio).performClick()
        waitFor(hasContentDescription("Zoë, playing"))
        waitFor(undo)
        assertTrue("no row left above the snackbar", rowsFullyVisible() >= 1)
        compose.onNode(undo).performClick()
        waitFor(hasContentDescription("Jana, playing"))
    }

    @Test
    fun groupTap_shortPhone_rowsStayVisible_undo() = tapGroup(1f)

    @Test
    fun groupTap_shortPhone_largeText_rowsStayVisible_undo() = tapGroup(2f)

    @Test
    fun addedFromTheSearch_theListIsOrderedForTheNewSelection() {
        show(1f)
        waitFor(hasContentDescription("Jana, playing"))
        compose.onNode(hasSetTextAction()).performTextInput("Quentin")
        compose.onNode(hasText("Add “Quentin” as a new player")).performClick()
        waitFor(hasText("Save") and hasAnyAncestor(isDialog()) and hasClickAction())
        compose.onNode(hasText("Save") and hasAnyAncestor(isDialog()) and hasClickAction()).performClick()
        waitFor(hasContentDescription("Quentin, playing"))
        compose.waitForIdle()
        // Ivo, Jana and Quentin: a selection of the user's own now, so no groups over it.
        assertEquals(0, compose.onAllNodes(eight).fetchSemanticsNodes().size)
    }
}
