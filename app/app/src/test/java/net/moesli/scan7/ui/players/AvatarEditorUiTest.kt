package net.moesli.scan7.ui.players

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.Player
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The player editor ("avatar first, no keyboard") on the JVM (Robolectric). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class AvatarEditorUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val anna = Player(1, "Anna", Avatar("happy", "dots", "violet"))
    private val ben = Player(2, "Ben", Avatar("cool", "plain", "amber"))

    private fun openNew(onSave: (String, Avatar) -> Unit = { _, _ -> }) {
        compose.setContent {
            Scan7Theme { PlayerEditorSheet(EditorTarget.New, listOf(anna, ben), onSave = onSave, onDismiss = {}, dotPlayers = listOf(ben)) }
        }
    }

    @Test
    fun opensWithoutFocusOnTheName() {
        openNew()
        compose.onNodeWithText("New player").assertExists()
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test
    fun saveNeedsAName() {
        var saved: Pair<String, Avatar>? = null
        openNew { n, a -> saved = n to a }
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Enter a name to save").assertExists()
        compose.onNode(hasSetTextAction()).performTextInput("  Mia ")
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals("Mia", saved?.first)
    }

    @Test
    fun tabSwitchChangesTheGrid() {
        openNew()
        // Face tab first: face options, no color swatches.
        compose.onNodeWithContentDescription("happy face").assertExists()
        compose.onAllNodesWithContentDescription("used by", substring = true).fetchSemanticsNodes().let { assertEquals(0, it.size) }
        compose.onNodeWithContentDescription("Color").performClick()
        compose.waitForIdle()
        compose.onAllNodes(hasContentDescription("happy face")).fetchSemanticsNodes().let { assertEquals(0, it.size) }
        // Ben uses amber: its swatch says so.
        compose.onNodeWithContentDescription("Amber, used by Ben").assertExists()
    }

    @Test
    fun changeAvatar_locksTheName_andSavesOnlyAChange() {
        var saved: Avatar? = null
        compose.setContent {
            Scan7Theme { AvatarChangeSheet(anna, listOf(anna, ben), onSave = { saved = it }, onDismiss = {}) }
        }
        compose.onNodeWithText("Anna").assertExists()
        assertEquals(0, compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Pattern").performClick()
        compose.onNodeWithContentDescription("No pattern").performClick()
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(Avatar("happy", "plain", "violet"), saved)
    }
}
