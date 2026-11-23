package net.moesli.scan7.ui.players

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.game.Player
import net.moesli.scan7.ui.newgame.PickPlayersScreen
import net.moesli.scan7.ui.newgame.toggleSelection
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The long player picker (chips, search, RECENT / OTHER PLAYERS) on the JVM (Robolectric). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class PlayerPickerUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val names = listOf("Anna", "Ben", "Cleo", "Dan", "Eva", "Finn", "Gus", "Hana", "Ivo", "Jana", "Kai", "Zoë")
    private val players = names.mapIndexed { i, n -> Player(i + 1L, n) }

    private var selected by mutableStateOf(listOf<Long>())
    private var query by mutableStateOf("")
    private val added = mutableListOf<String>()

    private fun show(list: List<Player> = players, recent: List<Long> = emptyList()) {
        compose.setContent {
            Scan7Theme {
                PickPlayersScreen(
                    players = list,
                    selected = selected,
                    onToggle = { selected = toggleSelection(selected, it) },
                    onNewPlayer = { added += it },
                    onNext = {},
                    onBack = {},
                    recent = recent,
                    query = query,
                    onQueryChange = { query = it },
                )
            }
        }
    }

    private fun row(name: String) = compose.onNode(hasContentDescription("$name, ", substring = true) and isToggleable())

    @Test
    fun shortList_hasNoSearchNoChipsNoSections() {
        selected = listOf(1, 2)
        show(players.take(PICKER_SIMPLE_MAX), recent = listOf(1, 2))
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithContentDescription("Anna, playing").assertDoesNotExist()
        compose.onNodeWithText("RECENT").assertDoesNotExist()
        // A semantics click: scrolled into view, the last row sits under the floating Next bar.
        compose.onNodeWithText("New player").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(""), added)
    }

    @Test
    fun longList_sections_searchNotFocusedOnOpen() {
        show(recent = listOf(5, 3))
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
        compose.onNodeWithText("RECENT").assertExists()
        compose.onNodeWithText("OTHER PLAYERS").assertExists()
        // Everyone once.
        names.forEach { row(it).assertExists() }
    }

    @Test
    fun chip_isOneButtonThatUnticks_rowsStayInPlace() {
        selected = listOf(4, 1)
        show()
        val chip = compose.onNodeWithContentDescription("Dan, playing")
        assertEquals("remove", chip.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.label)
        chip.performClick()
        assertEquals(listOf(1L), selected)
        row("Dan").assertIsOff()
        row("Anna").assertIsOn()
    }

    @Test
    fun search_tickSeveral_keepsTheQuery_clearShowsEveryone() {
        show()
        compose.onNode(hasSetTextAction()).performTextInput("an")
        compose.onNodeWithText("4 PLAYERS FOUND").assertExists()
        row("Ben").assertDoesNotExist()
        row("Jana").performClick()
        row("Anna").performClick()
        assertEquals(listOf(10L, 1L), selected)
        assertEquals("an", query)
        compose.onNodeWithContentDescription("Clear search").performClick()
        assertEquals("", query)
        row("Ben").assertExists()
        row("Jana").assertIsOn()
    }

    @Test
    fun search_ignoresAccents() {
        show()
        compose.onNode(hasSetTextAction()).performTextInput("zoe")
        row("Zoë").assertExists()
    }

    @Test
    fun noMatch_addsThePlayerWithThatName() {
        show()
        compose.onNode(hasSetTextAction()).performTextInput("Quentin ")
        compose.onNodeWithText("No player called “Quentin”").assertExists()
        compose.onNodeWithText("Add “Quentin” as a new player").performClick()
        assertEquals(listOf("Quentin"), added)
    }

    @Test
    fun plusButton_opensTheEditorEmpty_alsoWhileSearching() {
        show()
        compose.onNodeWithContentDescription("New player").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Jan")
        compose.onNodeWithContentDescription("New player").performClick()
        assertEquals(listOf("", ""), added)
    }

    @Test
    fun matches_alsoOfferTheNameAsNewPlayer_unlessSomebodyHasIt() {
        show()
        compose.onNode(hasSetTextAction()).performTextInput("Jan")
        row("Jana").assertExists()
        compose.onNodeWithText("Add “Jan” as a new player").performClick()
        assertEquals(listOf("Jan"), added)
        compose.onNode(hasSetTextAction()).performTextInput("a")
        row("Jana").assertExists()
        compose.onNodeWithText("as a new player", substring = true).assertDoesNotExist()
    }

    @Test
    fun chips_areOneRowWithFullTouchTargets_scrollToTheNewest() {
        selected = (1L..9L).toList()
        show()
        val first = compose.onNodeWithContentDescription("Anna, playing").fetchSemanticsNode()
        assertTrue(with(first.layoutInfo.density) { first.size.height.toDp() } >= 48.dp)
        assertEquals(first.positionInRoot.y, compose.onNodeWithContentDescription("Ben, playing").fetchSemanticsNode().positionInRoot.y)
        compose.onNodeWithContentDescription("Jana, playing").assertDoesNotExist()
        compose.runOnIdle { selected = selected + 10L }
        compose.onNodeWithContentDescription("Jana, playing").assertIsDisplayed()
    }

    @Test
    fun onlyAFullTableDisablesRows() {
        selected = listOf(1)
        show()
        names.forEach { row(it).assertIsEnabled() }
    }

    @Test
    fun tenPicked_othersDisabled_chipsStillRemove() {
        selected = (1L..10L).toList()
        show()
        row("Kai").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Anna, playing").performClick()
        assertEquals((2L..10L).toList(), selected)
    }
}
