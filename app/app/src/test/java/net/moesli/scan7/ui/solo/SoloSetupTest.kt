package net.moesli.scan7.ui.solo

import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.ui.nav.Route
import net.moesli.scan7.ui.text.de
import net.moesli.scan7.ui.text.en
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Home → Solo challenge setup: its defaults and texts. */
class SoloSetupTest {
    private val anna = Player(1, "Anna")
    private val ben = Player(2, "Ben")
    private val cleo = Player(3, "Cleo")
    private val players = listOf(anna, ben, cleo)

    @Test
    fun defaultPlayer_preferredThenProfileThenLastSolo_ifStillStored() {
        assertEquals(2L, defaultSoloPlayer(players, preferred = 2, profilePlayer = 1, lastSoloPlayer = 3))
        assertEquals(1L, defaultSoloPlayer(players, preferred = null, profilePlayer = 1, lastSoloPlayer = 3))
        assertEquals(3L, defaultSoloPlayer(players, preferred = null, profilePlayer = null, lastSoloPlayer = 3))
        // Deleted players are skipped.
        assertEquals(3L, defaultSoloPlayer(players, preferred = 9, profilePlayer = 8, lastSoloPlayer = 3))
        // Nobody: the list is shown to pick from.
        assertNull(defaultSoloPlayer(players, null, null, null))
        assertNull(defaultSoloPlayer(emptyList(), 1, 1, 1))
    }

    @Test
    fun profilePlayer_aliasFirst_thenSameName() {
        assertEquals(2L, profilePlayer(players, "anna ", aliases = setOf(2)))
        assertEquals(1L, profilePlayer(players, " ANNA", aliases = emptySet()))
        assertNull(profilePlayer(players, "Zoë", aliases = setOf(9)))
        assertNull(profilePlayer(players, null, aliases = setOf(1)))
    }

    @Test
    fun defaultGame_andBrutalMode() {
        val games = listOf(GameKind.FLIP7, GameKind.VENGEANCE)
        val lastVengeance = GameState.newGame(listOf(anna), kind = GameKind.VENGEANCE, brutal = BrutalOptions.ALL)
        assertEquals(GameKind.FLIP7, defaultSoloKind(games, null, null))
        assertEquals(GameKind.VENGEANCE, defaultSoloKind(games, null, lastVengeance))
        assertEquals(GameKind.FLIP7, defaultSoloKind(games, GameKind.FLIP7, lastVengeance))
        // A game this brand doesn't offer (Skyjo) falls back.
        assertEquals(GameKind.FLIP7, defaultSoloKind(games, GameKind.SKYJO, null))

        // A solo game never has "−15 for another player".
        assertEquals(BrutalOptions(negativePoints = true, bustMinus = true), defaultSoloBrutal(GameKind.VENGEANCE, null, lastVengeance))
        assertEquals(BrutalOptions(bustMinus = true), defaultSoloBrutal(GameKind.VENGEANCE, BrutalOptions(bustMinus = true, stealBonus = true), null))
        assertEquals(BrutalOptions.OFF, defaultSoloBrutal(GameKind.VENGEANCE, BrutalOptions.OFF, lastVengeance))
        assertEquals(BrutalOptions.OFF, defaultSoloBrutal(GameKind.FLIP7, BrutalOptions.ALL, lastVengeance))
        assertEquals(BrutalOptions.OFF, defaultSoloBrutal(GameKind.VENGEANCE, null, GameState.newGame(listOf(anna))))
    }

    @Test
    fun texts() {
        assertEquals("Your best: 7 rounds", soloBestLine(7)!!.en)
        assertEquals("Dein Bestwert: 1 Runde", soloBestLine(1)!!.de)
        assertNull(soloBestLine(null))
        assertEquals("Pick who plays.", soloStartHint(null, hasPlayers = true)!!.en)
        assertEquals("Wähl aus, wer spielt.", soloStartHint(null, hasPlayers = true)!!.de)
        assertNull(soloStartHint(1, hasPlayers = true))
        assertNull(soloStartHint(null, hasPlayers = false))
    }

    @Test
    fun playAgain_opensTheSetupWithThatGame() {
        val state = GameState.newGame(listOf(ben), target = 150, kind = GameKind.VENGEANCE, brutal = BrutalOptions.ALL)
        assertEquals(Route.SoloSetup(2, GameKind.VENGEANCE, 150, BrutalOptions.ALL.forPlayers(1)), Route.SoloSetup.again(state))
    }
}
