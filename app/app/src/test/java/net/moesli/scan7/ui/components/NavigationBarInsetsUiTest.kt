package net.moesli.scan7.ui.components

import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.DeviceInfo
import net.moesli.scan7.multiplayer.DeviceLabel
import net.moesli.scan7.multiplayer.HOST_DEVICE
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.share.GuestInfo
import net.moesli.scan7.share.LinkMode
import net.moesli.scan7.ui.round.NoRoundActions
import net.moesli.scan7.ui.round.RoundScreen
import net.moesli.scan7.ui.round.toRoundUiState
import net.moesli.scan7.ui.share.ClaimScreen
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Bottom buttons stay clear of a 3-button navigation bar (48 dp, edge-to-edge): the window reports
 * the bar as a navigation-bar inset and every bottom button must end above it (JVM, Robolectric).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class NavigationBarInsetsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val navBar = 48.dp

    @Test
    fun contentWithBottomBar_keepsItsButtonAboveTheBar() {
        showWithNavigationBar {
            Column(Modifier.fillMaxSize()) {
                ContentWithBottomBar(bottomBar = { PrimaryButton("Bottom", {}, Modifier.fillMaxWidth()) }) {
                    Text("Content")
                }
            }
        }
        assertAboveNavigationBar("Bottom")
    }

    @Test
    fun roundScreen_keepsScanNextAboveTheBar() {
        val players = listOf(Player(1, "Anna"), Player(2, "Ben"))
        val state = GameSnapshot(GameState.newGame(players), players.associateBy { it.id }, null).toRoundUiState()
        showWithNavigationBar { RoundScreen(state, NoRoundActions) }
        assertAboveNavigationBar("Close\nround")
    }

    @Test
    fun claimScreen_keepsDoneAboveTheBar() {
        val players = listOf(Player(1, "Anna"), Player(2, "Ben"))
        val guest = GuestInfo(
            link = JoinLink("abcdefghij", "t"), mode = LinkMode.IN_PROCESS, deviceId = "me", status = ClientStatus.JOINED,
            localGameId = 7, host = DeviceLabel.OfPlayer("Philip"), me = DeviceInfo("me"), myPlayer = null,
            othersMe = emptyMap(), myScans = emptySet(), scannedBy = emptyMap(), myEntries = emptySet(),
            players = players.associateBy { it.id }, pending = 0, refusal = null, claimRejection = null, joinRejection = null,
            labels = mapOf(HOST_DEVICE to DeviceLabel.OfPlayer("Philip")),
        )
        showWithNavigationBar { ClaimScreen(guest, onDone = { _, _, _, _ -> }, onDismiss = {}) }
        assertAboveNavigationBar("Done")
    }

    /** Shows [content] and then reports a [navBar]-high navigation bar to its view, as an edge-to-edge window does. */
    private fun showWithNavigationBar(content: @Composable () -> Unit) {
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            Scan7Theme { content() }
        }
        val bottom = with(compose.density) { navBar.roundToPx() }
        compose.runOnIdle {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, bottom))
                .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                .build()
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        compose.waitForIdle()
    }

    private fun assertAboveNavigationBar(text: String) {
        val screenBottom = compose.onRoot().getBoundsInRoot().bottom
        val buttonBottom = compose.onNodeWithText(text, useUnmergedTree = true).getBoundsInRoot().bottom
        assertTrue("\"$text\" ends at $buttonBottom, the navigation bar starts at ${screenBottom - navBar}", buttonBottom <= screenBottom - navBar)
    }
}
