package net.moesli.scan7.share

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Text log in [file] that keeps at most about [maxBytes]: when the file is full it becomes
 * `<name>.1.txt` (the one old file kept; the previous old file goes) and a new one starts.
 * Lines: `2026-10-25 14:03:01.123 I Scan7Nearby: message` (technical, like logcat). Plain Kotlin
 * (java.io) and thread-safe; the caller keeps it off the main thread ([ConnectionLog]).
 */
class RotatingFileLog(
    val file: File,
    private val maxBytes: Long = MAX_BYTES,
    private val clock: () -> Long = System::currentTimeMillis,
    timeZone: TimeZone = TimeZone.getDefault(),
) {
    /** The previous file, kept after one rotation. */
    val oldFile: File = File(file.parentFile, file.nameWithoutExtension + ".1." + file.extension.ifEmpty { "txt" })

    private val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).apply { this.timeZone = timeZone }

    @Synchronized
    fun append(level: Char, tag: String, message: String) {
        file.parentFile?.mkdirs()
        if (file.length() >= maxBytes) rotate()
        file.appendText("${format.format(Date(clock()))} $level $tag: ${message.replace('\n', ' ')}\n")
    }

    @Synchronized
    private fun rotate() {
        oldFile.delete()
        if (!file.renameTo(oldFile)) file.delete()
    }

    /** The last [n] lines, oldest first, across the old and the current file. */
    @Synchronized
    fun tail(n: Int): List<String> {
        val current = if (file.exists()) file.readLines() else emptyList()
        if (current.size >= n) return current.takeLast(n)
        val old = if (oldFile.exists()) oldFile.readLines() else emptyList()
        return (old + current).takeLast(n)
    }

    /** Old file first; only those that exist. */
    @Synchronized
    fun files(): List<File> = listOf(oldFile, file).filter { it.exists() }

    @Synchronized
    fun sizeBytes(): Long = files().sumOf { it.length() }

    @Synchronized
    fun clear() {
        oldFile.delete()
        file.delete()
    }

    /** Both files as one text (old first), for sharing. */
    @Synchronized
    fun readAll(): String = files().joinToString("") { it.readText() }

    companion object {
        const val MAX_BYTES = 2L * 1024 * 1024
    }
}
