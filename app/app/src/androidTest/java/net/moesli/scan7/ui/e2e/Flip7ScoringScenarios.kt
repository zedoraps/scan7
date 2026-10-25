package net.moesli.scan7.ui.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.scoring.Card.FLIP_THREE
import net.moesli.scan7.scoring.Card.FREEZE
import net.moesli.scan7.scoring.Card.N0
import net.moesli.scan7.scoring.Card.N1
import net.moesli.scan7.scoring.Card.N2
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.scoring.Card.N4
import net.moesli.scan7.scoring.Card.N5
import net.moesli.scan7.scoring.Card.N6
import net.moesli.scan7.scoring.Card.N7
import net.moesli.scan7.scoring.Card.N8
import net.moesli.scan7.scoring.Card.N9
import net.moesli.scan7.scoring.Card.N10
import net.moesli.scan7.scoring.Card.N11
import net.moesli.scan7.scoring.Card.N12
import net.moesli.scan7.scoring.Card.PLUS_10
import net.moesli.scan7.scoring.Card.PLUS_2
import net.moesli.scan7.scoring.Card.PLUS_4
import net.moesli.scan7.scoring.Card.PLUS_6
import net.moesli.scan7.scoring.Card.PLUS_8
import net.moesli.scan7.scoring.Card.SECOND_CHANCE
import net.moesli.scan7.scoring.Card.TIMES_2
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performClick
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Flip 7 scoring by the rule book: number cards add up; ×2 doubles the number cards only (not the
 * + cards, not the bonus); + cards add; 7 different number cards = Flip 7, +15; a duplicate number
 * busts (0 points) unless a Second Chance covers it; Freeze / Flip Three score nothing.
 */
@ReleaseTest
@RunWith(AndroidJUnit4::class)
class Flip7ScoringScenarios : ScenarioTest() {
    @Test
    fun typedNumbersAndPlus_addUp() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N3, N7, N12, PLUS_4)
        // 3 + 7 + 12 + 4
        expectTotal("Anna", 26)
        expectScored("Anna", 26)
        expectOpen("Ben")
        expectProgress(1, 2, 200)
    }

    @Test
    fun timesTwo_doublesNumbersOnly_notThePlusCards() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N5, N9, TIMES_2, PLUS_2)
        // (5 + 9) × 2 + 2
        expectTotal("Anna", 30)
    }

    @Test
    fun timesTwo_withPlusCardsOnly_isZeroPlusThem() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", TIMES_2, PLUS_10, PLUS_6)
        // no numbers: 0 × 2 + 10 + 6
        expectTotal("Anna", 16)
    }

    @Test
    fun allPlusCards_count() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N1, PLUS_2, PLUS_4, PLUS_6, PLUS_8, PLUS_10)
        // 1 + 2 + 4 + 6 + 8 + 10
        expectTotal("Anna", 31)
    }

    @Test
    fun flip7_sevenDifferentNumbers_bonus15() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N0, N1, N2, N3, N4, N5, N6)
        // 0+1+2+3+4+5+6 = 21, + 15 Flip 7 (the 0 counts as a number card)
        expectTotal("Anna", 36)
    }

    @Test
    fun flip7_withTimesTwoAndPlus_bonusNotDoubled() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N6, N7, N8, N9, N10, N11, N12, TIMES_2, PLUS_10)
        // (6+7+8+9+10+11+12 = 63) × 2 = 126, + 10, + 15 bonus (not doubled)
        expectTotal("Anna", 151)
    }

    @Test
    fun sixNumbers_noBonus() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N7, N8, N9, N10, N11, N12)
        // 57, six different numbers: no Flip 7
        expectTotal("Anna", 57)
    }

    @Test
    fun manualEntry_atMostSevenNumbers() {
        newGame(Game.FLIP7, "Anna", "Ben")
        openEntry("Anna")
        enterCards(N1, N2, N3, N4, N5, N6, N7)
        // The 8th number is disabled ("7 number cards – the maximum"): tapping it changes nothing.
        waitForText(str(net.moesli.scan7.R.string.manual_limit_reached, 7))
        rule.onNode(androidx.compose.ui.test.hasContentDescription("8") and androidx.compose.ui.test.isToggleable())
            .assertIsNotEnabled()
        saveEntry("Anna")
        // 1+…+7 = 28 + 15
        expectTotal("Anna", 43)
    }

    @Test
    fun scan_numbersTimesTwoPlus() {
        newGame(Game.FLIP7, "Anna", "Ben")
        scan("Anna", N5, N9, TIMES_2, PLUS_2, expectPoints = 30)
        expectTotal("Anna", 30)
    }

    @Test
    fun scan_duplicateNumber_bustsWithZero() {
        newGame(Game.FLIP7, "Anna", "Ben")
        scan("Anna", N7, N4, N7, PLUS_10)
        expectBust("Anna")
        expectTotal("Anna", 0)
    }

    @Test
    fun scan_secondChanceCoversTheDuplicate_countsOnce() {
        newGame(Game.FLIP7, "Anna", "Ben")
        scan("Anna", N7, N4, N7, SECOND_CHANCE, expectPoints = 11)
        // The duplicate 7 goes with the Second Chance: 7 + 4
        expectTotal("Anna", 11)
        expectScored("Anna", 11)
    }

    @Test
    fun scan_oneSecondChance_twoDuplicates_stillBust() {
        newGame(Game.FLIP7, "Anna", "Ben")
        scan("Anna", N7, N7, N4, N4, SECOND_CHANCE)
        expectBust("Anna")
        expectTotal("Anna", 0)
    }

    @Test
    fun scan_actionCardsScoreNothing() {
        newGame(Game.FLIP7, "Anna", "Ben")
        scan("Anna", N8, N12, FREEZE, FLIP_THREE, expectPoints = 20)
        expectTotal("Anna", 20)
    }

    @Test
    fun scan_flip7WithSecondChanceDuplicate_stillAFlip7() {
        newGame(Game.FLIP7, "Anna", "Ben")
        // Seven different numbers + a duplicate 3 covered by a Second Chance.
        scan("Anna", N1, N2, N3, N4, N5, N6, N3, SECOND_CHANCE, N7)
        // 1+2+3+4+5+6+7 = 28 + 15
        expectTotal("Anna", 43)
    }

    @Test
    fun scan_leaveOutANeighboursCard_onlyTheRowCounts() {
        newGame(Game.FLIP7, "Anna", "Ben")
        scan("Anna", N3, N7, N12, N10, leaveOut = listOf(N10), expectPoints = 22)
        expectTotal("Anna", 22)
    }

    @Test
    fun scan_moreThanSevenNumbers_cannotBeSaved() {
        newGame(Game.FLIP7, "Anna", "Ben")
        openReview("Anna", N1, N2, N3, N4, N5, N6, N7, N8)
        waitForText(str(net.moesli.scan7.R.string.review_number_limit, 7))
        rule.onNode(labeled(str(net.moesli.scan7.R.string.review_ok)) and hasClickActionMatcher()).assertIsNotEnabled()
        // Leaving one out makes it a valid Flip 7: 1+…+7 = 28 + 15.
        rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("8") and hasClickActionMatcher())[0].performClick()
        waitFor(androidx.compose.ui.test.hasContentDescription(pts(43)))
        tap(labeled(str(net.moesli.scan7.R.string.review_ok)) and hasClickActionMatcher())
        expectTotal("Anna", 43)
    }

    @Test
    fun editAScoredRow_replacesItsPoints() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N3, N7, N12)
        expectTotal("Anna", 22)
        // Edit: take the 12 out, add +8 → 3 + 7 + 8
        openEntry("Anna")
        enterCards(N12, PLUS_8)
        saveEntry("Anna")
        expectTotal("Anna", 18)
    }

    @Test
    fun zeroPointRow_isScoredNotBust() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N0)
        expectScored("Anna", 0)
        expectTotal("Anna", 0)
    }
}
