package net.moesli.scan7.ui.round

import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListSortTest {
    private val anna = Player(1, "Anna")
    private val ben = Player(2, "Ben")
    private val cleo = Player(3, "Cleo")
    private val dan = Player(4, "Dan")
    private val eve = Player(5, "Eve")
    private val all = listOf(anna, ben, cleo, dan, eve)

    private fun game(kind: GameKind = GameKind.FLIP7, players: List<Player> = all.take(4)) =
        GameState.newGame(players, target = 200, id = 7, kind = kind)

    private fun GameState.ui(sort: ListSort = ListSort.POINTS, arranging: Boolean = false): RoundUiState =
        GameSnapshot(this, all.associateBy { it.id }, null).toRoundUiState(arranging).copy(listSort = sort)

    private fun RoundUiState.order(): List<String> = listRows.map { it.player.name }

    @Test
    fun setting_defaultsToSeats() {
        assertEquals(ListSort.SEATS, listSortFromSetting(null))
        assertEquals(ListSort.SEATS, listSortFromSetting("nonsense"))
        assertEquals(ListSort.POINTS, listSortFromSetting(ListSort.POINTS.name))
        assertEquals(ListSort.SEATS, listSortFromSetting(ListSort.SEATS.name))
        assertEquals(ListSort.SEATS, RoundUiState(round = 1, target = 200, players = emptyList()).listSort)
    }

    @Test
    fun seats_keepsSeatingOrder() {
        val s = game().scorePoints(4, 50, now = 1).scorePoints(2, 10, now = 2)
        assertEquals(listOf("Anna", "Ben", "Cleo", "Dan"), s.ui(ListSort.SEATS).order())
        assertFalse(s.ui(ListSort.SEATS).listSorted)
    }

    @Test
    fun points_flip7_highestFirst_tiesKeepSeatingOrder() {
        val s = game().scorePoints(4, 50, now = 1).scorePoints(2, 10, now = 2).scorePoints(3, 10, now = 3)
        // Dan 50, then Ben and Cleo tied at 10 in seating order, Anna 0 last.
        assertEquals(listOf("Dan", "Ben", "Cleo", "Anna"), s.ui().order())
        assertTrue(s.ui().listSorted)
    }

    @Test
    fun points_skyjo_lowestFirst() {
        val s = game(GameKind.SKYJO).scorePoints(1, 30, now = 1).scorePoints(2, -2, now = 2).scorePoints(3, 12, now = 3)
            .scorePoints(4, 12, now = 4)
        assertEquals(listOf("Ben", "Cleo", "Dan", "Anna"), s.ui().order())
    }

    @Test
    fun points_withAVengeance_highestFirst() {
        val s = game(GameKind.VENGEANCE).scorePoints(1, 5, now = 1).scorePoints(3, 40, now = 2)
        assertEquals(listOf("Cleo", "Anna", "Ben", "Dan"), s.ui().order())
    }

    @Test
    fun points_countAdjustments() {
        val s = game().scorePoints(1, 20, now = 1).scorePoints(2, 15, now = 2)
            .adjustTotal(2, 10, note = null, now = 3)
            .adjustTotal(1, -30, note = null, now = 4)
        // Ben 25, Cleo 0, Dan 0, Anna −10.
        assertEquals(listOf("Ben", "Cleo", "Dan", "Anna"), s.ui().order())
    }

    @Test
    fun points_playerJoinedMidGame_countsZero() {
        val s = game().scorePoints(1, 30, now = 1).scorePoints(2, 20, now = 2).scorePoints(3, 10, now = 3)
            .scorePoints(4, 5, now = 4).closeAndStartNext(now = 5)
            .addPlayer(5, now = 6)
        val ui = s.ui()
        assertEquals("Eve", ui.order().last())
        assertEquals(listOf("Anna", "Ben", "Cleo", "Dan", "Eve"), ui.order())
        // Seating puts Eve after Dan; with a score she moves up.
        val scored = s.scorePoints(5, 25, now = 7)
        assertEquals(listOf("Anna", "Eve", "Ben", "Cleo", "Dan"), scored.ui().order())
    }

    @Test
    fun points_arrangeMode_showsSeatingOrder() {
        val s = game().scorePoints(4, 50, now = 1)
        val ui = s.ui(arranging = true)
        assertFalse(ui.listSorted)
        assertEquals(listOf("Anna", "Ben", "Cleo", "Dan"), ui.order())
    }

    @Test
    fun points_seatingStep_andOnePlayer_keepSeatingOrder() {
        val s = game().scorePoints(4, 50, now = 1)
        assertFalse(s.ui().copy(seating = true).listSorted)
        assertFalse(game(players = listOf(anna)).ui().listSorted)
    }

    @Test
    fun points_onlyTheListMoves_scanNextStaysInSeatingOrder() {
        // Anna scored last: Scan next goes to Ben (seating order), whatever the list shows.
        val s = game().scorePoints(4, 50, now = 1).scorePoints(1, 5, now = 2)
        val ui = s.ui()
        assertEquals("2", ui.nextOpen?.id)
        assertEquals(listOf("1", "2", "3", "4"), ui.players.map { it.id })
    }
}
