package net.moesli.scan7.share

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.Scan7Database
import net.moesli.scan7.data.ShareSessionEntity
import net.moesli.scan7.data.upgrade.HOST_STATE_V020
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.multiplayer.ClientSession
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.ClientTransport
import net.moesli.scan7.multiplayer.Decoded
import net.moesli.scan7.multiplayer.HOST_DEVICE
import net.moesli.scan7.multiplayer.HelloRejected
import net.moesli.scan7.multiplayer.HostSession
import net.moesli.scan7.multiplayer.HostTransport
import net.moesli.scan7.multiplayer.JoinRejection
import net.moesli.scan7.multiplayer.PROTOCOL_VERSION
import net.moesli.scan7.multiplayer.PeerId
import net.moesli.scan7.multiplayer.WireCodec
import net.moesli.scan7.multiplayer.nearby.Cancellable
import net.moesli.scan7.multiplayer.nearby.FakeConnectionsApi
import net.moesli.scan7.multiplayer.nearby.FakeNearbyMedium
import net.moesli.scan7.multiplayer.nearby.JoinCompat
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.multiplayer.nearby.NearbyClientTransport
import net.moesli.scan7.multiplayer.nearby.NearbyHostTransport
import net.moesli.scan7.multiplayer.nearby.Scheduler
import net.moesli.scan7.multiplayer.nearby.TransportStatus
import net.moesli.scan7.ui.text.en
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * An updated phone and one still on protocol 1 (v0.1.0 to v0.2.0) meet (docs/dev/UPGRADE.md): the join is
 * refused, the phone says who must update, nothing searches or notifies any more and nothing is lost.
 * The updated phone is the app's own [ShareRuntime] on a real database; the old one is a bare session
 * with protocol 1's codec, both over the fake Nearby radio.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ProtocolMismatchTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val thread = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "two-protocols") }
    private val medium = FakeNearbyMedium(maxPayloadBytes = 2048, autoPost = { block -> thread.execute(block) })
    private val scheduler = Scheduler { delayMs, block ->
        val task = thread.schedule(block, delayMs, TimeUnit.MILLISECONDS)
        Cancellable { task.cancel(false) }
    }
    private val phones = mutableListOf<Phone>()
    private val old = WireCodec(version = 1)

    private class FakeRadio(val api: FakeConnectionsApi) : RadioSupport {
        override val available = true

        /** The foreground service with its notification. */
        @Volatile
        var service = false

        @Volatile
        var joins = 0

        override fun missingPermissions(context: Context) = emptyList<String>()

        override fun host(context: Context, link: JoinLink, scheduler: Scheduler): RadioLink<HostTransport> {
            val t = NearbyHostTransport(api, SERVICE, link.sessionId, link.token, scheduler, flushDelayMs = 10)
            return RadioLink(t, t.status)
        }

        override fun join(context: Context, link: JoinLink, scheduler: Scheduler): RadioLink<ClientTransport> {
            joins++
            val t = NearbyClientTransport(api, SERVICE, link, scheduler, backoffMs = listOf(20L, 40L, 80L), flushDelayMs = 10, connectTimeoutMs = 2_000)
            return RadioLink(t, t.status)
        }

        override fun sessionActive(context: Context, active: Boolean): Boolean {
            service = active
            return true
        }
    }

    private inner class Phone {
        val db: Scan7Database = Room.inMemoryDatabaseBuilder(context, Scan7Database::class.java).allowMainThreadQueries().build()
        var repo = GameRepository(db)
        var radio = FakeRadio(onThread { medium.api() })

        @Volatile
        var offset = 0L
        private val clock = { System.currentTimeMillis() + offset }
        var runtime = ShareRuntime(context, repo, radio, thread, clock)
        val host get() = runtime.state.value.host
        val guest get() = runtime.state.value.guest

        /** The app is updated or its process dies: a new start on the same database. */
        fun restart() {
            onThread {
                runtime.killForTest()
                medium.kill(radio.api)
            }
            repo = GameRepository(db)
            radio = FakeRadio(onThread { medium.api() })
            runtime = ShareRuntime(context, repo, radio, thread, clock)
        }

        fun open(gameId: Long) = runBlocking { runtime.continueSaved(gameId).join() }

        fun background() = runBlocking { runtime.setForeground(false).join() }

        fun later(minutes: Int) {
            offset += minutes * 60_000L
            runBlocking { runtime.checkIdle().join() }
        }

        fun session(gameId: Long): ShareSessionEntity? = runBlocking { repo.shareSession(gameId) }

        /** The radio does nothing: it neither looks for phones nor is it linked to one. */
        val silent: Boolean
            get() = onThread { radio.api.connectedTo.isEmpty() && radio.api.discovering == null && radio.api.advertising == null }
    }

    private fun <T> onThread(block: () -> T): T = thread.submit(block).get()

    private fun phone() = Phone().also { phones += it }

    @After
    fun close() {
        phones.forEach { p ->
            runBlocking { p.runtime.leave().join(); p.runtime.stopHosting().join() }
            p.db.close()
        }
        thread.shutdownNow()
    }

    private fun await(what: String, condition: () -> Boolean) {
        repeat(300) {
            if (runCatching(condition).getOrDefault(false)) return
            Thread.sleep(20)
        }
        throw AssertionError("Timed out waiting for: $what")
    }

    /** Anna, Ben, Cleo on the host phone; the guest phone joined as Anna. Both on today's protocol. */
    private inner class Game {
        val hostPhone = phone()
        val guestPhone = phone()
        val ids = runBlocking { listOf("Anna", "Ben", "Cleo").map { hostPhone.repo.addPlayer(it) } }
        val game = runBlocking { hostPhone.repo.startGame(ids) }
        val link: JoinLink
        val local: Long
        val localAnna: Long

        init {
            hostPhone.runtime.host(game, LinkMode.RADIO)
            await("hosting") { hostPhone.host != null }
            link = hostPhone.host!!.link
            guestPhone.runtime.join(link, LinkMode.RADIO)
            await("joined") { guestPhone.guest?.status == ClientStatus.JOINED && guestPhone.guest?.localGameId != null }
            local = guestPhone.guest!!.localGameId!!
            localAnna = guestPhone.guest!!.players.values.single { it.name == "Anna" }.id
            guestPhone.runtime.claim(localAnna, listOf(localAnna), null, force = false)
            await("claimed") { hostPhone.host?.scannedBy?.keys == setOf(ids[0]) }
        }
    }

    private fun annaOnTheHost(g: Game) = runBlocking { g.hostPhone.repo.loadGame(g.game)!!.currentRound.result(g.ids[0]).status }

    /** A v0.2.0 host of the session [link] (its radio's phone is returned). */
    private fun oldHost(link: JoinLink): FakeConnectionsApi = onThread {
        val api = medium.api()
        val players = listOf(Player(1, "Anna"), Player(2, "Ben"), Player(3, "Cleo"))
        HostSession(
            sessionId = link.sessionId, token = link.token, initial = GameState.newGame(players), players = players,
            transport = NearbyHostTransport(api, SERVICE, link.sessionId, link.token, scheduler, flushDelayMs = 10),
            clock = { 0L }, codec = old,
        ).start()
        api
    }

    // ---- Updated guest, old host ------------------------------------------------------------------

    @Test
    fun updatedGuest_rejoinsAnOldHost_isToldTheHostMustUpdate_andEverythingWaits() {
        val g = Game()
        g.hostPhone.restart() // the host's app is gone (it will come back as the old version)
        await("guest lost the host") { g.guestPhone.guest?.status != ClientStatus.JOINED }
        g.guestPhone.restart() // updated
        g.guestPhone.open(g.local)
        await("session back") { g.guestPhone.guest != null }
        runBlocking { g.guestPhone.repo.bust(g.local, g.localAnna) } // not sent yet
        await("pending") { g.guestPhone.guest?.pending == 1 }
        val used = g.guestPhone.session(g.local)!!.updatedAt

        val hostApi = oldHost(g.link)
        await("refused") { g.guestPhone.guest?.status == ClientStatus.REJECTED }
        val guest = g.guestPhone.guest!!
        assertEquals(JoinRejection.VERSION_MISMATCH, guest.joinRejection)
        assertEquals(1, guest.hostProtocol)
        assertEquals(
            "This game was shared from an older Scan7. Update Scan7 on the host's phone.",
            ShareText.joinRejection(guest.joinRejection!!, guest.hostProtocol).en,
        )

        // No search loop and no notification, also while its screens ask again and again.
        val joins = g.guestPhone.radio.joins
        await("radio silent") { g.guestPhone.silent }
        await("no notification") { !g.guestPhone.radio.service }
        repeat(3) {
            g.guestPhone.open(g.local)
            Thread.sleep(200)
        }
        assertEquals(joins, g.guestPhone.radio.joins)
        assertEquals(1, onThread { g.guestPhone.radio.api.calls.count { it == "requestConnection" } })
        assertTrue(g.guestPhone.silent)
        g.guestPhone.background()
        g.guestPhone.later(60)
        assertFalse(g.guestPhone.radio.service)
        assertEquals(ClientStatus.REJECTED, g.guestPhone.guest?.status)

        // Nothing is lost: the copy, the claim, the score that wasn't sent. The refusal doesn't keep the session fresh.
        assertEquals(3, runBlocking { g.guestPhone.repo.loadGame(g.local)!! }.seats.size)
        assertEquals(1, g.guestPhone.guest!!.pending)
        assertEquals(used, g.guestPhone.session(g.local)!!.updatedAt)

        // The host is updated too: the next start of the guest's app joins again with its claim and the score.
        onThread { medium.kill(hostApi) }
        g.hostPhone.open(g.game)
        await("host back") { g.hostPhone.host != null }
        g.guestPhone.restart()
        g.guestPhone.open(g.local)
        await("rejoined") { g.guestPhone.guest?.status == ClientStatus.JOINED && g.guestPhone.guest?.pending == 0 }
        await("the waiting score arrived") { annaOnTheHost(g) == ResultStatus.BUST }
        assertEquals(setOf(g.ids[0]), g.hostPhone.host!!.scannedBy.keys)
        assertEquals(setOf(g.localAnna), g.guestPhone.guest!!.myScans)
    }

    @Test
    fun updatedGuest_neverJoinedBefore_meetsAnOldHost() {
        // A code without a version (not from any released app) is tried; the host then refuses.
        val link = JoinLink.parse("${JoinLink.SCHEME}://join?s=abc234defg&t=dG9r")!!
        assertNull(JoinCompat.check(link, context.packageName))
        oldHost(link)
        val p = phone()
        p.runtime.join(link, LinkMode.RADIO)
        await("refused") { p.guest?.status == ClientStatus.REJECTED }
        assertEquals(1, p.guest!!.hostProtocol)
        await("radio silent") { p.silent }
        await("no notification") { !p.radio.service }
        assertNull(p.guest!!.localGameId) // no copy of a game it can't play
        assertEquals(0, runBlocking { p.repo.pastGames.first() }.size)
        // Back on the Join screen ends it.
        runBlocking { p.runtime.cancelJoin(link).join() }
        assertNull(p.guest)
    }

    /** The bytes a v0.2.0 host answers with, whatever today's encoder would write. */
    @Test
    fun rejectionOfAV020Host_readsAndStopsTheSession() {
        val session = ClientSession("s", "t", "guest-1")
        val transport = object : ClientTransport {
            lateinit var listener: ClientTransport.Listener
            var disconnects = 0
            val sent = mutableListOf<ByteArray>()

            override fun start(listener: ClientTransport.Listener) {
                this.listener = listener
            }

            override fun send(frame: ByteArray) {
                sent += frame
            }

            override fun disconnect() {
                disconnects++
            }
        }
        session.attach(transport)
        transport.listener.onConnected()
        assertEquals(PROTOCOL_VERSION, (old.decode(transport.sent.single()) as Decoded.Message).version) // protocol 1 reads today's hello
        transport.listener.onFrame(plain("""{"v":1,"m":{"type":"hello_rejected","reason":"VERSION_MISMATCH","hostProtocol":1}}"""))
        transport.listener.onDisconnected()
        assertEquals(ClientStatus.REJECTED, session.view.value.status)
        assertEquals(1, session.view.value.hostProtocol)
        assertEquals(1, transport.disconnects)
        assertEquals(1, transport.sent.size)
    }

    // ---- Old guest, updated host ------------------------------------------------------------------

    private fun oldGuest(link: JoinLink, deviceId: String): Triple<ClientSession, NearbyClientTransport, FakeConnectionsApi> = onThread {
        val api = medium.api()
        val transport = NearbyClientTransport(api, SERVICE, link, scheduler, backoffMs = listOf(20L, 40L, 80L), flushDelayMs = 10, connectTimeoutMs = 2_000)
        val session = ClientSession(link.sessionId, link.token, deviceId, codec = old)
        session.attach(transport)
        Triple(session, transport, api)
    }

    @Test
    fun oldGuest_meetsAnUpdatedHost_isToldToUpdate_theHostSharesOn() {
        val g = Game()
        val device = runBlocking { g.guestPhone.repo.deviceId() }
        // The guest's phone turns out to be on the old version (its claim was made before).
        onThread {
            g.guestPhone.runtime.killForTest()
            medium.kill(g.guestPhone.radio.api)
        }
        await("guest gone") { g.hostPhone.host?.guests?.single()?.connected == false }
        val known = oldGuest(g.link, device)
        val stranger = oldGuest(g.link, "another-old-phone")
        for ((session, transport, api) in listOf(known, stranger)) {
            await("refused") { session.view.value.status == ClientStatus.REJECTED }
            assertEquals(JoinRejection.VERSION_MISMATCH, session.view.value.joinRejection)
            assertEquals(PROTOCOL_VERSION, session.view.value.hostProtocol)
            await("link closed") { onThread { api.connectedTo.isEmpty() } }
            Thread.sleep(300) // a retry would start within the backoff
            assertEquals(1, onThread { api.calls.count { it == "requestConnection" } })
            assertTrue(transport.status.value is TransportStatus.Stopped)
        }
        // The text an old guest gets: its own "Update Scan7 on this phone"; ours for a newer host says the same.
        assertEquals(
            "Update Scan7 on this phone to join this game.",
            ShareText.joinRejection(JoinRejection.VERSION_MISMATCH, hostProtocol = PROTOCOL_VERSION, ownProtocol = 1).en,
        )

        // The host goes on sharing; the known phone keeps its claim, the stranger never was in the game.
        val host = g.hostPhone.host!!
        assertEquals(listOf(device), host.guests.map { it.deviceId })
        assertFalse(host.guests.single().connected)
        assertEquals(setOf(g.ids[0]), host.scannedBy.keys)
        assertTrue(onThread { g.hostPhone.radio.api.advertising != null })
        assertTrue(g.hostPhone.radio.service)
        assertEquals(ResultStatus.OPEN, annaOnTheHost(g))

        // Refused phones don't count as connected: alone in the background the host pauses as always.
        g.hostPhone.background()
        g.hostPhone.later(31)
        await("paused") { g.hostPhone.host == null && !g.hostPhone.radio.service && g.hostPhone.silent }
        assertEquals("HOST", g.hostPhone.session(g.game)!!.role)
    }

    /** The bytes of a v0.2.0 hello (no profile) at an updated host. */
    @Test
    fun helloOfAV020Guest_getsAnAnswerItCanRead() {
        val players = listOf(Player(1, "Anna"), Player(2, "Ben"))
        val transport = object : HostTransport {
            lateinit var listener: HostTransport.Listener
            val sent = mutableListOf<ByteArray>()
            val disconnected = mutableListOf<PeerId>()

            override fun start(listener: HostTransport.Listener) {
                this.listener = listener
            }

            override fun send(peer: PeerId, frame: ByteArray) {
                sent += frame
            }

            override fun disconnect(peer: PeerId) {
                disconnected += peer
            }
        }
        val host = HostSession("s", "t", GameState.newGame(players), players, transport, clock = { 0L })
        host.start()
        val peer = PeerId("p")
        transport.listener.onPeerConnected(peer)
        transport.listener.onFrame(peer, plain("""{"v":1,"m":{"type":"hello","sessionId":"s","token":"t","deviceId":"guest-1"}}"""))
        val answer = (old.decode(transport.sent.single()) as Decoded.Message).message
        assertEquals(HelloRejected(JoinRejection.VERSION_MISMATCH, PROTOCOL_VERSION), answer)
        assertEquals(listOf(peer), transport.disconnected)
        assertEquals(listOf(HOST_DEVICE), host.roster.map { it.deviceId })
        // What it would send next isn't taken either.
        transport.listener.onFrame(peer, plain("""{"v":1,"m":{"type":"intent","intentId":"i","baseSeq":0,"action":{"type":"bust","playerId":1,"round":1}}}"""))
        assertEquals(ResultStatus.OPEN, host.state.status(1))
    }

    // ---- Saved sessions across the update ---------------------------------------------------------

    /** A game shared with v0.2.0 goes on with the same code after the update, now saying protocol 2. */
    @Test
    fun hostSessionSavedByV020_sharesOnWithTheSameCode() {
        val p = phone()
        val ids = runBlocking { listOf("Anna", "Ben", "Cleo").map { p.repo.addPlayer(it) } } // 1, 2, 3 as in the saved state
        val game = runBlocking { p.repo.startGame(ids) }
        runBlocking { p.repo.saveShareSession(ShareSessionEntity(game, "HOST", "abcdefghjk", "dG9rZW4", HOST_STATE_V020, System.currentTimeMillis())) }
        assertNull(p.host) // nothing starts by itself
        p.open(game)
        await("shared again") { p.host != null }
        val host = p.host!!
        assertEquals("abcdefghjk" to "dG9rZW4", host.link.sessionId to host.link.token)
        assertEquals(PROTOCOL_VERSION, host.link.version)
        assertTrue(host.link.toUri(), host.link.toUri().contains("v=$PROTOCOL_VERSION&"))
        assertEquals(listOf("guest-1"), host.guests.map { it.deviceId })
        assertEquals(setOf(ids[2]), host.scannedBy.keys)

        // Its guest, updated too, comes back with the claim.
        val api = onThread { medium.api() }
        val session = onThread {
            ClientSession("abcdefghjk", "dG9rZW4", "guest-1").also {
                it.attach(NearbyClientTransport(api, SERVICE, host.link, scheduler, backoffMs = listOf(20L), flushDelayMs = 10, connectTimeoutMs = 2_000))
            }
        }
        await("back") { session.view.value.status == ClientStatus.JOINED }
        assertEquals(listOf(ids[2]), session.view.value.roster.single { it.deviceId == "guest-1" }.scans)
    }

    private fun plain(json: String): ByteArray = byteArrayOf(WireCodec.PLAIN) + json.encodeToByteArray()

    private companion object {
        const val SERVICE = "net.moesli.scan7.test.mp"
    }
}
