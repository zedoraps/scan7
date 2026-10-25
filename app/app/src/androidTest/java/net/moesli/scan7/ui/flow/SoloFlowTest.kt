package net.moesli.scan7.ui.flow

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import net.moesli.scan7.R
import net.moesli.scan7.game.GameKind
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Home → Solo challenge (its own setup, not New game) → Start → the round screen with one player. */
@RunWith(AndroidJUnit4::class)
class SoloFlowTest : FlowTest() {
    private fun openCard(name: String) =
        hasContentDescription("$name, ${plural(R.plurals.points, 0)}, ${str(R.string.a11y_player_open)}", substring = true)

    /** A player row of the solo setup ("Anna, Amber avatar, …"), tappable. */
    private fun soloRow(name: String) = hasContentDescription("$name, ", substring = true) and hasClickActionMatcher()

    @Test
    fun home_soloChallenge_pickPlayer_vengeance_start_roundWithOnePlayer() {
        io {
            addPlayer("Anna")
            addPlayer("Ben")
        }
        launch()
        clickLabel(str(R.string.home_solo))
        waitForText(str(R.string.solo_challenge, 200))
        // Nobody to default to (no profile, no solo game yet): pick from the list.
        waitForText(str(R.string.solo_pick_player))
        rule.onNode(labeled(str(R.string.seats_start))).assertIsNotEnabled()
        click(soloRow("Ben"))
        waitForText(str(R.string.solo_change))
        rule.onNode(labeled(str(R.string.seats_start))).assertIsEnabled()
        click(hasContentDescription(str(R.string.game_vengeance)))
        clickLabel(str(R.string.seats_start))

        // Straight to the round screen (no seats step), one open player.
        waitFor(openCard("Ben"))
        val game = io { activeGame.first() }!!
        assertEquals(listOf("Ben"), game.seatedPlayers.map { it.name })
        assertEquals(GameKind.VENGEANCE, game.state.kind)
        assertEquals(200, game.state.target)
    }

    @Test
    fun soloSetup_startsWithTheLastSoloPlayer_andShowsTheirBest() {
        io {
            addPlayer("Anna")
            val ben = addPlayer("Ben")
            val past = startGame(listOf(ben))
            scorePoints(past, ben, 120)
            closeRoundAndStartNext(past)
            scorePoints(past, ben, 90)
            closeRoundAndStartNext(past)
        }
        launch()
        clickLabel(str(R.string.home_solo))
        waitForText(str(R.string.solo_best, plural(R.plurals.rounds, 2, 2)))
        waitForText(str(R.string.solo_change))
        clickLabel(str(R.string.seats_start))

        waitFor(openCard("Ben"))
        val game = io { activeGame.first() }!!
        assertEquals(listOf("Ben"), game.seatedPlayers.map { it.name })
        assertEquals(GameKind.FLIP7, game.state.kind)
    }
}
