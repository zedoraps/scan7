package net.moesli.scan7.ui.gameover

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Game over with the same phones for the next game (docs/dev/MULTI_DEVICE.md §2), on the JVM. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class GameOverNextUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun host_playAgain_newGame_andStopSharingAfterAsking() {
        val taps = mutableListOf<String>()
        compose.setContent {
            Scan7Theme {
                GameOverScreen(
                    sampleGameOver(),
                    onNewGameSamePlayers = { taps += "same" },
                    onHome = { taps += "home" },
                    onScoreboard = {},
                    hostNext = HostNextUi(phones = 3, onPlayAgain = { taps += "again" }, onNewGame = { taps += "new" }, onStopSharing = { taps += "stop" }),
                )
            }
        }
        compose.onNodeWithText("3 phones stay connected").assertExists()
        // The plain "SAME PLAYERS / New game" gives way to Play again + New game (change first).
        compose.onNodeWithText("SAME PLAYERS").assertDoesNotExist()
        compose.onNode(hasContentDescription("Play again: same players, same game, starts now")).performClick()
        compose.onNode(hasContentDescription("New game: change players or options first")).performClick()
        compose.onNodeWithText("Stop sharing").performClick()
        compose.onNodeWithText("Stop sharing?").assertExists()
        compose.mainClock.advanceTimeBy(600) // the confirm button arms after 400 ms
        compose.onAllNodes(hasText("Stop sharing"))[1].performClick()
        compose.waitForIdle()
        assertEquals(listOf("again", "new", "stop"), taps)
    }

    @Test
    fun host_withNobodyConnected_saysSharingStillRuns() {
        compose.setContent {
            Scan7Theme {
                GameOverScreen(sampleGameOver(), onNewGameSamePlayers = {}, onHome = {}, onScoreboard = {}, hostNext = HostNextUi(0, {}, {}, {}))
            }
        }
        compose.onNodeWithText("Still sharing · no phone connected right now").assertExists()
    }

    @Test
    fun host_withAPausedShare_stillOffersPlayAgain_andSaysSo() {
        val taps = mutableListOf<String>()
        compose.setContent {
            Scan7Theme {
                GameOverScreen(
                    sampleGameOver(), onNewGameSamePlayers = {}, onHome = {}, onScoreboard = {},
                    hostNext = HostNextUi(0, { taps += "again" }, { taps += "new" }, {}, paused = true),
                )
            }
        }
        compose.onNodeWithText("Sharing is paused · the next game continues it").assertExists()
        compose.onNode(hasContentDescription("Play again: same players, same game, starts now")).performClick()
        compose.onNode(hasContentDescription("New game: change players or options first")).performClick()
        assertEquals(listOf("again", "new"), taps)
    }

    @Test
    fun guest_waitsForTheHostsNextGame() {
        var left = false
        compose.setContent {
            Scan7Theme {
                GameOverScreen(
                    sampleGameOver(),
                    onNewGameSamePlayers = null,
                    onHome = {},
                    onScoreboard = {},
                    onSavePlayers = {},
                    onLeave = { left = true },
                    guestNext = GuestNextUi(message = "Waiting for the next game on Philip's phone…", waiting = true),
                )
            }
        }
        compose.onNodeWithText("Waiting for the next game on Philip's phone…").assertExists()
        compose.onNodeWithText("You switch over by yourself when it starts.").assertExists()
        compose.onNodeWithText("Save players to my list").assertExists()
        compose.onNodeWithText("New game with these players").assertDoesNotExist()
        compose.onNodeWithText("Leave game").performClick()
        assertEquals(true, left)
    }

    @Test
    fun guest_hostGone_offersToPlayOnWithoutIt() {
        val taps = mutableListOf<String>()
        compose.setContent {
            Scan7Theme {
                GameOverScreen(
                    sampleGameOver(),
                    onNewGameSamePlayers = null,
                    onHome = {},
                    onScoreboard = {},
                    onSavePlayers = { taps += "save" },
                    guestNext = GuestNextUi(
                        message = "Philip's phone stopped sharing the game",
                        waiting = false,
                        onStartOwn = { taps += "own" },
                        onTakeOver = { taps += "take" },
                    ),
                )
            }
        }
        compose.onNodeWithText("Philip's phone stopped sharing the game").assertExists()
        compose.onNodeWithText("They don't move over by themselves", substring = true).assertExists()
        compose.onNodeWithText("New game with these players").performClick()
        compose.onNodeWithText("Take over as host").performClick()
        compose.onNodeWithText("Save players").performClick()
        assertEquals(listOf("own", "take", "save"), taps)
    }
}
