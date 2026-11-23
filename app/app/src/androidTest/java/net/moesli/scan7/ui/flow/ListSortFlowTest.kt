package net.moesli.scan7.ui.flow

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import net.moesli.scan7.R
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.ViewMode
import net.moesli.scan7.ui.round.AUTO_NEXT_SETTING_KEY
import net.moesli.scan7.ui.round.LIST_SORT_SETTING_KEY
import net.moesli.scan7.ui.round.ListSort
import net.moesli.scan7.ui.round.autoNextSettingValue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The round list view's Seats | Points order: a phone preference that only moves the list rows. */
@RunWith(AndroidJUnit4::class)
class ListSortFlowTest : FlowTest() {
    /** The list rows' names from top to bottom. */
    private fun shownOrder(vararg names: String): List<String> =
        names.sortedBy { card(it).fetchSemanticsNode().boundsInRoot.top }

    private fun waitForOrder(vararg order: String) {
        try {
            rule.waitUntil(TIMEOUT_MS) { shownOrder(*order) == order.toList() }
        } catch (e: Throwable) {
            throw AssertionError("Expected ${order.toList()}, shown ${shownOrder(*order)}", e)
        }
    }

    // Read when used: a per-app language is applied with the activity, after this class is created.
    private val seats get() = hasContentDescription(str(R.string.list_sort_seats_spoken))
    private val points get() = hasContentDescription(str(R.string.list_sort_points_spoken))

    @Test
    fun points_leaderOnTop_movesOnScore_arrangeShowsSeats_keptAfterReopening() {
        val (gameId, ids) = seedGame("Anna", "Ben", "Cleo")
        io {
            setViewMode(gameId, ViewMode.LIST)
            // Everyone gets scored: no countdown into the next round (or the round-ender question) meanwhile.
            putSetting(AUTO_NEXT_SETTING_KEY, autoNextSettingValue(false))
            scorePoints(gameId, ids[2], 30)
            scorePoints(gameId, ids[1], 10)
        }
        launchRound()
        waitFor(seats and isSelected())
        waitForOrder("Anna", "Ben", "Cleo")

        // Points: Cleo 30, Ben 10, Anna 0.
        click(points)
        waitFor(points and isSelected())
        waitForOrder("Cleo", "Ben", "Anna")
        rule.waitUntil(TIMEOUT_MS) { io { setting(LIST_SORT_SETTING_KEY).first() } == ListSort.POINTS.name }
        // Scan next stays in seating order (Ben scored last → Cleo is done → Anna).
        waitFor(hasContentDescription(str(R.string.action_scan_next_player, "Anna")))

        // A score that changes the lead moves the rows.
        io { scorePoints(gameId, ids[0], 45) }
        waitForOrder("Anna", "Cleo", "Ben")

        // Rearrange shows seating order (drag needs it) and hides the control; Done returns to points.
        click(hasContentDescription(str(R.string.action_menu)))
        clickLabel(str(R.string.action_rearrange))
        waitForText(str(R.string.arrange_hint_list))
        waitForOrder("Anna", "Ben", "Cleo")
        waitGone(points)
        clickLabel(str(R.string.action_done))
        waitGone(hasText(str(R.string.arrange_hint_list)))
        waitForOrder("Anna", "Cleo", "Ben")

        // Kept after leaving the round and opening it again.
        click(hasContentDescription(str(R.string.action_home)))
        launchRoundAgain()
        waitFor(points and isSelected())
        waitForOrder("Anna", "Cleo", "Ben")

        // Back to Seats.
        click(seats)
        waitForOrder("Anna", "Ben", "Cleo")
        rule.waitUntil(TIMEOUT_MS) { io { setting(LIST_SORT_SETTING_KEY).first() } == ListSort.SEATS.name }
        assertEquals(ids, snapshot(gameId).state.playerIds)
    }

    @Test
    fun points_skyjo_lowestFirst() {
        val (gameId, ids) = io {
            val ids = listOf("Anna", "Ben", "Cleo").map { addPlayer(it) }
            startGame(ids, 100, kind = GameKind.SKYJO) to ids
        }
        io {
            setViewMode(gameId, ViewMode.LIST)
            // Everyone gets scored: no countdown into the next round (or the round-ender question) meanwhile.
            putSetting(AUTO_NEXT_SETTING_KEY, autoNextSettingValue(false))
            putSetting(LIST_SORT_SETTING_KEY, ListSort.POINTS.name)
            scorePoints(gameId, ids[0], 20)
            scorePoints(gameId, ids[1], 35)
            scorePoints(gameId, ids[2], -2)
        }
        launchRound()
        waitFor(points and isSelected())
        waitForOrder("Cleo", "Anna", "Ben")
    }

    private fun launchRoundAgain() = clickLabel(str(R.string.home_resume))
}
