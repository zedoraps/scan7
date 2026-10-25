package net.moesli.scan7.ui.round

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

private class TieSnackbarVisuals(override val message: String) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction: Boolean = false
    override val duration: SnackbarDuration = SnackbarDuration.Long
}

/**
 * "Tie! One more round · Anna and Ben at 212" as a Material 3 snackbar (the Bust toast's
 * [ToastPanel] look) when a round played because of a tie starts ([message] set for [round]).
 * Once per round: the round number shown last is saved, so coming back from the camera or a
 * rotation doesn't bring it up again. The progress strip keeps saying "Tie! One more round".
 */
@Composable
internal fun TieSnackbarHost(round: Int, message: String?, modifier: Modifier = Modifier) {
    val host = remember { SnackbarHostState() }
    var shownFor by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(round, message) {
        if (message == null) {
            host.currentSnackbarData?.dismiss()
            return@LaunchedEffect
        }
        if (shownFor == round) return@LaunchedEffect
        shownFor = round
        host.showSnackbar(TieSnackbarVisuals(message))
    }
    SnackbarHost(hostState = host, modifier = modifier) { snackbar ->
        ToastPanel(snackbar.visuals.message, action = null, actionDescription = "", onAction = {})
    }
}
