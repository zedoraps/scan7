package net.moesli.scan7.mptest

import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.multiplayer.ClientSession
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.HostSession
import net.moesli.scan7.multiplayer.JoinRejection
import net.moesli.scan7.multiplayer.ScorePoints
import net.moesli.scan7.multiplayer.nearby.ApiError
import net.moesli.scan7.multiplayer.nearby.Cancellable
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.multiplayer.nearby.Scheduler
import net.moesli.scan7.multiplayer.nearby.TransportStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** One "phone": a session thread (like ShareRuntime's scan7-share) that runs transports and sessions. */
class PhoneThread(name: String) : Scheduler {
    val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, name).apply { isDaemon = true } }

    override fun schedule(delayMs: Long, block: () -> Unit): Cancellable {
        val f = executor.schedule({ block() }, delayMs, TimeUnit.MILLISECONDS)
        return Cancellable { f.cancel(false) }
    }

    fun <T> on(block: () -> T): T = executor.submit(Callable { block() }).get(10, TimeUnit.SECONDS)

    fun shutdown() = executor.shutdownNow()
}

/** Waits until [condition] holds (polled on the caller's thread), else fails with [what]. */
fun eventually(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
    val until = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < until) {
        if (runCatching(condition).getOrDefault(false)) return
        Thread.sleep(20)
    }
    throw AssertionError("timed out: $what")
}

/**
 * The TCP test radio on the JVM: real sockets on localhost, real [HostSession] / [ClientSession]
 * on their own session threads. Checks that it behaves like the Nearby adapter for the sessions
 * (MULTI_DEVICE.md §6.1): token proof before any game data, reconnect with the outbox, graceful
 * frames before a disconnect, faults.
 */
class TcpTransportTest {
    private val anna = Player(1, "Anna")
    private val ben = Player(2, "Ben")
    private val players = listOf(anna, ben, Player(3, "Cleo"))
    private val link = JoinLink("sess1", "tok-secret", appId = "net.moesli.scan7.tcp")
    private val threads = mutableListOf<PhoneThread>()
    private val faults = TcpFaults()

    private fun thread(name: String) = PhoneThread(name).also { threads += it }

    @After
    fun tearDown() {
        faults.dropAll()
        threads.forEach { it.shutdown() }
    }

    private inner class Host(port: Int = 0, val maxDevices: Int = 10) {
        val t = thread("host")
        val transport = TcpHostTransport(port, link.sessionId, link.token, t, bindAddress = "127.0.0.1", faults = faults)
        val session = HostSession(link.sessionId, link.token, GameState.newGame(players, startedAt = 1), players, transport, clock = System::currentTimeMillis, maxDevices = maxDevices)

        init {
            t.on { session.start() }
            eventually("listening") { transport.boundPort > 0 }
        }

        val port get() = transport.boundPort
    }

    private inner class Guest(device: String, port: Int, joinLink: JoinLink = link, guestFaults: TcpFaults = faults) {
        val t = thread(device)
        val transport = TcpClientTransport("127.0.0.1", port, joinLink, t, faults = guestFaults, backoffMs = listOf(100L, 200L))
        val session = ClientSession(joinLink.sessionId, joinLink.token, device)

        init {
            t.on { session.attach(transport) }
        }

        val view get() = session.view.value
    }

    @Test
    fun twoGuestsJoinScoreAndConverge() {
        val h = Host()
        val a = Guest("anna", h.port)
        val b = Guest("ben", h.port)
        eventually("both joined") { a.view.status == ClientStatus.JOINED && b.view.status == ClientStatus.JOINED }
        a.t.on { a.session.perform(ScorePoints(anna.id, 1, 25)) }
        b.t.on { b.session.perform(ScorePoints(ben.id, 1, 12)) }
        eventually("converged") { a.view.seq == 2L && b.view.seq == 2L }
        assertEquals(h.t.on { h.session.state }, a.view.game)
        assertEquals(h.t.on { h.session.state }, b.view.game)
        assertEquals(25, a.view.game!!.round(1).result(anna.id).points)
        assertEquals(setOf("anna", "ben"), h.t.on { h.session.connectedDevices })
    }

    @Test
    fun wrongToken_isRefusedBeforeAnyGameData_andNotRetried() {
        val h = Host()
        val bad = Guest("mallory", h.port, joinLink = link.copy(token = "wrong"))
        eventually("refused") { bad.transport.status.value is TransportStatus.Failed }
        assertEquals(ApiError.REJECTED, (bad.transport.status.value as TransportStatus.Failed).error)
        Thread.sleep(500)
        assertEquals(1, h.transport.rejected.get())
        assertEquals(listOf("host"), h.t.on { h.session.roster.map { it.deviceId } })
        assertEquals(null, bad.view.game)
    }

    @Test
    fun drop_reconnectsByItself_andTheOutboxIsAppliedOnce() {
        val h = Host()
        val guestFaults = TcpFaults()
        val a = Guest("anna", h.port, guestFaults = guestFaults)
        eventually("joined") { a.view.status == ClientStatus.JOINED }
        guestFaults.refuse = true // no reconnect for now
        guestFaults.dropAll()
        eventually("disconnected") { a.view.status == ClientStatus.DISCONNECTED }
        eventually("host sees it offline") { h.t.on { h.session.roster.first { it.deviceId == "anna" }.connected } == false }
        a.t.on { a.session.perform(ScorePoints(anna.id, 1, 30)) }
        assertEquals(1, a.view.pending.size)
        guestFaults.refuse = false
        eventually("rejoined, outbox sent") { a.view.status == ClientStatus.JOINED && a.view.pending.isEmpty() && a.view.seq == 1L }
        assertEquals(30, h.t.on { h.session.state.round(1).result(anna.id).points })
        assertEquals(1L, h.t.on { h.session.seq })
    }

    @Test
    fun hostGone_thenBackOnTheSamePort_theGuestRejoinsByItself() {
        val h = Host()
        val a = Guest("anna", h.port)
        eventually("joined") { a.view.status == ClientStatus.JOINED }
        val port = h.port
        h.t.on { h.session.stop() } // pause: no "ended", just gone
        eventually("disconnected") { a.view.status == ClientStatus.DISCONNECTED }
        val h2 = Host(port = port)
        eventually("rejoined the new host process") { a.view.status == ClientStatus.JOINED && h2.t.on { h2.session.connectedDevices } == setOf("anna") }
    }

    @Test
    fun refuseFault_onTheHost_guestKeepsTrying_untilLetIn() {
        val h = Host()
        faults.refuse = true
        val a = Guest("anna", h.port, guestFaults = TcpFaults())
        Thread.sleep(800)
        assertEquals(null, a.view.game)
        assertTrue(a.transport.stats.value.requests >= 2)
        faults.refuse = false
        eventually("let in") { a.view.status == ClientStatus.JOINED }
    }

    @Test
    fun delayFault_keepsTheOrder_andAddsLatency() {
        val h = Host()
        val a = Guest("anna", h.port, guestFaults = TcpFaults())
        eventually("joined") { a.view.status == ClientStatus.JOINED }
        faults.delayMs = 300
        val start = System.currentTimeMillis()
        h.t.on { repeat(5) { i -> h.session.perform(ScorePoints(players[i % 3].id, 1, 10 + i)) } }
        eventually("all 5 events, in order") { a.view.seq == 5L }
        val took = System.currentTimeMillis() - start
        assertTrue("latency $took ms", took >= 300)
        assertTrue("frames must not queue behind each other's delay: $took ms", took < 1_200)
        assertEquals(h.t.on { h.session.state }, a.view.game)
    }

    @Test
    fun leave_reachesTheHostBeforeTheLinkCloses() {
        val h = Host()
        val a = Guest("anna", h.port)
        eventually("joined") { a.view.status == ClientStatus.JOINED }
        a.t.on { a.session.claim(anna.id, listOf(anna.id)) }
        eventually("claimed") { h.t.on { h.session.roster.any { it.me == anna.id } } }
        a.t.on { a.session.leave() }
        eventually("released") { h.t.on { h.session.roster.map { it.deviceId } } == listOf("host") }
        assertEquals(ClientStatus.LEFT, a.view.status)
    }

    @Test
    fun sessionFull_rejectionArrivesBeforeTheDisconnect() {
        val h = Host(maxDevices = 1)
        val a = Guest("anna", h.port)
        eventually("joined") { a.view.status == ClientStatus.JOINED }
        val b = Guest("ben", h.port)
        eventually("full") { b.view.status == ClientStatus.REJECTED }
        assertEquals(JoinRejection.SESSION_FULL, b.view.joinRejection)
    }

    @Test
    fun lostFrame_isRepairedByAResync() {
        val h = Host()
        val gf = TcpFaults()
        val a = Guest("anna", h.port, guestFaults = gf)
        eventually("joined") { a.view.status == ClientStatus.JOINED }
        gf.loseIncoming.set(1)
        h.t.on { h.session.perform(ScorePoints(ben.id, 1, 7)) }
        h.t.on { h.session.perform(ScorePoints(anna.id, 1, 8)) }
        eventually("resynced") { a.view.seq == 2L }
        assertEquals(h.t.on { h.session.state }, a.view.game)
    }

    @Test
    fun stopSharing_endedArrives_andTheGuestStopsTrying() {
        val h = Host()
        val a = Guest("anna", h.port)
        eventually("joined") { a.view.status == ClientStatus.JOINED }
        h.t.on { h.session.end() }
        eventually("ended") { a.view.status == ClientStatus.ENDED }
        h.t.on { h.session.stop() }
        eventually("stopped") { a.transport.status.value == TransportStatus.Stopped }
    }

    @Test
    fun bigSnapshot_goesThroughInOneFrame() {
        val many = (1L..10L).map { Player(it, "Player number $it with a long name") }
        val t = thread("host")
        val transport = TcpHostTransport(0, link.sessionId, link.token, t, bindAddress = "127.0.0.1", faults = faults)
        var game = GameState.newGame(many, startedAt = 1)
        repeat(30) { r -> many.forEach { p -> game = game.scorePoints(p.id, 10 + r, 1, r + 1) }; game = game.closeAndStartNext(1) }
        val session = HostSession(link.sessionId, link.token, game, many, transport, clock = System::currentTimeMillis)
        t.on { session.start() }
        eventually("listening") { transport.boundPort > 0 }
        val a = Guest("anna", transport.boundPort)
        eventually("joined with 31 rounds") { a.view.game?.rounds?.size == 31 }
    }
}
