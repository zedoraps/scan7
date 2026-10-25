package net.moesli.scan7.ui.e2e

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.R
import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.scoring.Card.MINUS_10
import net.moesli.scan7.scoring.Card.MINUS_4
import net.moesli.scan7.scoring.Card.N1
import net.moesli.scan7.scoring.Card.N12
import net.moesli.scan7.scoring.Card.N2
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.scoring.Card.N7
import net.moesli.scan7.scoring.Card.N8
import net.moesli.scan7.scoring.Card.SECOND_CHANCE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Edge cases across the rules: negative leaders, departed players in a tie, undo windows, target questions. */
@ReleaseTest
@RunWith(AndroidJUnit4::class)
class EdgeCaseScenarios : ScenarioTest() {
    private val negative = BrutalOptions(negativePoints = true)

    @Test
    @KnownBug("F-4", "TalkBack reads negative numbers with a hyphen")
    fun brutal_negativeRound_cardSaysItWithTheMinusSign() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = negative)
        type("Anna", N3, MINUS_10)
        // TalkBack reads the round like the screen shows it: "scored −7 this round" (ui/text/Numbers.kt).
        waitFor(cardContaining("Anna, ", "scored ${fmt(-7)} this round"))
    }

    @Test
    @KnownBug("F-3", "nobody leads while every total is ≤ 0")
    fun brutal_allNegative_theHighestStillLeads() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = negative)
        type("Anna", N3, MINUS_10)
        type("Ben", N2, MINUS_4)
        // Anna −7, Ben −2: Ben has the most points (the header shows the current leader).
        expectTotals("Anna" to -7, "Ben" to -2)
        expectLeaders("Ben")
    }

    @Test
    fun brutal_endGame_allNegative_theHighestWins() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = negative)
        type("Anna", N3, MINUS_10)
        type("Ben", N2, MINUS_4)
        endGame()
        expectGameOver("Ben", points = -2)
    }

    @Test
    @KnownBug("GQ-1", "spec question: End game at 0 : 0 is a shared win in the app")
    fun endGame_nobodyHasPoints_noWinner() {
        newGame(Game.FLIP7, "Anna", "Ben")
        endGame()
        // Nobody leads at 0 points (APP_FLOW "End game early": the current leader or leaders win).
        waitFor(hasContentDescription(str(R.string.gameover_no_winner)))
    }

    @Test
    fun tieBreak_oneTiedPlayerLeaves_theOtherWins() {
        seed(Game.FLIP7, "Anna", "Ben", "Cleo", open = false)
        seedRounds(mapOf("Anna" to 205, "Ben" to 205, "Cleo" to 20))
        resumeFromHome()
        // Round 2 is the tie-break; Anna leaves. A player who left can't win, and doesn't tie.
        changePlayers(remove = listOf("Anna"))
        type("Ben", net.moesli.scan7.scoring.Card.N0)
        type("Cleo", N1)
        closeRound()
        expectGameOver("Ben", points = 205)
        expectStanding(null, "Anna", 205)
    }

    @Test
    fun bustUndo_isGoneOnceTheNextRoundStarts() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N7)
        bust("Ben")
        nextRound()
        expectRound(2)
        rule.waitForIdle()
        assertTrue(!exists(hasContentDescription(str(R.string.action_undo_bust_player, "Ben"))))
        assertEquals(net.moesli.scan7.game.ResultStatus.BUST, state().result(idOf("Ben"), 1).status)
    }

    @Test
    fun lowerTheTargetExactlyToTheLeader_asks() {
        seed(Game.FLIP7, "Anna", "Ben", open = false)
        seedRounds(mapOf("Anna" to 150, "Ben" to 30))
        resumeFromHome()
        // "to or below the leader's total"
        menuTarget(150, confirmLower = true)
        rule.waitUntil { state().target == 150 }
        type("Anna", N1)
        type("Ben", N1)
        closeRound()
        expectGameOver("Anna", points = 151)
    }

    @Test
    fun lowerTheTarget_whenTheLeaderIsAlreadyOverTheOldOne_noSecondQuestion() {
        seed(Game.FLIP7, "Anna", "Ben", open = false)
        seedRounds(mapOf("Anna" to 190, "Ben" to 30))
        resumeFromHome()
        type("Anna", N12)
        // Anna 202 already reached 200: lowering to 150 doesn't ask (APP_FLOW Confirmations table).
        openMenu()
        setTarget(150, R.string.menu_target_description)
        rule.waitUntil { state().target == 150 }
        assertTrue(!exists(hasText(str(R.string.confirm_lower_target_title, 150))))
        back()
    }

    @Test
    fun secondChanceLeftOut_theDuplicateBusts() {
        newGame(Game.FLIP7, "Anna", "Ben")
        scan("Anna", N7, N3, N7, SECOND_CHANCE, leaveOut = listOf(SECOND_CHANCE))
        expectBust("Anna")
    }

    @Test
    fun rescanADoneRow_replacesIt() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12)
        openSheet("Anna")
        captureCards = listOf(N3, N8)
        tap(hasContentDescription(str(R.string.sheet_rescan_player, "Anna")))
        waitFor(hasContentDescription(str(R.string.review_photo, "Anna")))
        tap(labeled(str(R.string.review_ok)) and hasClickActionMatcher())
        expectTotal("Anna", 11)
    }

    @Test
    fun skyjo_noLeaderBeforeTheFirstRoundCloses() {
        newGame(Game.SKYJO, "Anna", "Ben", ender = net.moesli.scan7.game.EnderPenalty.OFF)
        skyjoTotal("Anna", 30)
        // Lowest wins: an open player's 0 must not lead, nor Anna's 30 alone mid-round.
        rule.waitForIdle()
        assertTrue(!exists(cardContaining("Anna, ", str(R.string.a11y_player_leading))))
        assertTrue(!exists(cardContaining("Ben, ", str(R.string.a11y_player_leading))))
    }
}
