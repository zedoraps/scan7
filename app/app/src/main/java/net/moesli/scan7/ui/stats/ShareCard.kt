package net.moesli.scan7.ui.stats

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Own class: the debug build has its own plain FileProvider (connection log), and a class can be only one provider. */
class StoryShareProvider : FileProvider()

/** Folder (in the cache) of shared story cards; the only files the app's FileProvider can hand out (res/xml/share_paths.xml). */
private const val SHARE_DIR = "story"

/** Shared cards are deleted on the first share after this: the app they went to has read them by then. */
internal const val SHARED_KEPT_MS = 3_600_000L

/**
 * What [layer] shows as a bitmap drawn by the GPU; `null` if the system can't. Compose says non-null, but
 * it is `Bitmap.createBitmap(Picture)`: Android renders that with its own hardware renderer and returns
 * null without a frame (drawing switched off as on ATD emulators, a lost GPU context, no graphics memory).
 */
internal suspend fun captureCard(layer: GraphicsLayer): Bitmap? = try {
    if (layer.size == IntSize.Zero) null else layer.toImageBitmap().asAndroidBitmap() as Bitmap?
} catch (e: CancellationException) {
    throw e
} catch (e: RuntimeException) {
    Log.w("ShareCard", "capturing a story card failed", e)
    null
}

/** The fallback for [captureCard]: an image the next draw pass fills without the GPU ([drawInto]). */
internal class SoftwareCard(size: IntSize) {
    val image = ImageBitmap(size.width, size.height)
    private val drawn = CompletableDeferred<Unit>()

    val isDrawn: Boolean get() = drawn.isCompleted

    fun setDrawn() = drawn.complete(Unit)

    /** The image once a draw pass filled it; `null` if none comes (the screen went away). */
    suspend fun await(): Bitmap? = withTimeoutOrNull(SOFTWARE_DRAW_TIMEOUT_MS) { drawn.await() }?.let { image.asAndroidBitmap() }
}

private const val SOFTWARE_DRAW_TIMEOUT_MS = 2_000L

/** Draws [block] into [target] instead of on the screen. Layers in it draw themselves in software there. */
internal fun DrawScope.drawInto(target: ImageBitmap, block: DrawScope.() -> Unit) {
    val context = drawContext
    val canvas = context.canvas
    val size = context.size
    context.canvas = androidx.compose.ui.graphics.Canvas(target)
    context.size = Size(target.width.toFloat(), target.height.toFloat())
    try {
        block()
    } finally {
        context.canvas = canvas
        context.size = size
    }
}

/**
 * Opens Android's share sheet with the story [card] on [ground] as a PNG; `false` if that failed (no
 * [card], no space, no app to share with). No permission and no network: the file is in the app's cache,
 * readable only by the app the user picks.
 */
internal suspend fun shareCard(context: Context, card: Bitmap?, ground: Color, title: String): Boolean = try {
    val file = withContext(Dispatchers.IO) {
        // The captured layer is a hardware bitmap with transparent gaps: draw it on the ground.
        val software = card?.copy(Bitmap.Config.ARGB_8888, false) ?: throw IOException("no software copy of the card")
        val image = Bitmap.createBitmap(software.width, software.height, Bitmap.Config.ARGB_8888)
        Canvas(image).apply {
            drawColor(ground.toArgb())
            drawBitmap(software, 0f, 0f, null)
        }
        newShareFile(File(context.cacheDir, SHARE_DIR), System.currentTimeMillis()).also { f ->
            val written = f.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (!written) throw IOException("could not write the card")
        }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, title))
    true
} catch (e: IOException) {
    Log.w("ShareCard", "sharing a story card failed", e)
    false
} catch (e: ActivityNotFoundException) {
    Log.w("ShareCard", "no share sheet", e)
    false
}

/**
 * A new file in [dir] (created if needed) for the card shared at [now], never one that another app
 * may still be reading; files of shares more than [SHARED_KEPT_MS] ago are deleted.
 */
internal fun newShareFile(dir: File, now: Long): File {
    if (!dir.isDirectory && !dir.mkdirs()) throw IOException("no folder $dir")
    dir.listFiles().orEmpty().filter { now - it.lastModified() > SHARED_KEPT_MS }.forEach { it.delete() }
    return generateSequence(0) { it + 1 }
        .map { File(dir, if (it == 0) "rewind-$now.png" else "rewind-$now-$it.png") }
        .first { it.createNewFile() }
}
