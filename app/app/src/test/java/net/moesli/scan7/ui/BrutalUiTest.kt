package net.moesli.scan7.ui

import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.game.ConfirmedCard
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.game.ResultSource
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.ui.components.PlayerStatus
import net.moesli.scan7.ui.history.ScoreCell
import net.moesli.scan7.ui.history.describe
import net.moesli.scan7.ui.history.scoreTable
import net.moesli.scan7.ui.history.text
import net.moesli.scan7.ui.players.playerUis
import net.moesli.scan7.ui.text.de
import net.moesli.scan7.ui.text.en
import net.moesli.scan7.ui.text.summary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Brutal mode in the UI models: the rules line, the scoreboard's −15 cells, bust points on the players. */
class BrutalUiTest {
    private val players = listOf(Player(1, "Anna"), Player(2, "Ben"), Player(3, "Cleo"))
    private val byId = players.associateBy { it.id }
    private val flip7 = listOf(Card.N1, Card.N2, Card.N3, Card.N4, Card.N5, Card.N6, Card.N13).map { ConfirmedCard(it) }

    @Test
    fun summary_namesTheActiveRules() {
        assertNull(BrutalOptions.OFF.summary())
        assertEquals("Brutal mode: Allow negative points · Give minus cards to busted players · Flip 7: give another player −15 instead of +15 for you", BrutalOptions.ALL.summary()!!.en)
        assertEquals("Mega-Fies-Variante: Negative Punkte erlauben", BrutalOptions(negativePoints = true).summary()!!.de)
    }

    @Test
    fun scoreboard_showsTheMinus15AndBustPoints() {
        val s = GameState.newGame(players, kind = GameKind.VENGEANCE, brutal = BrutalOptions.ALL)
            .scoreCards(1, flip7, ResultSource.SCAN, 1, bonusTarget = 2)
            .scoreCards(2, listOf(ConfirmedCard(Card.N8)), ResultSource.SCAN, 1)
            .bust(3, 1)
            .withBustMinus(3, listOf(ConfirmedCard(Card.MINUS_4)), 2)
        val cells = scoreTable(s).rows.single().cells
        assertEquals(ScoreCell(ResultStatus.SCORED, 34), cells[0])
        assertEquals(ScoreCell(ResultStatus.SCORED, -7, bonusHit = -15), cells[1])
        assertEquals(ScoreCell(ResultStatus.BUST, -4), cells[2])
        assertEquals("BUST −4", cells[2].text().en)
        assertEquals("RAUS −4", cells[2].text().de)
        assertEquals("Round 1, Ben: −7 points, −15 from a Flip 7", cells[1].describe(1, "Ben").en)
        assertEquals(listOf(34, -7, -4), scoreTable(s).totals)
        // An open player already hit shows the −15 instead of "–".
        val open = GameState.newGame(players, kind = GameKind.VENGEANCE, brutal = BrutalOptions.ALL)
            .scoreCards(1, flip7, ResultSource.SCAN, 1, bonusTarget = 2)
        assertEquals("−15", scoreTable(open).rows.single().cells[1].text().en)
        // Players: the Flip 7 player's own points, the bust's minus points.
        val uis = s.playerUis(byId)
        assertEquals(PlayerStatus.Scored(34), uis[0].status)
        assertEquals(PlayerStatus.Bust(-4), uis[2].status)
        assertEquals(listOf(34, -7, -4), uis.map { it.total })
    }
}
