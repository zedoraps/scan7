package net.moesli.scan7.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.game.TieRule
import net.moesli.scan7.multiplayer.mapPlayerIds
import net.moesli.scan7.stats.computeStats
import net.moesli.scan7.ui.home.PastOutcome
import net.moesli.scan7.ui.home.toPastGameUi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Editing an old finished game while another own game is running (docs/dev/APP_FLOW.md "Close round"):
 * it stays finished, as "ended early" with the leaders as winners, instead of becoming a second
 * unfinished game the next New game would abandon. Without another game it reopens, as before.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class EditFinishedGameTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), Scan7Database::class.java)
        .allowMainThreadQueries()
        .build()
    private var time = 1_000L
    private val repo = GameRepository(db, clock = { time++ })
    private val ids = runBlocking { listOf(repo.addPlayer("Anna"), repo.addPlayer("Ben")) }
    private val anna = ids[0]
    private val ben = ids[1]

    @After
    fun close() = db.close()

    /** A finished game: Anna 205, Ben 200 (target 200, one more round on a tie). */
    private suspend fun finished(kind: GameKind = GameKind.FLIP7, a: Int = 205, b: Int = 200, target: Int = 200, onTie: TieRule = TieRule.ONE_MORE_ROUND): Long {
        val game = repo.startGame(ids, target = target, kind = kind, onTie = onTie)
        repo.scorePoints(game, anna, a)
        repo.scorePoints(game, ben, b)
        assertTrue(repo.closeRoundAndStartNext(game).isOver)
        return game
    }

    private suspend fun state(game: Long) = repo.loadGame(game)!!

    private suspend fun past(game: Long) = repo.pastGames.first().single { it.state.id == game }

    /** [game] is still a finished game of the history and the stats, and the next game doesn't abandon it. */
    private suspend fun assertStaysFinished(game: Long, finishedAt: Long, winners: List<Long>, outcome: PastOutcome) {
        suspend fun check() {
            val s = state(game)
            assertEquals(finishedAt, s.finishedAt)
            assertFalse(s.abandoned)
            assertEquals(winners, s.winners)
            val entry = past(game).toPastGameUi()
            assertEquals(outcome, entry.outcome)
            assertEquals(winners.map { it.toString() }, entry.winners.map { it.id })
            val stats = computeStats(listOf(s))
            assertEquals(1, stats.games)
            assertEquals(winners.toSet(), stats.records.mostWins.map { it.playerId }.toSet())
        }
        check()
        repo.startGame(ids)
        check()
    }

    @Test
    fun editedBelowTheTarget() = runBlocking {
        val old = finished(b = 150)
        val finishedAt = state(old).finishedAt!!
        val running = repo.startGame(ids)
        val edited = repo.scorePoints(old, anna, 100, round = 1)
        assertTrue("what the screen gets is the stored state", edited.isOver && edited.endedEarly)
        assertEquals(edited, state(old))
        assertEquals(running, repo.activeGame.first()!!.state.id)
        assertStaysFinished(old, finishedAt, listOf(ben), PastOutcome.ENDED_EARLY)
        assertTrue("only the running game was abandoned", state(running).abandoned)
    }

    @Test
    fun tieUnderOneMoreRound_isASharedWin() = runBlocking {
        val old = finished()
        val finishedAt = state(old).finishedAt!!
        repo.startGame(ids)
        repo.scorePoints(old, ben, 205, round = 1)
        assertStaysFinished(old, finishedAt, listOf(anna, ben), PastOutcome.ENDED_EARLY)
    }

    @Test
    fun totalEdit_removed_thenRestored_isAsBefore() = runBlocking {
        val old = finished(a = 190, b = 200)
        repo.adjustTotal(old, anna, 25)
        repo.adjustTotal(old, ben, -20)
        val before = state(old)
        assertEquals(listOf(anna), before.winners)
        repo.startGame(ids)
        val edit = before.adjustmentsOf(anna).single()
        repo.removeAdjustment(old, edit.id)
        assertEquals(listOf(anna), state(old).winners) // 190 : 180, nobody at the target
        assertTrue(state(old).endedEarly)
        assertEquals(before.finishedAt, state(old).finishedAt)
        // The Undo: a normal win again.
        repo.restoreAdjustment(old, edit)
        assertFalse(state(old).endedEarly)
        assertStaysFinished(old, before.finishedAt!!, listOf(anna), PastOutcome.WON)
    }

    @Test
    fun totalEdit_added() = runBlocking {
        val old = finished(b = 150)
        val finishedAt = state(old).finishedAt!!
        repo.startGame(ids)
        repo.adjustTotal(old, anna, -30)
        assertStaysFinished(old, finishedAt, listOf(anna), PastOutcome.ENDED_EARLY)
    }

    /** A typo, corrected again: nothing is left of it; and once more down. */
    @Test
    fun aClearWinAgain_isANormalWin() = runBlocking {
        val old = finished(b = 150)
        val finishedAt = state(old).finishedAt!!
        repo.startGame(ids)
        repo.scorePoints(old, anna, 25, round = 1)
        assertEquals(listOf(ben), state(old).winners)
        repo.scorePoints(old, anna, 205, round = 1)
        assertFalse(state(old).endedEarly)
        assertEquals(PastOutcome.WON, past(old).toPastGameUi().outcome)
        repo.scorePoints(old, anna, 25, round = 1)
        assertTrue(state(old).endedEarly)
        repo.scorePoints(old, ben, 210, round = 1)
        assertStaysFinished(old, finishedAt, listOf(ben), PastOutcome.WON)
    }

    /** Edited again after the running game is over: it stays the ended game it was. */
    @Test
    fun laterEditWithoutARunningGame_staysFinished() = runBlocking {
        val old = finished(b = 150)
        val finishedAt = state(old).finishedAt!!
        val running = repo.startGame(ids)
        repo.scorePoints(old, anna, 25, round = 1)
        repo.scorePoints(running, anna, 5)
        repo.endGame(running)
        repo.scorePoints(old, anna, 26, round = 1)
        assertEquals(finishedAt, state(old).finishedAt)
        assertNull(repo.activeGame.first())
        repo.scorePoints(old, anna, 205, round = 1)
        assertStaysFinished(old, finishedAt, listOf(anna), PastOutcome.ENDED_EARLY)
    }

    @Test
    fun lowerTargetWins_andAHigherTarget() = runBlocking {
        val old = finished(GameKind.SKYJO, a = 110, b = 40, target = 100)
        val finishedAt = state(old).finishedAt!!
        repo.startGame(ids)
        repo.scorePoints(old, anna, 90, round = 1)
        assertStaysFinished(old, finishedAt, listOf(ben), PastOutcome.ENDED_EARLY)
        val other = finished(b = 150)
        val otherAt = state(other).finishedAt!!
        repo.startGame(ids)
        repo.setTarget(other, 300)
        assertStaysFinished(other, otherAt, listOf(anna), PastOutcome.ENDED_EARLY)
    }

    /** Reopening would need an open round, which a finished game can't have: it does nothing. */
    @Test
    fun reopen_doesNothing() = runBlocking {
        val old = finished(b = 150)
        val before = state(old)
        repo.startGame(ids)
        repo.reopenRound(old)
        assertEquals(before, state(old))
        assertStaysFinished(old, before.finishedAt!!, listOf(anna), PastOutcome.WON)
    }

    @Test
    fun anEditThatKeepsItOver_changesNothingElse() = runBlocking {
        val old = finished(b = 150)
        val finishedAt = state(old).finishedAt!!
        repo.startGame(ids)
        repo.scorePoints(old, ben, 240, round = 1)
        assertStaysFinished(old, finishedAt, listOf(ben), PastOutcome.WON)
    }

    // ---- What stays as it was ----------------------------------------------------------------

    @Test
    fun noOtherGame_reopens_asBefore() = runBlocking {
        val old = finished(b = 150)
        val edited = repo.scorePoints(old, anna, 100, round = 1)
        assertNull(edited.finishedAt)
        assertFalse(edited.endedEarly)
        assertEquals(old, repo.activeGame.first()!!.state.id)
        // Over again: it ends now.
        assertNotNull(repo.scorePoints(old, anna, 205, round = 1).finishedAt)
        // Reopened, and another game started: abandoned, as before.
        repo.scorePoints(old, anna, 100, round = 1)
        repo.startGame(ids)
        assertTrue(state(old).abandoned)
    }

    @Test
    fun endedEarlyFromTheMenu_keepsThatWithoutAnotherGame() = runBlocking {
        val old = repo.startGame(ids)
        repo.scorePoints(old, anna, 90)
        repo.endGame(old)
        assertTrue(repo.scorePoints(old, anna, 205, round = 1).endedEarly)
    }

    /** A joined copy isn't an own game: the guest's running game doesn't count, and copies stay read-only. */
    @Test
    fun runningJoinedCopy_doesNotCount() = runBlocking {
        val old = finished(b = 150)
        val map = repo.joinedPlayers(listOf(Player(100, "Philip"), Player(101, "Anna")), emptyMap())
        val host = GameState.newGame(listOf(Player(100, "Philip"), Player(101, "Anna")), startedAt = 5)
        val copy = repo.saveJoinedGame(null, "uid-9", "Philip", host.mapPlayerIds { map.getValue(it) })
        assertNull(repo.scorePoints(old, anna, 100, round = 1).finishedAt)
        assertTrue(runCatching { repo.scorePoints(copy, map.getValue(100), 5) }.isFailure)
        assertNull(state(copy).finishedAt)
    }

    /** A shared game's state must stay what the guests compute from the same action: the rule isn't applied. */
    @Test
    fun sharedGame_isNotTouched() = runBlocking {
        val old = finished(b = 150)
        val guest = state(old)
        val running = repo.startGame(ids)
        repo.route(old) { build ->
            val action = build(state(old))
            val stored = repo.applyLocal(old, { action }, now = 50_000) // what a host session's store does
            assertEquals(action.apply(guest, 50_000, seq = 1), stored)
            stored
        }
        assertNull(repo.scorePoints(old, anna, 100, round = 1).finishedAt)
        repo.route(old, null)
        assertNull(state(running).finishedAt)
    }

    /** The share moved on to the next game (hostMovedTo): the finished one is local again, the shared one plays as usual. */
    @Test
    fun shareMovedOn_theOldGameStaysFinished_theSharedOneIsNotTouched() = runBlocking {
        val old = finished(b = 150)
        val finishedAt = state(old).finishedAt!!
        repo.route(old) { build -> repo.applyLocal(old, build) }
        val next = repo.playAgain(old)
        repo.route(old, null)
        repo.route(next) { build -> repo.applyLocal(next, build) }
        repo.scorePoints(old, anna, 100, round = 1)
        repo.scorePoints(next, anna, 205)
        repo.scorePoints(next, ben, 10)
        assertNotNull(repo.closeRoundAndStartNext(next).finishedAt)
        assertNull(repo.scorePoints(next, anna, 20, round = 1).finishedAt)
        repo.route(next, null)
        assertStaysFinished(old, finishedAt, listOf(ben), PastOutcome.ENDED_EARLY)
    }
}
