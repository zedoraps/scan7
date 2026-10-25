package net.moesli.scan7.game

import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.ui.gameover.toGameOverUi
import net.moesli.scan7.ui.home.toPastGameUi
import net.moesli.scan7.ui.newgame.NEW_GAME_MIN_PLAYERS
import net.moesli.scan7.ui.newgame.gamePlayersMin
import net.moesli.scan7.ui.newgame.pickPlayersHint
import net.moesli.scan7.ui.round.toRoundUiState
import net.moesli.scan7.ui.text.bestLine
import net.moesli.scan7.ui.text.de
import net.moesli.scan7.ui.text.en
import net.moesli.scan7.ui.text.headline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Flip 7's solo challenge: one player plays until they reach the target; the result is the round count. */
class SoloTest {
    private val anna = Player(1, "Anna")
    private val ben = Player(2, "Ben")

    private fun solo(kind: GameKind = GameKind.FLIP7, target: Int = 200, id: Long = 1, player: Player = anna) =
        GameState.newGame(listOf(player), target = target, kind = kind, id = id)

    /** Plays rounds of [points] each (`null` = a one-tap bust) and closes them; the game ends by itself at the target. */
    private fun GameState.play(vararg points: Int?, now: Long = 10): GameState {
        var s = this
        val p = playerIds.single()
        for (pts in points) {
            s = if (pts == null) s.bust(p, now) else s.scorePoints(p, pts, now)
            s = s.closeAndStartNext(now)
        }
        return s
    }

    /** A finished solo game of [rounds] rounds (a bust first, then enough points) at [finishedAt]. */
    private fun finished(rounds: Int, finishedAt: Long, id: Long, target: Int = 200, kind: GameKind = GameKind.FLIP7, player: Player = anna): GameState {
        val per = (target + rounds - 2) / (rounds - 1)
        return solo(kind, target, id, player).play(null, *Array(rounds - 1) { per }, now = finishedAt)
    }

    @Test
    fun onePlayerGame_flowsThroughRounds_andEndsAtTheTarget() {
        var g = solo()
        assertTrue(g.isSolo)
        assertEquals(listOf(1L), g.playerIds)
        // Scan next: the only player, then nobody (back to the round screen).
        assertEquals(1L, g.nextOpenPlayer())
        g = g.scorePoints(1, 60, now = 1)
        assertNull(g.nextOpenPlayer())
        assertNull(g.nextOpenPlayer(after = 1))
        assertTrue(g.isRoundComplete)
        assertFalse(g.closingEndsGame())
        g = g.closeAndStartNext(2)
        assertEquals(2, g.currentRound.number)
        // A bust (one tap and by closing with the player open) just scores 0.
        g = g.bust(1, now = 3).closeAndStartNext(4)
        g = g.closeAndStartNext(5) // closed while open: bust by closing
        assertEquals(ResultStatus.BUST, g.result(1, 3).status)
        assertEquals(60, g.total(1))
        assertFalse(g.isOver)
        // Leader of a solo game = the player once they have points; never a tie.
        assertEquals(listOf(1L), g.leaders)
        assertFalse(g.isTieBreak)
        g = g.play(70, 80, now = 9)
        assertTrue(g.isOver)
        assertEquals(9L, g.finishedAt)
        assertEquals(5, g.rounds.size)
        assertEquals(listOf(1L), g.winners)
        assertTrue(g.hasSoloResult)
    }

    @Test
    fun minPlayers_soloForFlip7AndVengeance_notSkyjo() {
        assertEquals(1, GameKind.FLIP7.rules.minPlayers)
        assertEquals(1, GameKind.VENGEANCE.rules.minPlayers)
        assertEquals(2, GameKind.SKYJO.rules.minPlayers)
        // Mid-game "Players": a Flip 7 game can go down to one player, Skyjo not.
        val two = GameState.newGame(listOf(anna, ben))
        assertEquals(listOf(1L), two.withLineup(two.seats.take(1), now = 1).playerIds)
        val skyjo = GameState.newGame(listOf(anna, ben), kind = GameKind.SKYJO, target = 100)
        assertThrows(IllegalArgumentException::class.java) { skyjo.withLineup(skyjo.seats.take(1), now = 1) }
        // A game that had a second player isn't solo, even after they left.
        val left = two.scorePoints(1, 10, 1).scorePoints(2, 10, 1).closeAndStartNext(2).let { it.withLineup(it.seats.take(1), now = 3) }
        assertFalse(left.isSolo)
    }

    @Test
    fun soloSeat_isAtTheBottom() {
        assertEquals(listOf(TablePosition(0.5f, 1f)), defaultPositions(1))
        assertEquals(TablePosition(0.5f, 1f), solo().seats.single().position)
    }

    @Test
    fun soloResult_bestOfEarlierGames_sameKindTargetAndPlayerOnly() {
        val past = listOf(
            finished(rounds = 9, finishedAt = 100, id = 2),
            finished(rounds = 8, finishedAt = 200, id = 3),
            // Not counted: another target, another game, another player, a game with two players,
            // an abandoned solo game, a solo game ended early below the target, and a later game.
            finished(rounds = 4, finishedAt = 210, id = 4, target = 100),
            finished(rounds = 4, finishedAt = 220, id = 5, kind = GameKind.VENGEANCE),
            finished(rounds = 4, finishedAt = 230, id = 6, player = ben),
            GameState.newGame(listOf(anna, ben), id = 7).scorePoints(1, 250, 1).scorePoints(2, 0, 1).closeAndStartNext(240),
            solo(id = 8).scorePoints(1, 50, 1).abandon(250),
            solo(id = 9).play(50, now = 1).endGame(260),
            finished(rounds = 3, finishedAt = 900, id = 10),
        )
        assertTrue(past[0].hasSoloResult)
        assertFalse(past[7].hasSoloResult) // ended early at 50
        val game = finished(rounds = 7, finishedAt = 300, id = 1)
        val result = soloResult(game, past + game)!!
        assertEquals(7, result.rounds)
        assertTrue(result.reached)
        assertEquals(8, result.previousBest)
        assertTrue(result.isNewBest)
        assertEquals(7, result.best)
        assertEquals("200 in 7 rounds", result.headline().en)
        assertEquals("200 in 7 Runden", result.headline().de)
        assertEquals("New best! Before: 8 rounds", result.bestLine()!!.en)
        assertEquals("Neuer Bestwert! Vorher: 8 Runden", result.bestLine()!!.de)
    }

    @Test
    fun soloResult_firstTiedAndWorse() {
        val first = soloResult(finished(5, 100, id = 1), emptyList())!!
        assertNull(first.previousBest)
        assertTrue(first.isNewBest)
        assertEquals("Your first solo game to 200", first.bestLine()!!.en)

        val past = listOf(finished(5, 100, id = 1))
        val tied = soloResult(finished(5, 200, id = 2), past)!!
        assertFalse(tied.isNewBest)
        assertTrue(tied.tiesBest)
        assertEquals("Ties your best to 200", tied.bestLine()!!.en)

        val worse = soloResult(finished(6, 200, id = 2), past)!!
        assertFalse(worse.isNewBest)
        assertEquals(5, worse.best)
        assertEquals("Your best to 200: 5 rounds", worse.bestLine()!!.en)
        assertEquals("Dein Bestwert bis 200: 5 Runden", worse.bestLine()!!.de)

        // Ended early below the target: no result, but the best so far is still shown.
        val early = soloResult(solo(id = 3).play(50, 40, now = 300).endGame(300), past)!!
        assertFalse(early.reached)
        assertFalse(early.isNewBest)
        assertEquals("Ended after 3 rounds", early.headline().en)
        assertEquals("Your best to 200: 5 rounds", early.bestLine()!!.en)
        assertNull(soloResult(solo(id = 4).play(50, now = 300).endGame(300), emptyList())!!.bestLine())

        // Not a solo game / not over: none.
        assertNull(soloResult(solo(), emptyList()))
        assertNull(soloResult(GameState.newGame(listOf(anna, ben)), emptyList()))
    }

    @Test
    fun gameOverAndHistory_showTheSoloResult() {
        val game = finished(rounds = 7, finishedAt = 300, id = 1)
        val snap = GameSnapshot(game, mapOf(1L to anna), null)
        val result = soloResult(game, emptyList())
        val ui = snap.toGameOverUi(result)
        assertEquals("200 in 7 rounds", ui.headline.en)
        assertEquals(listOf("Anna"), ui.winners.map { it.player.name })

        val past = game.toPastGameUi(mapOf(1L to anna))
        assertEquals("Anna: 200 in 7 rounds", past.headline.en)
        assertEquals("Anna: 200 in 7 Runden", past.headline.de)
        assertEquals("Solo · 7 rounds", past.detail.en)
        // Ended early below the target: the usual "won" line, still marked solo.
        val early = solo(id = 2).play(50, now = 1).endGame(2).toPastGameUi(mapOf(1L to anna))
        assertEquals("Anna won", early.headline.en)
        assertEquals("Solo · 2 rounds · ended early", early.detail.en)
    }

    @Test
    fun roundScreen_soloRound_andThePickHints() {
        val snap = GameSnapshot(solo().scorePoints(1, 30, 1), mapOf(1L to anna), null)
        val ui = snap.toRoundUiState()
        assertEquals(1, ui.playerCount)
        assertTrue(ui.allDone)
        assertNull(ui.tieBreak)

        // New game is for two or more (the solo challenge has its own setup): no solo line any more.
        assertEquals("Pick at least 2 players.", pickPlayersHint(1, true, minPlayers = NEW_GAME_MIN_PLAYERS)!!.en)
        assertEquals("Wähl mindestens 2 Spieler aus.", pickPlayersHint(1, true, minPlayers = NEW_GAME_MIN_PLAYERS)!!.de)
        assertNull(pickPlayersHint(2, true, minPlayers = NEW_GAME_MIN_PLAYERS))
        // Round menu → Players of a solo game: one is enough.
        assertEquals("Pick at least one player.", pickPlayersHint(0, true, minPlayers = 1)!!.en)
        assertEquals("Wähl mindestens einen Spieler aus.", pickPlayersHint(0, true, minPlayers = 1)!!.de)
        assertNull(pickPlayersHint(1, true, minPlayers = 1))
        assertNull(pickPlayersHint(0, false, minPlayers = 1))
    }

    @Test
    fun roundMenuPlayers_soloStaysSolo_othersKeepTwo() {
        assertEquals(1, gamePlayersMin(solo()))
        assertEquals(2, gamePlayersMin(GameState.newGame(listOf(anna, ben))))
        assertEquals(2, gamePlayersMin(GameState.newGame(listOf(anna, ben), kind = GameKind.VENGEANCE)))
    }

    @Test
    fun soloGames_bestRounds_andTheLastSoloGame() {
        assertEquals(listOf(GameKind.FLIP7, GameKind.VENGEANCE), soloGames(listOf(GameKind.FLIP7, GameKind.VENGEANCE, GameKind.SKYJO)))
        // Scanjo: Skyjo only, no solo challenge (Home hides the button).
        assertEquals(emptyList<GameKind>(), soloGames(listOf(GameKind.SKYJO)))

        val past = listOf(
            finished(9, finishedAt = 100, id = 1),
            finished(7, finishedAt = 200, id = 2),
            finished(5, finishedAt = 300, id = 3, target = 150),
            finished(4, finishedAt = 400, id = 4, kind = GameKind.VENGEANCE),
            finished(3, finishedAt = 500, id = 5, player = ben),
            // Ended early below the target: no result.
            solo(id = 6).play(50, now = 600).endGame(600),
            GameState.newGame(listOf(anna, ben), id = 7),
        )
        assertEquals(7, bestSoloRounds(past, 1, GameKind.FLIP7, 200))
        assertEquals(5, bestSoloRounds(past, 1, GameKind.FLIP7, 150))
        assertEquals(4, bestSoloRounds(past, 1, GameKind.VENGEANCE, 200))
        assertEquals(3, bestSoloRounds(past, 2, GameKind.FLIP7, 200))
        assertNull(bestSoloRounds(past, 1, GameKind.VENGEANCE, 150))
        assertNull(bestSoloRounds(emptyList(), 1, GameKind.FLIP7, 200))

        // The newest started solo game (the group game doesn't count).
        val started = past.mapIndexed { i, g -> g.copy(startedAt = i.toLong()) }
        assertEquals(6L, lastSoloGame(started)!!.id)
        assertNull(lastSoloGame(listOf(GameState.newGame(listOf(anna, ben)))))
    }
}
