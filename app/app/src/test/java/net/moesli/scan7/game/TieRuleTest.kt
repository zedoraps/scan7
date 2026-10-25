package net.moesli.scan7.game

import net.moesli.scan7.scoring.Card
import net.moesli.scan7.scoring.Card.MINUS_10
import net.moesli.scan7.scoring.Card.N3
import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.ui.components.progressText
import net.moesli.scan7.ui.round.autoNextRuns
import net.moesli.scan7.ui.round.toRoundUiState
import net.moesli.scan7.ui.text.de
import net.moesli.scan7.ui.text.en
import net.moesli.scan7.ui.text.tieBreakMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "On a tie": one more round with everyone until one player leads (the rule book), or a shared win. */
class TieRuleTest {
    private val players = listOf(Player(1, "Anna"), Player(2, "Ben"), Player(3, "Cleo"))

    private fun game(onTie: TieRule = TieRule.ONE_MORE_ROUND, kind: GameKind = GameKind.FLIP7, brutal: BrutalOptions = BrutalOptions.OFF) =
        GameState.newGame(players, kind = kind, brutal = brutal, onTie = onTie, target = if (kind == GameKind.SKYJO) 100 else 200)

    /** Scores the running round with [points] (seating order) and closes it ([GameState.closeAndStartNext]). */
    private fun GameState.round(vararg points: Int, now: Long = 1): GameState {
        var s = this
        playerIds.zip(points.toList()).forEach { (p, pts) -> s = s.scorePoints(p, pts, now) }
        return s.closeAndStartNext(now)
    }

    @Test
    fun newGame_defaultsToTheRuleBook_skyjoSharesTheWin() {
        assertEquals(TieRule.ONE_MORE_ROUND, GameState.newGame(players).onTie)
        assertEquals(TieRule.ONE_MORE_ROUND, game(kind = GameKind.VENGEANCE).onTie)
        assertEquals(TieRule.SHARED_WIN, game(TieRule.SHARED_WIN).onTie)
        // Skyjo has no "On a tie" option: it stores (and plays) the shared win.
        assertEquals(TieRule.SHARED_WIN, game(kind = GameKind.SKYJO).onTie)
        assertFalse(game(kind = GameKind.SKYJO).playsTieOff)
        assertFalse(GameState.newGame(players, kind = GameKind.SKYJO).copy(onTie = TieRule.ONE_MORE_ROUND).playsTieOff)
        assertTrue(game().playsTieOff)
    }

    @Test
    fun tie_playsOneMoreRoundWithEveryone_thenEndsWhenBroken() {
        val tied = game().round(110, 110, 50).round(100, 100, 60)
        // Anna and Ben both have 210 ≥ 200: not over, round 3 runs with everyone.
        assertFalse(tied.isOver)
        assertNull(tied.finishedAt)
        assertEquals(3, tied.currentRound.number)
        assertFalse(tied.currentRound.isClosed)
        assertEquals(listOf(1L, 2L, 3L), tied.openPlayers())
        assertTrue(tied.isTieBreak)
        assertEquals(listOf(1L, 2L), tied.tieBreakLeaders)
        assertTrue(tied.winners.isEmpty())

        // Still tied after the extra round (both +10): one more again.
        val again = tied.round(10, 10, 0)
        assertFalse(again.isOver)
        assertEquals(4, again.currentRound.number)
        assertTrue(again.isTieBreak)

        // Ben pulls ahead: over, Ben alone wins.
        val done = again.round(5, 20, 0, now = 9)
        assertTrue(done.isOver)
        assertEquals(listOf(2L), done.winners)
        assertEquals(9L, done.finishedAt)
        assertEquals(4, done.rounds.size)
        assertFalse(done.isTieBreak)
    }

    @Test
    fun tieForTheLeadOnly_aTieBelowTheLeaderDoesNotMatter() {
        // Ben and Cleo share second place; Anna leads alone: over.
        val g = game().round(120, 90, 90).round(90, 90, 90)
        assertTrue(g.isOver)
        assertEquals(listOf(1L), g.winners)
    }

    @Test
    fun sharedWin_endsWithSharedWinners() {
        val g = game(TieRule.SHARED_WIN).round(110, 110, 50).round(100, 100, 60)
        assertTrue(g.isOver)
        assertEquals(listOf(1L, 2L), g.winners)
        assertFalse(g.isTieBreak)
    }

    @Test
    fun closingEndsGame_isFalseOnATie_andTheAutoNextCountdownRuns() {
        val last = game().round(110, 110, 50)
            .scorePoints(1, 100, 1).scorePoints(2, 100, 1).scorePoints(3, 60, 1)
        assertFalse(last.closingEndsGame())
        assertTrue(autoNextRuns(enabled = true, mayStartNext = true, state = last, busy = false, cancelledRound = null))

        val shared = game(TieRule.SHARED_WIN).round(110, 110, 50)
            .scorePoints(1, 100, 1).scorePoints(2, 100, 1).scorePoints(3, 60, 1)
        assertTrue(shared.closingEndsGame())
        assertFalse(autoNextRuns(enabled = true, mayStartNext = true, state = shared, busy = false, cancelledRound = null))

        // The tie round itself: breaking the tie ends the game.
        val breaking = last.closeAndStartNext(2).scorePoints(1, 30, 3).scorePoints(2, 0, 3).scorePoints(3, 0, 3)
        assertTrue(breaking.closingEndsGame())
    }

    @Test
    fun endGame_fromTheMenu_stillEndsOnATie() {
        val tied = game().round(110, 110, 50).round(100, 100, 60)
        val ended = tied.endGame(now = 5)
        assertTrue(ended.isOver)
        assertTrue(ended.endedEarly)
        assertEquals(listOf(1L, 2L), ended.winners)
    }

    @Test
    fun reopeningTheTiedRound_andATargetChange() {
        // Reopen the round that would have ended (no next round started yet): open again, not over.
        var g = game().round(110, 110, 50)
        g = g.scorePoints(1, 100, 1).scorePoints(2, 100, 1).scorePoints(3, 60, 1).closeRound(2)
        assertFalse(g.isOver)
        assertFalse(g.reopenRound(3).isOver)
        // Raising the target over both makes the next round a normal one (no tie-break line).
        val raised = g.nextRound().withTarget(300, now = 4)
        assertFalse(raised.isTieBreak)
    }

    @Test
    fun brutalMode_negativeTotals_tieRoundCanDropEveryoneBelowTheTarget() {
        val cards = { c: List<Card> -> c.map { ConfirmedCard(it) } }
        var g = game(kind = GameKind.VENGEANCE, brutal = BrutalOptions.ALL).round(205, 205, -30)
        assertFalse(g.isOver)
        assertTrue(g.isTieBreak)
        // One more round: both go negative (3 − 10 = −7), still tied and now below 200: the game
        // just goes on until someone reaches the target again.
        g = g.scoreCards(1, cards(listOf(N3, MINUS_10)), ResultSource.MANUAL, now = 2)
            .scoreCards(2, cards(listOf(N3, MINUS_10)), ResultSource.MANUAL, now = 2)
            .bust(3, now = 2)
            .closeAndStartNext(3)
        assertEquals(198, g.total(1))
        assertEquals(198, g.total(2))
        assertFalse(g.isOver)
        assertFalse(g.isTieBreak)
        // Ben reaches 200 again alone (Anna scores 0): Ben wins.
        g = g.scorePoints(1, 0, 4).scorePoints(2, 5, 4).scorePoints(3, 0, 4).closeAndStartNext(5)
        assertTrue(g.isOver)
        assertEquals(listOf(2L), g.winners)
    }

    @Test
    fun brutalMode_negativeLeaderBelowTheTarget_neverATie() {
        // Everyone negative: nobody reached the target, so no tie-break whatever the totals.
        val g = game(kind = GameKind.VENGEANCE, brutal = BrutalOptions(negativePoints = true)).round(-5, -5, -5)
        assertFalse(g.isOver)
        assertFalse(g.isTieBreak)
    }

    @Test
    fun tieMessage_onTheRoundScreen() {
        val names = mapOf(1L to "Anna", 2L to "Ben", 3L to "Cleo")
        val tied = game().round(110, 110, 50).round(100, 100, 60)
        val snap = GameSnapshot(tied, players.associateBy { it.id }, null)
        val ui = snap.toRoundUiState()
        assertEquals("Tie! One more round · Anna and Ben at 210", ui.tieBreak!!.en)
        assertEquals("Gleichstand! Noch eine Runde · Anna und Ben mit 210", ui.tieBreak!!.de)
        assertEquals("Tie! One more round · 0/3", progressText(ui.players.map { it.player }, 200, tieBreak = true).en)
        assertEquals("Gleichstand! Noch eine Runde · 0/3", progressText(ui.players.map { it.player }, 200, tieBreak = true).de)
        // A normal round has none.
        assertNull(game().round(10, 10, 10).tieBreakMessage { names.getValue(it) })
        assertNull(game(TieRule.SHARED_WIN).round(110, 110, 50).tieBreakMessage { names.getValue(it) })
    }

    @Test
    fun departedPlayersDoNotTie() {
        // Anna and Cleo tie at 210; Cleo leaves in the extra round: only seated players count, Anna wins alone.
        var g = game().round(210, 50, 210)
        assertTrue(g.isTieBreak)
        g = g.withLineup(g.seats.filter { it.playerId != 3L }, now = 2)
        assertFalse(g.isTieBreak)
        g = g.scorePoints(1, 100, 3).scorePoints(2, 10, 3).closeAndStartNext(4)
        assertTrue(g.isOver)
        assertEquals(listOf(1L), g.winners)
    }
}
