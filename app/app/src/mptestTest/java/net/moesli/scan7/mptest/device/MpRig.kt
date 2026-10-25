package net.moesli.scan7.mptest.device

import kotlinx.serialization.json.JsonObject
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.multiplayer.ClientSession
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.PlayerProfile
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.mptest.PhoneThread
import net.moesli.scan7.mptest.TcpClientTransport
import net.moesli.scan7.mptest.TcpFaults
import net.moesli.scan7.testing.KnownBugRule
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.File

/**
 * The two-device multiplayer harness (docs/dev/MULTI_DEVICE.md §11): [host] and [guest] are two
 * emulators (or phones) with the debug build and the TCP test radio; the guest reaches the host
 * through adb (`host: adb forward tcp:FWD tcp:PORT`, `guest: adb reverse tcp:PORT tcp:FWD`). Extra
 * phones ([fakeGuest]) are real [ClientSession]s on this JVM, connected to the host through the
 * same forward. Runs only when `SCAN7_MP_HOST` and `SCAN7_MP_GUEST` are set (scripts/mp-tests.sh),
 * else every test is skipped.
 *
 * On a failure both phones' connection logs, state, screen and logcat go to
 * `app/app/build/mptest/<Test>/<method>/`.
 */
abstract class MpDeviceTest {
    companion object {
        val hostSerial: String? = System.getenv("SCAN7_MP_HOST")
        val guestSerial: String? = System.getenv("SCAN7_MP_GUEST")
        val pkg: String = System.getenv("SCAN7_MP_PKG") ?: "net.moesli.scan7.tcp"

        /** The port the host phone listens on (and the guest phone connects to, through adb reverse). */
        val port: Int = System.getenv("SCAN7_MP_PORT")?.toInt() ?: 47070

        /** The Mac / CI side of the adb forward to the host phone. */
        val fwd: Int = System.getenv("SCAN7_MP_FWD")?.toInt() ?: 47071

        private var wired = false

        fun wire() {
            if (wired) return
            Adb.run("-s", hostSerial!!, "forward", "tcp:$fwd", "tcp:$port")
            Adb.run("-s", guestSerial!!, "reverse", "tcp:$port", "tcp:$fwd")
            wired = true
        }

        val outDir = File(System.getenv("SCAN7_MP_OUT") ?: "build/mptest")
    }

    lateinit var host: Phone
    lateinit var guest: Phone
    private val fakes = mutableListOf<FakeGuest>()
    private val name = TestName()

    private val collector = object : TestWatcher() {
        override fun failed(e: Throwable, d: Description) {
            if (!::host.isInitialized) return
            val dir = File(outDir, "${d.testClass.simpleName}/${d.methodName}")
            File(dir, "failure.txt").apply { parentFile.mkdirs() }.writeText(e.stackTraceToString())
            host.collect(dir)
            guest.collect(dir)
            println("mptest: evidence in ${dir.absolutePath}")
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(KnownBugRule()).around(name).around(collector)

    @Before
    fun connectPhones() {
        assumeTrue("SCAN7_MP_HOST / SCAN7_MP_GUEST not set: device tests skipped", hostSerial != null && guestSerial != null)
        wire()
        host = Phone(hostSerial!!, pkg, "host")
        guest = Phone(guestSerial!!, pkg, "guest")
        println("mptest: ${javaClass.simpleName}.${name.methodName}")
    }

    @After
    fun releaseFakes() {
        fakes.forEach { it.close() }
        fakes.clear()
        if (::host.isInitialized) runCatching { host.op("fault", "reset" to true) }
        if (::guest.isInitialized) runCatching { guest.op("fault", "reset" to true) }
    }

    // ---- Setup ---------------------------------------------------------------------------------

    /**
     * Fresh phones; the host starts a game with [players] and opens its round screen, shares it
     * (the same call as the share sheet) and returns the join link. [hostProfile] / [guestProfile]
     * `null` = no "My profile".
     */
    fun hostGame(players: List<String> = listOf("Philip", "Anna", "Ben", "Cleo"), hostProfile: String? = "Philip", guestProfile: String? = "Anna"): String {
        host.reset(hostProfile, port)
        guest.reset(guestProfile, port)
        host.op("newgame", "players" to players.joinToString(","))
        host.launch()
        host.tap("Resume")
        host.waitUi(Regex("Round 1.*"))
        val link = host.op("host").str("link")!!
        guest.launch()
        return link
    }

    /** [hostGame], then the guest joins by the link (deep link, as from the system camera) and is in. */
    fun joinedGame(players: List<String> = listOf("Philip", "Anna", "Ben", "Cleo"), guestProfile: String? = "Anna"): String {
        val link = hostGame(players, guestProfile = guestProfile)
        guest.openLink(link)
        val joined = { guest.state().obj("guest").str("status") == "JOINED" && guest.state().obj("guest").str("localGameId") != null }
        try {
            eventually("guest joined", 20_000, joined)
        } catch (e: AssertionError) {
            // Memory pressure on the 2 GB emulators can swallow the first deep link: open it once more.
            guest.openLink(link)
            eventually("guest joined (second try)", 30_000, joined)
        }
        return link
    }

    fun hostGameState(): JsonObject = host.state().obj("hostGame") ?: error("host has no game")

    fun guestGameState(): JsonObject = guest.state().obj("guestGame") ?: error("guest has no joined copy")

    fun guestInfo(): JsonObject = guest.state().obj("guest") ?: error("guest has no session")

    fun hostInfo(): JsonObject = host.state().obj("host") ?: error("host isn't sharing")

    fun result(game: JsonObject, player: String): String? = game.obj("results").str(player)

    /** On [phone]'s round screen: player sheet → Enter manually → taps [cards] (number labels); Save is left to the caller. */
    fun openManualEntry(phone: Phone, player: String, cards: List<Int>) {
        phone.tap(phone.waitUi(Regex(Regex.escape(player) + ", .*")))
        phone.tap("Enter manually")
        phone.waitUi("Cards for: $player")
        cards.forEach { c -> phone.tap(phone.dump().first { it.desc == "$c" && it.clickable || it.desc == "$c" }) }
    }

    /** A JVM "phone" joined through the host's adb forward (for 3+ phones and exact timing). */
    fun fakeGuest(link: String, device: String, profile: String? = null): FakeGuest =
        FakeGuest(JoinLink.parse(link)!!, device, profile?.let { PlayerProfile("profile-$device", it, Avatar.DEFAULT) }, fwd).also { fakes += it }

    /** Polls [condition] (every 250 ms) until it holds. */
    fun eventually(what: String, timeoutMs: Long = 20_000, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + timeoutMs
        var last: Throwable? = null
        while (System.currentTimeMillis() < until) {
            try {
                if (condition()) return
            } catch (e: Throwable) {
                last = e
            }
            Thread.sleep(250)
        }
        throw AssertionError("timed out: $what${last?.let { " (last error: ${it.message})" }.orEmpty()}")
    }

    /** Runs [blocks] at the same moment on their own threads ("two phones tap OK together"); rethrows the first error. */
    fun together(vararg blocks: () -> Unit) {
        val gate = java.util.concurrent.CountDownLatch(1)
        val errors = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
        val threads = blocks.map { b -> Thread { gate.await(); runCatching(b).onFailure { errors += it } }.apply { start() } }
        gate.countDown()
        threads.forEach { it.join(60_000) }
        errors.firstOrNull()?.let { throw it }
    }

    /** Holds [condition] for [ms] (something must NOT happen). */
    fun stays(what: String, ms: Long = 3_000, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            if (!condition()) throw AssertionError("did not hold: $what")
            Thread.sleep(300)
        }
    }

    /** The other phones and the host agree on round, results and totals (the same game). */
    fun assertConverged(timeoutMs: Long = 20_000) {
        eventually("guest copy equals the host's game", timeoutMs) {
            val h = hostGameState()
            val g = guestGameState()
            listOf("round", "closed", "results", "totals", "rounds", "players").all { h[it] == g[it] }
        }
    }
}

/** A phone simulated on the JVM: the app's [ClientSession] over the TCP test radio. */
class FakeGuest(val link: JoinLink, val device: String, profile: PlayerProfile?, port: Int) {
    val thread = PhoneThread("fake-$device")
    val faults = TcpFaults()
    var transport = TcpClientTransport("127.0.0.1", port, link, thread, faults = faults, backoffMs = listOf(300L, 600L))
        private set
    val session = ClientSession(link.sessionId, link.token, device, profile = profile)

    init {
        thread.on { session.attach(transport) }
    }

    val view get() = session.view.value

    val joined: Boolean get() = view.status == ClientStatus.JOINED

    fun <T> on(block: ClientSession.() -> T): T = thread.on { session.block() }

    fun playerId(name: String): Long = view.players.values.first { it.name == name }.id

    fun close() {
        runCatching { thread.on { session.leave() } }
        Thread.sleep(100)
        faults.dropAll()
        thread.shutdown()
    }

    /** Drops the link without leaving (radio gone); the transport reconnects by itself. */
    fun drop() = faults.dropAll()
}
