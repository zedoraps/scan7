package net.moesli.scan7.ui.share

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.moesli.scan7.data.AppGraph

/**
 * A screen inside game [gameId] (scan camera, round menu, scoreboard, Game over; the round screen does
 * the same and asks for the permissions): its saved session continues while it is on top (U12, docs/dev/MULTI_DEVICE.md
 * §4.9), also after Android killed the app and restored this screen, or after an idle pause. Silent
 * and only with the radio permissions granted. Without it a scan confirmed on a restored camera hit
 * the read-only joined copy (lost) or never reached the guests.
 */
@Composable
fun ResumeSavedSession(gameId: Long, enabled: Boolean = true) {
    val context = LocalContext.current
    val permissions = remember { RadioPermissionRequest(context) }
    val runtime = remember { AppGraph.share(context) }
    val share by runtime.state.collectAsStateWithLifecycle()
    val idle = share.host == null && share.guest.let { it == null || it.over || it.paused }
    LaunchedEffect(gameId, idle, enabled) {
        if (enabled && idle && runtime.radioAvailable && permissions.missing().isEmpty()) runtime.continueSaved(gameId)
    }
}
