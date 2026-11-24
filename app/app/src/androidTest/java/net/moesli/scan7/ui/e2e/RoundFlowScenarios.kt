package net.moesli.scan7.ui.e2e

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import net.moesli.scan7.R
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.scoring.Card.N1
import net.moesli.scan7.scoring.Card.N10
import net.moesli.scan7.scoring.Card.N12
import net.moesli.scan7.scoring.Card.N2
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.scoring.Card.N4
import net.moesli.scan7.scoring.Card.N5
import net.moesli.scan7.scoring.Card.N7
import net.moesli.scan7.scoring.Card.N8
import net.moesli.scan7.scoring.Card.N9
import net.moesli.scan7.ui.flow.TIMEOUT_MS
import net.moesli.scan7.ui.nav.EntryMode
import net.moesli.scan7.ui.round.AUTO_NEXT_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The round screen's flow (APP_FLOW "Round screen", "Close round", "Start next round
 * automatically"): Scan next in seating order, bust + Undo, Reset last entry, Fix, Entry: Type,
 * editing closed rounds from the scoreboard, and the automatic next round.
 */
@ReleaseTest
@RunWith(AndroidJUnit4::class)
class RoundFlowScenarios : ScenarioTest() {
    @Test
    fun scanNext_isTheNextOpenSeatAfterTheOneScoredLast() {
        newGame(Game.FLIP7, "Anna", "Ben", "Cleo", "Dan")
        expectNextUp("Anna")
        type("Cleo", N5)
        // After Cleo comes Dan.
        expectNextUp("Dan")
        scanNext("Dan", N7, N8)
        // Wraps around: Anna.
        expectNextUp("Anna")
        scanNext("Anna", N3)
        expectNextUp("Ben")
        expectTotals("Anna" to 3, "Cleo" to 5, "Dan" to 15)
    }

    @Test
    fun scanNext_skipsBustedPlayers() {
        newGame(Game.FLIP7, "Anna", "Ben", "Cleo")
        bust("Ben")
        type("Anna", N4)
        // Ben is done (bust): after Anna, Cleo.
        expectNextUp("Cleo")
    }

    @Test
    fun bust_undo_reopensThePlayer() {
        newGame(Game.FLIP7, "Anna", "Ben")
        bust("Ben")
        expectBust("Ben")
        undoBust("Ben")
        expectOpen("Ben")
        assertEquals(ResultStatus.OPEN, state().result(idOf("Ben")).status)
    }

    @Test
    fun resetLastEntry_backToOpen_totalDropsBack() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12, N10)
        type("Ben", N1)
        closeRound()
        expectRound(2)
        type("Anna", N8)
        expectTotal("Anna", 30)
        resetEntry("Anna")
        expectOpen("Anna")
        expectTotal("Anna", 22)
    }

    @Test
    fun resetABust_backToOpen() {
        newGame(Game.FLIP7, "Anna", "Ben")
        scan("Anna", N5, N5)
        expectBust("Anna")
        resetEntry("Anna")
        expectOpen("Anna")
    }

    @Test
    fun review_fixABust_removeTheDuplicate_scores() {
        newGame(Game.FLIP7, "Anna", "Ben")
        openReview("Anna", N7, N4, N7)
        tap(labeled(str(R.string.review_fix)) and hasClickActionMatcher())
        waitFor(manualHeading("Anna"))
        // The duplicate 7 shows ×2; one tap removes one copy.
        tap(hasContentDescription("7") and isToggleable())
        saveEntry("Anna")
        expectScored("Anna", 11)
    }

    @Test
    fun manualEntry_cancel_savesNothing() {
        newGame(Game.FLIP7, "Anna", "Ben")
        openEntry("Anna")
        enterCards(N12, N9)
        tap(labeled(str(R.string.action_cancel)) and hasClickActionMatcher())
        waitGone(manualHeading("Anna"))
        expectOpen("Anna")
        expectTotal("Anna", 0)
    }

    @Test
    fun manualEntry_back_savesNothing() {
        newGame(Game.FLIP7, "Anna", "Ben")
        openEntry("Anna")
        enterCards(N12, N9)
        back()
        waitGone(manualHeading("Anna"))
        expectOpen("Anna")
    }

    @Test
    fun entryType_scanButtonsOpenTheManualEntry() {
        newGame(Game.FLIP7, "Anna", "Ben")
        entryMode(EntryMode.TYPE)
        tap(hasContentDescription(str(R.string.action_enter_next_player, "Anna")))
        waitFor(manualHeading("Anna"))
        enterCards(N9, N3)
        saveEntry("Anna")
        expectTotal("Anna", 12)
        tap(hasContentDescription(str(R.string.action_enter_player, "Ben")))
        waitFor(manualHeading("Ben"))
    }

    @Test
    fun editAClosedRound_fromTheScoreboard_recomputesTheTotal() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12, N10)
        type("Ben", N3)
        closeRound()
        expectRound(2)
        openScoreboard()
        editCell(1, "Anna", points = 22)
        enterCards(N12, N5)
        saveEntry("Anna")
        // 22 → 10 + 5
        expectCell(1, "Anna", 15)
        expectScoreboardTotal("Anna", 15)
        back()
        expectTotal("Anna", 15)
    }

    @Test
    fun editAClosedRound_overTheTarget_gameEndsOnlyWhenTheRunningRoundCloses() {
        seed(Game.FLIP7, "Anna", "Ben", target = 50, open = false)
        seedRounds(mapOf("Anna" to 40, "Ben" to 10))
        resumeFromHome()
        openScoreboard()
        editCell(1, "Anna", points = 40)
        enterCards(N12, N10, N9, N8, N5)
        saveEntry("Anna")
        expectCell(1, "Anna", 44)
        back()
        // 44 < 50 still; add 7 in round 2 → 51, Ben open: no end mid-round.
        type("Anna", N7)
        expectTotal("Anna", 51)
        expectRound(2)
        type("Ben", N1)
        closeRound()
        expectGameOver("Anna", points = 51)
    }

    @Test
    fun finishedGame_editBelowTheTarget_isNoLongerOver() {
        seed(Game.FLIP7, "Anna", "Ben", target = 50, open = false)
        seedRounds(mapOf("Anna" to 30, "Ben" to 10))
        resumeFromHome()
        type("Anna", N12, N10)
        type("Ben", N1)
        closeRound()
        expectGameOver("Anna", points = 52)
        // Game over → Scoreboard → edit Anna's round 2 down to 12: 42 < 50.
        tap(labeled(str(R.string.action_scoreboard)) and hasClickActionMatcher())
        editCell(2, "Anna", points = 22)
        enterCards(N10)
        saveEntry("Anna")
        expectScoreboardTotal("Anna", 42)
        rule.waitUntil(TIMEOUT_MS) { !state().isOver }
        // Back: no Game over any more, the game plays on in round 3.
        back()
        // The stored game starts round 3 …
        rule.waitUntil(TIMEOUT_MS) { state().rounds.size == 3 }
        // … and the screen shows it.
        expectGameGoesOn(3)
        expectTotal("Anna", 42)
    }

    @Test
    fun finishedGame_editChangesTheWinner() {
        seed(Game.FLIP7, "Anna", "Ben", target = 50, open = false)
        seedRounds(mapOf("Anna" to 30, "Ben" to 40))
        resumeFromHome()
        type("Anna", N12, N10)
        type("Ben", N10)
        closeRound()
        // Anna 52, Ben 50
        expectGameOver("Anna", points = 52)
        tap(labeled(str(R.string.action_scoreboard)) and hasClickActionMatcher())
        editCell(2, "Anna", points = 22)
        enterCards(N12)
        saveEntry("Anna")
        // Anna 40, Ben 50: Ben reached the target and wins.
        expectScoreboardTotal("Anna", 40)
        rule.waitUntil(TIMEOUT_MS) { state().winners == listOf(idOf("Ben")) }
        back()
        expectGameOver("Ben", points = 50)
    }

    // ---- Start next round automatically ---------------------------------------------------------

    @Test
    fun autoNext_onByDefault_countsDownThenStartsTheNextRound() {
        autoNextOff = false
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N5)
        type("Ben", N3)
        waitFor(countdown)
        expectRound(1)
        waitFor(hasContentDescription(str(R.string.round_number, 2)), timeoutMs = AUTO_NEXT_MS + TIMEOUT_MS)
        assertEquals(2, state().currentRound.number)
    }

    @Test
    fun autoNext_tapTheRing_stopsIt_nextRoundStillWorks() {
        autoNextOff = false
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N5)
        type("Ben", N3)
        tap(countdown)
        waitGone(countdown)
        staysAbsent(hasContentDescription(str(R.string.round_number, 2)), AUTO_NEXT_MS + 1_000)
        nextRound()
        expectRound(2)
    }

    @Test
    fun autoNext_notWhenClosingEndsTheGame() {
        autoNextOff = false
        seed(Game.FLIP7, "Anna", "Ben", target = 50, open = false)
        seedRounds(mapOf("Anna" to 45, "Ben" to 0))
        resumeFromHome()
        type("Anna", N9)
        type("Ben", N1)
        waitFor(hasText(str(R.string.round_next)))
        staysAbsent(countdown, AUTO_NEXT_MS + 1_000)
        assertTrue(!state().currentRound.isClosed)
    }

    @Test
    fun autoNext_runsOnATieAtTheTarget() {
        autoNextOff = false
        seed(Game.FLIP7, "Anna", "Ben", open = false)
        seedRounds(mapOf("Anna" to 190, "Ben" to 195))
        resumeFromHome()
        type("Anna", N10)
        type("Ben", N5)
        // 200 : 200 → one more round: closing doesn't end the game, so the countdown runs.
        waitFor(countdown)
        waitFor(hasContentDescription(str(R.string.round_number, 3)), timeoutMs = AUTO_NEXT_MS + TIMEOUT_MS)
        waitForText(str(R.string.round_tie_message, names(listOf("Anna", "Ben")), 200))
    }

    @Test
    fun autoNext_waitsForTheBustUndo_undoKeepsTheRound() {
        autoNextOff = false
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N5)
        bust("Ben")
        // The bust toast with Undo (4 s) is up: the round must not move on under it. The 8 s countdown
        // couldn't end in this time, so it must not even start.
        staysAbsent(hasContentDescription(str(R.string.round_number, 2)) or countdown, 2_500)
        undoBust("Ben")
        expectOpen("Ben")
        staysAbsent(countdown, AUTO_NEXT_MS + 1_000)
        assertEquals(1, state().currentRound.number)
    }

    @Test
    fun autoNext_waitsWhileASheetIsOpen() {
        autoNextOff = false
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N5)
        type("Ben", N3)
        openSheet("Anna")
        staysAbsent(hasContentDescription(str(R.string.round_number, 2)), AUTO_NEXT_MS + 2_000)
        assertEquals(1, state().currentRound.number)
        back()
        waitFor(hasContentDescription(str(R.string.round_number, 2)), timeoutMs = AUTO_NEXT_MS + TIMEOUT_MS)
    }

    @Test
    fun autoNext_switchedOffInTheMenu() {
        autoNextOff = false
        newGame(Game.FLIP7, "Anna", "Ben")
        openMenu()
        tap(hasText(str(R.string.menu_auto_next)) and isToggleable())
        back()
        rule.waitUntil(TIMEOUT_MS) { io { setting(net.moesli.scan7.ui.round.AUTO_NEXT_SETTING_KEY).first() } == "false" }
        type("Anna", N5)
        type("Ben", N3)
        waitFor(hasText(str(R.string.round_next)))
        staysAbsent(countdown, 2_000)
    }

    @Test
    fun scanNextOrder_followsARearrangedList() {
        newGame(Game.FLIP7, "Anna", "Ben", "Cleo")
        listView()
        // Swap Anna and Ben: order Ben, Anna, Cleo.
        moveDown("Anna")
        rule.waitUntil(TIMEOUT_MS) { state().playerIds == listOf(idOf("Ben"), idOf("Anna"), idOf("Cleo")) }
        expectNextUp("Ben")
        type("Ben", N2)
        expectNextUp("Anna")
    }
}
