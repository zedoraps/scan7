package net.moesli.scan7.ui.flow

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import net.moesli.scan7.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** The pickers with a long player list: search, chips, RECENT, add from a search (New game, round menu → Players, Solo, Players). */
@RunWith(AndroidJUnit4::class)
class PlayerPickerFlowTest : FlowTest() {
    private val names = listOf("Anna", "Ben", "Cleo", "Dan", "Eva", "Finn", "Gus", "Hana", "Ivo", "Jana", "Kai", "Zoë")

    private val search: SemanticsMatcher get() = hasSetTextAction() and hasContentDescription(str(R.string.picker_search))

    private fun chip(name: String) = hasContentDescription(str(R.string.picker_chip, name))

    /** A row that isn't a checkbox (Solo, Players). */
    private fun plainRow(name: String) = hasContentDescription("$name, ", substring = true) and hasClickActionMatcher()

    private fun addAll(): List<Long> = io { names.map { addPlayer(it) } }

    private fun type(text: String) {
        waitFor(search)
        rule.onNode(search).performTextInput(text)
        rule.waitForIdle()
    }

    /** Closes the keyboard with its search key (Next / Done come back). */
    private fun closeKeyboard() {
        rule.onNode(search).performImeAction()
        rule.waitForIdle()
    }

    /** The keyboard closes with the search field; until it has, a system Back only goes to the keyboard. */
    private fun waitKeyboardGone() {
        rule.waitUntil(TIMEOUT_MS) {
            var shown = true
            rule.activityRule.scenario.onActivity { a ->
                shown = ViewCompat.getRootWindowInsets(a.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            }
            !shown
        }
    }

    private fun saveInEditor(name: String) {
        val field = hasSetTextAction() and hasAnyAncestor(isDialog())
        waitFor(field)
        rule.onNode(field).assertTextContains(name)
        click(hasText(str(R.string.action_save)) and hasAnyAncestor(isDialog()))
        waitGone(field)
    }

    private fun step1(count: Int) = str(R.string.newgame_step, 1, 3, str(R.string.newgame_subtitle, count, 10))

    @Test
    fun newGame_searchTickSeveral_clear_chipUnticks_tickOrderIsTheSeating() {
        val ids = addAll()
        launch()
        clickLabel(str(R.string.action_new_game))
        type("an")
        waitForText(plural(R.plurals.picker_found, 4).uppercase())
        waitGone(playerRow("Ben"))
        click(playerRow("Jana"))
        click(playerRow("Anna"))
        waitFor(chip("Jana"))
        waitFor(chip("Anna"))
        // The query stays, so several matches can be ticked.
        rule.onNode(search).assertTextContains("an")
        click(hasContentDescription(str(R.string.picker_search_clear)))
        waitFor(playerRow("Ben"))
        closeKeyboard()
        click(playerRow("Ben"))
        waitForText(step1(3))

        click(chip("Jana"))
        waitGone(chip("Jana"))
        rule.onNode(playerRow("Jana")).assertIsOff()
        waitForText(step1(2))
        click(playerRow("Cleo"))
        clickLabel(str(R.string.action_next))
        waitForText(str(R.string.newgame_step, 2, 3, str(R.string.newgame_game)))
        clickLabel(str(R.string.action_next))
        waitForText(str(R.string.newgame_step_number, 3, 3))
        clickLabel(str(R.string.seats_start))
        waitFor(hasContentDescription("Cleo, ", substring = true))
        waitForRoundScreen()
        assertEquals(listOf(ids[0], ids[1], ids[2]), io { activeGame.first() }!!.state.playerIds)
    }

    @Test
    fun newGame_noMatch_addsTheNamedPlayer_ticked_searchCleared() {
        addAll()
        launch()
        clickLabel(str(R.string.action_new_game))
        type("Quentin")
        waitForText(str(R.string.picker_none_found, "Quentin"))
        clickLabel(str(R.string.picker_add_named, "Quentin"))
        saveInEditor("Quentin")

        waitFor(chip("Quentin"))
        waitFor(playerRow("Ben"))
        rule.onNode(playerRow("Quentin")).assertIsOn()
        waitForText(step1(1))
        assertEquals(13, io { players.first() }.size)
    }

    @Test
    fun newGame_addFromBelowTheMatches_plusOpensEmpty() {
        addAll()
        launch()
        clickLabel(str(R.string.action_new_game))
        type("Jan")
        waitFor(playerRow("Jana"))
        clickLabel(str(R.string.players_new))
        val field = hasSetTextAction() and hasAnyAncestor(isDialog())
        waitFor(field)
        // Empty, not "Jan" (SAVE needs a name).
        waitFor(hasText(str(R.string.editor_name_missing)) and hasAnyAncestor(isDialog()))
        click(hasContentDescription(str(R.string.action_back)) and hasAnyAncestor(isDialog()))
        waitGone(field)
        clickLabel(str(R.string.picker_add_named, "Jan"))
        saveInEditor("Jan")
        waitFor(chip("Jan"))
        rule.onNode(playerRow("Jan")).assertIsOn()
        waitForText(step1(1))
    }

    @Test
    fun newGame_recentPlayersFirst() {
        val ids = addAll()
        io {
            val past = startGame(listOf(ids[11], ids[6]), target = 100)
            scorePoints(past, ids[11], 100)
            bust(past, ids[6])
            closeRound(past)
        }
        launch()
        clickLabel(str(R.string.action_new_game))
        waitForText(str(R.string.picker_recent).uppercase())
        // A fresh New game starts with the last game's players ticked: rows and chips.
        waitFor(chip("Zoë"))
        waitFor(chip("Gus"))
        rule.onNode(playerRow("Zoë")).assertIsOn()
        val top = { name: String -> rule.onNode(playerRow(name)).fetchSemanticsNode().positionInRoot.y }
        val order = names.sortedBy { top(it) }
        assertEquals(listOf("Zoë", "Gus") + (names - listOf("Zoë", "Gus")), order)
    }

    @Test
    fun roundMenuPlayers_searchAddsOne_chipOfASeatedPlayerAsksFirst() {
        val ids = addAll()
        val gameId = io { startGame(ids.take(3)) }
        launchRound()
        click(hasContentDescription(str(R.string.action_menu)))
        clickLabel(str(R.string.menu_players))
        waitForText(str(R.string.manage_players_subtitle, 1, 3, 10))
        type("zoe")
        click(playerRow("Zoë"))
        waitForText(str(R.string.manage_players_joins, 1))
        click(hasContentDescription(str(R.string.picker_search_clear)))
        closeKeyboard()

        // Cancel keeps the seated player, Remove unticks.
        click(chip("Ben"))
        waitForText(str(R.string.confirm_remove_player_title, "Ben"))
        click(hasText(str(R.string.action_cancel)) and hasAnyAncestor(isDialog()))
        waitGone(isDialog())
        waitFor(chip("Ben"))
        click(chip("Ben"))
        confirmDialog(str(R.string.action_remove))
        waitGone(chip("Ben"))
        waitForText(str(R.string.manage_players_leaves))
        clickLabel(str(R.string.action_done))
        waitForText(str(R.string.seats_title))
        clickLabel(str(R.string.action_done))
        waitForGame(gameId) { it.state.playerIds == listOf(ids[0], ids[2], ids[11]) }
    }

    @Test
    fun solo_longList_searchPicks_backClosesTheList() {
        addAll()
        launch()
        clickLabel(str(R.string.home_solo))
        type("zoe")
        click(plainRow("Zoë"))
        // Picked: the rest of the setup is back.
        waitForText(str(R.string.solo_change))
        waitForText(str(R.string.solo_challenge, 200))
        waitGone(search)
        click(plainRow("Zoë"))
        waitFor(search)
        waitKeyboardGone()
        Espresso.pressBack()
        waitGone(search)
        waitForText(str(R.string.solo_change))
        assertNull(io { activeGame.first() })
    }

    @Test
    fun players_searchAndAddFromNoMatch() {
        addAll()
        launch()
        clickLabel(str(R.string.home_players))
        type("hana")
        waitGone(plainRow("Ben"))
        waitFor(plainRow("Hana"))
        // Somebody is called Hana: nothing to add. "Hanax" is free.
        waitGone(hasText(str(R.string.picker_add_named, "hana")))
        rule.onNode(search).performTextInput("x")
        clickLabel(str(R.string.picker_add_named, "hanax"))
        saveInEditor("hanax")
        waitFor(plainRow("Ben"))
        waitFor(plainRow("hanax"))
        // For managing the list: no RECENT here.
        waitGone(hasText(str(R.string.picker_recent).uppercase()))
    }

    // ---- Suggested groups, OFTEN TOGETHER -----------------------------------------------------------

    private fun playGame(players: List<Long>) = io {
        val game = startGame(players, target = 100)
        players.forEachIndexed { i, id -> scorePoints(game, id, 100 - i) }
        closeRound(game)
    }

    private fun groupCard(games: Int, vararg names: String) =
        hasContentDescription(plural(R.plurals.group_description, games, games, str(R.string.names_and, names.dropLast(1).joinToString(", "), names.last())))

    @Test
    fun newGame_group_replacesThePreselection_undo_startsInItsSeatingOrder() {
        val ids = addAll()
        repeat(2) { playGame(listOf(ids[5], ids[11], ids[2])) }
        playGame(listOf(ids[0], ids[1]))
        launch()
        clickLabel(str(R.string.action_new_game))
        // The last lineup is preselected: groups show.
        waitFor(chip("Anna"))
        val trio = groupCard(2, "Finn", "Zoë", "Cleo")
        waitFor(trio)
        click(trio)
        waitForText(step1(3))
        waitFor(chip("Zoë"))
        rule.onNode(trio).assertIsSelected()
        waitForText(str(R.string.group_picked, "Finn, Zoë, Cleo"))
        // Undo, then pick it again.
        clickLabel(str(R.string.group_undo_description))
        waitFor(chip("Anna"))
        waitForText(step1(2))
        click(trio)
        waitForText(step1(3))
        clickLabel(str(R.string.action_next))
        waitForText(str(R.string.newgame_step, 2, 3, str(R.string.newgame_game)))
        clickLabel(str(R.string.action_next))
        waitForText(str(R.string.newgame_step_number, 3, 3))
        clickLabel(str(R.string.seats_start))
        waitFor(hasContentDescription("Zoë, ", substring = true))
        waitForRoundScreen()
        assertEquals(listOf(ids[5], ids[11], ids[2]), io { activeGame.first() }!!.state.playerIds)
    }

    @Test
    fun newGame_handPicked_groupsGoWhenReopened_searchHidesThem() {
        val ids = addAll()
        repeat(2) { playGame(listOf(ids[5], ids[11], ids[2])) }
        playGame(listOf(ids[0], ids[1]))
        launch()
        clickLabel(str(R.string.action_new_game))
        val trio = groupCard(2, "Finn", "Zoë", "Cleo")
        waitFor(trio)
        type("an")
        waitGone(trio)
        click(hasContentDescription(str(R.string.picker_search_clear)))
        closeKeyboard()
        waitFor(trio)
        // Ticking by hand leaves the row where it is; the next time the list opens it's gone.
        click(playerRow("Ben"))
        waitForText(step1(1))
        click(playerRow("Dan"))
        waitForText(step1(2))
        waitFor(trio)
        clickLabel(str(R.string.action_next))
        waitForText(str(R.string.newgame_step, 2, 3, str(R.string.newgame_game)))
        Espresso.pressBack()
        waitForText(step1(2))
        waitGone(trio)
    }

    @Test
    fun newGame_oftenTogether_followsThePickedOnReopening_notWhileTicking() {
        val ids = addAll()
        repeat(2) { playGame(listOf(ids[9], ids[10], ids[8])) }
        playGame(listOf(ids[0], ids[1]))
        launch()
        clickLabel(str(R.string.action_new_game))
        waitFor(chip("Anna"))
        waitGone(hasText(str(R.string.picker_often).uppercase()))
        click(playerRow("Ben"))
        waitForText(step1(1))
        click(playerRow("Kai"))
        waitForText(step1(2))
        waitGone(hasText(str(R.string.picker_often).uppercase()))
        clickLabel(str(R.string.action_next))
        waitForText(str(R.string.newgame_step, 2, 3, str(R.string.newgame_game)))
        Espresso.pressBack()
        // Jana and Ivo play with Kai, one of the two picked.
        waitForText(str(R.string.picker_often).uppercase())
        val order = names.sortedBy { rule.onNode(playerRow(it)).fetchSemanticsNode().positionInRoot.y }
        assertEquals(setOf("Jana", "Ivo"), order.take(2).toSet())
    }

    @Test
    fun roundMenuPlayers_oftenTogetherWithTheSeated_noGroups() {
        val ids = addAll()
        repeat(2) { playGame(listOf(ids[0], ids[1], ids[11])) }
        repeat(2) { playGame(listOf(ids[4], ids[5])) }
        io { startGame(listOf(ids[0], ids[1])) }
        launchRound()
        click(hasContentDescription(str(R.string.action_menu)))
        clickLabel(str(R.string.menu_players))
        waitForText(str(R.string.manage_players_subtitle, 1, 2, 10))
        waitForText(str(R.string.picker_often).uppercase())
        val order = names.sortedBy { rule.onNode(playerRow(it)).fetchSemanticsNode().positionInRoot.y }
        assertEquals("Zoë", order.first())
        waitGone(hasText(str(R.string.picker_groups).uppercase()))
    }
}
