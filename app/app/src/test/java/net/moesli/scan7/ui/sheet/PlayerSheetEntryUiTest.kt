package net.moesli.scan7.ui.sheet

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.ui.components.PlayerStatus
import net.moesli.scan7.ui.components.PlayerUi
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The player sheet's Scan / Enter manually / Rescan in both entry modes (JVM, Robolectric). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class PlayerSheetEntryUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val tapped = mutableListOf<String>()

    private fun show(typeEntry: Boolean, canScan: Boolean, status: PlayerStatus = PlayerStatus.Open) = compose.setContent {
        Scan7Theme {
            PlayerSheetContent(
                PlayerSheetUi(PlayerUi("Anna", Avatar("happy", "dots", "violet"), total = 88, status = status, id = "1"), 2, emptyList()),
                onScan = { tapped += "scan" },
                onEnterManually = { tapped += "manual" },
                onBust = { tapped += "bust" },
                onEdit = { tapped += "edit" },
                onRescan = { tapped += "rescan" },
                onResetToOpen = null,
                typeEntry = typeEntry,
                canScan = canScan,
            )
        }
    }

    private fun count(description: String) = compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().size

    @Test
    fun type_open_enterManuallyIsPrimary_scanIsThere() {
        show(typeEntry = true, canScan = true)
        compose.onNodeWithContentDescription("Enter cards for Anna").performClick()
        compose.onNodeWithContentDescription("Scan Anna").performClick()
        assertEquals(listOf("manual", "scan"), tapped)
    }

    @Test
    fun type_open_noScanWhenItCantScan() {
        show(typeEntry = true, canScan = false)
        assertEquals(1, count("Enter cards for Anna"))
        assertEquals(0, count("Scan Anna"))
    }

    @Test
    fun scan_open_unchanged() {
        show(typeEntry = false, canScan = true)
        compose.onNodeWithContentDescription("Scan Anna").performClick()
        assertEquals(1, compose.onAllNodesWithText("Enter manually").fetchSemanticsNodes().size)
        assertEquals(listOf("scan"), tapped)
    }

    @Test
    fun type_done_hasRescan() {
        show(typeEntry = true, canScan = true, status = PlayerStatus.Scored(26))
        compose.onNodeWithContentDescription("Rescan Anna").performClick()
        assertEquals(listOf("rescan"), tapped)
    }

    @Test
    fun type_done_noRescanWhenItCantScan() {
        show(typeEntry = true, canScan = false, status = PlayerStatus.Scored(26))
        assertEquals(0, count("Rescan Anna"))
        assertEquals(1, compose.onAllNodesWithText("Edit").fetchSemanticsNodes().size)
    }
}
