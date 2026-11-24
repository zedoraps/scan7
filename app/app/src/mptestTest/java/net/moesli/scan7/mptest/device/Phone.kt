package net.moesli.scan7.mptest.device

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.w3c.dom.Element
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.concurrent.thread

/** The harness itself failed (no answer from the app, adb): never counted as a known bug reproducing. */
class HarnessError(message: String) : IllegalStateException(message)

/** Ops that change the game: never sent twice. */
private val NOT_REPEATABLE = setOf("score", "bust", "undobust", "reset", "close", "next", "closenext", "reopen", "endgame", "adjust", "swap", "addplayer", "removeplayer", "playagain", "movenew", "addme")

/** Runs adb; [timeoutS] per call. Output = stdout + stderr. */
object Adb {
    val adb: String = System.getenv("ADB") ?: listOfNotNull(System.getenv("ANDROID_HOME"), System.getProperty("user.home") + "/Library/Android/sdk")
        .map { File(it, "platform-tools/adb") }.firstOrNull { it.canExecute() }?.path ?: "adb"

    fun run(vararg args: String, timeoutS: Long = 60, input: ByteArray? = null): String =
        runProcess(listOf(adb) + args, timeoutS, input, mergeStderr = true).decodeToString()

    /** Output = stdout only. */
    fun bytes(vararg args: String, timeoutS: Long = 60): ByteArray = runProcess(listOf(adb) + args, timeoutS, null, mergeStderr = false)
}

/**
 * Output of [command], which must end within [timeoutS]: else it is killed and [HarnessError] thrown.
 * Reading and writing run on their own threads: a blocked read would never get to the timeout.
 */
internal fun runProcess(command: List<String>, timeoutS: Long, input: ByteArray?, mergeStderr: Boolean): ByteArray {
    val builder = ProcessBuilder(command).redirectErrorStream(mergeStderr)
    if (!mergeStderr) builder.redirectError(File("/dev/null"))
    val p = builder.start()
    try {
        val out = ByteArrayOutputStream()
        val reader = thread(isDaemon = true) { runCatching { p.inputStream.copyTo(out) } }
        thread(isDaemon = true) { runCatching { p.outputStream.use { o -> input?.let(o::write) } } }
        if (!p.waitFor(timeoutS, TimeUnit.SECONDS)) throw HarnessError("timed out after $timeoutS s: ${command.joinToString(" ")}")
        // The process is gone: the rest of its output is in the pipe (unless a child of it still holds it open).
        reader.join(OUTPUT_WAIT_MS)
        if (reader.isAlive) throw HarnessError("output still open $OUTPUT_WAIT_MS ms after the end: ${command.joinToString(" ")}")
        return out.toByteArray()
    } finally {
        p.destroyForcibly()
    }
}

private const val OUTPUT_WAIT_MS = 10_000L

/** See [MpDeviceTest.together]. A block still running after [timeoutMs] is an error too. */
internal fun runTogether(timeoutMs: Long, blocks: List<() -> Unit>) {
    val gate = CountDownLatch(1)
    val errors = Collections.synchronizedList(mutableListOf<Throwable>())
    val threads = blocks.map { b -> thread(isDaemon = true) { gate.await(); runCatching(b).onFailure { errors += it } } }
    gate.countDown()
    val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
    threads.forEach { it.join(TimeUnit.NANOSECONDS.toMillis(until - System.nanoTime()).coerceAtLeast(1)) }
    val stuck = threads.filter { it.isAlive }
    val hung = if (stuck.isEmpty()) null else HarnessError("together: ${stuck.size} of ${threads.size} still running after $timeoutMs ms")
    val first = synchronized(errors) { errors.firstOrNull() }
    stuck.forEach { it.interrupt() }
    if (first != null) throw first.apply { hung?.let(::addSuppressed) }
    if (hung != null) throw hung
}

/** A node of a UI Automator dump: text or content description and its center on screen. */
data class UiNode(val text: String, val desc: String, val x: Int, val y: Int, val clickable: Boolean, val enabled: Boolean) {
    val label: String get() = text.ifEmpty { desc }
}

/** Shell quoting for `adb shell` (one argument). */
private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

/**
 * One emulator / phone running the debug build with the test radio (src/mptest): the control
 * receiver ([op] / [state]), the UI (UI Automator dumps, taps) and process control.
 */
class Phone(val serial: String, val pkg: String, val name: String) {
    private val json = Json { ignoreUnknownKeys = true }

    fun shell(cmd: String, timeoutS: Long = 60): String = Adb.run("-s", serial, "shell", cmd, timeoutS = timeoutS)

    /** The control receiver: `op` with string extras; returns its JSON (throws on `ok: false` unless [allowFail]). */
    fun op(op: String, vararg args: Pair<String, Any?>, allowFail: Boolean = false): JsonObject {
        val extras = args.filter { it.second != null }.joinToString(" ") { (k, v) -> "--es $k ${q(v.toString())}" }
        var data = ""
        var line = ""
        // A 2 GB emulator under memory pressure sometimes drops the first broadcast to a cold
        // process: try a few times (ops are only repeated when no answer came back).
        for (attempt in 1..3) {
            val out = shell("am broadcast -f 0x20 -n $pkg/net.moesli.scan7.mptest.MpTestReceiver --es op $op $extras", timeoutS = 30)
            line = out.lineSequence().firstOrNull { it.startsWith("Broadcast completed") } ?: ""
            data = line.substringAfter("data=\"", "").removeSuffix("\"")
            if (data.isNotEmpty() || op in NOT_REPEATABLE) break
            Thread.sleep(1_500)
        }
        if (data.isEmpty()) throw HarnessError("$name: op $op: no answer (app not running / hung?): $line")
        val obj = json.parseToJsonElement(data) as JsonObject
        if (!allowFail && obj["ok"] != JsonPrimitive(true)) throw AssertionError("$name: op $op failed: ${obj["error"]}")
        return obj
    }

    fun state(): JsonObject = op("state")

    // ---- Lifecycle -----------------------------------------------------------------------

    /** Fresh install state: data cleared, permissions granted, test radio on, "My profile" = [profile]. */
    fun reset(profile: String?, port: Int) {
        shell("am force-stop $pkg")
        shell("pm clear $pkg")
        val perms = listOf(
            "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE", "BLUETOOTH_CONNECT",
            "NEARBY_WIFI_DEVICES", "POST_NOTIFICATIONS", "ACCESS_LOCAL_NETWORK", "CAMERA",
        )
        shell(perms.joinToString("; ") { "pm grant $pkg android.permission.$it 2>/dev/null" })
        op("tcp", "on" to true, "port" to port, "host" to "127.0.0.1")
        profile?.let { op("profile", "name" to it) }
    }

    fun launch() {
        shell("am start -W -n $pkg/net.moesli.scan7.MainActivity")
    }

    /** The join link as the system camera would open it (deep link). */
    fun openLink(link: String) {
        shell("am start -W -a android.intent.action.VIEW -d ${q(link)} $pkg")
    }

    /** Process death (like Android killing a background app): nothing is cleaned up. */
    fun kill() {
        shell("am force-stop $pkg")
    }

    /** Only the process dies (low memory): Android keeps the task and restores its screen on the next [launch]. */
    fun killProcess() {
        shell("run-as $pkg kill -9 ${pid()}")
    }

    fun home() {
        shell("input keyevent KEYCODE_HOME")
        Thread.sleep(1_500) // the process lifecycle says "background" 700 ms later
    }

    fun pid(): String = shell("pidof $pkg").trim()

    /** The sharing service runs in the foreground. */
    fun shareServiceRunning(): Boolean = shell("dumpsys activity services $pkg").let { it.contains("ShareService") && it.contains("isForeground=true") }

    /** Title and text of the sharing notification, `null` = none shown. */
    fun shareNotification(): String? {
        val dump = shell("dumpsys notification --noredact")
        val record = dump.substringAfter("NotificationRecord(", "").let { "NotificationRecord($it" }.split("NotificationRecord(").firstOrNull { it.contains("pkg=$pkg ") && it.contains(" id=7 ") }
            ?: return null
        fun extra(key: String) = Regex("""android\.$key=\w+ \((.*)\)""").find(record)?.groupValues?.get(1).orEmpty()
        return "${extra("title")} · ${extra("text")}"
    }

    // ---- UI ----------------------------------------------------------------------------------

    fun dump(): List<UiNode> {
        val nodes = dumpOnce()
        // A loaded emulator (mini during training) shows the system's ANR dialog for System UI,
        // not for our app: wait it out instead of failing the test. Our own app's ANR still fails.
        if (nodes.any { it.label.startsWith("System UI isn") }) {
            nodes.firstOrNull { it.label == "Wait" }?.let { tap(it); Thread.sleep(1000); return dumpOnce() }
        }
        return nodes
    }

    private fun dumpOnce(): List<UiNode> {
        val xml = Adb.run("-s", serial, "exec-out", "uiautomator", "dump", "/dev/tty", timeoutS = 30)
        val start = xml.indexOf("<?xml")
        val end = xml.lastIndexOf("</hierarchy>")
        if (start < 0 || end < 0) return emptyList()
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.substring(start, end + "</hierarchy>".length).byteInputStream())
        val nodes = doc.getElementsByTagName("node")
        return (0 until nodes.length).map { nodes.item(it) as Element }.mapNotNull { e ->
            val b = Regex("""\[(\d+),(\d+)]\[(\d+),(\d+)]""").find(e.getAttribute("bounds"))?.groupValues?.drop(1)?.map(String::toInt) ?: return@mapNotNull null
            UiNode(e.getAttribute("text"), e.getAttribute("content-desc"), (b[0] + b[2]) / 2, (b[1] + b[3]) / 2, e.getAttribute("clickable") == "true", e.getAttribute("enabled") == "true")
        }
    }

    fun texts(): List<String> = dump().map { it.label }.filter { it.isNotEmpty() }

    private fun match(n: UiNode, label: Regex) = label.matches(n.text) || label.matches(n.desc)

    /** Waits until a node labelled [label] (text or content description, whole match) shows; returns it. */
    fun waitUi(label: Regex, timeoutMs: Long = 20_000): UiNode {
        val until = System.currentTimeMillis() + timeoutMs
        var last: List<String> = emptyList()
        while (System.currentTimeMillis() < until) {
            val nodes = dump()
            nodes.firstOrNull { match(it, label) }?.let { return it }
            last = nodes.map { it.label }.filter { it.isNotEmpty() }
            Thread.sleep(300)
        }
        throw AssertionError("$name: no '$label' on screen; showing: $last")
    }

    fun waitUi(label: String, timeoutMs: Long = 20_000) = waitUi(Regex(Regex.escape(label)), timeoutMs)

    fun hasUi(label: Regex): Boolean = dump().any { match(it, label) }

    fun tap(node: UiNode) {
        shell("input tap ${node.x} ${node.y}")
    }

    /** Taps the [index]th node labelled [label] (e.g. a name shown in two lists). */
    fun tap(label: String, index: Int = 0, timeoutMs: Long = 20_000) {
        val r = Regex(Regex.escape(label))
        val until = System.currentTimeMillis() + timeoutMs
        while (true) {
            val hits = dump().filter { match(it, r) }
            if (hits.size > index) return tap(hits[index])
            if (System.currentTimeMillis() > until) throw AssertionError("$name: no '$label' #$index to tap; showing: ${texts()}")
            Thread.sleep(300)
        }
    }

    fun back() {
        shell("input keyevent KEYCODE_BACK")
    }

    fun type(text: String) {
        shell("input text ${q(text.replace(" ", "%s"))}")
    }

    // ---- Evidence ------------------------------------------------------------------------------

    /** Connection log, state, screen and logcat into [dir] (on failure). */
    fun collect(dir: File) {
        dir.mkdirs()
        runCatching { File(dir, "$name-nearby_log.txt").writeText(shell("run-as $pkg cat files/logs/nearby_log.txt", 30)) }
        runCatching { File(dir, "$name-state.json").writeText(state().toString()) }
        runCatching { File(dir, "$name-screen.txt").writeText(texts().joinToString("\n")) }
        runCatching { File(dir, "$name-screen.png").writeBytes(Adb.bytes("-s", serial, "exec-out", "screencap", "-p")) }
        runCatching { File(dir, "$name-logcat.txt").writeText(Adb.run("-s", serial, "logcat", "-d", "-t", "3000", timeoutS = 30)) }
    }
}

// ---- JSON helpers -------------------------------------------------------------------------------

fun JsonElement?.obj(key: String): JsonObject? = (this as? JsonObject)?.get(key)?.takeIf { it != JsonNull } as? JsonObject

fun JsonElement?.str(key: String): String? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull

fun JsonElement?.int(key: String): Int? = str(key)?.toIntOrNull()

fun JsonElement?.bool(key: String): Boolean? = str(key)?.toBooleanStrictOrNull()

fun JsonElement?.list(key: String): List<String> = ((this as? JsonObject)?.get(key) as? JsonArray)?.map { (it as JsonPrimitive).content }.orEmpty()

fun JsonElement?.arr(key: String): List<JsonObject> = ((this as? JsonObject)?.get(key) as? JsonArray)?.map { it as JsonObject }.orEmpty()
