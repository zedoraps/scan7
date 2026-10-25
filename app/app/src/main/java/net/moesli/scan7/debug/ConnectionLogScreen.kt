package net.moesli.scan7.debug

import android.content.ClipData
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import net.moesli.scan7.share.ConnectionLog
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.SecondaryButton
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type
import java.io.File

/**
 * Debug → Connection log: the last lines of the debug builds' radio file log ([ConnectionLog]:
 * every `Scan7Nearby` / `Scan7Frames` line with a timestamp, ~2 MB + one old file), Share (both
 * files as one text file through the debug-only FileProvider, src/debug/AndroidManifest.xml), Clear.
 * Also: `adb shell run-as <package> cat files/logs/nearby_log.txt`.
 */
@Composable
fun ConnectionLogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = Scan7Theme.colors
    val log = remember { ConnectionLog.reader(context) }
    var reload by remember { mutableIntStateOf(0) }
    var lines by remember { mutableStateOf(emptyList<String>()) }
    var size by remember { mutableLongStateOf(0L) }
    LaunchedEffect(reload) {
        withContext(Dispatchers.IO) {
            lines = log?.tail(SHOWN_LINES).orEmpty()
            size = log?.sizeBytes() ?: 0L
        }
    }
    DebugScaffold(title = "Connection log", subtitle = "files/logs/nearby_log.txt · ${size / 1024} KB · last ${lines.size} lines", onBack = onBack) { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
            modifier = Modifier
                .padding(padding)
                .padding(horizontal = Scan7Spacing.screenMargin),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
                // Nothing to share while the log is empty.
                PrimaryButton(
                    "Share",
                    { if (log != null) share(context, log.readAll()) },
                    Modifier.weight(1f),
                    enabled = lines.isNotEmpty(),
                    height = Scan7Spacing.minTouch,
                    textStyle = Scan7Type.text12,
                )
                SecondaryButton("Refresh", { reload++ }, Modifier.weight(1f), height = Scan7Spacing.minTouch, textStyle = Scan7Type.text12)
                SecondaryButton(
                    "Clear",
                    {
                        log?.clear()
                        reload++
                    },
                    Modifier.weight(1f),
                    height = Scan7Spacing.minTouch,
                    textStyle = Scan7Type.text12,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = true)
                    .padding(bottom = Scan7Spacing.l)
                    .background(colors.surface, RoundedCornerShape(Scan7Radii.card))
                    .border(1.dp, colors.line, RoundedCornerShape(Scan7Radii.card))
                    .padding(Scan7Spacing.s)
                    .verticalScroll(rememberScrollState(), reverseScrolling = true)
                    // Only with lines: the empty note must wrap (in a horizontal scroll it ran off the edge).
                    .then(if (lines.isEmpty()) Modifier else Modifier.horizontalScroll(rememberScrollState())),
            ) {
                if (lines.isEmpty()) Text("No lines yet: share or join a game over the radio first.", color = colors.textMuted, style = Scan7Type.text12)
                lines.forEach { Text(it, color = colors.textMuted, style = Scan7Type.text10, softWrap = false) }
            }
        }
    }
}

/** Both files as one text file in the cache, through the system share sheet. */
private fun share(context: android.content.Context, text: String) {
    if (text.isEmpty()) {
        Toast.makeText(context, "The log is empty", Toast.LENGTH_SHORT).show()
        return
    }
    val dir = File(context.cacheDir, "logs").apply { mkdirs() }
    val out = File(dir, "scan7_nearby_log.txt").apply { writeText(text) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.connectionlog", out)
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, "Scan7 connection log")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri("", uri)
    context.startActivity(Intent.createChooser(send, "Share connection log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private const val SHOWN_LINES = 400
