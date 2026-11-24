package net.moesli.scan7.share

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.Scan7Database
import kotlinx.coroutines.flow.MutableStateFlow
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.ClientTransport
import net.moesli.scan7.multiplayer.HostTransport
import net.moesli.scan7.multiplayer.PeerId
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.multiplayer.nearby.Scheduler
import net.moesli.scan7.multiplayer.nearby.TransportStatus
import net.moesli.scan7.multiplayer.RejectReason
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The whole M3 wiring without a device: one phone's database holds the host's game and, over the
 * in-process network, the guest's joined copy (like the debug demo). The normal repository calls
 * of the round / scan screens go through the sessions.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ShareRuntimeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, Scan7Database::class.java).allowMainThreadQueries().build()
    private val repo = GameRepository(db)
    private val runtime = ShareRuntime(context, repo, NoRadio)

    /** Both flavors: these tests use the in-process network only. */
    private object NoRadio : RadioSupport {
        override val available = false
        override fun missingPermissions(context: Context) = emptyList<String>()
        override fun host(context: Context, link: net.moesli.scan7.multiplayer.nearby.JoinLink, scheduler: net.moesli.scan7.multiplayer.nearby.Scheduler) = null
        override fun join(context: Context, link: net.moesli.scan7.multiplayer.nearby.JoinLink, scheduler: net.moesli.scan7.multiplayer.nearby.Scheduler) = null
        override fun sessionActive(context: Context, active: Boolean) = true
    }

    @After
    fun close() {
        runBlocking { runtime.leave().join(); runtime.stopHosting().join() }
        db.close()
    }

    private fun await(what: String, condition: suspend () -> Boolean) = runBlocking {
        repeat(200) {
            if (runCatching { condition() }.getOrDefault(false)) return@runBlocking
            Thread.sleep(25)
        }
        throw AssertionError("Timed out waiting for: $what")
    }

    @Test
    fun hostAndGuest_playARoundThroughTheNormalRepositoryCalls() {
        val (game, anna, ben, cleo) = runBlocking {
            val a = repo.addPlayer("Anna")
            val b = repo.addPlayer("Ben")
            val c = repo.addPlayer("Cleo")
            listOf(repo.startGame(listOf(a, b, c)), a, b, c)
        }
        assertTrue(!runtime.radioAvailable)

        runtime.host(game, LinkMode.IN_PROCESS)
        await("hosting") { runtime.state.value.host != null }
        runtime.join(runtime.state.value.host!!.link, LinkMode.IN_PROCESS)
        await("joined copy") { runtime.state.value.guest?.localGameId != null && runtime.state.value.guest?.status == ClientStatus.JOINED }
        val guest = runtime.state.value.guest!!
        val local = guest.localGameId!!
        val localAnna = guest.players.values.single { it.name == "Anna" }.id
        val localBen = guest.players.values.single { it.name == "Ben" }.id
        assertTrue(localAnna != anna) // hidden local stand-ins

        // Who are you · who do you scan.
        runtime.claim(localAnna, listOf(localAnna), null, force = false)
        await("claim") { runtime.state.value.guest?.myScans == setOf(localAnna) }
        await("host badge") { runtime.state.value.host?.scannedBy?.keys == setOf(anna) }

        // The guest scores on its joined copy with the normal call; the host's database gets it.
        runBlocking { repo.scorePoints(local, localAnna, 12) }
        await("host stored") { repo.loadGame(game)!!.total(anna) == 12 }
        await("mirror") { repo.loadGame(local)!!.total(localAnna) == 12 }
        assertEquals(setOf(localAnna), runtime.state.value.guest!!.myEntries)

        // Scan next: the host skips Anna (her phone scans her), the guest walks only Anna.
        await("host filter") { repo.loadGame(game)!!.nextOpenPlayer() == ben }
        assertEquals(null, runBlocking { repo.loadGame(local)!!.nextOpenPlayer() })

        // The host's own taps go through the session too and reach the guest.
        runBlocking { repo.scorePoints(game, ben, 7) }
        await("guest sees Ben") { repo.loadGame(local)!!.total(localBen) == 7 }

        // Guests can't replace the host's value (the host refuses it, the guest is told why), and
        // can't end the round (never offered: fails on the phone).
        runBlocking { repo.scorePoints(local, localBen, 30) }
        await("refused by the host") { runtime.state.value.guest?.refusal?.reject?.author == "host" }
        runtime.clearRefusal()
        await("cleared") { runtime.state.value.guest?.refusal == null }
        assertEquals(7, runBlocking { repo.loadGame(game)!!.total(ben) })
        assertTrue(runCatching { runBlocking { repo.closeRoundAndStartNext(local) } }.isFailure)
        // A stale double scan comes back as a refusal for the dialog.
        runBlocking { repo.bust(game, cleo) }
        await("guest sees Cleo") { repo.loadGame(local)!!.currentRound.result(guest.players.values.single { it.name == "Cleo" }.id).isDone }

        runBlocking { repo.closeRoundAndStartNext(game) }
        await("round 2 on the guest") { repo.loadGame(local)!!.currentRound.number == 2 }
        assertEquals(mapOf(anna to 12, ben to 7, cleo to 0), runBlocking { repo.loadGame(game)!!.totals })

        // Adjust total on the host: same id on the guest's copy is not needed, the total is.
        runBlocking { repo.adjustTotal(game, anna, 5) }
        await("adjustment mirrored") { repo.loadGame(local)!!.total(localAnna) == 17 }

        // Leave: the joined copy stays (history), read-only again.
        runBlocking { runtime.leave().join() }
        await("left") { runtime.state.value.guest == null }
        assertTrue(runCatching { runBlocking { repo.scorePoints(local, localAnna, 1) } }.isFailure)
        runBlocking { assertTrue(repo.pastGames.first().any { it.state.id == local && it.isJoined }) }
    }

    @Test
    fun samePlayersNewGame_andRemovingAPlayer_reachTheGuest() {
        val (game, anna, ben, cleo) = runBlocking {
            val a = repo.addPlayer("Anna")
            val b = repo.addPlayer("Ben")
            val c = repo.addPlayer("Cleo")
            listOf(repo.startGame(listOf(a, b, c)), a, b, c)
        }
        runtime.host(game, LinkMode.IN_PROCESS)
        await("hosting") { runtime.state.value.host != null }
        runtime.join(runtime.state.value.host!!.link, LinkMode.IN_PROCESS)
        await("joined") { runtime.state.value.guest?.localGameId != null }
        val firstCopy = runtime.state.value.guest!!.localGameId!!
        val localCleo = runtime.state.value.guest!!.players.values.single { it.name == "Cleo" }.id
        runtime.claim(localCleo, listOf(localCleo), null, force = false)
        await("claim") { runtime.state.value.guest?.myScans == setOf(localCleo) }

        // The host removes Cleo mid-game (main's Players flow): her claim goes, the copy follows.
        runBlocking { repo.removePlayerFromGame(game, cleo) }
        await("claim dropped") { runtime.state.value.guest?.myScans?.isEmpty() == true }
        await("copy without Cleo") { repo.loadGame(firstCopy)!!.playerIds.size == 2 }

        // End the game, then "Same players, new game": the guest stays connected, gets a new copy.
        runBlocking { repo.endGame(game) }
        await("copy over") { repo.loadGame(firstCopy)!!.isOver }
        val next = runBlocking { repo.startGame(listOf(anna, ben)) }
        runtime.hostMovedTo(next)
        await("new copy") { runtime.state.value.guest?.localGameId.let { it != null && it != firstCopy } }
        val newCopy = runtime.state.value.guest!!.localGameId!!
        val localAnna = runtime.state.value.guest!!.players.values.single { it.name == "Anna" }.id
        runtime.claim(localAnna, listOf(localAnna), null, force = false)
        await("claim again") { runtime.state.value.guest?.myScans == setOf(localAnna) }
        runBlocking { repo.scorePoints(newCopy, localAnna, 9) }
        await("scored in the new game") { repo.loadGame(next)!!.total(anna) == 9 }
        // The old copy stays in the history, read-only.
        assertTrue(runBlocking { repo.pastGames.first() }.any { it.state.id == firstCopy && it.isJoined })
    }

    @Test
    fun aRefusedScan_reachesTheGuestAsARefusal() {
        val (game, anna) = runBlocking {
            val a = repo.addPlayer("Anna")
            val b = repo.addPlayer("Ben")
            listOf(repo.startGame(listOf(a, b)), a)
        }
        runtime.host(game, LinkMode.IN_PROCESS)
        await("hosting") { runtime.state.value.host != null }
        runtime.join(runtime.state.value.host!!.link, LinkMode.IN_PROCESS)
        await("joined") { runtime.state.value.guest?.localGameId != null }
        val local = runtime.state.value.guest!!.localGameId!!
        val localAnna = runtime.state.value.guest!!.players.values.single { it.name == "Anna" }.id
        // The guest scores Anna from an old view while the host scored her a moment earlier: either
        // the guest's copy already shows it (refused on the phone) or the host refuses it.
        val sent = runBlocking {
            repo.scorePoints(game, anna, 20)
            runCatching { repo.scorePoints(local, localAnna, 4) }.isSuccess
        }
        if (sent) {
            await("refusal") { runtime.state.value.guest?.refusal != null }
            val reason = runtime.state.value.guest!!.refusal!!.reject.reason
            assertTrue(reason == RejectReason.STALE || reason == RejectReason.NOT_ALLOWED)
            assertEquals("host", runtime.state.value.guest!!.refusal!!.reject.author)
            runtime.clearRefusal()
            await("cleared") { runtime.state.value.guest?.refusal == null }
        }
        await("mirror") { repo.loadGame(local)!!.total(localAnna) == 20 }
        assertEquals(20, runBlocking { repo.loadGame(game)!!.total(anna) })
    }

    /** A radio whose host is never found: records the foreground service and the link's disconnect. */
    private class SilentRadio : RadioSupport {
        /** Every start / stop of the foreground service. */
        val active: MutableList<Boolean> = java.util.Collections.synchronizedList(mutableListOf())
        val running get() = active.lastOrNull() == true

        /** Android 12+ in the background. */
        var refuseService = false
        val hostStatus = MutableStateFlow<TransportStatus>(TransportStatus.Advertising)
        val joinStatus = MutableStateFlow<TransportStatus>(TransportStatus.Discovering)
        var joins = 0

        /** No link can be made. */
        var noJoin = false
        var disconnects = 0
        var hosts = 0
        var hostStops = 0
        override val available = true
        override fun missingPermissions(context: Context) = emptyList<String>()
        override fun host(context: Context, link: JoinLink, scheduler: Scheduler): RadioLink<HostTransport> {
            hosts++
            return RadioLink(
                object : HostTransport {
                    override fun start(listener: HostTransport.Listener) = Unit
                    override fun send(peer: PeerId, frame: ByteArray) = Unit
                    override fun disconnect(peer: PeerId) = Unit
                    override fun stop() {
                        hostStops++
                    }
                },
                hostStatus,
            )
        }
        override fun join(context: Context, link: JoinLink, scheduler: Scheduler) = if (noJoin) null else RadioLink<ClientTransport>(
            object : ClientTransport {
                init {
                    joins++
                }

                override fun start(listener: ClientTransport.Listener) = Unit
                override fun send(frame: ByteArray) = Unit
                override fun disconnect() {
                    disconnects++
                }
            },
            joinStatus,
        )
        override fun sessionActive(context: Context, active: Boolean): Boolean {
            if (active && refuseService) return false
            this.active += active
            return true
        }
    }

    @Test
    fun cancelJoin_beforeItConnected_endsTheSearch_butAJoinedGameStays() {
        val radio = SilentRadio()
        val guestPhone = ShareRuntime(context, repo, radio)
        val link = JoinLink.create()
        guestPhone.join(link, LinkMode.RADIO)
        await("searching") { guestPhone.state.value.guest?.status == ClientStatus.CONNECTING }
        await("service") { radio.active == listOf(true) }
        // Back from another code's Join screen does nothing.
        runBlocking { guestPhone.cancelJoin(JoinLink.create()).join() }
        assertTrue(guestPhone.state.value.guest != null)

        runBlocking { guestPhone.cancelJoin(link).join() }
        assertEquals(null, guestPhone.state.value.guest)
        await("service gone") { radio.active == listOf(true, false) } // the service and its notification stop
        assertEquals(1, radio.disconnects) // discovery stops

        // Joined (in-process demo): back from the Join screen keeps the game.
        val game = runBlocking { repo.startGame(listOf(repo.addPlayer("Anna"))) }
        runtime.host(game, LinkMode.IN_PROCESS)
        await("hosting") { runtime.state.value.host != null }
        val hostLink = runtime.state.value.host!!.link
        runtime.join(hostLink, LinkMode.IN_PROCESS)
        await("joined") { runtime.state.value.guest?.status == ClientStatus.JOINED }
        runBlocking { runtime.cancelJoin(hostLink).join() }
        assertEquals(ClientStatus.JOINED, runtime.state.value.guest?.status)
    }

    @Test
    fun hosting_isSingleFlight_andQuickRetriesRestartTheRadioOnce() {
        val radio = SilentRadio()
        val phone = ShareRuntime(context, repo, radio)
        val game = runBlocking { repo.startGame(listOf(repo.addPlayer("Anna"))) }
        // Share sheet + the round screen's auto-resume ask at once: one radio start.
        phone.host(game, LinkMode.RADIO)
        phone.host(game, LinkMode.RADIO)
        await("hosting") { phone.state.value.host != null }
        Thread.sleep(200)
        assertEquals(1, radio.hosts)

        // Back from the settings + the checklist's "fixed" within a few ms, and the auto-resume
        // that sees the paused host: one restart, same code.
        val code = phone.state.value.host!!.link
        phone.retryHosting(game)
        phone.retryHosting(game)
        phone.host(game, LinkMode.RADIO)
        await("restarted") { radio.hosts >= 2 && phone.state.value.host != null }
        Thread.sleep(600)
        assertEquals(2, radio.hosts)
        assertEquals(1, radio.hostStops)
        assertEquals(code, phone.state.value.host!!.link)
        runBlocking { phone.stopHosting().join() }
    }

    @Test
    fun appStart_sharesNothing_openingTheGameContinuesItsSession_sameCode_butNeverAStoppedOne() {
        val game = runBlocking { repo.startGame(listOf(repo.addPlayer("Anna"))) }
        val before = ShareRuntime(context, repo, SilentRadio())
        before.host(game, LinkMode.RADIO)
        await("hosting") { before.state.value.host != null }
        assertEquals(null, before.state.value.host!!.continuedAt) // the user shared it
        val code = before.state.value.host!!.link
        before.killForTest()

        // Process death: a new runtime on the same database. The app starts on Home: nothing runs (U12).
        val radio = SilentRadio()
        val after = ShareRuntime(context, repo, radio)
        Thread.sleep(300)
        assertEquals(ShareState(), after.state.value)
        assertEquals(0, radio.hosts)
        assertTrue(radio.active.isEmpty())

        // Home → Resume: the game is open again, its session continues with the same code.
        assertTrue(runBlocking { after.canContinue(game) })
        runBlocking { after.continueSaved(game).join() }
        await("shared again") { after.state.value.host != null }
        assertEquals(game, after.state.value.host!!.gameId)
        assertEquals(code, after.state.value.host!!.link)
        assertTrue(after.state.value.host!!.continuedAt != null) // the round screen says so, with Stop sharing
        assertTrue(radio.running)

        // Stop sharing: opening the game again shares nothing (MP-5: a stopped share never comes back).
        runBlocking { after.stopHosting().join() }
        assertEquals(null, runBlocking { repo.shareSession(game) })
        assertTrue(!radio.running)
        val again = ShareRuntime(context, repo, SilentRadio())
        runBlocking { again.continueSaved(game).join() }
        Thread.sleep(200)
        assertEquals(null, again.state.value.host)
    }

    // ---- When radio and notification run (MULTI_DEVICE §4.9) ---------------------------------

    /** A phone whose clock is [offset] ahead of the real one. */
    private inner class Timed(var offset: Long = 0, val radio: SilentRadio = SilentRadio(), foreground: Boolean = true) {
        val runtime = ShareRuntime(context, repo, radio, now = { System.currentTimeMillis() + offset }, foreground = foreground)

        fun later(minutes: Int) {
            offset += minutes * 60_000L
            runBlocking { runtime.checkIdle().join() }
        }

        fun background() = runBlocking { runtime.setForeground(false).join() }

        fun foreground() = runBlocking { runtime.setForeground(true).join() }
    }

    private fun newGame() = runBlocking { repo.startGame(listOf(repo.addPlayer("Anna"), repo.addPlayer("Ben"))) }

    private fun Timed.share(game: Long) {
        runtime.host(game, LinkMode.RADIO)
        await("hosting") { runtime.state.value.host?.gameId == game }
    }

    @Test
    fun bugReport_aGameSharedLongAgo_neverSharesItselfAgain_shareThisGameContinuesIt() {
        // The report: the notification was always there. Every app start shared the newest saved
        // host session again, however old, until somebody tapped Stop sharing.
        val game = newGame()
        val first = Timed()
        first.share(game)
        val code = first.runtime.state.value.host!!.link
        first.runtime.killForTest()

        val later = Timed(offset = 13 * 3_600_000L)
        assertTrue(!runBlocking { later.runtime.canContinue(game) })
        runBlocking { later.runtime.continueSaved(game).join() } // Resume, to finish it alone
        Thread.sleep(200)
        assertEquals(null, later.runtime.state.value.host)
        assertEquals(null, ShareText.notice(later.runtime.state.value))
        assertTrue(later.radio.active.isEmpty())
        // Share this game: the same session, so phones that kept it come back.
        later.share(game)
        assertEquals(code, later.runtime.state.value.host!!.link)
        assertEquals(null, later.runtime.state.value.host!!.continuedAt)
        runBlocking { later.runtime.stopHosting().join() }
    }

    @Test
    fun openingTheGameAloneAgainAndAgain_doesNotKeepItsSessionFresh() {
        val game = newGame()
        val first = Timed()
        first.share(game)
        first.runtime.killForTest()
        // 11 hours later, opened alone: continues, but nobody comes.
        val second = Timed(offset = 11 * 3_600_000L)
        runBlocking { second.runtime.continueSaved(game).join() }
        await("shared") { second.runtime.state.value.host != null }
        runBlocking { repo.scorePoints(game, repo.loadGame(game)!!.playerIds[0], 5) }
        second.runtime.killForTest()
        // Two hours after that: more than 12 hours since it was really used.
        val third = Timed(offset = 13 * 3_600_000L)
        assertTrue(!runBlocking { third.runtime.canContinue(game) })
    }

    @Test
    fun hostAloneInTheBackground_pausesAfter30Minutes_theSessionStays_openingTheGameContinuesIt() {
        val game = newGame()
        val phone = Timed()
        phone.share(game)
        val code = phone.runtime.state.value.host!!.link
        // Hours in the app without a phone: still sharing, with its notification.
        phone.later(180)
        assertTrue(phone.radio.running)
        phone.background()
        phone.later(29)
        assertTrue(phone.runtime.state.value.host != null && phone.radio.running)
        assertTrue(ShareText.notice(phone.runtime.state.value) != null)
        phone.later(1)
        await("paused") { phone.runtime.state.value.host == null }
        assertEquals(1, phone.radio.hostStops)
        await("service gone") { !phone.radio.running }
        assertEquals(null, ShareText.notice(phone.runtime.state.value))
        assertEquals(code.sessionId, runBlocking { repo.shareSession(game) }?.sessionId)
        // Back in the app, on Home: nothing. Back in the game: the same code.
        phone.foreground()
        assertEquals(null, phone.runtime.state.value.host)
        runBlocking { phone.runtime.continueSaved(game).join() }
        await("shared again") { phone.runtime.state.value.host != null }
        assertEquals(code, phone.runtime.state.value.host!!.link)
        assertTrue(phone.radio.running)
        // Not at once again in the background: the 30 minutes start over.
        phone.background()
        phone.later(10)
        assertTrue(phone.runtime.state.value.host != null)
        runBlocking { phone.runtime.stopHosting().join() }
    }

    @Test
    fun gameOver_continuesAFinishedGameByItselfWithinTenMinutes_laterOnlyPlayAgainDoes() {
        val game = newGame()
        val before = Timed()
        before.share(game)
        runBlocking { repo.endGame(game) }
        before.runtime.killForTest()
        // 9 minutes later: Play again / New game should still take the phones along.
        val soon = Timed(offset = 9 * 60_000L)
        runBlocking { soon.runtime.continueSaved(game).join() }
        await("shared again") { soon.runtime.state.value.host != null }
        soon.runtime.killForTest()
        // 11 minutes after the end: nothing shares by itself, but nothing is forgotten either.
        val late = Timed(offset = 11 * 60_000L)
        runBlocking { late.runtime.continueSaved(game).join() }
        Thread.sleep(200)
        assertEquals(null, late.runtime.state.value.host)
        val code = runBlocking { repo.shareSession(game) }!!.sessionId
        assertTrue(runBlocking { late.runtime.canShareOn(game) })
        val next = runBlocking { repo.playAgain(game) }
        late.runtime.hostMovedTo(next, from = game)
        await("shares the next game") { late.runtime.state.value.host?.gameId == next }
        assertEquals(code, late.runtime.state.value.host!!.link.sessionId)
        assertEquals(null, late.runtime.state.value.host!!.continuedAt) // a tap is sharing
        assertEquals(null, runBlocking { repo.shareSession(game) }) // moved to the next game
        runBlocking { late.runtime.stopHosting().join() }
    }

    @Test
    fun gameOver_stopSharingWhilePaused_forgetsTheCode_andTheNextGameIsPrivate() {
        val game = newGame()
        val before = Timed()
        before.share(game)
        runBlocking { repo.endGame(game) }
        before.runtime.killForTest()
        val late = Timed(offset = 60 * 60_000L)
        assertTrue(runBlocking { late.runtime.canShareOn(game) })
        runBlocking { late.runtime.forgetSaved(game).join() }
        assertTrue(!runBlocking { late.runtime.canShareOn(game) })
        val next = runBlocking { repo.playAgain(game) }
        late.runtime.hostMovedTo(next, from = game)
        Thread.sleep(200)
        assertEquals(null, late.runtime.state.value.host)
    }

    @Test
    fun gameOver_daysLater_playAgainSharesNothing() {
        val game = newGame()
        val before = Timed()
        before.share(game)
        runBlocking { repo.endGame(game) }
        before.runtime.killForTest()
        val late = Timed(offset = 13 * 3_600_000L)
        assertTrue(!runBlocking { late.runtime.canShareOn(game) })
        val next = runBlocking { repo.playAgain(game) }
        late.runtime.hostMovedTo(next, from = game)
        Thread.sleep(200)
        assertEquals(null, late.runtime.state.value.host)
    }

    @Test
    fun afterTheLimit_theHostIsToldOnce_thatTheGameWasShared() {
        val game = newGame()
        val first = Timed()
        first.share(game)
        first.runtime.killForTest()
        assertTrue(!runBlocking { Timed(offset = 3_600_000L).runtime.takeSharedBefore(game) }) // continues by itself
        val late = Timed(offset = 13 * 3_600_000L)
        assertTrue(runBlocking { late.runtime.takeSharedBefore(game) })
        assertTrue(!runBlocking { late.runtime.takeSharedBefore(game) })
        assertTrue(!runBlocking { Timed(offset = 14 * 3_600_000L).runtime.takeSharedBefore(game) }) // also after a restart
        // Shared again and then long ago again: told again.
        late.share(game)
        late.runtime.killForTest()
        assertTrue(runBlocking { Timed(offset = 30 * 3_600_000L).runtime.takeSharedBefore(game) })
        // Never shared: nothing to say.
        val other = newGame()
        assertTrue(!runBlocking { Timed(offset = 13 * 3_600_000L).runtime.takeSharedBefore(other) })
    }

    @Test
    fun hostWithAStoppedRadio_pausesInTheBackground_beingBackInTheGameTriesAgain() {
        val game = newGame()
        val phone = Timed()
        phone.share(game)
        phone.radio.hostStatus.value = TransportStatus.Failed(net.moesli.scan7.multiplayer.nearby.ApiError.OTHER)
        await("not working") { phone.runtime.state.value.host?.working == false }
        phone.background()
        await("paused") { phone.runtime.state.value.host == null }
        phone.radio.hostStatus.value = TransportStatus.Advertising
        phone.foreground()
        runBlocking { phone.runtime.continueSaved(game).join() }
        await("sharing again") { phone.runtime.state.value.host?.working == true }
        assertEquals(2, phone.radio.hosts)
        runBlocking { phone.runtime.stopHosting().join() }
    }

    @Test
    fun theNextGame_stillSeesTheRadioStop() {
        val game = newGame()
        val phone = Timed()
        phone.share(game)
        runBlocking { repo.endGame(game) }
        val next = runBlocking { repo.playAgain(game) }
        phone.runtime.hostMovedTo(next)
        await("moved") { phone.runtime.state.value.host?.gameId == next }
        phone.radio.hostStatus.value = TransportStatus.Failed(net.moesli.scan7.multiplayer.nearby.ApiError.OTHER)
        await("not working") { phone.runtime.state.value.host?.working == false && !phone.radio.running }
        runBlocking { phone.runtime.stopHosting().join() }
    }

    @Test
    fun joining_isSingleFlight_andCancelOvertakesAStartingJoin() {
        val phone = Timed()
        val link = JoinLink.create()
        // The join screen and a second deep link / recomposition ask at once.
        repeat(3) { phone.runtime.join(link, LinkMode.RADIO) }
        await("searching") { phone.runtime.state.value.guest != null }
        Thread.sleep(200)
        assertEquals(1, phone.radio.joins)
        runBlocking { phone.runtime.leave().join() }
        phone.runtime.join(link, LinkMode.RADIO)
        phone.runtime.cancelJoin(link)
        Thread.sleep(300)
        assertEquals(null, phone.runtime.state.value.guest)
        await("service gone") { !phone.radio.running }
    }

    @Test
    fun aPausedJoin_doesNotBlockTheOwnGame() {
        val game = newGame()
        val phone = Timed()
        phone.share(game)
        phone.runtime.join(JoinLink.create(), LinkMode.RADIO) // pauses the own share
        await("searching") { phone.runtime.state.value.guest != null && phone.runtime.state.value.host == null }
        assertTrue(!runBlocking { phone.runtime.canContinue(game) }) // one role at a time
        phone.background()
        phone.later(11)
        await("paused") { phone.runtime.state.value.guest?.paused == true }
        phone.foreground()
        runBlocking { phone.runtime.continueSaved(game).join() }
        await("own game") { phone.runtime.state.value.host?.gameId == game && phone.runtime.state.value.guest == null }
        runBlocking { phone.runtime.stopHosting().join() }
    }

    @Test
    fun tryingAgainWithoutARadio_leavesAPausedJoinPaused() {
        val phone = Timed()
        phone.runtime.join(JoinLink.create(), LinkMode.RADIO)
        await("searching") { phone.runtime.state.value.guest != null }
        phone.background()
        phone.later(11)
        await("paused") { phone.runtime.state.value.guest?.paused == true }
        phone.radio.noJoin = true
        runBlocking { phone.runtime.retryJoin().join() }
        assertTrue(phone.runtime.state.value.guest!!.paused)
        assertTrue(!phone.radio.running)
        runBlocking { phone.runtime.leave().join() }
    }

    @Test
    fun soloChallengeWhileSharing_endsTheShareOfTheGameItAbandoned() {
        val game = newGame()
        val phone = Timed()
        phone.share(game)
        runBlocking { phone.runtime.stopIfAbandoned().join() }
        assertTrue(phone.runtime.state.value.host != null) // still running
        runBlocking { repo.startGame(listOf(repo.addPlayer("Cleo"))) }
        runBlocking { phone.runtime.stopIfAbandoned().join() }
        assertEquals(null, phone.runtime.state.value.host)
        await("service gone") { !phone.radio.running }
        assertEquals(null, runBlocking { repo.shareSession(game) })
    }

    @Test
    fun anAbandonedGame_neverSharesItselfAgain() {
        val game = newGame()
        val before = Timed()
        before.share(game)
        before.runtime.killForTest()
        // App killed, then New game from Home: the shared game is abandoned, its saved session stays.
        val next = runBlocking { repo.startGame(listOf(repo.addPlayer("Cleo"), repo.addPlayer("Dan"))) }
        assertTrue(runBlocking { repo.loadGame(game)!!.abandoned })
        assertEquals("HOST", runBlocking { repo.shareSession(game) }?.role)
        // Looking at it in the history (its scoreboard): no radio for a dead game, guests stay out.
        val phone = Timed(offset = 60_000L)
        assertTrue(!runBlocking { phone.runtime.canContinue(game) })
        runBlocking { phone.runtime.continueSaved(game).join() }
        Thread.sleep(200)
        assertEquals(null, phone.runtime.state.value.host)
        assertEquals(0, phone.radio.hosts)
        // The running game can be shared as usual.
        phone.share(next)
        runBlocking { phone.runtime.stopHosting().join() }
    }

    @Test
    fun aRadioThatCantWork_showsNoNotification_andTheServiceComesBackWithIt() {
        val game = newGame()
        val phone = Timed()
        phone.share(game)
        await("service") { phone.radio.running }
        for (stopped in listOf(
            TransportStatus.MissingPermissions(listOf("p")),
            TransportStatus.Failed(net.moesli.scan7.multiplayer.nearby.ApiError.OTHER),
            TransportStatus.NeedsSetting(net.moesli.scan7.multiplayer.nearby.RadioSetting.BLUETOOTH),
        )) {
            phone.radio.hostStatus.value = stopped
            await("no service at $stopped") { !phone.radio.running }
            assertEquals(null, ShareText.notice(phone.runtime.state.value))
            assertTrue(phone.runtime.state.value.host != null) // the share sheet says why and offers Try again
            phone.radio.hostStatus.value = TransportStatus.Advertising
            await("service again") { phone.radio.running }
        }
        runBlocking { phone.runtime.stopHosting().join() }
    }

    @Test
    fun androidRefusesTheService_sharingWorksInTheApp_andPausesInTheBackground() {
        val game = newGame()
        val phone = Timed(radio = SilentRadio().apply { refuseService = true })
        phone.share(game)
        assertEquals(null, ShareText.notice(phone.runtime.state.value))
        assertEquals(0, phone.radio.hostStops)
        phone.background()
        await("paused") { phone.runtime.state.value.host == null }
        assertEquals(1, phone.radio.hostStops)
        assertTrue(runBlocking { repo.shareSession(game) } != null)
        // The service that started but couldn't go to the foreground: the same.
        phone.radio.refuseService = false
        phone.foreground()
        phone.share(game)
        await("service") { phone.radio.running }
        phone.background()
        runBlocking { phone.runtime.serviceFailed().join() }
        await("paused again") { phone.runtime.state.value.host == null }
    }

    @Test
    fun joinLeftSearching_pausesAfter10MinutesInTheBackground_theJoinScreenSearchesAgain() {
        val phone = Timed()
        val link = JoinLink.create()
        phone.runtime.join(link, LinkMode.RADIO)
        await("searching") { phone.runtime.state.value.guest?.status == ClientStatus.CONNECTING && phone.radio.running }
        phone.later(60) // in the app: as long as it takes
        assertTrue(phone.radio.running)
        phone.background()
        phone.later(9)
        assertTrue(phone.radio.running)
        phone.later(1)
        await("paused") { phone.runtime.state.value.guest?.paused == true && !phone.radio.running }
        assertEquals(1, phone.radio.disconnects)
        assertEquals(null, ShareText.notice(phone.runtime.state.value))
        phone.foreground()
        assertTrue(!phone.radio.running)
        runBlocking { phone.runtime.retryJoin().join() } // what the Join screen does
        await("searching again") { phone.radio.joins == 2 && phone.radio.running && phone.runtime.state.value.guest?.paused == false }
        runBlocking { phone.runtime.cancelJoin(link).join() }
        assertEquals(null, phone.runtime.state.value.guest)
        await("service gone") { !phone.radio.running }
    }

    @Test
    fun hostIsItsProfilePlayer_whenThatPlayerPlays() {
        val (anna, ben) = runBlocking { listOf(repo.addPlayer("Anna"), repo.addPlayer("Ben")) }
        runBlocking { repo.saveMyProfile("Anna", net.moesli.scan7.game.Avatar.DEFAULT) }
        val game = runBlocking { repo.startGame(listOf(anna, ben)) }
        runtime.host(game, LinkMode.IN_PROCESS)
        await("hosting as Anna") { runtime.state.value.host?.self?.me == anna }
        // "You are" on the share sheet still changes it.
        runtime.hostClaim(ben, listOf(ben))
        await("now Ben") { runtime.state.value.host?.self?.me == ben }
        runBlocking { runtime.stopHosting().join() }

        // Not in the game: the host is nobody.
        val other = runBlocking { repo.startGame(listOf(ben)) }
        runtime.host(other, LinkMode.IN_PROCESS)
        await("hosting") { runtime.state.value.host != null }
        assertEquals(null, runtime.state.value.host!!.self.me)
    }

    // ---- Several games in a row (MULTI_DEVICE §2) ---------------------------------------------

    /** Host game with Anna, Ben, Cleo; the in-process guest joined and is Anna (scans Anna). */
    private fun sharedGame(target: Int = 200): Triple<Long, Long, List<Long>> {
        val ids = runBlocking { listOf(repo.addPlayer("Anna"), repo.addPlayer("Ben"), repo.addPlayer("Cleo")) }
        val game = runBlocking { repo.startGame(ids, target = target) }
        runtime.host(game, LinkMode.IN_PROCESS)
        await("hosting") { runtime.state.value.host != null }
        runtime.join(runtime.state.value.host!!.link, LinkMode.IN_PROCESS)
        await("joined") { runtime.state.value.guest?.localGameId != null && runtime.state.value.guest?.status == ClientStatus.JOINED }
        val localAnna = runtime.state.value.guest!!.players.values.single { it.name == "Anna" }.id
        runtime.claim(localAnna, listOf(localAnna), null, force = false)
        await("claim") { runtime.state.value.guest?.myScans == setOf(localAnna) }
        return Triple(game, runtime.state.value.guest!!.localGameId!!, ids)
    }

    @Test
    fun playAgain_startsTheSameGame_andTheGuestMovesAlong_keepingItsClaim() {
        val (game, firstCopy, ids) = sharedGame(target = 150)
        runBlocking { repo.endGame(game) }
        await("copy over") { repo.loadGame(firstCopy)!!.isOver }

        // Game over → Play again: same players and options, started at once; the guests follow.
        val next = runBlocking { repo.playAgain(game) }
        runtime.hostMovedTo(next)
        val again = runBlocking { repo.loadGame(next)!! }
        assertEquals(ids, again.playerIds)
        assertEquals(150, again.target)
        assertTrue(!again.isOver && again.currentRound.number == 1)
        await("new copy") { runtime.state.value.guest?.localGameId.let { it != null && it != firstCopy } }
        val guest = runtime.state.value.guest!!
        val localAnna = guest.players.values.single { it.name == "Anna" }.id
        // No new QR scan, no new "Who are you?": still Anna, still scanning her.
        assertEquals(localAnna, guest.myPlayer)
        assertEquals(setOf(localAnna), guest.myScans)
        assertEquals(null, guest.formerMe)
        runBlocking { repo.scorePoints(guest.localGameId!!, localAnna, 11) }
        await("scored in the next game") { repo.loadGame(next)!!.total(ids[0]) == 11 }
        // A joined copy can't be played again by the guest (only the host starts the next game).
        assertTrue(runCatching { runBlocking { repo.playAgain(guest.localGameId!!) } }.isFailure)
    }

    @Test
    fun newGameWithoutTheGuestsPlayer_asksThatGuestWhoItIsNow() {
        val (game, firstCopy, ids) = sharedGame()
        runBlocking { repo.endGame(game) }
        val next = runBlocking { repo.startGame(ids.drop(1)) } // Anna unticked on "Who's playing?"
        runtime.hostMovedTo(next)
        await("new copy") { runtime.state.value.guest?.localGameId.let { it != null && it != firstCopy } }
        await("asked again") { runtime.state.value.guest?.formerMe == "Anna" }
        val guest = runtime.state.value.guest!!
        assertEquals(null, guest.myPlayer)
        assertEquals(null, guest.me?.helperName)
        val localBen = guest.players.values.single { it.name == "Ben" }.id
        runtime.claim(localBen, listOf(localBen), null, force = false)
        await("answered") { runtime.state.value.guest?.myPlayer == localBen && runtime.state.value.guest?.formerMe == null }
    }

    @Test
    fun stopSharingAfterTheGame_tellsTheGuest_whichForgetsItsRejoin_andStartsItsOwnGame() {
        val (game, copy, ids) = sharedGame()
        runBlocking { repo.endGame(game) }
        await("copy over") { repo.loadGame(copy)!!.isOver }
        assertEquals(GuestAfterGame.Waiting, GuestAfterGame.of(runtime.state.value.guest!!.status, null, unreachableLong = false))

        runBlocking { runtime.stopHosting().join() }
        await("host gone") { runtime.state.value.guest?.status == ClientStatus.ENDED }
        assertEquals(
            GuestAfterGame.HostGone(GuestAfterGame.Reason.STOPPED),
            GuestAfterGame.of(runtime.state.value.guest!!.status, runtime.state.value.guest!!.joinRejection, unreachableLong = false),
        )
        await("saved rejoin forgotten") { repo.shareSession(copy) == null }
        // Nothing runs any more: no notification.
        assertEquals(null, ShareText.notice(runtime.state.value))

        // "New game with these players": the copy's players as this phone's own (here they are
        // already in its list by name, so those are used), then a plain local game.
        val snap = runBlocking { repo.observeGame(copy).first()!! }
        val picked = snap.state.playerIds.filter { snap.players.getValue(it).name != "Cleo" } // Cleo goes home
        val seating = runBlocking { repo.playersForOwnGame(picked) }
        assertEquals(ids.take(2), seating)
        runtime.leave()
        await("left") { runtime.state.value.guest == null }
        val own = runBlocking { repo.startGame(seating) }
        val state = runBlocking { repo.loadGame(own)!! }
        assertEquals(seating, state.playerIds)
        runBlocking { repo.scorePoints(own, seating[0], 5) } // its own game: no session, no router
        assertEquals(5, runBlocking { repo.loadGame(own)!!.total(seating[0]) })
    }

    @Test
    fun playersForOwnGame_savesHiddenPlayers_reusesOnesInTheListByName() {
        val anna = runBlocking { repo.addPlayer("Anna") }
        val map = runBlocking { repo.joinedPlayers(listOf(net.moesli.scan7.game.Player(100, "Zoe"), net.moesli.scan7.game.Player(101, " anna ")), emptyMap()) }
        val zoe = map.getValue(100)
        assertTrue(runBlocking { repo.players.first() }.none { it.name == "Zoe" }) // hidden stand-in
        val seating = runBlocking { repo.playersForOwnGame(listOf(zoe, map.getValue(101), zoe)) }
        assertEquals(listOf(zoe, anna), seating)
        assertEquals(setOf("Anna", "Zoe"), runBlocking { repo.players.first() }.map { it.name }.toSet())
        val game = runBlocking { repo.startGame(seating) }
        assertEquals(seating, runBlocking { repo.loadGame(game)!!.playerIds })
    }
}
