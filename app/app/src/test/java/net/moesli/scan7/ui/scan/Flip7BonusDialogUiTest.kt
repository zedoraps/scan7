package net.moesli.scan7.ui.scan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.ui.components.PlayerUi
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Brutal mode's Flip 7 choice: a tap only selects, Save confirms; totals are shown (JVM, Robolectric). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class Flip7BonusDialogUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val me = PlayerUi("Anna", Avatar("happy", "dots", "violet"), total = 88, id = "1")
    private val ben = PlayerUi("Ben", Avatar("cool", "plain", "amber"), total = 172, id = "2")
    private val cleo = PlayerUi("Cleo", Avatar("wink", "plain", "mint"), total = 40, id = "3")

    private fun open(current: String? = null): MutableList<String?> {
        val picks = mutableListOf<String?>()
        compose.setContent {
            Scan7Theme { Flip7BonusDialog(me, listOf(cleo, ben), current, onPick = { picks += it }, onCancel = {}) }
        }
        return picks
    }

    @Test
    fun aTapSelects_saveConfirms() {
        val picks = open()
        compose.onNode(hasContentDescription("−15 for Ben", substring = true)).performClick()
        assertTrue("a tap must not save", picks.isEmpty())
        compose.onNode(hasContentDescription("−15 for Ben", substring = true)).assertIsSelected()
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf<String?>("2"), picks)
    }

    @Test
    fun keepsTheBonusByDefault_andShowsTotals() {
        val picks = open()
        compose.onNode(hasContentDescription("+15 for Anna, 88 points")).assertIsSelected()
        compose.onNode(hasContentDescription("−15 for Ben, 172 points")).assertExists()
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf<String?>(null), picks)
    }

    /** The host removes the chosen player while the dialog is open: the choice is gone with them. */
    @Test
    fun theChosenPlayerLeaves_theBonusStaysMine() {
        var others by mutableStateOf(listOf(cleo, ben))
        val picks = mutableListOf<String?>()
        compose.setContent {
            Scan7Theme { Flip7BonusDialog(me, others, current = null, onPick = { picks += it }, onCancel = {}) }
        }
        compose.onNode(hasContentDescription("−15 for Ben", substring = true)).performClick()
        others = listOf(cleo)
        compose.waitForIdle()
        compose.onNode(hasContentDescription("+15 for Anna", substring = true)).assertIsSelected()
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf<String?>(null), picks)
    }

    @Test
    fun editing_preselectsTheStoredTarget() {
        open(current = "3")
        compose.onNode(hasContentDescription("−15 for Cleo", substring = true)).assertIsSelected()
    }
}
