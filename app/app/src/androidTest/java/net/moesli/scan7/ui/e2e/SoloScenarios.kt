package net.moesli.scan7.ui.e2e

import androidx.compose.ui.test.hasContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import net.moesli.scan7.R
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.scoring.Card.N10
import net.moesli.scan7.scoring.Card.N11
import net.moesli.scan7.scoring.Card.N12
import net.moesli.scan7.scoring.Card.N13
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.scoring.Card.N9
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Solo challenge (APP_FLOW "Solo challenge"): "How many rounds do you need to reach 200?" — one
 * player, ends when they reach the target after a round; Game over shows "200 in N rounds" and the
 * best result of this player at the same game and target (finished games only).
 */
@ReleaseTest
@RunWith(AndroidJUnit4::class)
class SoloScenarios : ScenarioTest() {
    /** A finished solo game of [name] reaching [target] in [rounds] rounds (repository shortcut). */
    private fun pastSolo(name: String, target: Int, rounds: Int, kind: GameKind = GameKind.FLIP7) {
        val id = ensurePlayers(listOf(name)).single()
        io {
            val g = startGame(listOf(id), target, kind = kind)
            repeat(rounds) { i -> scorePoints(g, id, if (i == rounds - 1) target else 0); closeRoundAndStartNext(g) }
        }
    }

    private fun soloHeadline(target: Int, rounds: Int) = context.resources.getQuantityString(R.plurals.gameover_solo_reached, rounds, target, rounds)

    private fun expectSoloOver(target: Int, rounds: Int, best: String?) {
        waitFor(hasContentDescription(str(R.string.gameover_solo), substring = true) and hasContentDescription(soloHeadline(target, rounds), substring = true))
        best?.let { waitFor(hasContentDescription(it, substring = true)) }
    }

    /** Two rounds to 50: 33, then 21 → 54. */
    private fun playTwoRoundsTo50() {
        type("Anna", N12, N11, N10)
        closeRound()
        expectRound(2)
        type("Anna", N12, N9)
        closeRound()
    }

    @Test
    fun reachesTheTarget_firstSoloGame() {
        soloChallenge("Anna", target = 50)
        playTwoRoundsTo50()
        expectSoloOver(50, 2, str(R.string.gameover_solo_first, 50))
    }

    @Test
    fun soloStartsStraightOnTheRoundScreen_oneOpenPlayer() {
        soloChallenge("Anna")
        expectOpen("Anna")
        expectProgress(0, 1, 200)
        val s = state()
        assertEquals(1, s.playerIds.size)
        assertEquals(200, s.target)
    }

    @Test
    fun newBest_beatsTheEarlierGame() {
        pastSolo("Anna", 50, rounds = 3)
        soloChallenge("Anna", target = 50)
        playTwoRoundsTo50()
        expectSoloOver(50, 2, str(R.string.gameover_solo_new_best, context.resources.getQuantityString(R.plurals.rounds, 3, 3)))
    }

    @Test
    fun tiesTheBest() {
        pastSolo("Anna", 50, rounds = 2)
        soloChallenge("Anna", target = 50)
        playTwoRoundsTo50()
        expectSoloOver(50, 2, str(R.string.gameover_solo_tied_best, 50))
    }

    @Test
    fun slowerThanTheBest_showsTheBest() {
        pastSolo("Anna", 50, rounds = 1)
        soloChallenge("Anna", target = 50)
        playTwoRoundsTo50()
        expectSoloOver(50, 2, str(R.string.gameover_solo_best, 50, context.resources.getQuantityString(R.plurals.rounds, 1, 1)))
    }

    @Test
    fun bestIsPerTarget() {
        pastSolo("Anna", 200, rounds = 1)
        soloChallenge("Anna", target = 50)
        playTwoRoundsTo50()
        // The 200 game doesn't count for 50.
        expectSoloOver(50, 2, str(R.string.gameover_solo_first, 50))
    }

    @Test
    fun bestIsPerGame() {
        pastSolo("Anna", 50, rounds = 1, kind = GameKind.VENGEANCE)
        soloChallenge("Anna", Game.FLIP7, target = 50)
        playTwoRoundsTo50()
        expectSoloOver(50, 2, str(R.string.gameover_solo_first, 50))
    }

    @Test
    fun aBustRound_countsAsARound() {
        soloChallenge("Anna", target = 50)
        // Round 1: closed while open = BUST.
        closeRound()
        expectRound(2)
        playTwoRoundsTo50AfterOne()
        expectSoloOver(50, 3, null)
    }

    private fun playTwoRoundsTo50AfterOne() {
        type("Anna", N12, N11, N10)
        closeRound()
        expectRound(3)
        type("Anna", N12, N9)
        closeRound()
    }

    @Test
    fun endedEarlyBelowTheTarget_doesNotCountAsBest() {
        soloChallenge("Anna", target = 50)
        type("Anna", N3)
        closeRound()
        expectRound(2)
        endGame()
        waitFor(hasContentDescription(context.resources.getQuantityString(R.plurals.gameover_solo_ended, 2, 2), substring = true))
        // The next solo game to 50 is still the first one that counts.
        tap(hasContentDescription(str(R.string.gameover_same_players_description)))
        waitForText(str(R.string.solo_title))
        clickLabel(str(R.string.seats_start))
        waitFor(cardStarting("Anna, "))
        waitForRoundScreen()
        gameId = io { activeGame.first() }!!.state.id
        playTwoRoundsTo50()
        expectSoloOver(50, 2, str(R.string.gameover_solo_first, 50))
    }

    @Test
    fun samePlayers_opensTheSoloSetupWithTheGameAndTarget() {
        soloChallenge("Anna", Game.VENGEANCE, target = 50)
        type("Anna", N13, N12, N11, N10, N9)
        closeRound()
        waitFor(hasContentDescription(str(R.string.gameover_solo), substring = true))
        tap(hasContentDescription(str(R.string.gameover_same_players_description)))
        waitForText(str(R.string.solo_challenge, 50))
        waitFor(hasContentDescription(gameTitle(Game.VENGEANCE)) and androidx.compose.ui.test.isSelected())
        clickLabel(str(R.string.seats_start))
        waitFor(cardStarting("Anna, "))
        waitForRoundScreen()
        val next = io { activeGame.first() }!!.state
        assertEquals(GameKind.VENGEANCE, next.kind)
        assertEquals(50, next.target)
        assertEquals(1, next.playerIds.size)
    }
}
