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
        override fun sessionActive(context: Context, active: Boolean) = Unit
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
        val active = mutableListOf<Boolean>()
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
                MutableStateFlow(TransportStatus.Advertising),
            )
        }
        override fun join(context: Context, link: JoinLink, scheduler: Scheduler) = RadioLink<ClientTransport>(
            object : ClientTransport {
                override fun start(listener: ClientTransport.Listener) = Unit
                override fun send(frame: ByteArray) = Unit
                override fun disconnect() {
                    disconnects++
                }
            },
            MutableStateFlow(TransportStatus.Discovering),
        )
        override fun sessionActive(context: Context, active: Boolean) {
            this.active += active
        }
    }

    @Test
    fun cancelJoin_beforeItConnected_endsTheSearch_butAJoinedGameStays() {
        val radio = SilentRadio()
        val guestPhone = ShareRuntime(context, repo, radio)
        val link = JoinLink.create()
        guestPhone.join(link, LinkMode.RADIO)
        await("searching") { guestPhone.state.value.guest?.status == ClientStatus.CONNECTING }
        assertEquals(listOf(true), radio.active)
        // Back from another code's Join screen does nothing.
        runBlocking { guestPhone.cancelJoin(JoinLink.create()).join() }
        assertTrue(guestPhone.state.value.guest != null)

        runBlocking { guestPhone.cancelJoin(link).join() }
        assertEquals(null, guestPhone.state.value.guest)
        assertEquals(listOf(true, false), radio.active) // the service and its notification stop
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
    fun appStart_resumesTheSavedHostSession_sameCode_butNeverAStoppedOne() {
        val game = runBlocking { repo.startGame(listOf(repo.addPlayer("Anna"))) }
        val before = ShareRuntime(context, repo, SilentRadio())
        before.host(game, LinkMode.RADIO)
        await("hosting") { before.state.value.host != null }
        val code = before.state.value.host!!.link
        // Process death: a new runtime on the same database; the app start resumes it from Home (U12).
        val after = ShareRuntime(context, repo, SilentRadio())
        runBlocking { after.resumeSavedHost().join() }
        await("shared again") { after.state.value.host != null }
        assertEquals(game, after.state.value.host!!.gameId)
        assertEquals(code, after.state.value.host!!.link)

        // Stop sharing: the next app start shares nothing (MP-5: a stopped share never comes back).
        runBlocking { after.stopHosting().join() }
        assertEquals(null, runBlocking { repo.shareSession(game) })
        val again = ShareRuntime(context, repo, SilentRadio())
        runBlocking { again.resumeSavedHost().join() }
        Thread.sleep(200)
        assertEquals(null, again.state.value.host)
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

    @Test
    fun appStart_resumesAFinishedGameOnlyWithinTenMinutes() {
        val game = runBlocking { repo.startGame(listOf(repo.addPlayer("Anna"), repo.addPlayer("Ben"))) }
        val before = ShareRuntime(context, repo, SilentRadio())
        before.host(game, LinkMode.RADIO)
        await("hosting") { before.state.value.host != null }
        val ended = runBlocking { repo.endGame(game) }.finishedAt!!
        // 9 minutes later: Play again / New game should still take the phones along.
        val soon = ShareRuntime(context, repo, SilentRadio(), now = { ended + 9 * 60_000L })
        runBlocking { soon.resumeSavedHost().join() }
        await("shared again") { soon.state.value.host != null }
        // 11 minutes later (another app start): forgotten, nothing shares, the saved row is gone.
        val late = ShareRuntime(context, repo, SilentRadio(), now = { ended + 11 * 60_000L })
        runBlocking { late.resumeSavedHost().join() }
        Thread.sleep(200)
        assertEquals(null, late.state.value.host)
        assertEquals(null, runBlocking { repo.shareSession(game) })
    }
}
