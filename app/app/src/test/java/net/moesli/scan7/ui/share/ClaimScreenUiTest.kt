package net.moesli.scan7.ui.share

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.game.Player
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.DeviceInfo
import net.moesli.scan7.multiplayer.DeviceLabel
import net.moesli.scan7.multiplayer.HOST_DEVICE
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.share.GuestInfo
import net.moesli.scan7.share.LinkMode
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "Who are you · Who do you scan" on the JVM (Robolectric). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class ClaimScreenUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val players = listOf(Player(1, "Anna"), Player(2, "Ben"), Player(3, "Cleo"))
    private val ben = DeviceInfo("b", me = 20, scans = listOf(20))

    private fun guest() = GuestInfo(
        link = JoinLink("abcdefghij", "t"), mode = LinkMode.IN_PROCESS, deviceId = "me", status = ClientStatus.JOINED,
        localGameId = 7, host = DeviceLabel.OfPlayer("Philip"), me = DeviceInfo("me"), myPlayer = null,
        othersMe = mapOf(2L to ben), myScans = emptySet(), scannedBy = mapOf(2L to ben), myEntries = emptySet(),
        players = players.associateBy { it.id }, pending = 0, refusal = null, claimRejection = null, joinRejection = null,
        labels = mapOf("b" to DeviceLabel.OfPlayer("Ben"), HOST_DEVICE to DeviceLabel.OfPlayer("Philip")),
    )

    @Test
    fun pickingMe_ticksMeAsScanned_andDoneSendsTheClaim() {
        var claim: List<Any?>? = null
        compose.setContent {
            Scan7Theme { ClaimScreen(guest(), onDone = { me, scans, helper, force -> claim = listOf(me, scans, helper, force) }, onDismiss = {}) }
        }
        compose.onNodeWithText("Done").assertIsNotEnabled()
        compose.onNodeWithText("Ben is on another phone").assertExists()
        compose.onNodeWithText("Scanned by Ben's phone").assertExists()
        compose.onAllNodesWithTextFirst("Anna").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertEquals(listOf(1L, listOf(1L), null, false), claim)
    }

    @Test
    fun justHelping_needsAName() {
        var claim: List<Any?>? = null
        compose.setContent {
            Scan7Theme { ClaimScreen(guest(), onDone = { me, scans, helper, force -> claim = listOf(me, scans, helper, force) }, onDismiss = {}) }
        }
        compose.onNodeWithText("Just helping").performClick()
        compose.onNodeWithText("Enter your name").assertExists()
        compose.onNode(hasSetTextAction()).performTextInput("Grandma")
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertEquals(listOf(null, emptyList<Long>(), "Grandma", false), claim)
    }

    @Test
    fun aPlayerGoneFromTheNewGame_isAskedWhoTheyAreNow() {
        compose.setContent {
            Scan7Theme { ClaimScreen(guest().copy(formerMe = "Dora"), onDone = { _, _, _, _ -> }, onDismiss = {}) }
        }
        compose.onNodeWithText("Who are you now?").assertExists()
        compose.onNodeWithText("Dora isn't playing in this game.").assertExists()
    }

    @Test
    fun takeOverDialogOpen_theOtherPhoneLetsGo_claimsWithoutAsking() {
        var claim: List<Any?>? = null
        var dismissed = 0
        var shown by mutableStateOf(guest())
        compose.setContent {
            Scan7Theme { ClaimScreen(shown, onDone = { me, scans, helper, force -> claim = listOf(me, scans, helper, force) }, onDismiss = { dismissed++ }) }
        }
        compose.onAllNodesWithTextFirst("Ben").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Take over Ben?").assertExists()
        assertEquals(null, claim)
        // Ben's phone leaves (or picks someone else): the conflicts are gone while the dialog asks.
        shown = guest().copy(othersMe = emptyMap(), scannedBy = emptyMap())
        compose.waitForIdle()
        compose.onNodeWithText("Take over Ben?").assertDoesNotExist()
        assertEquals(listOf(2L, listOf(2L), null, false), claim)
        assertEquals(1, dismissed)
    }

    @Test
    fun aFirstClaim_isTheUsualQuestion() {
        compose.setContent { Scan7Theme { ClaimScreen(guest(), onDone = { _, _, _, _ -> }, onDismiss = {}) } }
        compose.onNodeWithText("Who are you?").assertExists()
        compose.onNodeWithText("Who are you now?").assertDoesNotExist()
    }
}

private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextFirst(text: String) =
    onAllNodes(androidx.compose.ui.test.hasText(text)).onFirst()

private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.onFirst() = this[0]
