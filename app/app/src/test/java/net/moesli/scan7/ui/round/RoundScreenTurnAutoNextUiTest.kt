package net.moesli.scan7.ui.round

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.ui.components.RoundView
import net.moesli.scan7.ui.theme.Scan7Theme
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The guest's table turn button (in the header) and the auto-next countdown ring, rendered on the JVM (Robolectric). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class RoundScreenTurnAutoNextUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val players = listOf(Player(1, "Anna"), Player(2, "Ben"), Player(3, "Cleo"))
    private val base = GameSnapshot(GameState.newGame(players), players.associateBy { it.id }, null).toRoundUiState()

    private fun state(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    @Test
    fun guest_turnsTheTable_aQuarterPerTap() {
        var turns by mutableIntStateOf(0)
        val actions = object : RoundActions {
            override fun onTurnTable() {
                turns = nextTableTurn(turns)
            }
        }
        compose.setContent {
            Scan7Theme { RoundScreen(base.copy(share = RoundShareUi(guest = true), tableTurns = turns), actions) }
        }
        val button = compose.onNodeWithContentDescription("Turn the table")
        button.assertIsDisplayed().assert(state("Not turned"))
        button.performClick()
        button.assert(state("Turned 90°"))
        repeat(3) { button.performClick() }
        assertEquals(0, turns)
        button.assert(state("Not turned"))
    }

    /**
     * The turn button sits in the header's icon group, before the joined mark and ⋮, and the
     * whole header fits a 360 dp phone (logo, view toggle, three icon buttons inside the margins).
     */
    @Test
    @Config(qualifiers = "w360dp-h780dp")
    fun guest_turnButtonInHeader_beforeJoinedMark_fitsAt360dp() {
        compose.setContent { Scan7Theme { RoundScreen(base.copy(share = RoundShareUi(guest = true, connected = true)), NoRoundActions) } }
        val toggle = compose.onNodeWithContentDescription("List view").assertIsDisplayed().getUnclippedBoundsInRoot()
        val turn = compose.onNodeWithContentDescription("Turn the table").assertIsDisplayed().getUnclippedBoundsInRoot()
        val joined = compose.onNodeWithContentDescription("Joined the host's game · who you are and scan").assertIsDisplayed().getUnclippedBoundsInRoot()
        val menu = compose.onNodeWithContentDescription("Menu").assertIsDisplayed().getUnclippedBoundsInRoot()
        // One header row: same vertical position as the ⋮ button.
        assertEquals(menu.top, turn.top)
        assertEquals(menu.top, joined.top)
        assertTrue("toggle before turn, with a gap: ${turn.left - toggle.right}", turn.left - toggle.right >= 3.dp)
        assertTrue("turn before joined", turn.right < joined.left)
        assertTrue("joined before menu", joined.right < menu.left)
        assertTrue("menu inside the 16 dp margin: ${menu.right}", menu.right <= 360.dp - 16.dp)
    }

    @Test
    fun host_hasNoTurnButton() {
        compose.setContent { Scan7Theme { RoundScreen(base.copy(share = RoundShareUi(guest = false)), NoRoundActions) } }
        assertEquals(0, compose.onAllNodesWithContentDescription("Turn the table").fetchSemanticsNodes().size)
    }

    @Test
    fun guestListView_hasNoTurnButton() {
        compose.setContent { Scan7Theme { RoundScreen(base.copy(share = RoundShareUi(guest = true), view = RoundView.List), NoRoundActions) } }
        assertEquals(0, compose.onAllNodesWithContentDescription("Turn the table").fetchSemanticsNodes().size)
    }

    private fun assertCountdownCancels(view: RoundView) {
        var cancelled = 0
        val actions = object : RoundActions {
            override fun onCancelAutoNext() {
                cancelled++
            }
        }
        compose.setContent { Scan7Theme { RoundScreen(base.copy(view = view), actions, autoNext = { 0.5f }) } }
        compose.onNodeWithContentDescription("Round 1, Next round starts automatically").assertIsDisplayed().performClick()
        assertEquals(1, cancelled)
    }

    @Test
    fun countdown_table_saysSo_andATapCancels() = assertCountdownCancels(RoundView.Table)

    @Test
    fun countdown_list_saysSo_andATapCancels() = assertCountdownCancels(RoundView.List)

    @Test
    fun noCountdown_plainRoundHeading() {
        compose.setContent { Scan7Theme { RoundScreen(base, NoRoundActions) } }
        compose.onNodeWithContentDescription("Round 1").assertIsDisplayed()
    }
}
