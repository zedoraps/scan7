package net.moesli.scan7.ui.e2e

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import net.moesli.scan7.R
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.TieRule
import net.moesli.scan7.scoring.Card.N1
import net.moesli.scan7.scoring.Card.N10
import net.moesli.scan7.scoring.Card.N12
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.scoring.Card.N5
import net.moesli.scan7.scoring.Card.N9
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Leaving and coming back (APP_FLOW "Home (game history)", persistence): the game survives the app
 * being killed, Resume, the history after a game, Same players, one unfinished game at a time,
 * deleting a game.
 */
@ReleaseTest
@RunWith(AndroidJUnit4::class)
class NavigationScenarios : ScenarioTest() {
    @Test
    fun processDeath_midRound_theRoundComesBack() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12, N10)
        restartApp()
        expectTotal("Anna", 22)
        expectOpen("Ben")
        type("Ben", N5)
        expectTotal("Ben", 5)
    }

    @Test
    fun processDeath_duringManualEntry_keepsTheTypedCards() {
        newGame(Game.FLIP7, "Anna", "Ben")
        openEntry("Anna")
        enterCards(N12, N9)
        restartApp()
        waitFor(manualHeading("Anna"))
        waitFor(hasContentDescription(pts(21)))
        saveEntry("Anna")
        expectTotal("Anna", 21)
    }

    @Test
    fun back_toHome_resumeCardShowsTheLeader_resume() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12, N10)
        back()
        waitFor(labeled(str(R.string.home_resume)))
        waitFor(hasContentDescription(str(R.string.home_leader_one, "Anna", "22"), substring = true))
        clickLabel(str(R.string.home_resume))
        expectTotal("Anna", 22)
    }

    @Test
    fun finishedGame_inTheHistory_withTheWinner() {
        seed(Game.FLIP7, "Anna", "Ben", target = 50, open = false)
        seedRounds(mapOf("Anna" to 40, "Ben" to 30))
        resumeFromHome()
        type("Anna", N12)
        type("Ben", N1)
        closeRound()
        expectGameOver("Anna", points = 52)
        tap(labeled(str(R.string.gameover_home)) and hasClickActionMatcher())
        val row = hasContentDescription(context.resources.getQuantityString(R.plurals.history_won_points, 1, 1, "Anna", plural(R.plurals.points_with, 52, "52")), substring = true)
        waitFor(row)
        // No unfinished game any more.
        assertTrue(!exists(labeled(str(R.string.home_resume))))
        tap(row)
        waitForText(str(R.string.scoreboard_final, context.resources.getQuantityString(R.plurals.rounds, 2, 2), 50))
    }

    @Test
    fun backOnGameOver_goesHome() {
        seed(Game.FLIP7, "Anna", "Ben", target = 50, open = false)
        seedRounds(mapOf("Anna" to 45, "Ben" to 30))
        resumeFromHome()
        type("Anna", N10)
        type("Ben", N1)
        closeRound()
        expectGameOver("Anna", points = 55)
        back()
        waitFor(labeled(str(R.string.action_new_game)))
    }

    @Test
    fun samePlayers_keepsTheGameTieRuleAndTarget() {
        seed(Game.VENGEANCE, "Anna", "Ben", "Cleo", target = 50, onTie = TieRule.SHARED_WIN, open = false)
        seedRounds(mapOf("Anna" to 45, "Ben" to 30, "Cleo" to 10))
        resumeFromHome()
        type("Anna", N10)
        type("Ben", N3)
        type("Cleo", N1)
        closeRound()
        expectGameOver("Anna", points = 55)
        tap(hasContentDescription(str(R.string.gameover_same_players_description)))
        waitForText(str(R.string.newgame_step, 2, 3, str(R.string.newgame_game)))
        waitFor(hasContentDescription(gameTitle(Game.VENGEANCE)) and isSelected())
        waitFor(hasContentDescription(str(R.string.tie_shared_win)) and isSelected())
        clickLabel(str(R.string.action_next))
        startGameButton()
        waitFor(cardStarting("Anna, "))
        waitForRoundScreen()
        val next = io { activeGame.first() }!!.state
        assertEquals(GameKind.VENGEANCE, next.kind)
        assertEquals(TieRule.SHARED_WIN, next.onTie)
        assertEquals(50, next.target)
        assertEquals(listOf("Anna", "Ben", "Cleo").map { idOf(it) }, next.playerIds)
    }

    @Test
    fun aNewGameWhileOneIsUnfinished_asksFirst_theOldOneIsNotFinished() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N9)
        val first = gameId
        back()
        newGame(Game.FLIP7, "Anna", "Ben", confirmStart = true)
        assertTrue(gameId != first)
        back()
        // The old one: "Anna led", "not finished".
        waitFor(hasContentDescription(str(R.string.history_abandoned), substring = true))
        assertTrue(snapshot(first).state.abandoned)
    }

    @Test
    fun deleteAFinishedGame_fromTheHistory() {
        seed(Game.FLIP7, "Anna", "Ben", target = 50, open = false)
        seedRounds(mapOf("Anna" to 60, "Ben" to 30))
        startApp()
        val row = hasContentDescription(context.resources.getQuantityString(R.plurals.history_won, 1, 1, "Anna"), substring = true) and hasClickActionMatcher()
        waitFor(row)
        rule.onNode(row).performTouchInput { longClick() }
        clickLabel(str(R.string.home_game_delete))
        confirmDialog(str(R.string.confirm_delete_game_action))
        waitGone(row)
        assertTrue(io { pastGames.first() }.isEmpty())
        assertEquals(2, io { players.first() }.size)
    }

    @Test
    fun aFreshNewGame_startsWithTheLastGamesPlayersTicked() {
        newGame(Game.FLIP7, "Anna", "Ben")
        ensurePlayers(listOf("Cleo"))
        endGame()
        tap(labeled(str(R.string.gameover_home)) and hasClickActionMatcher())
        clickLabel(str(R.string.action_new_game))
        waitFor(playerRow("Anna") and androidx.compose.ui.test.isOn())
        waitFor(playerRow("Ben") and androidx.compose.ui.test.isOn())
        waitFor(playerRow("Cleo") and !androidx.compose.ui.test.isOn())
    }

    @Test
    fun samePlayersTickedInAnotherOrder_getTheEarlierGamesSeats() {
        newGame(Game.FLIP7, "Anna", "Ben", "Cleo")
        endGame()
        tap(labeled(str(R.string.gameover_home)) and hasClickActionMatcher())
        // APP_FLOW New game 3: "If the same players played an earlier game, that game's order and spots apply."
        newGame(Game.FLIP7, "Cleo", "Ben", "Anna")
        assertEquals(listOf("Anna", "Ben", "Cleo").map { idOf(it) }, state().playerIds)
    }

    @Test
    fun endedEarly_saysSoInTheHistory() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12)
        endGame()
        expectGameOver("Anna", points = 12)
        tap(labeled(str(R.string.gameover_home)) and hasClickActionMatcher())
        waitFor(hasContentDescription(str(R.string.history_ended_early), substring = true))
    }

    @Test
    fun abandonedGame_scoreboardIsReadOnly() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12)
        type("Ben", N3)
        closeRound()
        expectRound(2)
        back()
        newGame(Game.FLIP7, "Anna", "Ben", confirmStart = true)
        back()
        val row = hasContentDescription(str(R.string.history_abandoned), substring = true) and hasClickActionMatcher()
        tap(row)
        waitForText(str(R.string.scoreboard_abandoned, context.resources.getQuantityString(R.plurals.rounds, 1, 1), 200))
        // "Abandoned ones are read-only": the cells don't open an edit.
        rule.waitForIdle()
        assertTrue(!exists(hasContentDescription(str(R.string.scoreboard_cell_points, 1, "Anna", pts(12))) and hasClickActionMatcher()))
    }

    @Test
    fun roundMenuHome_thenResume_sameRound() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12)
        type("Ben", N3)
        closeRound()
        expectRound(2)
        openMenu()
        tap(labeled(str(R.string.action_home)) and hasClickActionMatcher())
        waitFor(labeled(str(R.string.home_resume)))
        clickLabel(str(R.string.home_resume))
        expectRound(2)
        expectTotals("Anna" to 12, "Ben" to 3)
    }

    @Test
    fun scoreboard_backReturnsToTheRound() {
        newGame(Game.FLIP7, "Anna", "Ben")
        type("Anna", N12)
        openScoreboard()
        waitFor(hasText(str(R.string.scoreboard_running, 1, 200)))
        back()
        expectTotal("Anna", 12)
    }
}
