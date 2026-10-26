package net.moesli.scan7.ui.e2e

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.R
import net.moesli.scan7.ui.round.AUTO_NEXT_MS
import net.moesli.scan7.game.EnderPenalty
import net.moesli.scan7.game.ResultStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Skyjo (debug "Skyjo games (preview)" toggle in Scan7; the Scanjo brand plays the same rules):
 * the lowest total wins, the game ends once someone reaches 100 after a full round, a tie at the
 * end is a shared win, and the round ender's penalty per game (Official: doubled if not strictly
 * the lowest and > 0 · Always ×2: doubled if not strictly the lowest · Crazy ×2: double the round's
 * highest · Off). Results are typed with "Total only".
 */
@ReleaseTest
@RunWith(AndroidJUnit4::class)
class SkyjoScenarios : ScenarioTest() {
    private fun skyjo(vararg names: String, ender: EnderPenalty = EnderPenalty.OFF) = newGame(Game.SKYJO, *names, ender = ender)

    private fun roundTotals(vararg rows: Pair<String, Int>) = rows.forEach { (n, p) -> skyjoTotal(n, p) }

    @Test
    fun lowestTotalWins_whenSomeoneReaches100() {
        skyjo("Anna", "Ben")
        roundTotals("Anna" to 60, "Ben" to 95)
        closeRound()
        expectRound(2)
        roundTotals("Anna" to 30, "Ben" to 10)
        closeRound()
        // Anna 90, Ben 105: Ben ended it, the lowest (Anna) wins.
        expectGameOver("Anna", points = 90)
        expectStanding(1, "Anna", 90, winner = true)
        expectStanding(2, "Ben", 105)
    }

    @Test
    fun reaching100MidRound_doesNotEndTheRound() {
        skyjo("Anna", "Ben")
        skyjoTotal("Anna", 101)
        expectRound(1)
        expectOpen("Ben")
        skyjoTotal("Ben", 5)
        closeRound()
        expectGameOver("Ben", points = 5)
    }

    @Test
    fun belowTarget_gameGoesOn() {
        skyjo("Anna", "Ben")
        roundTotals("Anna" to 99, "Ben" to 40)
        closeRound()
        expectGameGoesOn(2)
        expectTotals("Anna" to 99, "Ben" to 40)
    }

    @Test
    fun closeRoundWithAnOpenPlayer_theyScoreZero_noBust() {
        skyjo("Anna", "Ben")
        skyjoTotal("Anna", 7)
        closeRound()
        expectRound(2)
        expectTotal("Ben", 0)
        val r1 = state().round(1)
        assertEquals(ResultStatus.SCORED, r1.result(idOf("Ben")).status)
        assertEquals(0, r1.result(idOf("Ben")).points)
    }

    @Test
    fun closeRoundDialog_doesNotPromiseABust() {
        skyjo("Anna", "Ben")
        skyjoTotal("Anna", 7)
        tap(hasContentDescription(str(R.string.action_close_round)) and hasClickActionMatcher())
        waitForText(str(R.string.confirm_close_round_title, 1))
        // Skyjo has no bust: an open player scores 0 (GameState.closeRound), so the question must not say BUST.
        assertEquals(false, exists(hasText(str(R.string.bust_word), substring = true) and hasAnyAncestor(isDialog())))
    }

    @Test
    fun autoNext_notWhenTheEndersPenaltyCouldEndTheGame() {
        // GQ-3 (decided 2026-10-26): the round ender's ×2 counts for "closing ends the game".
        autoNextOff = false
        seed(Game.SKYJO, "Anna", "Ben", ender = EnderPenalty.OFFICIAL, open = false)
        seedRounds(mapOf("Anna" to 60, "Ben" to 10))
        resumeFromHome()
        roundTotals("Anna" to 30, "Ben" to 5)
        // Anna 90 < 100, but as the (doubled) round ender 60 + 60 = 120: no countdown.
        staysAbsent(countdown, AUTO_NEXT_MS + 1_000)
        assertEquals(false, state().currentRound.isClosed)
        closeRound()
        pickRoundEnder(2, "Anna")
        expectGameOver("Ben", points = 15)
    }

    @Test
    fun official_enderNotLowest_doubled() {
        skyjo("Anna", "Ben", ender = EnderPenalty.OFFICIAL)
        roundTotals("Anna" to 10, "Ben" to 5)
        closeRound()
        // The dialog shows what the ender would count: Anna 10 → 20.
        waitFor(hasContentDescription(plural(R.plurals.ender_row_doubled_spoken, 10, "Anna", 10, 20)))
        pickRoundEnder(1, "Anna")
        expectRound(2)
        expectTotals("Anna" to 20, "Ben" to 5)
    }

    @Test
    fun official_enderStrictlyLowest_notDoubled() {
        skyjo("Anna", "Ben", ender = EnderPenalty.OFFICIAL)
        roundTotals("Anna" to 3, "Ben" to 8)
        closeRound()
        pickRoundEnder(1, "Anna")
        expectRound(2)
        expectTotals("Anna" to 3, "Ben" to 8)
    }

    @Test
    fun official_enderTiedForLowest_doubled() {
        skyjo("Anna", "Ben", ender = EnderPenalty.OFFICIAL)
        roundTotals("Anna" to 5, "Ben" to 5)
        closeRound()
        pickRoundEnder(1, "Anna")
        expectRound(2)
        // A tie is not "strictly the lowest".
        expectTotals("Anna" to 10, "Ben" to 5)
    }

    @Test
    fun official_negativeEnderNotLowest_notDoubled() {
        skyjo("Anna", "Ben", ender = EnderPenalty.OFFICIAL)
        roundTotals("Anna" to -1, "Ben" to -3)
        closeRound()
        pickRoundEnder(1, "Anna")
        expectRound(2)
        // Official doubles only a positive score.
        expectTotals("Anna" to -1, "Ben" to -3)
    }

    @Test
    fun alwaysDouble_negativeEnderNotLowest_doubled() {
        skyjo("Anna", "Ben", ender = EnderPenalty.ALWAYS)
        roundTotals("Anna" to -1, "Ben" to -3)
        closeRound()
        pickRoundEnder(1, "Anna")
        expectRound(2)
        expectTotals("Anna" to -2, "Ben" to -3)
    }

    @Test
    fun crazy_enderGetsDoubleTheRoundsHighest() {
        skyjo("Anna", "Ben", "Cleo", ender = EnderPenalty.CRAZY)
        roundTotals("Anna" to 10, "Ben" to 20, "Cleo" to 5)
        closeRound()
        pickRoundEnder(1, "Anna")
        expectRound(2)
        // 2 × Ben's 20
        expectTotals("Anna" to 40, "Ben" to 20, "Cleo" to 5)
    }

    @Test
    fun crazy_enderStrictlyLowest_noPenalty() {
        skyjo("Anna", "Ben", ender = EnderPenalty.CRAZY)
        roundTotals("Anna" to 2, "Ben" to 20)
        closeRound()
        pickRoundEnder(1, "Anna")
        expectRound(2)
        expectTotals("Anna" to 2, "Ben" to 20)
    }

    @Test
    fun off_noEnderQuestion() {
        skyjo("Anna", "Ben", ender = EnderPenalty.OFF)
        roundTotals("Anna" to 10, "Ben" to 5)
        closeRound()
        expectRound(2)
        expectTotals("Anna" to 10, "Ben" to 5)
    }

    @Test
    fun enderCancel_keepsTheRoundOpen() {
        skyjo("Anna", "Ben", ender = EnderPenalty.OFFICIAL)
        roundTotals("Anna" to 10, "Ben" to 5)
        closeRound()
        waitForText(str(R.string.ender_title, 1))
        tap(hasText(str(R.string.action_cancel)) and hasAnyAncestor(isDialog()))
        expectRound(1)
        assertEquals(false, state().currentRound.isClosed)
    }

    @Test
    fun enderPenalty_canEndTheGame() {
        skyjo("Anna", "Ben", ender = EnderPenalty.OFFICIAL)
        roundTotals("Anna" to 55, "Ben" to 20)
        closeRound()
        pickRoundEnder(1, "Anna")
        // Anna 55 × 2 = 110 ≥ 100 after the round: game over, Ben wins.
        expectGameOver("Ben", points = 20)
        expectStanding(2, "Anna", 110)
    }

    @Test
    fun tieForLowestAtTheEnd_sharedWin() {
        skyjo("Anna", "Ben", "Cleo")
        roundTotals("Anna" to 50, "Ben" to 50, "Cleo" to 110)
        closeRound()
        expectGameOver("Anna", "Ben", points = 50)
    }

    @Test
    fun scoreboard_marksTheDoubledEnder() {
        skyjo("Anna", "Ben", ender = EnderPenalty.OFFICIAL)
        roundTotals("Anna" to 10, "Ben" to 5)
        closeRound()
        pickRoundEnder(1, "Anna")
        expectRound(2)
        openScoreboard()
        waitFor(hasContentDescription(str(R.string.scoreboard_cell_points, 1, "Anna", pts(20)) + ", " + str(R.string.scoreboard_cell_doubled)))
        expectCell(1, "Ben", 5)
        waitForText(str(R.string.scoreboard_doubled_legend))
    }

    @Test
    fun leaderIsTheLowestAfterAClosedRound() {
        skyjo("Anna", "Ben", "Cleo")
        roundTotals("Anna" to 30, "Ben" to 12, "Cleo" to 40)
        closeRound()
        expectRound(2)
        expectLeaders("Ben")
    }

    @Test
    fun editAClosedRound_recomputesTheTotals() {
        skyjo("Anna", "Ben")
        roundTotals("Anna" to 30, "Ben" to 12)
        closeRound()
        expectRound(2)
        openScoreboard()
        editCell(1, "Anna", points = 30)
        tap(hasText(str(R.string.skyjo_total_only)))
        val field = hasContentDescription(str(R.string.skyjo_total_field)) and androidx.compose.ui.test.hasSetTextAction()
        waitFor(field)
        rule.onNode(field).performTextInput("8")
        tap(hasText(str(R.string.action_save)) and hasAnyAncestor(isDialog()))
        expectCell(1, "Anna", 8)
        expectScoreboardTotal("Anna", 8)
    }
}
