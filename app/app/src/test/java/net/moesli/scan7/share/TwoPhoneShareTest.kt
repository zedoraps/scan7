package net.moesli.scan7.share

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.Scan7Database
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.AvatarCatalog
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.multiplayer.AvatarProblem
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.ClientTransport
import net.moesli.scan7.multiplayer.HostSession
import net.moesli.scan7.multiplayer.HostTransport
import net.moesli.scan7.multiplayer.JoinRejection
import net.moesli.scan7.multiplayer.PROTOCOL_VERSION
import net.moesli.scan7.multiplayer.WireCodec
import net.moesli.scan7.multiplayer.nearby.Cancellable
import net.moesli.scan7.multiplayer.nearby.FakeConnectionsApi
import net.moesli.scan7.multiplayer.nearby.FakeNearbyMedium
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.multiplayer.nearby.NearbyClientTransport
import net.moesli.scan7.multiplayer.nearby.NearbyHostTransport
import net.moesli.scan7.multiplayer.nearby.Scheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.Executors

/**
 * Two phones, each with its own database and [ShareRuntime], over a fake Nearby radio (the real
 * Nearby transports on [FakeNearbyMedium]). An app restart is simulated like process death: the
 * old runtime and its radio vanish without cleaning up, and a new [GameRepository] + runtime start
 * on the same database (routers and scan filters are in memory, like in the app). [Phone.open] is
 * what the round screen does when the game is opened.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TwoPhoneShareTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** One session thread for both phones: the fake radio isn't thread-safe (Nearby posts to one thread too). */
    private val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "two-phones") }
    private val medium = FakeNearbyMedium(maxPayloadBytes = 2048, autoPost = { block -> thread.execute(block) })
    private val phones = mutableListOf<Phone>()

    private class FakeRadio(val api: FakeConnectionsApi) : RadioSupport {
        override val available = true
        var active = false
        var joins = 0

        override fun missingPermissions(context: Context) = emptyList<String>()

        override fun host(context: Context, link: JoinLink, scheduler: Scheduler): RadioLink<HostTransport> {
            val t = NearbyHostTransport(api, SERVICE, link.sessionId, link.token, scheduler, flushDelayMs = 10)
            return RadioLink(t, t.status)
        }

        override fun join(context: Context, link: JoinLink, scheduler: Scheduler): RadioLink<ClientTransport> {
            joins++
            val t = NearbyClientTransport(
                api, SERVICE, link, scheduler,
                backoffMs = listOf(20L, 40L, 80L), flushDelayMs = 10, connectTimeoutMs = 2_000,
            )
            return RadioLink(t, t.status)
        }

        override fun sessionActive(context: Context, active: Boolean): Boolean {
            this.active = active
            return true
        }
    }

    private inner class Phone {
        val db: Scan7Database = Room.inMemoryDatabaseBuilder(context, Scan7Database::class.java).allowMainThreadQueries().build()
        var repo = GameRepository(db)
        var radio = FakeRadio(onThread { medium.api() })

        /** This phone's clock ahead of the real one. */
        @Volatile
        var offset = 0L
        private val clock = { System.currentTimeMillis() + offset }
        var runtime = ShareRuntime(context, repo, radio, thread, clock)

        val host get() = runtime.state.value.host
        val guest get() = runtime.state.value.guest

        /** The app process dies and is started again (same database, everything in memory is gone). */
        fun restart() {
            onThread {
                runtime.killForTest()
                medium.kill(radio.api)
            }
            repo = GameRepository(db)
            radio = FakeRadio(onThread { medium.api() })
            runtime = ShareRuntime(context, repo, radio, thread, clock)
        }

        /** The user opens the game (Home → Resume, or Android restored its screen): its saved session continues. */
        fun open(gameId: Long) = runBlocking { runtime.continueSaved(gameId).join() }

        /** [open] a joined copy: rejoins. */
        fun rejoinSaved(localGameId: Long) {
            assertEquals("GUEST", runBlocking { repo.shareSession(localGameId) }!!.role)
            open(localGameId)
        }

        /** [open] its own game with a saved HOST session: shares it again. */
        fun resumeHosting(gameId: Long) {
            assertEquals("HOST", runBlocking { repo.shareSession(gameId) }!!.role)
            open(gameId)
        }

        fun background() = runBlocking { runtime.setForeground(false).join() }

        fun foreground() = runBlocking { runtime.setForeground(true).join() }

        fun later(minutes: Int) {
            offset += minutes * 60_000L
            runBlocking { runtime.checkIdle().join() }
        }

        fun calls(name: String) = onThread { radio.api.calls.count { it == name } }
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

    private fun await(what: String, condition: suspend () -> Boolean) = runBlocking {
        repeat(300) {
            if (runCatching { condition() }.getOrDefault(false)) return@runBlocking
            Thread.sleep(20)
        }
        throw AssertionError("Timed out waiting for: $what")
    }

    /** Host phone with Anna, Ben, Cleo; the guest phone joined and is Anna. Returns the ids. */
    private inner class Game {
        val hostPhone = phone()
        val guestPhone = phone()
        val anna: Long
        val ben: Long
        val game: Long

        init {
            val r = hostPhone.repo
            val ids = runBlocking { listOf(r.addPlayer("Anna"), r.addPlayer("Ben"), r.addPlayer("Cleo")) }
            anna = ids[0]
            ben = ids[1]
            game = runBlocking { r.startGame(ids) }
            hostPhone.runtime.host(game, LinkMode.RADIO)
            await("hosting") { hostPhone.host != null }
            guestPhone.runtime.join(hostPhone.host!!.link, LinkMode.RADIO)
            await("joined") { guestPhone.guest?.status == ClientStatus.JOINED && guestPhone.guest?.localGameId != null }
            guestPhone.runtime.claim(localAnna, listOf(localAnna), null, force = false)
            await("claimed") { hostPhone.host?.scannedBy?.keys == setOf(anna) }
        }

        val local get() = guestPhone.guest!!.localGameId!!
        val localAnna get() = guestPhone.guest!!.players.values.single { it.name == "Anna" }.id
        val localBen get() = guestPhone.guest!!.players.values.single { it.name == "Ben" }.id
        fun hostTotal(player: Long) = runBlocking { hostPhone.repo.loadGame(game)!!.total(player) }
    }

    @Test
    fun guestRestart_itsScansReachTheHostAgain() {
        // Field-test bug: after a restart the rejoined copy wasn't routed, Bust / scans hit the read-only copy.
        val g = Game()
        val local = g.local
        val localAnna = g.localAnna
        g.guestPhone.restart()
        g.guestPhone.rejoinSaved(local)
        await("rejoined") { g.guestPhone.guest?.status == ClientStatus.JOINED }
        assertEquals(local, g.guestPhone.guest!!.localGameId)
        assertEquals(setOf(localAnna), g.guestPhone.guest!!.myScans) // claims kept

        runBlocking { g.guestPhone.repo.scorePoints(local, localAnna, 14) }
        await("host stored the scan") { g.hostTotal(g.anna) == 14 }
        await("mirrored") { runBlocking { g.guestPhone.repo.loadGame(local)!!.total(localAnna) } == 14 }
    }

    @Test
    fun scansInARow_keepTheOneRadioLink() {
        // Field test 2026-10-19: the guest linked again on every scan (new endpoint, same phone).
        val g = Game()
        val local = g.local
        val requests = { onThread { g.guestPhone.radio.api.calls.count { it == "requestConnection" } } }
        assertEquals(1, requests())
        runBlocking { g.guestPhone.repo.scorePoints(local, g.localAnna, 12) }
        await("first scan") { g.hostTotal(g.anna) == 12 }
        // A guest may bust a player it doesn't scan (decided 2026-10-19).
        runBlocking { g.guestPhone.repo.bust(local, g.localBen) }
        await("bust") { runBlocking { g.hostPhone.repo.loadGame(g.game)!!.currentRound.result(g.ben).status } == net.moesli.scan7.game.ResultStatus.BUST }
        Thread.sleep(300) // a relink would start within the backoff
        assertEquals(1, requests())
        assertEquals(1, g.guestPhone.radio.joins)
        assertEquals(ClientStatus.JOINED, g.guestPhone.guest!!.status)
        assertEquals(1, g.hostPhone.host!!.guests.size)
    }

    @Test
    fun guestRestart_whileTheHostIsGone_scansWaitAndArriveWhenTheHostResumes() {
        val g = Game()
        val local = g.local
        val localAnna = g.localAnna
        g.hostPhone.restart() // host app killed: the guest loses the link
        await("guest lost the host") { g.guestPhone.guest?.status != ClientStatus.JOINED }
        g.guestPhone.restart()
        g.guestPhone.rejoinSaved(local)
        await("guest session back") { g.guestPhone.guest != null }

        // No snapshot yet: the scan still goes into the outbox instead of failing on the phone.
        runBlocking { g.guestPhone.repo.bust(local, localAnna) }
        await("pending") { g.guestPhone.guest?.pending == 1 }

        g.hostPhone.resumeHosting(g.game) // same code
        await("guest rejoined") { g.guestPhone.guest?.status == ClientStatus.JOINED && g.guestPhone.guest?.pending == 0 }
        assertTrue(runBlocking { g.hostPhone.repo.loadGame(g.game)!!.currentRound.result(g.anna).status == net.moesli.scan7.game.ResultStatus.BUST })
        assertEquals(setOf(g.anna), g.hostPhone.host!!.scannedBy.keys)
    }

    @Test
    fun hostRestart_beforeAnyScore_keepsTheGuestsClaims() {
        // Joins and claims were only saved with the next applied action: a restart forgot them.
        val g = Game()
        g.hostPhone.restart()
        g.hostPhone.resumeHosting(g.game)
        await("guest back") { g.hostPhone.host?.guests?.singleOrNull()?.connected == true }
        assertEquals(setOf(g.anna), g.hostPhone.host!!.scannedBy.keys)
        await("guest still scans Anna") { g.guestPhone.guest?.myScans == setOf(g.localAnna) }
    }

    @Test
    fun stopSharing_stopsTheRadio_andTheGuestStaysOut() {
        val g = Game()
        val local = g.local
        val localAnna = g.localAnna
        runBlocking { g.hostPhone.runtime.stopHosting().join() }
        // Over the radio too, the "ended" frame gets out before the links close: the guest knows the
        // host stopped (its Game over offers to go on without it) and stops searching.
        await("guest told") { g.guestPhone.guest?.status == ClientStatus.ENDED }
        assertTrue(onThread { "stopAdvertising" in g.hostPhone.radio.api.calls })
        assertTrue(!g.hostPhone.radio.active)
        assertNull(runBlocking { g.hostPhone.repo.shareSession(g.game) })
        await("guest radio off") { !g.guestPhone.radio.active }
        await("saved rejoin forgotten") { runBlocking { g.guestPhone.repo.shareSession(local) } == null }

        // The copy is read-only now; nothing reaches the host.
        assertTrue(runCatching { runBlocking { g.guestPhone.repo.scorePoints(local, localAnna, 9) } }.isFailure)
        Thread.sleep(500)
        assertEquals(0, g.hostTotal(g.anna))
        assertEquals(ClientStatus.ENDED, g.guestPhone.guest?.status)
    }

    @Test
    fun stopSharing_afterPlayAgain_aTapDuringTheFlush_staysInTheRunningGame() {
        // Until the radio has sent "ended" (500 ms), the next game's taps still went through the old
        // route, whose store fell back to the first shared game: a finished game was overwritten.
        val g = Game()
        val r = g.hostPhone.repo
        runBlocking {
            r.scorePoints(g.game, g.anna, 40)
            r.scorePoints(g.game, g.ben, 30)
            r.closeRoundAndStartNext(g.game)
            r.endGame(g.game)
        }
        val before = runBlocking { r.loadGame(g.game)!!.copy(scanOnly = null) }
        val next = runBlocking { r.playAgain(g.game) }
        g.hostPhone.runtime.hostMovedTo(next)
        await("moved") { g.hostPhone.host?.gameId == next && g.hostPhone.host?.guests?.single()?.connected == true }
        val stop = g.hostPhone.runtime.stopHosting()
        await("the flush: the guest is told") { g.guestPhone.guest?.status == ClientStatus.ENDED }
        assertTrue("still flushing", stop.isActive)
        val tap = runCatching { runBlocking { r.bust(next, g.anna) } }
        assertEquals(before, runBlocking { r.loadGame(g.game)!!.copy(scanOnly = null) })
        tap.getOrThrow()
        assertEquals(net.moesli.scan7.game.ResultStatus.BUST, runBlocking { r.loadGame(next)!!.currentRound.result(g.anna).status })
        runBlocking { stop.join() }
        // The plain local path afterwards: every open player is offered again.
        assertEquals(null, runBlocking { r.loadGame(next)!!.scanOnly })
        runBlocking { r.scorePoints(next, g.ben, 5) }
        assertEquals(5, runBlocking { r.loadGame(next)!!.total(g.ben) })
    }

    /** Runs [block] while [p]'s database can't be written (a slow phone): what it sees meanwhile comes in one burst. */
    private fun whileItsDatabaseIsBusy(p: Phone, block: () -> Unit) {
        val busy = java.util.concurrent.CountDownLatch(1)
        val done = java.util.concurrent.CountDownLatch(1)
        val writer = Thread {
            p.db.runInTransaction {
                busy.countDown()
                done.await()
            }
        }
        writer.start()
        busy.await()
        try {
            block()
        } finally {
            done.countDown()
            writer.join()
        }
    }

    @Test
    fun theLastRoundAndStopSharing_inOneBurst_theGuestsCopyIsFinished() {
        val g = Game()
        val local = g.local
        val localAnna = g.localAnna
        val r = g.hostPhone.repo
        whileItsDatabaseIsBusy(g.guestPhone) {
            runBlocking {
                r.scorePoints(g.game, g.anna, 220)
                r.bust(g.game, g.ben)
                r.closeRound(g.game)
            }
            assertTrue(runBlocking { r.loadGame(g.game)!!.isOver })
            runBlocking { g.hostPhone.runtime.stopHosting().join() }
        }
        await("guest told") { g.guestPhone.guest?.status == ClientStatus.ENDED }
        await("saved rejoin forgotten") { runBlocking { g.guestPhone.repo.shareSession(local) } == null }
        await("the copy keeps the last state") { runBlocking { g.guestPhone.repo.loadGame(local)!! }.let { it.isOver && it.total(localAnna) == 220 } }
        // Still read-only, and nothing to rejoin.
        assertTrue(runCatching { runBlocking { g.guestPhone.repo.scorePoints(local, localAnna, 9, round = 1) } }.isFailure)
        assertNull(runBlocking { g.guestPhone.repo.shareSession(local) })
    }

    @Test
    fun theLastEntryAndTheRemoval_inOneBurst_theGuestsCopyHasIt() {
        val g = Game()
        val local = g.local
        val localAnna = g.localAnna
        val device = g.guestPhone.guest!!.deviceId
        whileItsDatabaseIsBusy(g.guestPhone) {
            runBlocking {
                g.hostPhone.repo.scorePoints(g.game, g.anna, 12)
                g.hostPhone.repo.scorePoints(g.game, g.anna, 33)
                g.hostPhone.runtime.removeGuest(device).join()
            }
            Thread.sleep(200) // the frames arrive
        }
        await("removed") { g.guestPhone.guest?.joinRejection == JoinRejection.REMOVED }
        await("saved session gone") { runBlocking { g.guestPhone.repo.shareSession(local) } == null }
        await("the last entry") { runBlocking { g.guestPhone.repo.loadGame(local)!!.total(localAnna) } == 33 }
        assertNull(runBlocking { g.guestPhone.repo.shareSession(local) })
    }

    @Test
    fun aPausedShare_isNoEnd_theGuestKeepsTrying() {
        val g = Game()
        // Joining another game over the radio pauses sharing (same code later): no "ended" for the guests.
        runBlocking { g.hostPhone.runtime.retryHosting(g.game).join() }
        Thread.sleep(300)
        assertTrue(g.guestPhone.guest?.status != ClientStatus.ENDED)
        await("back") { g.guestPhone.guest?.status == ClientStatus.JOINED }
    }

    @Test
    fun removedPhone_forgetsItsSavedRejoin_andMayJoinAgainByScanning() {
        val g = Game()
        val local = g.local
        val device = g.guestPhone.guest!!.deviceId
        g.hostPhone.runtime.removeGuest(device)
        await("removed") { g.guestPhone.guest?.joinRejection == JoinRejection.REMOVED }
        await("saved session gone") { runBlocking { g.guestPhone.repo.shareSession(local) } == null }
        assertTrue(!g.guestPhone.radio.active)
        // The copy is read-only now (no router).
        assertTrue(runCatching { runBlocking { g.guestPhone.repo.scorePoints(local, g.localAnna, 3) } }.isFailure)

        g.guestPhone.runtime.join(g.hostPhone.host!!.link, LinkMode.RADIO)
        await("joined again") { g.guestPhone.guest?.status == ClientStatus.JOINED }
        assertEquals(local, g.guestPhone.guest!!.localGameId) // the same copy
        runBlocking { g.guestPhone.repo.scorePoints(local, g.localBen, 6) }
        await("scored after rejoining") { g.hostTotal(g.ben) == 6 }
    }

    /** A host on another protocol (not updated yet) shares the session of [link]; returns its radio. */
    private fun oldHost(link: JoinLink): FakeConnectionsApi = onThread {
        val api = medium.api()
        val timer = java.util.Timer(true)
        val scheduler = Scheduler { delayMs, block ->
            val task = object : java.util.TimerTask() {
                override fun run() {
                    if (!thread.isShutdown) thread.execute(block)
                }
            }
            timer.schedule(task, delayMs)
            Cancellable { task.cancel() }
        }
        val players = listOf(Player(1, "Anna"), Player(2, "Ben"))
        HostSession(
            sessionId = link.sessionId, token = link.token, initial = GameState.newGame(players), players = players,
            transport = NearbyHostTransport(api, SERVICE, link.sessionId, link.token, scheduler, flushDelayMs = 10),
            clock = { 0L }, codec = WireCodec(version = PROTOCOL_VERSION - 1),
        ).start()
        api
    }

    private fun Phone.storedPlayers(): Int = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM players").use { it.moveToFirst(); it.getInt(0) }

    @Test
    fun refusedByAnOldHost_thenItIsUpdated_scanningTheCodeAgainContinuesTheSession() {
        val g = Game()
        val local = g.local
        val localAnna = g.localAnna
        val link = g.hostPhone.host!!.link
        g.hostPhone.restart()
        await("guest lost the host") { g.guestPhone.guest?.status != ClientStatus.JOINED }
        runBlocking { g.guestPhone.repo.scorePoints(local, localAnna, 14) }
        await("pending") { g.guestPhone.guest?.pending == 1 }
        val players = g.guestPhone.storedPlayers()
        val hostApi = oldHost(link)
        await("refused") { g.guestPhone.guest?.status == ClientStatus.REJECTED }
        assertEquals(JoinRejection.VERSION_MISMATCH, g.guestPhone.guest!!.joinRejection)

        // The host is updated; this app still runs and scans the code again (that went through "leave":
        // the saved session and the score were dropped and the players created a second time).
        onThread { medium.kill(hostApi) }
        g.hostPhone.resumeHosting(g.game)
        g.guestPhone.runtime.join(link, LinkMode.RADIO)
        await("rejoined") { g.guestPhone.guest?.status == ClientStatus.JOINED && g.guestPhone.guest?.pending == 0 }
        await("the waiting score arrived") { g.hostTotal(g.anna) == 14 }
        assertNull(g.guestPhone.guest!!.refusal)
        assertEquals(setOf(g.anna), g.hostPhone.host!!.scannedBy.keys)
        assertEquals(setOf(localAnna), g.guestPhone.guest!!.myScans)
        assertEquals(local, g.guestPhone.guest!!.localGameId)
        assertEquals(players, g.guestPhone.storedPlayers())
        assertEquals(1, g.hostPhone.host!!.guests.size)
        runBlocking { g.guestPhone.repo.resetToOpen(local, localAnna) }
        await("still its own entry") { g.hostTotal(g.anna) == 0 }
    }

    @Test
    fun refusedByAnOldHost_sharingItsOwnGame_keepsTheUnsentScore() {
        val g = Game()
        val local = g.local
        val localAnna = g.localAnna
        val link = g.hostPhone.host!!.link
        g.hostPhone.restart()
        await("guest lost the host") { g.guestPhone.guest?.status != ClientStatus.JOINED }
        runBlocking { g.guestPhone.repo.scorePoints(local, localAnna, 14) }
        await("pending") { g.guestPhone.guest?.pending == 1 }
        val hostApi = oldHost(link)
        await("refused") { g.guestPhone.guest?.status == ClientStatus.REJECTED }
        val own = runBlocking { g.guestPhone.repo.startGame(listOf(g.guestPhone.repo.addPlayer("Dan"), g.guestPhone.repo.addPlayer("Eve"))) }
        g.guestPhone.runtime.host(own, LinkMode.RADIO)
        await("shares its own game") { g.guestPhone.host?.gameId == own }
        assertNull(g.guestPhone.guest)
        runBlocking { g.guestPhone.runtime.stopHosting().join() }
        onThread { medium.kill(hostApi) }
        g.hostPhone.resumeHosting(g.game)
        g.guestPhone.rejoinSaved(local)
        await("the waiting score arrived") { g.hostTotal(g.anna) == 14 }
        assertEquals(setOf(g.anna), g.hostPhone.host!!.scannedBy.keys)
    }

    @Test
    fun anUnreadableSavedRejoin_startsOverInTheSameCopy_withoutARejoinLoop() {
        val g = Game()
        val local = g.local
        val link = g.hostPhone.host!!.link
        g.hostPhone.restart()
        await("guest lost the host") { g.guestPhone.guest?.status != ClientStatus.JOINED }
        onThread { g.guestPhone.runtime.killForTest(); medium.kill(g.guestPhone.radio.api) }
        runBlocking { g.guestPhone.repo.run { saveShareSession(shareSession(local)!!.copy(stateJson = "{not json")) } }
        g.guestPhone.restart()
        g.guestPhone.rejoinSaved(local)
        await("searching") { g.guestPhone.guest != null }
        assertEquals(local, g.guestPhone.guest!!.localGameId)
        // Refused: the copy's screens ask again and again, nothing searches.
        val hostApi = oldHost(link)
        await("refused") { g.guestPhone.guest?.status == ClientStatus.REJECTED }
        val joins = g.guestPhone.radio.joins
        repeat(3) {
            g.guestPhone.open(local)
            Thread.sleep(100)
        }
        assertEquals(joins, g.guestPhone.radio.joins)
        // Host and app are back: the same copy, and its scans reach the host.
        onThread { medium.kill(hostApi) }
        g.hostPhone.resumeHosting(g.game)
        g.guestPhone.runtime.join(link, LinkMode.RADIO)
        await("rejoined") { g.guestPhone.guest?.status == ClientStatus.JOINED && g.guestPhone.guest?.players?.size == 3 }
        assertEquals(local, g.guestPhone.guest!!.localGameId)
        await("mirrored") { runBlocking { g.guestPhone.repo.loadGame(local)!! }.playerIds.contains(g.localAnna) }
        runBlocking { g.guestPhone.repo.scorePoints(local, g.localAnna, 6) }
        await("the scan arrived") { g.hostTotal(g.anna) == 6 }
    }

    @Test
    fun joinAgain_withTheSameCode_reconnectsWithoutLeaving() {
        val g = Game()
        val local = g.local
        val localAnna = g.localAnna
        g.hostPhone.restart()
        await("guest lost the host") { g.guestPhone.guest?.status != ClientStatus.JOINED }
        runBlocking { g.guestPhone.repo.scorePoints(local, localAnna, 21) }
        await("pending") { g.guestPhone.guest?.pending == 1 }

        // "Not connected · Join again" → scan the same code: a new radio link, nothing released.
        g.guestPhone.runtime.join(g.guestPhone.guest!!.link, LinkMode.RADIO)
        await("second radio link") { g.guestPhone.radio.joins == 2 }
        g.hostPhone.resumeHosting(g.game)
        await("rejoined") { g.guestPhone.guest?.status == ClientStatus.JOINED && g.guestPhone.guest?.pending == 0 }
        assertEquals(21, g.hostTotal(g.anna))
        assertEquals(setOf(g.anna), g.hostPhone.host!!.scannedBy.keys) // no Leave was sent
        assertEquals(local, g.guestPhone.guest!!.localGameId)
    }

    @Test
    fun aScanForARoundTheHostClosed_isRefusedAsClosed_notPutIntoTheNextRound() {
        val g = Game()
        val local = g.local
        val localAnna = g.localAnna
        runBlocking { g.hostPhone.repo.closeRoundAndStartNext(g.game) }
        await("round 2 on the guest") { runBlocking { g.guestPhone.repo.loadGame(local)!!.currentRound.number } == 2 }
        // The camera opened in round 1 (the scan screen keeps that round) and confirms now.
        runBlocking { g.guestPhone.repo.scorePoints(local, localAnna, 30, round = 1) }
        await("refusal") { g.guestPhone.guest?.refusal != null }
        assertTrue(g.guestPhone.guest!!.refusal!!.roundClosed)
        val hostGame = runBlocking { g.hostPhone.repo.loadGame(g.game)!! }
        assertTrue(hostGame.currentRound.result(g.anna).isOpen)
        assertEquals(0, hostGame.total(g.anna))
    }

    @Test
    fun samePlayersNewGame_thenAGuestRestart_rejoinsTheNewGame() {
        val g = Game()
        val firstCopy = g.local
        runBlocking { g.hostPhone.repo.endGame(g.game) }
        val next = runBlocking { g.hostPhone.repo.startGame(listOf(g.anna, g.ben)) }
        g.hostPhone.runtime.hostMovedTo(next)
        await("new copy") { g.guestPhone.guest?.localGameId.let { it != null && it != firstCopy } }
        val newCopy = g.local
        await("old saved session gone") { runBlocking { g.guestPhone.repo.shareSession(firstCopy) } == null }

        g.guestPhone.restart()
        g.guestPhone.rejoinSaved(newCopy)
        await("rejoined") { g.guestPhone.guest?.status == ClientStatus.JOINED }
        runBlocking { g.guestPhone.repo.scorePoints(newCopy, g.localAnna, 8) }
        await("scored in the new game") { runBlocking { g.hostPhone.repo.loadGame(next)!!.total(g.anna) } == 8 }
    }

    @Test
    fun deletingTheGames_stopsSharing_andTheJoinedCopyStaysDeleted() {
        val g = Game()
        val local = g.local
        // Guest: Home → delete the joined copy while the session is live.
        runBlocking {
            g.guestPhone.runtime.forgetGame(local)
            g.guestPhone.repo.deleteGame(local)
        }
        assertNull(g.guestPhone.guest)
        runBlocking { g.hostPhone.repo.scorePoints(g.game, g.ben, 5) }
        Thread.sleep(300)
        assertTrue(runBlocking { g.guestPhone.repo.pastGames.first() }.none { it.isJoined })
        await("host sees the guest leave") { g.hostPhone.host?.guests?.isEmpty() == true }

        // Host: deleting the shared game stops sharing first.
        runBlocking {
            g.hostPhone.runtime.forgetGame(g.game)
            g.hostPhone.repo.deleteGame(g.game)
        }
        assertNull(g.hostPhone.host)
        assertTrue(onThread { "stopAdvertising" in g.hostPhone.radio.api.calls })
    }

    @Test
    fun roleSwitch_joiningPausesSharing_sharingLeavesTheJoinedGame() {
        val g = Game()
        // The guest phone shares a game of its own: it leaves the joined one first (radio: one role).
        val own = runBlocking {
            val r = g.guestPhone.repo
            r.startGame(listOf(r.addPlayer("Zoe"), r.addPlayer("Yann")))
        }
        g.guestPhone.runtime.host(own, LinkMode.RADIO)
        await("guest phone hosts") { g.guestPhone.host != null && g.guestPhone.guest == null }
        await("host sees it leave") { g.hostPhone.host?.guests?.isEmpty() == true }

        // The first host joins it: its own sharing pauses (radio off, saved session and code kept).
        val code = runBlocking { g.hostPhone.repo.shareSession(g.game) }!!.sessionId
        g.hostPhone.runtime.join(g.guestPhone.host!!.link, LinkMode.RADIO)
        await("first host is now a guest") { g.hostPhone.guest?.status == ClientStatus.JOINED && g.hostPhone.host == null }
        assertTrue(onThread { "stopAdvertising" in g.hostPhone.radio.api.calls })
        assertEquals(code, runBlocking { g.hostPhone.repo.shareSession(g.game) }?.sessionId)

        // Back to its own game (leaving the joined one): sharing resumes with the same QR code.
        runBlocking { g.hostPhone.runtime.leave().join() }
        g.hostPhone.resumeHosting(g.game)
        await("shares again") { g.hostPhone.host != null }
        assertEquals(code, g.hostPhone.host!!.link.sessionId)
    }

    @Test
    fun guestChangesItsAvatar_theHostKeepsIt_andEditsOnTheHostReachTheGuest() {
        val g = Game()
        // Avatars nobody has yet (players get a random one).
        val taken = runBlocking { g.hostPhone.repo.players.first().map { it.avatar } }
        val (grin, wink) = AvatarCatalog.faces.map { Avatar(it, "dots", "sand") }.filter { it !in taken }
        assertEquals(setOf(g.localAnna), g.guestPhone.guest!!.avatarPlayers) // Anna only, not Ben
        g.guestPhone.runtime.setAvatar(g.localAnna, grin)
        await("host stored it") { g.hostPhone.repo.players.first().single { it.id == g.anna }.avatar == grin }
        await("joined copy shows it") { g.guestPhone.repo.observeGame(g.local).first()!!.players.getValue(g.localAnna).avatar == grin }

        // Ben isn't this phone's: refused, nothing changes on the host.
        g.guestPhone.runtime.setAvatar(g.localBen, grin)
        await("refused") { g.guestPhone.guest?.avatarRefusal == AvatarProblem.NOT_ALLOWED }
        assertTrue(runBlocking { g.hostPhone.repo.players.first().single { it.id == g.ben }.avatar != grin })

        // The host edits Ben on its own phone while sharing: the guest's copy follows.
        runBlocking { g.hostPhone.repo.updatePlayer(g.ben, "Ben", wink) }
        await("host edit mirrored") { g.guestPhone.repo.observeGame(g.local).first()!!.players.getValue(g.localBen).avatar == wink }
    }

    // ---- When radio and notification run (MULTI_DEVICE §4.9) ---------------------------------

    @Test
    fun hostAppStart_runsNothing_untilTheGameIsOpened_thenTheGuestComesBackWithoutANewCode() {
        val g = Game()
        val code = g.hostPhone.host!!.link
        g.hostPhone.restart()
        await("guest lost the host") { g.guestPhone.guest?.status == ClientStatus.DISCONNECTED }
        Thread.sleep(300)
        assertEquals(0, g.hostPhone.calls("startAdvertising"))
        assertTrue(!g.hostPhone.radio.active)
        g.hostPhone.open(g.game)
        await("guest back") { g.guestPhone.guest?.status == ClientStatus.JOINED }
        assertEquals(code, g.hostPhone.host!!.link)
        assertTrue(g.hostPhone.radio.active)
    }

    @Test
    fun guestAppStart_searchesNothing_untilTheJoinedGameIsOpened() {
        val g = Game()
        val local = g.local
        g.guestPhone.restart()
        Thread.sleep(300)
        assertNull(g.guestPhone.guest)
        assertEquals(0, g.guestPhone.radio.joins)
        assertTrue(!g.guestPhone.radio.active)
        g.guestPhone.open(local)
        await("rejoined") { g.guestPhone.guest?.status == ClientStatus.JOINED }
        assertTrue(g.guestPhone.radio.active)
    }

    @Test
    fun longAgo_openingTheGamesContinuesNothing_shareAndScanStillDo_withClaimsAndOutbox() {
        val g = Game()
        val local = g.local
        val localAnna = g.localAnna
        g.hostPhone.restart()
        await("guest lost the host") { g.guestPhone.guest?.status == ClientStatus.DISCONNECTED }
        runBlocking { g.guestPhone.repo.scorePoints(local, localAnna, 17) } // waits in the outbox
        await("pending") { g.guestPhone.guest?.pending == 1 }
        g.guestPhone.restart()
        for (p in listOf(g.hostPhone, g.guestPhone)) p.offset = 13 * 3_600_000L
        g.hostPhone.open(g.game)
        g.guestPhone.open(local)
        Thread.sleep(300)
        assertNull(g.hostPhone.host)
        assertNull(g.guestPhone.guest)
        assertTrue(!g.hostPhone.radio.active && !g.guestPhone.radio.active)
        // Share this game and "Join again" (the code): the same session.
        g.hostPhone.runtime.host(g.game, LinkMode.RADIO)
        await("hosting") { g.hostPhone.host != null }
        g.guestPhone.runtime.join(g.hostPhone.host!!.link, LinkMode.RADIO)
        await("joined, sent") { g.guestPhone.guest?.status == ClientStatus.JOINED && g.guestPhone.guest?.pending == 0 }
        assertEquals(17, g.hostTotal(g.anna))
        assertEquals(setOf(g.anna), g.hostPhone.host!!.scannedBy.keys)
    }

    @Test
    fun hostInTheBackground_withAPhoneConnected_keepsSharing() {
        val g = Game()
        g.hostPhone.background()
        g.hostPhone.later(5 * 60)
        Thread.sleep(200)
        assertTrue(g.hostPhone.host != null && g.hostPhone.radio.active)
        assertEquals(ClientStatus.JOINED, g.guestPhone.guest?.status)
        runBlocking { g.guestPhone.repo.scorePoints(g.local, g.localAnna, 4) }
        await("scans still arrive") { g.hostTotal(g.anna) == 4 }
    }

    @Test
    fun hostPausesAfterTheLastPhoneLeft_neverSaysEnded_andTheGuestReconnectsWhenItContinues() {
        val g = Game()
        g.hostPhone.background()
        g.hostPhone.later(60) // an hour with the phone connected
        val away = g.guestPhone.radio.api
        onThread { away.permissionDenied = true; medium.breakLink(g.hostPhone.radio.api, away) }
        await("host sees it offline") { g.hostPhone.host?.guests?.single()?.connected == false }
        g.hostPhone.later(29)
        assertTrue(g.hostPhone.host != null) // counted from the loss, not from leaving the app
        g.hostPhone.later(1)
        await("paused") { g.hostPhone.host == null && !g.hostPhone.radio.active }
        assertEquals(1, g.hostPhone.calls("stopAdvertising"))
        assertTrue(g.guestPhone.guest?.status != ClientStatus.ENDED)
        onThread { away.permissionDenied = false }
        g.guestPhone.runtime.retryJoin()
        g.hostPhone.foreground()
        g.hostPhone.open(g.game)
        await("guest back") { g.guestPhone.guest?.status == ClientStatus.JOINED }
        assertEquals(setOf(g.anna), g.hostPhone.host!!.scannedBy.keys)
    }

    @Test
    fun finishedGame_withAPhoneConnected_neverPauses() {
        val g = Game()
        runBlocking { g.hostPhone.repo.endGame(g.game) }
        g.hostPhone.background()
        g.guestPhone.background()
        g.hostPhone.later(3 * 60)
        g.guestPhone.later(3 * 60)
        Thread.sleep(200)
        assertTrue(g.hostPhone.host != null && g.hostPhone.radio.active)
        assertEquals(ClientStatus.JOINED, g.guestPhone.guest?.status)
    }

    /** 45 minutes of dinner between two games: both phones in the pocket, out of reach of each other. */
    private fun dinner(g: Game, restart: Boolean) {
        val firstCopy = g.local
        val code = g.hostPhone.host!!.link.sessionId
        runBlocking { g.hostPhone.repo.endGame(g.game) }
        await("copy over") { runBlocking { g.guestPhone.repo.loadGame(firstCopy)!!.isOver } }
        g.hostPhone.background()
        g.guestPhone.background()
        onThread { g.guestPhone.radio.api.permissionDenied = true; medium.breakLink(g.hostPhone.radio.api, g.guestPhone.radio.api) }
        await("both lost each other") { g.hostPhone.host?.guests?.single()?.connected == false && g.guestPhone.guest?.status != ClientStatus.JOINED }
        repeat(9) {
            g.hostPhone.later(5)
            g.guestPhone.later(5)
        }
        await("host paused") { g.hostPhone.host == null && !g.hostPhone.radio.active }
        await("guest paused") { g.guestPhone.guest?.paused == true && !g.guestPhone.radio.active }
        onThread { g.guestPhone.radio.api.permissionDenied = false }
        if (restart) { // Android killed both meanwhile; it restores Game over on both
            g.hostPhone.restart()
            g.guestPhone.restart()
        }
        // The guest picks its phone up first: Game over looks for the host by itself.
        g.guestPhone.foreground()
        g.guestPhone.open(firstCopy)
        await("guest searches") { g.guestPhone.guest?.paused == false && g.guestPhone.radio.active }
        // The host: Game over shows Play again for the paused share and deletes nothing.
        g.hostPhone.foreground()
        g.hostPhone.open(g.game)
        Thread.sleep(200)
        assertNull(g.hostPhone.host) // by itself only within 10 minutes
        assertTrue(runBlocking { g.hostPhone.runtime.canShareOn(g.game) })
        val next = runBlocking { g.hostPhone.repo.playAgain(g.game) }
        g.hostPhone.runtime.hostMovedTo(next, from = g.game)
        await("host shares the next game") { g.hostPhone.host?.gameId == next }
        assertEquals(code, g.hostPhone.host!!.link.sessionId) // no new QR
        await("guest follows") { g.guestPhone.guest.let { it?.status == ClientStatus.JOINED && it.localGameId != null && it.localGameId != firstCopy } }
        await("still Anna") { g.guestPhone.guest?.myScans == setOf(g.localAnna) && g.guestPhone.guest?.myPlayer == g.localAnna }
        runBlocking { g.guestPhone.repo.scorePoints(g.local, g.localAnna, 7) }
        await("scores in the next game") { runBlocking { g.hostPhone.repo.loadGame(next)!!.total(g.anna) } == 7 }
    }

    @Test
    fun dinnerBetweenGames_playAgainTakesThePhonesAlong_withoutANewCode() = dinner(Game(), restart = false)

    @Test
    fun dinnerBetweenGames_bothAppsKilledMeanwhile_playAgainStillDoes() = dinner(Game(), restart = true)

    @Test
    fun pausedGuest_hostsItsOwnGame_andItsOutboxStillArrivesLater() {
        val g = Game()
        val local = g.local
        val localAnna = g.localAnna
        val own = runBlocking {
            val r = g.guestPhone.repo
            r.startGame(listOf(r.addPlayer("Zoe"), r.addPlayer("Yann")))
        }
        g.hostPhone.restart()
        await("guest lost the host") { g.guestPhone.guest?.status == ClientStatus.DISCONNECTED }
        runBlocking { g.guestPhone.repo.scorePoints(local, localAnna, 10) }
        await("pending") { g.guestPhone.guest?.pending == 1 }
        g.guestPhone.background()
        g.guestPhone.later(11)
        await("paused") { g.guestPhone.guest?.paused == true }
        g.guestPhone.foreground()
        g.guestPhone.runtime.host(own, LinkMode.RADIO)
        await("shares its own game") { g.guestPhone.host?.gameId == own && g.guestPhone.guest == null }
        runBlocking { g.guestPhone.runtime.stopHosting().join() }
        // Back in the joined game: claims and the waiting scan are still there.
        g.hostPhone.resumeHosting(g.game)
        g.guestPhone.open(local)
        await("sent") { g.guestPhone.guest?.status == ClientStatus.JOINED && g.guestPhone.guest?.pending == 0 }
        assertEquals(10, g.hostTotal(g.anna))
        assertEquals(setOf(g.anna), g.hostPhone.host!!.scannedBy.keys)
    }

    @Test
    fun guestWithoutItsHost_pausesAfter10MinutesInTheBackground_keepsTheOutbox_andSendsItLater() {
        val g = Game()
        val local = g.local
        val localAnna = g.localAnna
        g.hostPhone.restart()
        await("guest lost the host") { g.guestPhone.guest?.status == ClientStatus.DISCONNECTED }
        runBlocking { g.guestPhone.repo.scorePoints(local, localAnna, 11) }
        await("pending") { g.guestPhone.guest?.pending == 1 }
        g.guestPhone.later(60) // in the app: keeps looking
        assertTrue(g.guestPhone.radio.active && g.guestPhone.guest?.paused == false)
        g.guestPhone.background()
        g.guestPhone.later(9)
        assertTrue(g.guestPhone.radio.active)
        g.guestPhone.later(1)
        await("paused") { g.guestPhone.guest?.paused == true && !g.guestPhone.radio.active }
        val searches = g.guestPhone.calls("startDiscovery")
        // Meanwhile the host is back: the paused phone doesn't notice (nothing searches).
        g.hostPhone.resumeHosting(g.game)
        await("host shares") { g.hostPhone.host != null }
        Thread.sleep(400)
        assertEquals(searches, g.guestPhone.calls("startDiscovery"))
        assertEquals(1, g.guestPhone.guest?.pending)
        // Back in the app, still on the round: searches at once; a scan made before that waits too.
        g.guestPhone.foreground()
        g.guestPhone.open(local)
        await("back and sent") { g.guestPhone.guest?.status == ClientStatus.JOINED && g.guestPhone.guest?.pending == 0 }
        assertEquals(11, g.hostTotal(g.anna))
        assertTrue(g.guestPhone.radio.active)
    }

    @Test
    fun pausedGuest_killedByAndroid_stillSendsItsOutboxWhenTheGameIsOpened() {
        val g = Game()
        val local = g.local
        val localAnna = g.localAnna
        g.hostPhone.restart()
        await("guest lost the host") { g.guestPhone.guest?.status == ClientStatus.DISCONNECTED }
        g.guestPhone.background()
        g.guestPhone.later(11)
        await("paused") { g.guestPhone.guest?.paused == true }
        runBlocking { g.guestPhone.repo.scorePoints(local, localAnna, 9) } // the round screen still takes it
        await("pending") { g.guestPhone.guest?.pending == 1 }
        g.guestPhone.restart()
        g.hostPhone.resumeHosting(g.game)
        g.guestPhone.open(local)
        await("sent") { g.guestPhone.guest?.status == ClientStatus.JOINED && g.guestPhone.guest?.pending == 0 }
        assertEquals(9, g.hostTotal(g.anna))
    }

    @Test
    fun guestConnected_inTheBackground_staysConnected_leavingAndEndingStopEverythingAtOnce() {
        val g = Game()
        g.guestPhone.background()
        g.guestPhone.later(5 * 60)
        assertEquals(ClientStatus.JOINED, g.guestPhone.guest?.status)
        assertTrue(g.guestPhone.radio.active)
        runBlocking { g.hostPhone.runtime.stopHosting().join() }
        await("ended, nothing shown") { g.guestPhone.guest?.status == ClientStatus.ENDED && !g.guestPhone.radio.active }
        assertNull(ShareText.notice(g.guestPhone.runtime.state.value))
    }

    private companion object {
        const val SERVICE = "net.moesli.scan7.test.mp"
    }

    // ---- My profile: auto-claim and "Add me to the game" (docs/dev/MULTI_DEVICE.md §4.4) ----

    @Test
    fun profileWithAMatchingName_isClaimedAtOnce_andRecognisedByItsAliasNextTime() {
        val hostPhone = phone()
        val guestPhone = phone()
        val r = hostPhone.repo
        val ids = runBlocking { listOf(r.addPlayer("Anna"), r.addPlayer("Ben")) }
        val hostProfile = runBlocking { r.saveMyProfile("Ben", AvatarCatalog.examples[0].second) }
        val game = runBlocking { r.startGame(ids) }
        hostPhone.runtime.host(game, LinkMode.RADIO)
        await("hosting") { hostPhone.host != null }
        val profile = runBlocking { guestPhone.repo.saveMyProfile("anna ", AvatarCatalog.examples[2].second) }
        guestPhone.runtime.join(hostPhone.host!!.link, LinkMode.RADIO)
        // No "Who are you?" step: the host matched the name.
        await("claimed by name") { hostPhone.host?.guests?.singleOrNull()?.me == ids[0] }
        await("guest knows") { guestPhone.guest?.myPlayer != null && guestPhone.guest?.localGameId != null }
        assertEquals("Anna", guestPhone.guest!!.players.getValue(guestPhone.guest!!.myPlayer!!).name)
        assertEquals(setOf(ids[0]), runBlocking { r.aliases(profile.id) })
        // Who hosted / who this phone was: recorded on both sides for later statistics.
        val copy = runBlocking { guestPhone.db.gameDao().load(guestPhone.guest!!.localGameId!!) }!!.game
        await("copy records profiles") {
            runBlocking { guestPhone.db.gameDao().load(guestPhone.guest!!.localGameId!!) }!!.game.hostProfileId == hostProfile.id
        }
        assertEquals(profile.id, copy.guestProfileId)
        assertEquals(hostProfile.id, runBlocking { hostPhone.db.gameDao().load(game) }!!.game.hostProfileId)

        // Renamed on the host ("Anna" → "Annie"): the alias still finds her in the next game.
        runBlocking { r.updatePlayer(ids[0], "Annie", AvatarCatalog.examples[3].second) }
        guestPhone.runtime.leave()
        await("left") { guestPhone.guest == null && hostPhone.host?.guests?.isEmpty() == true }
        guestPhone.runtime.join(hostPhone.host!!.link, LinkMode.RADIO)
        await("claimed by alias") { hostPhone.host?.guests?.singleOrNull()?.me == ids[0] }
    }

    @Test
    fun addMe_putsTheGuestIntoTheRunningGame_andTheHostsPlayerList() {
        val hostPhone = phone()
        val guestPhone = phone()
        val r = hostPhone.repo
        val ids = runBlocking { listOf(r.addPlayer("Anna"), r.addPlayer("Ben")) }
        val game = runBlocking { r.startGame(ids) }
        hostPhone.runtime.host(game, LinkMode.RADIO)
        await("hosting") { hostPhone.host != null }
        val dora = AvatarCatalog.examples[4].second
        val profile = runBlocking { guestPhone.repo.saveMyProfile("Dora", dora) }
        guestPhone.runtime.join(hostPhone.host!!.link, LinkMode.RADIO)
        await("joined") { guestPhone.guest?.status == ClientStatus.JOINED && guestPhone.guest?.localGameId != null }
        // No match: the claim screen offers "Add me to the game".
        assertNull(guestPhone.guest!!.myPlayer)
        assertEquals(profile, guestPhone.guest!!.profile)
        guestPhone.runtime.addMe(emptyList())
        await("seated on the host") { runBlocking { hostPhone.repo.loadGame(game)!!.playerIds.size } == 3 }
        val stored = runBlocking { hostPhone.repo.players.first() }.single { it.name == "Dora" }
        assertEquals(dora.normalized(), stored.avatar)
        val state = runBlocking { hostPhone.repo.loadGame(game)!! }
        assertTrue(state.result(stored.id, 1).isOpen)
        // The note is published after the lineup is stored: wait for it (it arrived late under load).
        await("host note") { hostPhone.host?.added == PlayerAdded("Dora", 1) }
        await("guest is Dora") { guestPhone.guest?.myPlayer?.let { guestPhone.guest!!.players[it]?.name } == "Dora" }
        assertEquals(setOf(stored.id), runBlocking { r.aliases(profile.id) })
        // Dora scans her own row on her phone.
        val local = guestPhone.guest!!.localGameId!!
        runBlocking { guestPhone.repo.scorePoints(local, guestPhone.guest!!.myPlayer!!, 21) }
        await("host stored Dora's score") { runBlocking { hostPhone.repo.loadGame(game)!!.total(stored.id) } == 21 }
    }
}
