package net.moesli.scan7.ui.flow

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.R
import net.moesli.scan7.ui.round.AUTO_NEXT_MS
import net.moesli.scan7.ui.round.AUTO_NEXT_SETTING_KEY
import net.moesli.scan7.ui.round.autoNextSettingValue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** "Start next round automatically": the countdown ring starts the next round, or a tap stops it. */
@RunWith(AndroidJUnit4::class)
class AutoNextFlowTest : FlowTest() {
    private val countingDown get() = hasContentDescription(str(R.string.round_auto_next), substring = true)

    /** A round everyone is done with; the setting is left unset (on by default) unless [autoNext] is given. */
    private fun seedCompleteRound(target: Int = 200, autoNext: Boolean? = null): Long {
        val (gameId, ids) = seedGame(target = target)
        io {
            autoNext?.let { putSetting(AUTO_NEXT_SETTING_KEY, autoNextSettingValue(it)) }
            ids.forEachIndexed { i, id -> scorePoints(gameId, id, 10 + i) }
        }
        return gameId
    }

    @Test
    fun everyoneDone_countsDown_thenTheNextRoundStarts() {
        val gameId = seedCompleteRound()
        launchRound()
        waitFor(countingDown)
        waitFor(hasContentDescription(str(R.string.round_number, 2)), timeoutMs = AUTO_NEXT_MS + TIMEOUT_MS)
        assertEquals(2, snapshot(gameId).state.currentRound.number)
    }

    @Test
    fun tapOnTheRing_stopsIt_nextRoundStillWorks() {
        val gameId = seedCompleteRound()
        launchRound()
        waitFor(countingDown)
        click(countingDown)
        waitGone(countingDown)
        // Wall time and test clock together: the countdown's ticks are on the test clock, its end on the wall time.
        repeat(((AUTO_NEXT_MS + 1_000) / 250).toInt()) {
            Thread.sleep(250)
            rule.mainClock.advanceTimeBy(250)
        }
        rule.waitForIdle()
        assertEquals(1, snapshot(gameId).state.currentRound.number)
        click(hasText(str(R.string.round_next)))
        waitForGame(gameId) { it.state.currentRound.number == 2 }
    }

    @Test
    fun switchedOff_noCountdown() {
        val gameId = seedCompleteRound(autoNext = false)
        launchRound()
        waitFor(hasText(str(R.string.round_next)))
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodes(countingDown).fetchSemanticsNodes().size)
        assertEquals(1, snapshot(gameId).state.currentRound.number)
    }

    @Test
    fun closingEndsTheGame_noCountdown() {
        seedCompleteRound(target = 10)
        launchRound()
        waitFor(hasText(str(R.string.round_next)))
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodes(countingDown).fetchSemanticsNodes().size)
    }
}
