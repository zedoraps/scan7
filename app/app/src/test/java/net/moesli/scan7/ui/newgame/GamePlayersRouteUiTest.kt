package net.moesli.scan7.ui.newgame

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.Scan7Database
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Round menu → Players while the lineup changes under it (a guest adds themselves on their phone), in the real route. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class GamePlayersRouteUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), Scan7Database::class.java)
        .allowMainThreadQueries()
        .build()
    private val repo = GameRepository(db)
    private val ids = runBlocking { listOf("Anna", "Ben", "Cleo", "Dora", "Eve").map { repo.addPlayer(it) } }
    private val game = runBlocking { repo.startGame(ids.take(3)) }
    private var done = 0
    private var left = 0

    @After
    fun close() = db.close()

    private val anna get() = ids[0]
    private val ben get() = ids[1]
    private val cleo get() = ids[2]
    private val dora get() = ids[3]
    private val eve get() = ids[4]

    private fun show(tester: StateRestorationTester? = null) {
        val content: @Composable () -> Unit = {
            Scan7Theme { GamePlayersRoute(game, onDone = { done++ }, onBack = { left++ }, repository = repo) }
        }
        if (tester != null) tester.setContent(content) else compose.setContent(content)
        waitFor(playing("Cleo"))
    }

    private fun row(name: String) = hasContentDescription("$name, ", substring = true) and isToggleable()

    private fun playing(name: String) = row(name) and isOn()

    private fun waitFor(matcher: SemanticsMatcher) = waitUntil { exists(matcher) }

    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(10_000) { condition() }

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun tick(name: String) = compose.onNode(row(name)).performScrollTo().performClick()

    private fun tap(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()

    private val seats = hasText("Seats")

    private fun seated() = runBlocking { repo.loadGame(game)!!.playerIds.toSet() }

    private fun guestAdds(id: Long) = runBlocking { repo.addPlayerToGame(game, id) }

    @Test
    fun joinedWhileOnSeats_staysInTheGame() {
        show()
        tick("Eve")
        waitFor(playing("Eve"))
        tap("Done")
        waitFor(seats)
        guestAdds(dora)
        // Back on the picker with both ticked: the host's Eve and Dora, who just joined.
        waitFor(playing("Dora"))
        waitFor(playing("Eve"))
        tap("Done")
        waitFor(seats)
        tap("Done")
        waitUntil { done == 1 }
        assertEquals(ids.toSet(), seated())
    }

    @Test
    fun joinedWhilePicking_staysTicked_andDoneWithoutAChangeGoesBack() {
        show()
        guestAdds(dora)
        // The row says so either way (ticked, or on the old code "Leaves the game").
        waitUntil { exists(playing("Dora")) || exists(hasText("Leaves the game", substring = true)) }
        tap("Done")
        waitUntil { left == 1 || exists(seats) }
        assertEquals("nothing changed by the host: no Seats step", 1, left)
        assertEquals(setOf(anna, ben, cleo, dora), seated())
    }

    @Test
    fun leftMeanwhile_staysAway_theHostsUntickedPlayerStaysUnticked() {
        guestAdds(dora)
        show()
        tick("Eve")
        waitFor(playing("Eve"))
        tick("Ben")
        waitFor(hasText("Remove"))
        compose.mainClock.advanceTimeBy(1_000) // the confirmation's arm delay
        tap("Remove")
        waitFor(hasText("Leaves the game", substring = true))
        runBlocking { repo.removePlayerFromGame(game, dora) }
        waitUntil { !exists(playing("Dora")) }
        tap("Done")
        waitFor(seats)
        tap("Done")
        waitUntil { done == 1 }
        assertEquals(setOf(anna, cleo, eve), seated())
    }

    @Test
    fun joinedBeforeARecreation_isStillTickedAfterIt() {
        val tester = StateRestorationTester(compose)
        show(tester)
        tick("Eve")
        waitFor(playing("Eve"))
        guestAdds(dora)
        tester.emulateSavedInstanceStateRestore()
        waitFor(playing("Dora"))
        waitFor(playing("Eve"))
        assertEquals(setOf(anna, ben, cleo, dora), seated())
    }
}
