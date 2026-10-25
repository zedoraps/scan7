package net.moesli.scan7.ui.e2e

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.R
import net.moesli.scan7.scoring.Card.N1
import net.moesli.scan7.scoring.Card.N10
import net.moesli.scan7.scoring.Card.N12
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.scoring.Card.N5
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Adjust total" (APP_FLOW "Adjust total"): a signed edit with an optional note, stored per round,
 * counted in every total; listed in the sheet (✕ + Undo) and in the scoreboard's "±" row; never
 * ends the game mid-round, but counts at the round close.
 */
@ReleaseTest
@RunWith(AndroidJUnit4::class)
class AdjustTotalScenarios : ScenarioTest() {
    @Test
    fun plus10WithNote_countsInTheTotalAndTheScoreboard() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12)
        adjustTotal("Anna", 10, "house rule")
        expectTotal("Anna", 22)
        waitFor(cardContaining("Anna, ${pts(22)}, ", str(R.string.a11y_adjusted_by, str(R.string.adjust_plus, 10))))
        openScoreboard()
        waitFor(hasContentDescription("Anna, " + str(R.string.sheet_adjustments) + ", " + str(R.string.a11y_adjusted_by, str(R.string.adjust_plus, 10))))
        waitFor(hasContentDescription("Ben, " + str(R.string.sheet_adjustments) + ", –"))
        expectScoreboardTotal("Anna", 22)
    }

    @Test
    fun minus50_takesTheTotalBelowZero() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12)
        adjustTotal("Anna", -50, "penalty")
        expectTotal("Anna", -38)
        assertStoredTotals("Anna" to -38)
    }

    @Test
    @KnownBug("F-4", "TalkBack reads negative numbers with a hyphen")
    fun negativeTotal_scoreboardSaysItWithTheMinusSign() {
        newGame(Game.FLIP7, "Anna", "Ben")
        adjustTotal("Anna", -50)
        openScoreboard()
        // Every negative number with the typographic minus (ui/text/Numbers.kt), TalkBack too.
        waitFor(hasContentDescription("Anna, total ${fmt(-50)}", substring = true))
    }

    @Test
    fun removeAnAdjustment_totalGoesBack() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12)
        adjustTotal("Anna", -5, "late")
        expectTotal("Anna", 7)
        removeAdjustment("Anna", -5, "late", round = 1)
        expectTotal("Anna", 12)
    }

    @Test
    fun removeAnAdjustment_undoPutsItBack() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12)
        adjustTotal("Anna", -5, "late")
        removeAdjustment("Anna", -5, "late", round = 1, undo = true)
        expectTotal("Anna", 7)
        assertStoredTotals("Anna" to 7)
    }

    @Test
    fun adjustmentOverTheTarget_midRound_endsOnlyAtTheClose() {
        seed(Game.FLIP7, "Anna", "Ben", target = 50, open = false)
        seedRounds(mapOf("Anna" to 40, "Ben" to 10))
        resumeFromHome()
        adjustTotal("Anna", 15)
        expectTotal("Anna", 55)
        expectGameGoesOn(2)
        expectOpen("Ben")
        closeRound()
        expectGameOver("Anna", points = 55)
    }

    @Test
    fun adjustmentMakesATie_oneMoreRound() {
        seed(Game.FLIP7, "Anna", "Ben", open = false)
        seedRounds(mapOf("Anna" to 195, "Ben" to 190))
        resumeFromHome()
        type("Anna", N10)
        type("Ben", N10)
        // 205 : 200, then +5 for Ben: 205 : 205
        adjustTotal("Ben", 5)
        closeRound()
        expectGameGoesOn(3)
        waitForText(str(R.string.round_tie_message, names(listOf("Anna", "Ben")), 205))
    }

    @Test
    fun scoreboardEditList_removeAndUndo() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12)
        adjustTotal("Anna", 8, "bonus")
        openScoreboard()
        tap(hasContentDescription("Anna, " + str(R.string.sheet_adjustments), substring = true) and hasClickActionMatcher())
        waitForText(str(R.string.scoreboard_adjustments_title, "Anna"))
        tap(hasText(str(R.string.action_remove)) and hasAnyAncestor(isDialog()))
        waitForText(str(R.string.sheet_removed, "+8"))
        expectScoreboardTotal("Anna", 12)
        tap(hasText(str(R.string.action_undo)) and hasAnyAncestor(isDialog()))
        expectScoreboardTotal("Anna", 20)
    }

    @Test
    fun invalidAmounts_cannotBeApplied() {
        newGame(Game.FLIP7, "Anna", "Ben")
        openSheet("Anna")
        tap(hasContentDescription(str(R.string.sheet_adjust_description, "Anna")))
        val field = hasContentDescription(str(R.string.adjust_field_description)) and hasSetTextAction()
        waitFor(field)
        rule.onNode(field).performTextInput("0")
        rule.onNode(hasText(str(R.string.adjust_apply)) and hasClickActionMatcher()).assertIsNotEnabled()
        waitFor(field and androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Error, str(R.string.adjust_error_zero)))
    }

    @Test
    fun adjustmentsListedPerRound_inTheSheet() {
        newGame(Game.FLIP7, "Anna", "Ben")
        adjustTotal("Anna", 3, "r1")
        type("Anna", N1)
        type("Ben", N3)
        closeRound()
        expectRound(2)
        adjustTotal("Anna", -2, "r2")
        // 3 + 1 − 2
        expectTotal("Anna", 2)
        openSheet("Anna")
        waitFor(hasContentDescription(str(R.string.sheet_adjustment_description, listOf(str(R.string.adjust_plus, 3), "r1", str(R.string.adjust_round, 1)).joinToString(", "))))
        waitFor(hasContentDescription(str(R.string.sheet_adjustment_description, listOf(str(R.string.adjust_minus, 2), "r2", str(R.string.adjust_round, 2)).joinToString(", "))))
    }

    @Test
    fun gameOverStandings_includeAdjustments() {
        seed(Game.FLIP7, "Anna", "Ben", target = 50, open = false)
        seedRounds(mapOf("Anna" to 45, "Ben" to 40))
        resumeFromHome()
        adjustTotal("Ben", 20, "found card")
        type("Anna", N5)
        type("Ben", N1)
        closeRound()
        // Anna 50, Ben 61
        expectGameOver("Ben", points = 61)
        waitFor(
            hasContentDescription(
                str(R.string.gameover_standing_description, ordinal(1), "Ben", pts(61)) + ", " +
                    str(R.string.a11y_adjusted_by, str(R.string.adjust_plus, 20)) + str(R.string.gameover_winner),
            ),
        )
        assertEquals(listOf(idOf("Ben")), state().winners)
    }
}
