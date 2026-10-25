package net.moesli.scan7.share

import android.content.Context
import android.util.Log
import net.moesli.scan7.BuildConfig
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The `Scan7Nearby` / `Scan7Frames` logcat lines, and in **debug builds** also into
 * `files/logs/nearby_log.txt` ([RotatingFileLog]: ~2 MB plus one old file), because logcat's
 * buffer is too small to read a failed session later. Debug menu → Connection log shows and shares
 * it; or `adb shell run-as <package> cat files/logs/nearby_log.txt`. Release builds never write it
 * ([install] does nothing there). Writes run on one background thread (Nearby calls back on main).
 */
object ConnectionLog {
    @Volatile
    private var log: RotatingFileLog? = null

    private val writer: ExecutorService by lazy {
        Executors.newSingleThreadExecutor { r -> Thread(r, "Scan7ConnectionLog").apply { isDaemon = true } }
    }

    fun file(context: Context): File = File(context.applicationContext.filesDir, "logs/nearby_log.txt")

    /** Starts the file log (debug builds only); idempotent. */
    fun install(context: Context) {
        if (!BuildConfig.DEBUG || log != null) return
        synchronized(this) {
            if (log == null) log = RotatingFileLog(file(context))
        }
    }

    /** The file log (debug builds), also before anything was written. */
    fun reader(context: Context): RotatingFileLog? = if (BuildConfig.DEBUG) log ?: RotatingFileLog(file(context)) else null

    fun i(tag: String, message: String) {
        Log.i(tag, message)
        write('I', tag, message)
    }

    fun w(tag: String, message: String) {
        Log.w(tag, message)
        write('W', tag, message)
    }

    private fun write(level: Char, tag: String, message: String) {
        val target = log ?: return
        writer.execute { runCatching { target.append(level, tag, message) } }
    }
}
