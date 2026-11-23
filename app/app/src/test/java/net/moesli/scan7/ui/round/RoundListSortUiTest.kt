package net.moesli.scan7.ui.round

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.ui.components.RoundView
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The list header's Seats | Points control, rendered on the JVM (Robolectric) at 360 dp. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class RoundListSortUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val players = listOf(Player(1, "Anna"), Player(2, "Ben"), Player(3, "Cleo"))
    private val base = GameSnapshot(GameState.newGame(players), players.associateBy { it.id }, null)
        .toRoundUiState().copy(view = RoundView.List)

    private fun show(state: RoundUiState, actions: RoundActions = NoRoundActions, autoNext: (() -> Float)? = null, fontScale: Float = 1f) {
        compose.setContent { WithFontScale(fontScale) { Scan7Theme { RoundScreen(state, actions, autoNext = autoNext) } } }
    }

    @Composable
    private fun WithFontScale(scale: Float, content: @Composable () -> Unit) {
        val density = LocalDensity.current.density
        CompositionLocalProvider(LocalDensity provides Density(density, scale), content = content)
    }

    private fun assertNoControl() {
        assertEquals(0, compose.onAllNodesWithContentDescription("Sort by points").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithContentDescription("Sort by seats").fetchSemanticsNodes().size)
    }

    @Test
    fun seatsSelectedByDefault_tapOnPointsAsksForPoints() {
        val chosen = mutableListOf<ListSort>()
        show(
            base,
            object : RoundActions {
                override fun onListSort(sort: ListSort) {
                    chosen += sort
                }
            },
        )
        compose.onNodeWithContentDescription("Sort by seats").assertIsSelected()
        // Only the spoken label: the text "Seats" stays the Seats page's title for TalkBack and tests.
        assertEquals(0, compose.onAllNodesWithText("Seats", useUnmergedTree = true).fetchSemanticsNodes().size)
        compose.onNodeWithContentDescription("Sort by points").assertIsNotSelected().performClick()
        assertEquals(listOf(ListSort.POINTS), chosen)
    }

    @Test
    fun joinedGuest_hasTheControl() {
        show(base.copy(share = RoundShareUi(guest = true), canArrange = false, listSort = ListSort.POINTS))
        compose.onNodeWithContentDescription("Sort by points").assertIsSelected()
    }

    @Test
    fun tableView_hasNoControl() {
        show(base.copy(view = RoundView.Table))
        assertNoControl()
    }

    @Test
    fun arrangeMode_hasNoControl() {
        show(base.copy(arranging = true, listSort = ListSort.POINTS))
        assertNoControl()
    }

    @Test
    fun seatingStep_hasNoControl() {
        show(base.copy(seating = true, arranging = true))
        assertNoControl()
    }

    @Test
    fun onePlayer_hasNoControl() {
        show(base.copy(players = base.players.take(1)))
        assertNoControl()
    }

    /** The tightest header: two digits, the countdown ring, double text size. */
    @Test
    fun largeText_twoDigitRound_countdown_fitsBesideTheRoundNumber() {
        show(base.copy(round = 28), autoNext = { 0.5f }, fontScale = 2f)
        val round = compose.onNodeWithContentDescription("Round 28, Next round starts automatically").getUnclippedBoundsInRoot()
        val seats = compose.onNodeWithContentDescription("Sort by seats").getUnclippedBoundsInRoot()
        val points = compose.onNodeWithContentDescription("Sort by points").getUnclippedBoundsInRoot()
        assertTrue("$round / $seats", seats.left - round.right >= 12.dp - 0.5.dp)
        assertTrue("$points", points.right <= 344.dp + 0.5.dp)
        assertTrue("$seats", seats.right - seats.left >= 48.dp && seats.bottom - seats.top >= 48.dp)
        assertTrue("$points", points.right - points.left >= 48.dp)
    }
}
