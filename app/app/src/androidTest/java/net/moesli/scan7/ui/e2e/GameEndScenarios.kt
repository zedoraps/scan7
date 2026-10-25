package net.moesli.scan7.ui.e2e

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.R
import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.game.TieRule
import net.moesli.scan7.scoring.Card.MINUS_10
import net.moesli.scan7.scoring.Card.N1
import net.moesli.scan7.scoring.Card.N10
import net.moesli.scan7.scoring.Card.N11
import net.moesli.scan7.scoring.Card.N12
import net.moesli.scan7.scoring.Card.N2
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.scoring.Card.N5
import net.moesli.scan7.scoring.Card.N6
import net.moesli.scan7.scoring.Card.N7
import net.moesli.scan7.scoring.Card.N8
import net.moesli.scan7.scoring.Card.N9
import net.moesli.scan7.scoring.Card.PLUS_10
import net.moesli.scan7.scoring.Card.TIMES_2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Game end (APP_FLOW "Close round" 3, "On a tie", "End game early"): the game ends only after a
 * full round once someone reached the target; the highest total wins; on a tie for the most points
 * "One more round" (default, the rule book) plays on with everyone until one leads, or "Shared
 * win"; a tie for second place doesn't matter; End game ends at once (leaders share on a tie).
 */
@ReleaseTest
@RunWith(AndroidJUnit4::class)
class GameEndScenarios : ScenarioTest() {
    private fun flip7(vararg names: String, target: Int = 200, onTie: TieRule = TieRule.ONE_MORE_ROUND, rounds: List<Map<String, Int?>> = emptyList()) {
        seed(Game.FLIP7, *names, target = target, onTie = onTie, open = false)
        seedRounds(*rounds.toTypedArray())
        resumeFromHome()
    }

    @Test
    fun reachingTheTargetMidRound_endsOnlyAfterTheFullRound() {
        flip7("Anna", "Ben", rounds = listOf(mapOf("Anna" to 190, "Ben" to 150)))
        type("Anna", N12)
        // Anna 202 ≥ 200, but Ben is still open: the round goes on.
        expectTotal("Anna", 202)
        expectRound(2)
        expectOpen("Ben")
        assertTrue(!state().isOver)
        type("Ben", N5)
        closeRound()
        expectGameOver("Anna", points = 202)
        expectStanding(1, "Anna", 202, winner = true)
        expectStanding(2, "Ben", 155)
    }

    @Test
    fun highestTotalWins_notTheFirstToReachTheTarget() {
        flip7("Anna", "Ben", rounds = listOf(mapOf("Anna" to 195, "Ben" to 180)))
        type("Anna", N12)
        type("Ben", N10, N12, N9)
        closeRound()
        // Anna 207, Ben 211
        expectGameOver("Ben", points = 211)
    }

    @Test
    fun exactlyTheTarget_ends() {
        flip7("Anna", "Ben", rounds = listOf(mapOf("Anna" to 190, "Ben" to 20)))
        type("Anna", N10)
        type("Ben", N1)
        closeRound()
        expectGameOver("Anna", points = 200)
    }

    @Test
    fun oneBelowTheTarget_goesOn() {
        flip7("Anna", "Ben", rounds = listOf(mapOf("Anna" to 190, "Ben" to 20)))
        type("Anna", N9)
        type("Ben", N1)
        closeRound()
        expectGameGoesOn(3)
        expectTotals("Anna" to 199, "Ben" to 21)
    }

    @Test
    fun tieAtTheTop_oneMoreRound_byDefault() {
        flip7("Anna", "Ben", rounds = listOf(mapOf("Anna" to 190, "Ben" to 195)))
        type("Anna", N12, N8)
        type("Ben", N10, N5)
        closeRound()
        // 210 : 210, "Only one person can win": one more round with everyone.
        expectGameGoesOn(3)
        waitForText(str(R.string.round_tie_message, names(listOf("Anna", "Ben")), 210))
        waitFor(hasContentDescription(str(R.string.progress_tie, 0, 2)))
        type("Anna", N5)
        type("Ben", N3)
        closeRound()
        expectGameOver("Anna", points = 215)
    }

    @Test
    fun repeatedTies_keepPlaying() {
        flip7("Anna", "Ben", rounds = listOf(mapOf("Anna" to 210, "Ben" to 210)))
        // Round 2 is the tie-break round already.
        waitFor(hasContentDescription(str(R.string.progress_tie, 0, 2)))
        type("Anna", N5)
        type("Ben", N5)
        closeRound()
        expectGameGoesOn(3)
        waitForText(str(R.string.round_tie_message, names(listOf("Anna", "Ben")), 215))
        type("Anna", N1)
        bust("Ben")
        closeRound()
        expectGameOver("Anna", points = 216)
    }

    @Test
    fun tieAtTheTop_sharedWinOption() {
        flip7("Anna", "Ben", "Cleo", onTie = TieRule.SHARED_WIN, rounds = listOf(mapOf("Anna" to 190, "Ben" to 195, "Cleo" to 100)))
        type("Anna", N12, N8)
        type("Ben", N10, N5)
        type("Cleo", N3)
        closeRound()
        expectGameOver("Anna", "Ben", points = 210)
        expectStanding(1, "Anna", 210, winner = true)
        expectStanding(1, "Ben", 210, winner = true)
        expectStanding(3, "Cleo", 103)
    }

    @Test
    fun tieForSecondPlace_doesNotMatter() {
        flip7("Anna", "Ben", "Cleo", rounds = listOf(mapOf("Anna" to 190, "Ben" to 190, "Cleo" to 190)))
        type("Anna", N12, N10, N8)
        type("Ben", N10, N5)
        type("Cleo", N9, N6)
        closeRound()
        // 220 / 205 / 205
        expectGameOver("Anna", points = 220)
        expectStanding(2, "Ben", 205)
        expectStanding(2, "Cleo", 205)
    }

    @Test
    fun tieAtTheTopBelowTheTarget_noTieBreak() {
        flip7("Anna", "Ben", rounds = listOf(mapOf("Anna" to 100, "Ben" to 100)))
        expectRound(2)
        expectProgress(0, 2, 200)
        assertTrue(!exists(hasText(str(R.string.round_tie_message, names(listOf("Anna", "Ben")), 100))))
    }

    @Test
    fun tieBreakRound_canDropEveryoneBelowTheTarget_gameGoesOn() {
        seed(Game.VENGEANCE, "Anna", "Ben", brutal = BrutalOptions(negativePoints = true), open = false)
        seedRounds(mapOf("Anna" to 200, "Ben" to 200))
        resumeFromHome()
        waitFor(hasContentDescription(str(R.string.progress_tie, 0, 2)))
        type("Anna", N1, MINUS_10)
        type("Ben", N2, MINUS_10)
        closeRound()
        // 191 and 192: nobody at the target any more, the game simply goes on (no tie-break).
        expectGameGoesOn(3)
        expectTotals("Anna" to 191, "Ben" to 192)
        expectProgress(0, 2, 200)
    }

    @Test
    fun endGameEarly_onATie_sharedEvenWithOneMoreRound() {
        flip7("Anna", "Ben", rounds = listOf(mapOf("Anna" to 50, "Ben" to 50)))
        endGame()
        expectGameOver("Anna", "Ben", points = 50)
    }

    @Test
    fun endGameEarly_leaderWins_openPlayersBust() {
        flip7("Anna", "Ben", rounds = listOf(mapOf("Anna" to 60, "Ben" to 40)))
        type("Ben", N12, N10, N8)
        endGame()
        // Anna 60 (open → BUST), Ben 70
        expectGameOver("Ben", points = 70)
        assertEquals(ResultStatus.BUST, state().result(idOf("Anna"), 2).status)
    }

    @Test
    fun everyoneBusts_roundStillCloses_allZero() {
        newGame(Game.FLIP7, "Anna", "Ben")
        bust("Anna")
        bust("Ben")
        closeRound()
        expectRound(2)
        expectTotals("Anna" to 0, "Ben" to 0)
        openScoreboard()
        expectCellBust(1, "Anna")
        expectCellBust(1, "Ben")
    }

    @Test
    fun closeRound_nobodyScored_asksFirst_everyoneBust() {
        newGame(Game.FLIP7, "Anna", "Ben")
        tap(hasContentDescription(str(R.string.action_close_round)) and hasClickActionMatcher())
        waitForText(str(R.string.confirm_close_round_nobody))
        confirmDialog(str(R.string.action_close_round))
        expectRound(2)
        val r1 = state().round(1)
        assertEquals(ResultStatus.BUST, r1.result(idOf("Anna")).status)
        assertEquals(ResultStatus.BUST, r1.result(idOf("Ben")).status)
    }

    @Test
    fun closeRound_namesTheOpenPlayers_theyAreMarkedBust() {
        newGame(Game.FLIP7, "Anna", "Ben", "Cleo")
        type("Anna", N7)
        tap(hasContentDescription(str(R.string.action_close_round)) and hasClickActionMatcher())
        waitForText(str(R.string.confirm_close_round_title, 1))
        waitForText(str(R.string.confirm_close_round_some, names(listOf("Ben", "Cleo"))))
        confirmDialog(str(R.string.action_close_round))
        expectRound(2)
        openScoreboard()
        expectCell(1, "Anna", 7)
        expectCellBust(1, "Ben")
        expectCellBust(1, "Cleo")
    }

    @Test
    fun closeRound_cancel_keepsTheRound() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N7)
        tap(hasContentDescription(str(R.string.action_close_round)) and hasClickActionMatcher())
        waitForText(str(R.string.confirm_close_round_one, "Ben"))
        val cancel = hasText(str(R.string.action_cancel)) and hasAnyAncestor(isDialog())
        rule.mainClock.advanceTimeBy(500)
        tap(cancel)
        expectRound(1)
        expectOpen("Ben")
    }

    @Test
    fun tenPlayers_fourDigitTotals_gameOverListsEveryone() {
        val ten = arrayOf("Anna", "Ben", "Cleo", "Dan", "Eva", "Finn", "Gus", "Hana", "Ivo", "Jule")
        seed(Game.FLIP7, *ten, target = 1000, open = false)
        seedRounds(ten.withIndex().associate { (i, n) -> n to (if (i == 0) 880 else 900 - 10 * i) })
        resumeFromHome()
        // (6+…+12 = 63) × 2 + 10 + 15 Flip 7 = 151 → 1031
        type("Anna", N6, N7, N8, N9, N10, N11, N12, TIMES_2, PLUS_10)
        expectTotal("Anna", 1031)
        closeRound()
        expectGameOver("Anna", points = 1031)
        expectStanding(1, "Anna", 1031, winner = true)
        // Ben 890 … Jule 810; everyone else was marked bust in round 2.
        ten.drop(1).forEachIndexed { i, n -> expectStanding(i + 2, n, 890 - 10 * i) }
    }

    @Test
    fun zeroPointRow_isAScoredZero_notABust() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", net.moesli.scan7.scoring.Card.N0)
        type("Ben", N2)
        closeRound()
        expectRound(2)
        openScoreboard()
        expectCell(1, "Anna", 0)
        expectCell(1, "Ben", 2)
        assertEquals(ResultStatus.SCORED, state().result(idOf("Anna"), 1).status)
    }
}
