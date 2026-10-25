package net.moesli.scan7.ui.round

import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoNextRoundTest {
    private val start = GameState.newGame(listOf(Player(1, "Anna"), Player(2, "Ben")), startedAt = 1)
    private val complete = start.scorePoints(1, 20, 2).scorePoints(2, 10, 2)

    private fun runs(
        state: GameState = complete,
        enabled: Boolean = true,
        mayStartNext: Boolean = true,
        busy: Boolean = false,
        cancelledRound: Int? = null,
        undoShowing: Boolean = false,
    ) = autoNextRuns(enabled, mayStartNext, state, busy, cancelledRound, undoShowing)

    @Test
    fun waitsWhileAnUndoToastShows() {
        // A bust's "Undo" must not run out with the round: no countdown while the toast is up.
        val bustLast = start.scorePoints(1, 20, 2).bust(2, now = 2)
        assertTrue(runs(bustLast))
        assertFalse(runs(bustLast, undoShowing = true))
    }

    @Test
    fun setting_defaultsOn_onlyAnExplicitOffTurnsItOff() {
        assertTrue(autoNextFromSetting(null))
        assertFalse(autoNextFromSetting("false"))
        assertTrue(autoNextFromSetting("yes"))
        assertTrue(autoNextFromSetting(autoNextSettingValue(true)))
        assertFalse(autoNextFromSetting(autoNextSettingValue(false)))
    }

    @Test
    fun runs_whenEveryoneIsDone() {
        assertTrue(runs())
    }

    @Test
    fun noCountdown_settingOff_guest_busy_orStillOpen() {
        assertFalse(runs(enabled = false))
        assertFalse(runs(mayStartNext = false)) // guest / joined copy
        assertFalse(runs(busy = true)) // a sheet, the menu or a dialog is open
        assertFalse(runs(state = start.scorePoints(1, 20, 2))) // Ben still open
    }

    @Test
    fun cancel_holdsOnlyForThatRound() {
        assertFalse(runs(cancelledRound = 1))
        val round2 = complete.closeAndStartNext(3).scorePoints(1, 5, 4).scorePoints(2, 5, 4)
        assertEquals(2, round2.currentRound.number)
        assertTrue(runs(state = round2, cancelledRound = 1))
    }

    @Test
    fun noCountdown_whenClosingEndsTheGame_orTheRoundIsClosed() {
        val winning = start.scorePoints(1, 210, 2).scorePoints(2, 10, 2)
        assertFalse(runs(state = winning))
        assertFalse(runs(state = complete.closeRound(3)))
    }

    @Test
    fun remaining_countsDownFromFull() {
        assertEquals(1f, autoNextRemaining(0), 0f)
        assertEquals(0.5f, autoNextRemaining(4_000), 1e-6f)
        assertEquals(0f, autoNextRemaining(8_000), 0f)
        assertEquals(0f, autoNextRemaining(9_000), 0f)
        assertEquals(1f, autoNextRemaining(-5), 0f)
    }

    @Test
    fun remaining_steppedChangesOncePerSecond() {
        assertEquals(1f, autoNextRemaining(0, stepped = true), 0f)
        assertEquals(1f, autoNextRemaining(999, stepped = true), 0f)
        assertEquals(7f / 8f, autoNextRemaining(1_000, stepped = true), 1e-6f)
        assertEquals(1f / 8f, autoNextRemaining(7_500, stepped = true), 1e-6f)
        assertEquals(0f, autoNextRemaining(8_000, stepped = true), 0f)
    }

    @Test
    fun secondsLeft_roundsUp() {
        assertEquals(8, autoNextSecondsLeft(0))
        assertEquals(8, autoNextSecondsLeft(1))
        assertEquals(1, autoNextSecondsLeft(7_999))
        assertEquals(0, autoNextSecondsLeft(8_000))
        assertEquals(0, autoNextSecondsLeft(10_000))
    }
}
