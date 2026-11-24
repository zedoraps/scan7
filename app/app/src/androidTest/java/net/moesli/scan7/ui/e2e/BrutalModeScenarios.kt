package net.moesli.scan7.ui.e2e

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.R
import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.scoring.Card.DIVIDE_2
import net.moesli.scan7.scoring.Card.MINUS_10
import net.moesli.scan7.scoring.Card.MINUS_4
import net.moesli.scan7.scoring.Card.MINUS_6
import net.moesli.scan7.scoring.Card.MINUS_8
import net.moesli.scan7.scoring.Card.N1
import net.moesli.scan7.scoring.Card.N12
import net.moesli.scan7.scoring.Card.N2
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.scoring.Card.N4
import net.moesli.scan7.scoring.Card.N5
import net.moesli.scan7.scoring.Card.N6
import net.moesli.scan7.scoring.Card.N7
import net.moesli.scan7.scoring.Card.N9
import net.moesli.scan7.scoring.Card.THE_ZERO
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * With a Vengeance, Brutal mode (docs/dev/APP_FLOW.md "Brutal mode"): 1. negative points (no floor,
 * totals may go negative), 2. minus cards against busted players (a bust scores −its minus cards),
 * 3. a Flip 7 may give another player −15 instead of +15 for oneself.
 */
@ReleaseTest
@RunWith(AndroidJUnit4::class)
class BrutalModeScenarios : ScenarioTest() {
    private val negativeOnly = BrutalOptions(negativePoints = true)
    private val bustMinusOnly = BrutalOptions(bustMinus = true)
    private val stealOnly = BrutalOptions(stealBonus = true)

    @Test
    fun negativePoints_rowGoesBelowZero() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = negativeOnly)
        type("Anna", N3, MINUS_10)
        // 3 − 10, no floor
        expectTotal("Anna", -7)
        assertStoredTotals("Anna" to -7)
    }

    @Test
    fun negativePoints_flip7AddsItsBonusToANegativeRow() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = negativeOnly)
        type("Anna", N1, N2, N3, N4, N5, N6, N7, DIVIDE_2, MINUS_10, MINUS_8, MINUS_6)
        // 28 ÷ 2 = 14, − 24 = −10, + 15
        expectTotal("Anna", 5)
    }

    @Test
    fun negativePoints_theZeroKeepsTheMinusCards() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = negativeOnly)
        type("Anna", N12, THE_ZERO, MINUS_4)
        // The Zero makes the cards 0, the minus cards still count: 0 − 4
        expectTotal("Anna", -4)
    }

    @Test
    fun negativePoints_totalGoesNegativeOverRounds() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = negativeOnly)
        type("Anna", N2, MINUS_8)
        type("Ben", N5)
        closeRound()
        expectRound(2)
        type("Anna", N1, MINUS_4)
        // −6 + −3
        expectTotal("Anna", -9)
    }

    @Test
    fun withoutNegativePoints_floorStays() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = bustMinusOnly)
        type("Anna", N3, MINUS_10)
        expectScored("Anna", 0)
        expectTotal("Anna", 0)
    }

    @Test
    fun bustMinus_tapBustThenMinusCardsInTheSheet() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = bustMinusOnly)
        bust("Anna")
        openSheet("Anna")
        waitForText(str(R.string.sheet_bust_minus, "Anna").uppercase())
        tap(hasText(fmt(-4)) and isToggleable())
        tap(hasText(fmt(-6)) and isToggleable())
        back()
        // −(4 + 6), still a bust
        expectBustMinus("Anna", 10)
        expectTotal("Anna", -10)
    }

    @Test
    fun bustMinus_scannedBustKeepsItsMinusCards() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = bustMinusOnly)
        scan("Anna", N5, N5, N9, MINUS_4)
        expectBustMinus("Anna", 4)
        expectTotal("Anna", -4)
    }

    @Test
    fun withoutBustMinus_aScannedBustIsZero() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = negativeOnly)
        scan("Anna", N5, N5, N9, MINUS_4)
        expectBust("Anna")
        expectTotal("Anna", 0)
    }

    @Test
    fun stealBonus_keepForMe_plus15() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = stealOnly)
        type("Anna", N1, N2, N3, N4, N5, N6, N7, bonus = Bonus.Keep)
        expectTotal("Anna", 43)
        expectTotal("Ben", 0)
    }

    @Test
    fun stealBonus_giveMinus15ToAnother() {
        newGame(Game.VENGEANCE, "Anna", "Ben", "Cleo", brutal = BRUTAL_ALL)
        type("Anna", N1, N2, N3, N4, N5, N6, N7, bonus = Bonus.GiveTo("Ben"))
        // Anna's row without the +15; Ben −15 in this round, also while still open.
        expectTotal("Anna", 28)
        expectTotal("Ben", -15)
        expectOpen("Ben")
        expectTotal("Cleo", 0)
    }

    @Test
    fun stealBonus_scoreboardAndSheetSayWhere15WentTo() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = BRUTAL_ALL)
        type("Anna", N1, N2, N3, N4, N5, N6, N7, bonus = Bonus.GiveTo("Ben"))
        type("Ben", N9)
        // Ben: 9 − 15
        expectTotal("Ben", -6)
        openSheet("Ben")
        waitForText(str(R.string.sheet_bonus_from, fmt(-15), "Anna"))
        back()
        closeRound()
        expectRound(2)
        openScoreboard()
        waitFor(
            androidx.compose.ui.test.hasContentDescription(
                str(R.string.scoreboard_cell_points, 1, "Ben", pts(-6)) + ", " + str(R.string.scoreboard_cell_bonus_hit, fmt(-15)),
            ),
        )
        expectCell(1, "Anna", 28)
        waitForText(str(R.string.scoreboard_bonus_legend))
    }

    @Test
    fun stealBonus_withoutNegativePoints_theTargetStopsAt0() {
        // GQ-2 (decided 2026-10-26): without "Allow negative points" the −15 can't take a total below 0.
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = stealOnly)
        type("Ben", N9)
        type("Anna", N1, N2, N3, N4, N5, N6, N7, bonus = Bonus.GiveTo("Ben"))
        // Ben: 9 − 15 would be −6, the total stops at 0; Anna's row without the +15 = 28.
        expectTotal("Ben", 0)
        expectTotal("Anna", 28)
        assertStoredTotals("Anna" to 28, "Ben" to 0)
        // The choice itself is kept as made (−15 for Ben), the scoreboard still marks it.
        assertEquals(idOf("Ben"), state().result(idOf("Anna")).bonusTarget)
        openScoreboard()
        waitFor(
            androidx.compose.ui.test.hasContentDescription(
                str(R.string.scoreboard_cell_points, 1, "Ben", pts(0)) + ", " + str(R.string.scoreboard_cell_bonus_hit, fmt(-15)),
            ),
        )
        expectScoreboardTotal("Ben", 0)
    }

    @Test
    fun stealBonus_targetLeaves_theFlip7TakesItsBonusBack() {
        newGame(Game.VENGEANCE, "Anna", "Ben", "Cleo", brutal = BRUTAL_ALL)
        type("Anna", N1, N2, N3, N4, N5, N6, N7, bonus = Bonus.GiveTo("Ben"))
        expectTotal("Anna", 28)
        changePlayers(remove = listOf("Ben"))
        expectTotal("Anna", 43)
    }

    @Test
    fun stealBonus_resetTheFlip7_targetGetsTheMinus15Back() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = BRUTAL_ALL)
        type("Anna", N1, N2, N3, N4, N5, N6, N7, bonus = Bonus.GiveTo("Ben"))
        expectTotal("Ben", -15)
        resetEntry("Anna")
        expectOpen("Anna")
        expectTotal("Ben", 0)
    }

    @Test
    fun stealBonus_editToANonFlip7_takesTheMinus15Back() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = BRUTAL_ALL)
        type("Anna", N1, N2, N3, N4, N5, N6, N7, bonus = Bonus.GiveTo("Ben"))
        expectTotal("Ben", -15)
        // Edit: drop the 7 → six numbers, 21
        openEntry("Anna")
        enterCards(N7)
        saveEntry("Anna")
        expectTotal("Anna", 21)
        expectTotal("Ben", 0)
    }

    @Test
    fun stealBonus_editKeepsTheChoicePreselected() {
        newGame(Game.VENGEANCE, "Anna", "Ben", brutal = BRUTAL_ALL)
        type("Anna", N1, N2, N3, N4, N5, N6, N7, bonus = Bonus.GiveTo("Ben"))
        // Edit with a ÷2: the dialog opens with "−15 for Ben" still chosen; Save keeps it.
        openEntry("Anna")
        enterCards(DIVIDE_2)
        tap(labeled(str(R.string.action_save)) and hasClickActionMatcher())
        waitForText(str(R.string.flip7_choice_title, "Anna"))
        waitFor(
            androidx.compose.ui.test.hasContentDescription(str(R.string.flip7_choice_other, "Ben") + ", ", substring = true) and
                androidx.compose.ui.test.isSelected(),
        )
        tap(hasText(str(R.string.action_save)) and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog()))
        // 28 ÷ 2 = 14
        expectTotal("Anna", 14)
        expectTotal("Ben", -15)
    }

    @Test
    fun soloGame_flip7NeverAsksForABonusTarget() {
        soloChallenge("Anna", Game.VENGEANCE, brutal = BRUTAL_ALL)
        type("Anna", N1, N2, N3, N4, N5, N6, N7)
        expectTotal("Anna", 43)
        assertEquals(BrutalOptions(negativePoints = true, bustMinus = true, stealBonus = false), state().brutal)
    }

    @Test
    fun brutalChoice_isKeptBySamePlayers() {
        newGame(Game.VENGEANCE, "Anna", "Ben", target = 50, brutal = negativeOnly)
        type("Anna", N12, N9, N4, N5, N6, N7)
        type("Ben", N1)
        closeRound()
        // Anna 43 < 50: round 2
        type("Anna", N12)
        type("Ben", N2)
        closeRound()
        expectGameOver("Anna", points = 55)
        tap(androidx.compose.ui.test.hasContentDescription(str(R.string.gameover_same_players_description)))
        waitForText(str(R.string.newgame_step, 2, 3, str(R.string.newgame_game)))
        waitFor(hasText(str(R.string.brutal_short_negative)) and isToggleable() and androidx.compose.ui.test.isOn())
        waitFor(hasText(str(R.string.brutal_short_bust_minus)) and isToggleable() and !androidx.compose.ui.test.isOn())
        clickLabel(str(R.string.action_next))
        startGameButton()
        waitFor(cardStarting("Anna, "))
        waitForRoundScreen()
        val next = io { activeGame.first() }!!.state
        assertEquals(negativeOnly, next.brutal)
        assertEquals(50, next.target)
    }
}
