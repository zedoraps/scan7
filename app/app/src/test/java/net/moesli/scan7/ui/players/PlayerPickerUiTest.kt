package net.moesli.scan7.ui.players

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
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

    private var often by mutableStateOf(listOf<Long>())
    private var offered by mutableStateOf(listOf<PlayerGroup>())
    private var undo by mutableStateOf<GroupUndo?>(null)

    private fun show(list: List<Player> = players, recent: List<Long> = emptyList()) {
        compose.setContent {
            Scan7Theme {
                PickPlayersScreen(
                    players = list,
                    selected = selected,
                    onToggle = {
                        selected = toggleSelection(selected, it)
                        undo = null
                    },
                    onNewPlayer = { added += it },
                    onNext = {},
                    onBack = {},
                    recent = recent,
                    often = often,
                    groups = PickerGroups(
                        offered = offered,
                        undo = undo,
                        onTap = { g ->
                            val pick = tapGroup(selected, undo, g)
                            selected = pick.selected
                            undo = pick.undo
                        },
                        onUndo = {
                            undo?.let { selected = it.before }
                            undo = null
                        },
                    ),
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

    // ---- Suggested groups, OFTEN TOGETHER ---------------------------------------------------------

    private val trio = PlayerGroup(listOf(7, 2, 5), 6)
    private val pair = PlayerGroup(listOf(1, 12), 2)

    private val trioCard get() = compose.onNodeWithContentDescription("Gus, Ben and Eva, 6 games as this group")
    private val pairCard get() = compose.onNodeWithContentDescription("Anna and Zoë, 2 games as this group")

    private fun SemanticsNodeInteraction.clickLabel() = fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.label

    @Test
    fun noGroups_noRow() {
        show()
        compose.onNodeWithText("SUGGESTED GROUPS").assertDoesNotExist()
        compose.onNodeWithText("OFTEN TOGETHER").assertDoesNotExist()
    }

    @Test
    fun group_isOneButton_picksItsPlayersInSeatingOrder_againGoesBack() {
        selected = listOf(4, 1)
        offered = listOf(trio, pair)
        show()
        trioCard.assertIsNotSelected()
        assertEquals("pick these players", trioCard.clickLabel())
        trioCard.performClick()
        assertEquals(listOf(7L, 2L, 5L), selected)
        trioCard.assertIsSelected()
        assertEquals("go back to the players picked before", trioCard.clickLabel())
        compose.onNodeWithText("Picked Gus, Ben, Eva").assertIsDisplayed()
        // Another group, then that one again: back to the own pick, not to the first group.
        pairCard.performClick()
        assertEquals(listOf(1L, 12L), selected)
        pairCard.performClick()
        assertEquals(listOf(4L, 1L), selected)
        compose.onNodeWithText("Picked", substring = true).assertDoesNotExist()
    }

    @Test
    fun group_undoSnackbar_bringsTheHandPickedBack() {
        offered = listOf(trio, pair)
        show()
        row("Anna").performClick()
        row("Dan").performClick()
        // Ticking doesn't take the groups away (the rows below would move).
        pairCard.performClick()
        assertEquals(listOf(1L, 12L), selected)
        compose.onNodeWithContentDescription("Undo, back to the players picked before").performClick()
        assertEquals(listOf(1L, 4L), selected)
        compose.onNodeWithText("Picked Anna, Zoë").assertDoesNotExist()
    }

    @Test
    fun group_tickingAfterwards_endsTheUndo() {
        offered = listOf(trio)
        show()
        trioCard.performClick()
        compose.onNodeWithText("Picked Gus, Ben, Eva").assertIsDisplayed()
        row("Anna").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Picked Gus, Ben, Eva").assertDoesNotExist()
        assertEquals(listOf(7L, 2L, 5L, 1L), selected)
    }

    @Test
    fun group_rebuiltByHand_isPickedButHasNoAction() {
        selected = listOf(4, 1)
        offered = listOf(trio)
        show()
        trioCard.performClick()
        assertEquals("go back to the players picked before", trioCard.clickLabel())
        // Unticked and ticked again: exactly the group, but nothing to go back to any more.
        repeat(2) { row("Eva").performSemanticsAction(SemanticsActions.OnClick) }
        assertEquals(listOf(7L, 2L, 5L), selected)
        trioCard.assertIsSelected()
        trioCard.assertHasNoClickAction()
        trioCard.performClick()
        assertEquals(listOf(7L, 2L, 5L), selected)
        // One ticked more: it can be picked again.
        row("Anna").performSemanticsAction(SemanticsActions.OnClick)
        trioCard.assertIsNotSelected()
        assertEquals("pick these players", trioCard.clickLabel())
    }

    @Test
    fun often_atMostThreeBelowTheGroups() {
        often = listOf(1, 2, 3, 4, 5, 6)
        show()
        val order = { names.sortedBy { row(it).fetchSemanticsNode().positionInRoot.y } }
        val othersTop = { compose.onNodeWithText("OTHER PLAYERS").fetchSemanticsNode().positionInRoot.y }
        val above = { order().count { row(it).fetchSemanticsNode().positionInRoot.y < othersTop() } }
        assertEquals(6, above())
        offered = listOf(trio, pair)
        compose.waitForIdle()
        assertEquals(3, above())
        names.forEach { row(it).assertExists() }
    }

    @Test
    fun ticking_neverMovesARow() {
        selected = listOf(3)
        offered = listOf(trio, pair)
        often = listOf(5, 2)
        show(recent = listOf(3, 7))
        val top = { name: String -> row(name).fetchSemanticsNode().positionInRoot.y }
        val before = names.associateWith(top)
        listOf("Eva", "Anna", "Cleo").forEach { row(it).performSemanticsAction(SemanticsActions.OnClick) }
        compose.waitForIdle()
        assertEquals(listOf(5L, 1L), selected)
        assertEquals(before, names.associateWith(top))
    }

    @Test
    fun often_firstSection_everyoneOnce() {
        selected = listOf(3)
        often = listOf(5, 2)
        show(recent = listOf(3, 2))
        compose.onNodeWithText("OFTEN TOGETHER").assertExists()
        compose.onNodeWithText("RECENT").assertExists()
        compose.onNodeWithText("OTHER PLAYERS").assertExists()
        val order = names.sortedBy { row(it).fetchSemanticsNode().positionInRoot.y }
        assertEquals(listOf("Eva", "Ben", "Cleo"), order.take(3))
        names.forEach { row(it).assertExists() }
    }

    @Test
    fun groups_goWhileSearching_andComeBack() {
        offered = listOf(trio, pair)
        show()
        compose.onNodeWithText("SUGGESTED GROUPS").assertExists()
        compose.onNode(hasSetTextAction()).performTextInput("an")
        compose.onNodeWithText("SUGGESTED GROUPS").assertDoesNotExist()
        trioCard.assertDoesNotExist()
        compose.onNodeWithContentDescription("Clear search").performClick()
        trioCard.assertExists()
    }

    @Test
    fun groups_inAShortList_fullTouchTargets() {
        offered = listOf(trio, PlayerGroup(listOf(1, 3), 2))
        show(players.take(PICKER_SIMPLE_MAX))
        val node = trioCard.fetchSemanticsNode()
        assertTrue(with(node.layoutInfo.density) { node.size.height.toDp() } >= 48.dp)
        trioCard.performClick()
        row("Gus").assertIsOn()
        row("Anna").assertIsOff()
    }

    @Test
    fun group_withADeletedPlayer_isNotShown() {
        offered = listOf(PlayerGroup(listOf(1, 99), 4), trio)
        show()
        trioCard.assertExists()
        compose.onNodeWithContentDescription("4 games as this group", substring = true).assertDoesNotExist()
    }
}
