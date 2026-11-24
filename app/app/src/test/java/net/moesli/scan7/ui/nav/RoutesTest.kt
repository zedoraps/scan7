package net.moesli.scan7.ui.nav

import kotlinx.serialization.json.Json
import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.ui.newgame.NewGameStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutesTest {
    private val all = listOf(
        Route.Home,
        Route.Players,
        Route.NewGame(),
        Route.NewGame(listOf(3, 1, 2), 250),
        Route.NewGame(emptyList()),
        Route.NewGame(listOf(3, 1, 2), 250, step = NewGameStep.SEATS),
        Route.NewGame(listOf(3, 1, 2), 250, shareFrom = 7),
        Route.SoloSetup(),
        Route.SoloSetup(3, GameKind.VENGEANCE, 150, BrutalOptions.ALL),
        Route.Round(12),
        Route.RoundMenu(12),
        Route.GamePlayers(12),
        Route.Scan(12, 3, ScanStart.CAMERA),
        Route.Scan(12, 3, ScanStart.NEXT),
        Route.Scan(12, 4, ScanStart.EDIT, round = 2),
        Route.Scan(12, 4, ScanStart.MANUAL),
        Route.Scoreboard(12),
        Route.GameOver(12),
        Route.About(),
        Route.About("apache-2.0"),
        Route.Debug(DebugScreen.PHOTO),
        Route.Join(),
        Route.Join("scan7://join?e=abc:1&n=Anna"),
    )

    /** The saved back stack uses the sealed serializer (rotation / process death). */
    @Test
    fun serializeRoundTrip() {
        all.forEach { assertEquals(it, Json.decodeFromString(Route.serializer(), Json.encodeToString(Route.serializer(), it))) }
    }

    /** New game opens on the players; "Same players" (a lineup) on the game step with that game's options. */
    @Test
    fun newGameOpensOnPlayers_samePlayersOnTheGameStep() {
        assertEquals(NewGameStep.PLAYERS, Route.NewGame().step)
        assertEquals(NewGameStep.PLAYERS, Route.NewGame(emptyList()).step)
        assertEquals(NewGameStep.GAME, Route.NewGame(listOf(1, 2)).step)
        val state = GameState.newGame(listOf(Player(1, "Anna"), Player(2, "Ben")), target = 150, kind = GameKind.VENGEANCE, brutal = BrutalOptions.ALL)
        val same = Route.NewGame.samePlayers(state)
        assertEquals(NewGameStep.GAME, same.step)
        assertEquals(listOf(1L, 2L), same.seating)
        assertEquals(150, same.target)
        assertEquals(GameKind.VENGEANCE, same.kind)
        assertEquals(BrutalOptions.ALL, same.brutal)
        // Restored from a saved stack without the field: still the step its lineup implies.
        assertEquals(NewGameStep.GAME, Json.decodeFromString(Route.serializer(), """{"type":"net.moesli.scan7.ui.nav.Route.NewGame","seating":[1,2]}""").let { (it as Route.NewGame).step })
    }

    @Test
    fun stateKeysAreUnique() {
        assertEquals(all.size, all.map { it.stateKey }.toSet().size)
        // No "Scan next" chain sharing one key: every player's camera is its own entry.
        assertNotEquals(Route.Scan(1, 2, ScanStart.NEXT).stateKey, Route.Scan(1, 3, ScanStart.NEXT).stateKey)
        assertNotEquals(Route.Scan(1, 2, ScanStart.CAMERA).stateKey, Route.Scan(1, 3, ScanStart.CAMERA).stateKey)
        assertNotEquals(Route.Scan(1, 2, ScanStart.NEXT).stateKey, Route.Scan(2, 2, ScanStart.NEXT).stateKey)
    }

    @Test
    fun cameraScreens() {
        assertTrue(Route.Scan(1, 2, ScanStart.CAMERA).hasCamera)
        assertTrue(Route.Scan(1, 2, ScanStart.NEXT).hasCamera)
        assertTrue(Route.Debug(DebugScreen.CAMERA).hasCamera)
        assertFalse(Route.Scan(1, 2, ScanStart.EDIT).hasCamera)
        assertFalse(Route.Round(1).hasCamera)
    }

    @Test
    fun stackOperations() {
        val home = listOf(Route.Home)
        assertNull(Stack.pop(home))
        val round = Stack.push(home, Route.Round(1))
        assertEquals(listOf(Route.Home, Route.Round(1)), round)
        assertEquals(round, Stack.push(round, Route.Round(1))) // no duplicate on double tap
        val scan = Stack.push(round, Route.Scan(1, 2, ScanStart.NEXT))
        assertEquals(round, Stack.pop(scan))
        assertEquals(listOf(Route.Home, Route.Round(5)), Stack.replaceTop(listOf(Route.Home, Route.NewGame()), Route.Round(5)))
        assertEquals(listOf(Route.Home, Route.Round(5)), Stack.normalize(listOf(Route.Round(5))))
        assertEquals(home, Stack.normalize(emptyList()))
        assertEquals(home, Stack.replaceTop(home, Route.Home))
    }

    /** A guest's host started the next game (1 → 2): where the guest's screens go. */
    @Test
    fun guestFollowsTheHostsNextGame() {
        fun move(vararg stack: Route, from: Long? = 1, to: Long? = 2) = Stack.guestMove(listOf(Route.Home) + stack, from, to)
        // Looking at the old game: straight to the next one.
        listOf(Route.Round(1), Route.RoundMenu(1), Route.GameOver(1), Route.Scoreboard(1), Route.Story(1)).forEach {
            assertEquals("$it", GuestMove.FOLLOW, move(it))
        }
        assertEquals(GuestMove.FOLLOW, move(Route.GameOver(1), Route.Scoreboard(1)))
        assertEquals(GuestMove.FOLLOW, move(Route.GameOver(1), Route.Scoreboard(1), Route.Story(1)))
        assertEquals(GuestMove.FOLLOW, move(Route.Round(1), Route.Scoreboard(1)))
        // Scanning or typing a score isn't interrupted: the move waits until it is left.
        ScanStart.entries.forEach { assertEquals(GuestMove.WAIT, move(Route.Round(1), Route.Scan(1, 3, it))) }
        assertEquals(GuestMove.FOLLOW, move(Route.Round(1)))
        // Any other screen over the old game waits too.
        assertEquals(GuestMove.WAIT, move(Route.Round(1), Route.Join()))
        assertEquals(GuestMove.WAIT, move(Route.GameOver(1), Route.Round(3)))
        // Not at the old game (Home, another game's scoreboard), or there already: nothing to follow.
        assertEquals(GuestMove.NONE, move())
        assertEquals(GuestMove.NONE, move(Route.Scoreboard(7)))
        assertEquals(GuestMove.NONE, move(Route.Story()))
        assertEquals(GuestMove.NONE, move(Route.Round(2)))
        assertEquals(GuestMove.NONE, move(Route.Round(1), Route.Round(2)))
        // No move: the same game, the first join, a left session.
        assertEquals(GuestMove.NONE, move(Route.Round(1), to = 1))
        assertEquals(GuestMove.NONE, move(Route.Round(1), from = null))
        assertEquals(GuestMove.NONE, move(Route.Round(1), to = null))
    }

    /** The round menu page: Scoreboard / Players take its place, so their back returns to the round. */
    @Test
    fun roundMenuIsReplacedByScoreboardAndPlayers() {
        val menu = Stack.push(listOf(Route.Home, Route.Round(1)), Route.RoundMenu(1))
        assertEquals(listOf(Route.Home, Route.Round(1), Route.RoundMenu(1)), menu)
        assertEquals(listOf(Route.Home, Route.Round(1), Route.Scoreboard(1)), Stack.replaceTop(menu, Route.Scoreboard(1)))
        assertEquals(listOf(Route.Home, Route.Round(1), Route.GamePlayers(1)), Stack.replaceTop(menu, Route.GamePlayers(1)))
        assertEquals(listOf(Route.Home, Route.Round(1)), Stack.pop(menu))
        assertFalse(Route.RoundMenu(1).hasCamera)
    }

    @Test
    fun stackHoldsEachStateKeyOnce() {
        // A guest rejoins its own joined game from the round: Join is replaced by that same round.
        val joining = listOf(Route.Home, Route.Round(5), Route.Join())
        assertEquals(listOf(Route.Home, Route.Round(5)), Stack.replaceTop(joining, Route.Round(5)))
        // Pushing a route further down goes back to it.
        val deep = listOf(Route.Home, Route.Round(1), Route.Scoreboard(1))
        assertEquals(listOf(Route.Home, Route.Round(1)), Stack.push(deep, Route.Round(1)))
        assertEquals(listOf(Route.Home), Stack.push(deep, Route.Home))
        assertEquals(listOf(Route.Home, Route.Round(1)), Stack.normalize(listOf(Route.Home, Route.Round(1), Route.Round(1))))
    }
}
