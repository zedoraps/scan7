package net.moesli.scan7.ui.e2e

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.R
import net.moesli.scan7.game.isSolo
import net.moesli.scan7.scoring.Card.N1
import net.moesli.scan7.scoring.Card.N12
import net.moesli.scan7.scoring.Card.N2
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.scoring.Card.N5
import net.moesli.scan7.scoring.Card.N9
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Players during a game (APP_FLOW "Players during a game") and the New game player limits: a new
 * player joins the running round open with 0 ("–" before); a player who leaves keeps their past
 * points but no longer counts for the target or the win; a returning player keeps their results;
 * 2–10 players for New game.
 */
@ReleaseTest
@RunWith(AndroidJUnit4::class)
class PlayersScenarios : ScenarioTest() {
    @Test
    fun addAPlayerMidGame_joinsOpenWithZero() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12)
        type("Ben", N5)
        closeRound()
        expectRound(2)
        changePlayers(add = listOf("Dan"))
        expectOpen("Dan")
        expectTotal("Dan", 0)
        expectProgress(0, 3, 200)
        openScoreboard()
        expectCellAbsent(1, "Dan")
        waitFor(hasContentDescription(str(R.string.scoreboard_joined_description, "Dan", 2)))
    }

    @Test
    fun aPlayerWhoLeft_cannotWin_andDoesNotEndTheGame() {
        seed(Game.FLIP7, "Anna", "Ben", "Cleo", target = 100, open = false)
        seedRounds(mapOf("Anna" to 105 - 10, "Ben" to 60, "Cleo" to 20))
        resumeFromHome()
        type("Anna", N12)
        // Anna 107 would end the game, but she leaves before the round closes.
        changePlayers(remove = listOf("Anna"))
        type("Ben", N9)
        type("Cleo", N1)
        closeRound()
        // Ben 69, Cleo 21: nobody seated reached 100.
        expectGameGoesOn(3)
        expectTotals("Ben" to 69, "Cleo" to 21)
    }

    @Test
    fun aPlayerWhoLeft_isListedAsLeftOnGameOver() {
        seed(Game.FLIP7, "Anna", "Ben", "Cleo", target = 100, open = false)
        seedRounds(mapOf("Anna" to 95, "Ben" to 90, "Cleo" to 20))
        resumeFromHome()
        changePlayers(remove = listOf("Anna"))
        type("Ben", N12)
        type("Cleo", N1)
        closeRound()
        expectGameOver("Ben", points = 102)
        expectStanding(null, "Anna", 95)
    }

    @Test
    fun removingAPlayer_dropsTheirResultOfTheRunningRound() {
        seed(Game.FLIP7, "Anna", "Ben", "Cleo", open = false)
        seedRounds(mapOf("Anna" to 30, "Ben" to 20, "Cleo" to 10))
        resumeFromHome()
        type("Cleo", N12)
        expectTotal("Cleo", 22)
        changePlayers(remove = listOf("Cleo"))
        openScoreboard()
        waitFor(hasContentDescription(str(R.string.scoreboard_left_description, "Cleo", 2)))
        // Round 1 stays, round 2's 12 is dropped.
        expectScoreboardTotal("Cleo", 10)
    }

    @Test
    fun aReturningPlayer_keepsTheirOldResults() {
        seed(Game.FLIP7, "Anna", "Ben", "Cleo", open = false)
        seedRounds(mapOf("Anna" to 30, "Ben" to 20, "Cleo" to 10))
        resumeFromHome()
        changePlayers(remove = listOf("Cleo"))
        type("Anna", N1)
        type("Ben", N2)
        closeRound()
        expectRound(3)
        changePlayers(add = listOf("Cleo"))
        expectTotal("Cleo", 10)
        expectOpen("Cleo")
        openScoreboard()
        expectCellAbsent(2, "Cleo")
        expectCell(1, "Cleo", 10)
    }

    @Test
    fun aTwoPlayerGame_keepsAtLeastTwo() {
        newGame(Game.FLIP7, "Anna", "Ben")
        openMenu()
        tap(labeled(str(R.string.menu_players)) and hasClickActionMatcher())
        waitFor(playerRow("Ben"))
        tapRow(playerRow("Ben"))
        confirmDialog(str(R.string.action_remove))
        waitForText(str(R.string.newgame_min_players, 2))
        rule.onNode(labeled(str(R.string.action_done)) and hasClickActionMatcher()).assertIsNotEnabled()
    }

    @Test
    fun newGame_twoToTenPlayers() {
        val eleven = listOf("Anna", "Ben", "Cleo", "Dan", "Eva", "Finn", "Gus", "Hana", "Ivo", "Jule", "Kai")
        ensurePlayers(eleven)
        startApp()
        clickLabel(str(R.string.action_new_game))
        waitFor(playerRow("Anna"))
        tapRow(playerRow("Anna"))
        waitForText(str(R.string.newgame_min_players, 2))
        rule.onNode(labeled(str(R.string.action_next)) and hasClickActionMatcher()).assertIsNotEnabled()
        eleven.drop(1).take(9).forEach { tapRow(playerRow(it)) }
        waitForText(str(R.string.newgame_max_players, 10))
        rule.onNode(playerRow("Kai")).assertIsNotEnabled()
        rule.onNode(labeled(str(R.string.action_next)) and hasClickActionMatcher()).assertIsEnabled()
    }

    @Test
    fun tenPlayers_scoredViaTheSheetOnCompactCards() {
        val ten = arrayOf("Anna", "Ben", "Cleo", "Dan", "Eva", "Finn", "Gus", "Hana", "Ivo", "Jule")
        newGame(Game.FLIP7, *ten)
        ten.forEachIndexed { i, n -> type(n, net.moesli.scan7.scoring.Card.entries[i + 1]) }
        // Everyone scored their seat number (1 … 10).
        ten.forEachIndexed { i, n -> expectTotal(n, i + 1) }
        expectLeaders("Jule")
        closeRound()
        expectRound(2)
        assertEquals(10, state().round(1).results.size)
    }

    @Test
    fun soloGame_menuPlayersCanAddSomeone_itIsNoLongerSolo() {
        soloChallenge("Anna")
        type("Anna", N3)
        changePlayers(add = listOf("Ben"))
        expectOpen("Ben")
        waitFor(hasContentDescription(plural(R.plurals.progress_scored, 1, 1, 2, 200)))
        assertEquals(false, state().isSolo)
        assertEquals(true, exists(hasText(str(R.string.round_next))).not())
    }
}
