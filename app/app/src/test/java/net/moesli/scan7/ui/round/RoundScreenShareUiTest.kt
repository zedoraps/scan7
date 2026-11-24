package net.moesli.scan7.ui.round

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.ui.text.uiText
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Round screen's multiplayer parts, rendered on the JVM (Robolectric; no device). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class RoundScreenShareUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val players = listOf(Player(1, "Anna"), Player(2, "Ben"))
    private val base = GameSnapshot(GameState.newGame(players), players.associateBy { it.id }, null).toRoundUiState()

    @Test
    fun guest_hasNoCloseRound_butTheWaitingLine_andTheBanner() {
        val state = base.copy(
            nextOpenId = null,
            share = RoundShareUi(
                guest = true,
                waiting = uiText(net.moesli.scan7.R.string.round_mine_done),
                banner = uiText(net.moesli.scan7.R.string.banner_lost),
            ),
        )
        compose.setContent { Scan7Theme { RoundScreen(state, NoRoundActions) } }
        compose.onNodeWithText("All your players are done").assertIsDisplayed()
        compose.onNodeWithText("Connection lost · reconnecting…").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Close round").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Next round").fetchSemanticsNodes().size)
    }

    @Test
    fun host_hasTheShareIcon_andStillClosesRounds() {
        var shared = 0
        val actions = object : RoundActions {
            override fun onShare() {
                shared++
            }
        }
        compose.setContent { Scan7Theme { RoundScreen(base.copy(share = RoundShareUi(guest = false, phones = 2, sharing = true)), actions) } }
        compose.onNodeWithContentDescription("Share this game, 2 phones connected").assertIsDisplayed().performClick()
        assertEquals(1, shared)
        compose.onNodeWithContentDescription("Close round").assertIsDisplayed()
    }

    @Test
    fun host_openingTheGameContinuedSharing_saysSo_theActionOpensTheShareSheet() {
        var opened = 0
        val actions = object : RoundActions {
            override fun onShare() {
                opened++
            }
        }
        compose.setContent { Scan7Theme { RoundScreen(base.copy(share = RoundShareUi(guest = false, sharing = true, note = ShareNote.continued(1_800_000_000_000))), actions) } }
        val note = compose.onNodeWithText("Sharing this game again").assertIsDisplayed().getUnclippedBoundsInRoot()
        // Up at the header's share icon, not above Scan next under the thumb.
        val scanNext = compose.onNodeWithContentDescription("Close round").getUnclippedBoundsInRoot()
        assertTrue(note.bottom < scanNext.top / 2)
        compose.onNodeWithContentDescription("Details").performClick()
        compose.waitForIdle()
        assertEquals(1, opened)
    }

    @Test
    fun host_sharedLongAgo_isOfferedShareAgain() {
        var opened = 0
        val actions = object : RoundActions {
            override fun onShare() {
                opened++
            }
        }
        compose.setContent { Scan7Theme { RoundScreen(base.copy(share = RoundShareUi(guest = false, note = ShareNote.before(1_800_000_000_000))), actions) } }
        compose.onNodeWithText("This game was shared").assertIsDisplayed()
        compose.onNodeWithContentDescription("Share again").performClick()
        compose.waitForIdle()
        assertEquals(1, opened)
    }

    @Test
    fun host_connectedPhones_areCountedOnTheIcon_aStoppedRadioDoesntSaySharing() {
        var share by androidx.compose.runtime.mutableStateOf(RoundShareUi(guest = false, sharing = true))
        compose.setContent { Scan7Theme { RoundScreen(base.copy(share = share), NoRoundActions) } }
        compose.onNodeWithContentDescription("Share this game, 0 phones connected").assertIsDisplayed()
        share = share.copy(phones = 2)
        compose.onNodeWithContentDescription("Share this game, 2 phones connected").assertIsDisplayed()
        share = share.copy(phones = 0, working = false)
        compose.onNodeWithContentDescription("Share this game").assertIsDisplayed()
    }

    @Test
    fun host_sharedByTheUser_noSuchNote() {
        compose.setContent { Scan7Theme { RoundScreen(base.copy(share = RoundShareUi(guest = false, sharing = true)), NoRoundActions) } }
        assertEquals(0, compose.onAllNodesWithText("Sharing this game again").fetchSemanticsNodes().size)
    }

    @Test
    fun host_notSharingYet_iconSaysShareThisGame_withoutAPhoneCount() {
        compose.setContent { Scan7Theme { RoundScreen(base.copy(share = RoundShareUi(guest = false)), NoRoundActions) } }
        compose.onNodeWithContentDescription("Share this game").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithContentDescription("Share this game, 0 phones connected").fetchSemanticsNodes().size)
    }
}
