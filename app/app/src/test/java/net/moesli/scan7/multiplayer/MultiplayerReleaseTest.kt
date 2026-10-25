package net.moesli.scan7.multiplayer

import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.testing.KnownBugRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.random.Random

/**
 * Multiplayer release suite, deterministic part (docs/dev/MULTI_DEVICE.md §11): the cases where the
 * exact order of messages matters, on [FakeNetwork] (frames move only when the test delivers them).
 * Expected outcomes come from the spec (MULTI_DEVICE.md §0.1 rules, §3 roles, §4.2 conflicts,
 * §4.3 claims, §4.6 lifecycles), not from the current behaviour; known app bugs are marked
 * [net.moesli.scan7.testing.KnownBug] and listed in docs/dev/TEST_FINDINGS.md.
 */
class MultiplayerReleaseTest {
    @get:Rule
    val knownBugs = KnownBugRule()

    private val philip = Player(1, "Philip")
    private val anna = Player(2, "Anna")
    private val ben = Player(3, "Ben")
    private val cleo = Player(4, "Cleo")
    private val players = listOf(philip, anna, ben, cleo)

    private fun profile(name: String, id: String = "p-$name") = PlayerProfile(id, name, Avatar.DEFAULT)

    private inner class Table(seed: Int = 0, val everyone: List<Player> = players, game: GameState = GameState.newGame(everyone, startedAt = 1), val maxDevices: Int = MAX_GUEST_DEVICES) {
        val net = FakeNetwork(Random(seed))
        var time = 1_000L
        val directory = InMemoryDirectory(everyone)
        var host = newHost(game, null)
        val links = mutableMapOf<ClientSession, FakeClientTransport>()

        fun newHost(game: GameState, restored: HostSessionState?) = HostSession(
            "s1", "secret", game, everyone, net.host, clock = { time++ }, restored = restored, maxDevices = maxDevices, directory = directory,
        ).also { it.start() }

        fun restartHost() {
            val game = host.state
            val saved = HostSessionState.fromJson(host.exportState().toJson())
            net.killHost()
            host = newHost(game, saved)
        }

        fun phone(device: String, profile: PlayerProfile? = null, restored: ClientSessionState? = null): ClientSession =
            ClientSession("s1", "secret", device, restored = restored, profile = profile).also { connect(it) }

        fun connect(c: ClientSession) {
            val link = net.connect()
            links[c] = link
            c.attach(link)
        }

        fun drop(c: ClientSession) = net.drop(links.getValue(c).peer!!)

        fun settle() = net.deliverAll()

        fun round() = host.state.currentRound.number

        fun result(p: Player, round: Int = round()) = host.state.result(p.id, round)

        fun assertConverged(vararg clients: ClientSession) {
            for (c in clients) {
                val v = c.view.value
                assertEquals("${c.deviceId} seq", host.seq, v.seq)
                assertEquals("${c.deviceId} game", host.state, v.game)
                assertEquals("${c.deviceId} roster", host.roster, v.roster)
                assertEquals("${c.deviceId} pending", emptyList<Intent>(), v.pending)
            }
        }

        fun deviceOf(id: String) = host.roster.first { it.deviceId == id }
    }

    private fun ClientSession.claimMe(p: Player, vararg scans: Player = arrayOf(p), force: Boolean = false) =
        claim(p.id, scans.map { it.id }, force = force)

    // ---- Claims --------------------------------------------------------------------------------

    @Test
    fun claimRace_sameMe_whicheverArrivesFirstWins_theOtherIsAsked() {
        repeat(20) { seed ->
            val t = Table(seed)
            val a = t.phone("a")
            val b = t.phone("b")
            t.settle()
            a.claimMe(ben)
            b.claimMe(ben)
            t.settle()
            val winners = listOf(a, b).filter { it.me?.me == ben.id }
            assertEquals("seed $seed: exactly one phone is Ben", 1, winners.size)
            val loser = listOf(a, b).single { it !in winners }
            assertNotNull(loser.view.value.claimRejection)
            assertTrue(loser.view.value.claimRejection!!.conflicts.any { it.isMe && it.playerId == ben.id })
            assertNull(loser.me?.me)
            t.assertConverged(a, b)
        }
    }

    @Test
    fun claimRace_bothForce_lastArrivalWins_neverTwoPhonesForOnePlayer() {
        repeat(20) { seed ->
            val t = Table(seed)
            val a = t.phone("a")
            val b = t.phone("b")
            t.settle()
            a.claimMe(ben, force = true)
            b.claimMe(ben, force = true)
            t.settle()
            assertEquals(1, t.host.roster.count { it.me == ben.id })
            assertEquals(1, t.host.roster.count { ben.id in it.scans })
            t.assertConverged(a, b)
        }
    }

    @Test
    fun claimOfAnUnknownPlayer_isRejected() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.claim(999, listOf(999))
        t.settle()
        assertEquals(ClaimProblem.UNKNOWN_PLAYER, a.view.value.claimRejection?.problem)
    }

    @Test
    fun helperName_isTrimmedAndLimitedTo24() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.claim(null, listOf(ben.id), helperName = "   ")
        t.settle()
        assertEquals(ClaimProblem.HELPER_NAME_MISSING, a.view.value.claimRejection?.problem)
        a.claim(null, listOf(ben.id), helperName = "  " + "G".repeat(40) + "  ")
        t.settle()
        assertEquals("G".repeat(24), t.deviceOf("a").helperName)
    }

    @Test
    fun hostTakingAGuestsMe_isRefused_theGuestStaysThatPlayer() {
        // Decided (Q-2): the host's "You are" never takes a player who already is another phone's `me`
        // (that guest would be left a nameless "Joining…" phone); the share sheet doesn't offer them.
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.claimMe(anna)
        t.settle()
        assertTrue(t.host.claim(philip.id, listOf(philip.id)))
        assertEquals(false, t.host.claim(anna.id, listOf(anna.id)))
        t.settle()
        assertEquals(anna.id, a.me?.me)
        assertEquals(anna.id, t.deviceOf("a").me)
        assertEquals(philip.id, t.deviceOf(HOST_DEVICE).me)
        assertEquals(DeviceLabel.OfPlayer("Anna"), t.deviceOf("a").label(players.associateBy { it.id }))
        // Scans still follow "the host's claims win": taking Anna over for scanning is fine.
        assertTrue(t.host.claim(philip.id, listOf(philip.id, anna.id)))
        t.settle()
        assertEquals(anna.id, a.me?.me)
        assertEquals(listOf(philip.id, anna.id), t.deviceOf(HOST_DEVICE).scans)
        t.assertConverged(a)
    }

    @Test
    fun profileMatch_aliasBeatsName() {
        val t = Table()
        t.directory.addAlias("p-x", cleo.id)
        val a = t.phone("a", profile = profile("Anna", id = "p-x"))
        t.settle()
        assertEquals(cleo.id, a.me?.me)
    }

    @Test
    fun profileMatch_twoSeatedWithTheSameName_noAutoClaim() {
        val twins = listOf(philip, anna, Player(5, "anna "))
        val t = Table(everyone = twins)
        val a = t.phone("a", profile = profile("Anna"))
        t.settle()
        assertNull(a.me?.me)
    }

    @Test
    fun addMe_seatsTheProfile_once_evenIfSentTwice() {
        val t = Table()
        val d = t.phone("d", profile = profile("Dora"))
        t.settle()
        d.addMe()
        d.addMe() // double tap / retry after a reconnect
        t.settle()
        assertEquals("one Dora at the table", 1, t.host.state.playerIds.count { id -> t.directory.players.firstOrNull { it.id == id }?.name == "Dora" })
        assertEquals(5, t.host.state.playerIds.size)
        assertEquals(t.host.state.playerIds.last(), d.me?.me)
        assertNull(d.view.value.claimRejection)
        t.assertConverged(d)
    }

    @Test
    fun addMe_againAfterAReconnect_claimsTheSeatedPlayer_noSecondSeat() {
        val t = Table()
        val d = t.phone("d", profile = profile("Dora"))
        t.settle()
        d.addMe()
        t.settle()
        val dora = d.me?.me
        assertNotNull(dora)
        t.drop(d)
        t.connect(d)
        t.settle()
        d.addMe() // the claim screen's Done again
        t.settle()
        assertEquals(5, t.host.state.playerIds.size)
        assertEquals(dora, d.me?.me)
        assertEquals(dora, t.deviceOf("d").me)
        t.assertConverged(d)
    }

    @Test
    fun addMe_sameProfileOnTwoPhones_secondIsRefused_andMayPickSomeoneElse() {
        // Decided (Q-1): a player with the profile's name already plays on another phone → the second
        // "Add me" is refused (ALREADY_PLAYING, with the name), no second "Dora"; it can still claim.
        val t = Table()
        val d1 = t.phone("d1", profile = profile("Dora"))
        val d2 = t.phone("d2", profile = profile("Dora"))
        t.settle()
        d1.addMe()
        t.settle()
        d2.addMe()
        t.settle()
        assertEquals(5, t.host.state.playerIds.size)
        assertEquals(ClaimProblem.ALREADY_PLAYING, d2.view.value.claimRejection?.problem)
        assertEquals("Dora", d2.view.value.claimRejection?.name)
        assertNull(d2.me?.me)
        d2.claimMe(cleo)
        t.settle()
        assertEquals(cleo.id, d2.me?.me)
        assertNull(d2.view.value.claimRejection)
        t.assertConverged(d1, d2)
    }

    @Test
    fun addMe_otherProfileWithTheNameOfAnotherPhonesMe_isRefused() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.claimMe(anna)
        t.settle()
        val d = t.phone("d", profile = profile("anna ", id = "p-other"))
        t.settle()
        d.addMe()
        t.settle()
        assertEquals(ClaimProblem.ALREADY_PLAYING, d.view.value.claimRejection?.problem)
        assertEquals("Anna", d.view.value.claimRejection?.name)
        assertEquals(4, t.host.state.playerIds.size)
    }

    @Test
    fun addMe_whenTheGameIsOver_isRefused_andNothingIsStored() {
        val t = Table()
        val d = t.phone("d", profile = profile("Dora"))
        t.settle()
        t.host.perform(EndGame(1))
        t.settle()
        d.addMe()
        t.settle()
        assertEquals(ClaimProblem.CANNOT_ADD, d.view.value.claimRejection?.problem)
        assertTrue(t.directory.players.none { it.name == "Dora" })
    }

    @Test
    fun addMe_withoutAProfile_isRefused() {
        val t = Table()
        val d = t.phone("d")
        t.settle()
        d.addMe()
        t.settle()
        assertEquals(ClaimProblem.NO_PROFILE, d.view.value.claimRejection?.problem)
    }

    // ---- Scoring races -------------------------------------------------------------------------

    @Test
    fun ownCorrectionBeforeTheFirstEchoArrives_isNotStale() {
        // Rule 6 / §3: a guest may change its own entries of the running round. Scanning Anna and
        // correcting it right away (or twice while offline) must not be refused as "already scored".
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.claimMe(anna)
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 10))
        a.perform(ScorePoints(anna.id, 1, 20))
        t.settle()
        assertEquals(20, t.result(anna).points)
        assertEquals(emptyList<IntentRejected>(), a.view.value.rejections)
    }

    @Test
    fun offlineScanThenOfflineCorrection_bothSentOnReconnect_theCorrectionStands() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        t.drop(a)
        a.perform(ScorePoints(anna.id, 1, 10))
        a.perform(ScorePoints(anna.id, 1, 12))
        t.connect(a)
        t.settle()
        assertEquals(12, t.result(anna).points)
        assertEquals(emptyList<IntentRejected>(), a.view.value.rejections)
    }

    @Test
    fun ownEarlierEntry_thenTheHostChangedIt_ownLateCorrectionIsStillStale() {
        // MP-1 fix keeps real conflicts: the guest's own change doesn't count, the host's later one does.
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 10))
        t.settle()
        val base = a.view.value.seq
        t.host.perform(ScorePoints(anna.id, 1, 15))
        a.perform(ScorePoints(anna.id, 1, 20), baseSeq = base) // camera opened before the host's change arrived
        t.settle()
        assertEquals(15, t.result(anna).points)
        val r = a.view.value.rejections.single()
        assertEquals(RejectReason.STALE, r.reason)
        assertEquals(HOST_DEVICE, r.author)
    }

    @Test
    fun ownOfflineCorrection_survivesAHostRestartInBetween() {
        // The device that last changed a result is part of the saved session (TouchedResult.by).
        val t = Table()
        val a = t.phone("a")
        t.settle()
        val base = a.view.value.seq
        a.perform(ScorePoints(anna.id, 1, 10))
        t.settle()
        t.drop(a)
        a.perform(ScorePoints(anna.id, 1, 12), baseSeq = base)
        t.restartHost()
        t.connect(a)
        t.settle()
        assertEquals(12, t.result(anna).points)
        assertEquals(emptyList<IntentRejected>(), a.view.value.rejections)
    }

    @Test
    fun anotherPhonesEntryInBetween_isStale_evenIfThisPhoneTouchedItFirst() {
        val t = Table()
        val a = t.phone("a")
        val b = t.phone("b")
        t.settle()
        val base = a.view.value.seq
        a.perform(ScorePoints(cleo.id, 1, 10))
        t.settle()
        t.host.perform(ResetToOpen(cleo.id, 1))
        t.settle()
        b.perform(ScorePoints(cleo.id, 1, 30))
        t.settle()
        a.perform(ScorePoints(cleo.id, 1, 11), baseSeq = base)
        t.settle()
        assertEquals(30, t.result(cleo).points)
        assertEquals(RejectReason.STALE, a.view.value.rejections.last().reason)
        assertEquals("b", a.view.value.rejections.last().author)
    }

    @Test
    fun twoGuestsSamePlayerSameBase_firstDeliveredWins_secondToldByWhom() {
        repeat(20) { seed ->
            val t = Table(seed)
            val a = t.phone("a")
            val b = t.phone("b")
            t.settle()
            a.perform(ScorePoints(cleo.id, 1, 11))
            b.perform(ScorePoints(cleo.id, 1, 22))
            t.settle()
            val v = t.result(cleo).points
            val (winner, loser) = if (v == 11) a to b else b to a
            val r = loser.view.value.rejections.single()
            assertEquals(winner.deviceId, r.author)
            assertTrue(winner.view.value.rejections.isEmpty())
            t.assertConverged(a, b)
        }
    }

    @Test
    fun hostResetVsGuestEdit_eitherOrder_noLostUpdateAndTheGuestKnows() {
        for (hostFirst in listOf(true, false)) {
            val t = Table()
            val a = t.phone("a")
            t.settle()
            a.perform(ScorePoints(anna.id, 1, 10))
            t.settle()
            if (hostFirst) {
                t.host.perform(ResetToOpen(anna.id, 1))
                a.perform(ScorePoints(anna.id, 1, 20)) // based on before the reset (not delivered yet)
            } else {
                a.perform(ScorePoints(anna.id, 1, 20))
                t.settle()
                t.host.perform(ResetToOpen(anna.id, 1))
            }
            t.settle()
            if (hostFirst) {
                assertTrue(t.result(anna).isOpen)
                assertEquals(RejectReason.STALE, a.view.value.rejections.single().reason)
            } else {
                assertTrue(t.result(anna).isOpen)
                assertTrue(a.view.value.rejections.isEmpty())
            }
            t.assertConverged(a)
        }
    }

    @Test
    fun hostEditOfAGuestEntry_thenGuestEdit_isRefused_hostValueStays() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 10))
        t.settle()
        t.host.perform(ScorePoints(anna.id, 1, 15))
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 30))
        t.settle()
        assertEquals(15, t.result(anna).points)
        assertEquals(HOST_DEVICE, a.view.value.rejections.single().author)
    }

    @Test
    fun guestBust_thenOtherGuestScore_sameMoment() {
        repeat(10) { seed ->
            val t = Table(seed)
            val a = t.phone("a")
            val b = t.phone("b")
            t.settle()
            a.perform(Bust(ben.id, 1))
            b.perform(ScorePoints(ben.id, 1, 7))
            t.settle()
            val r = t.result(ben)
            assertTrue(r.status == ResultStatus.BUST || r.points == 7)
            assertEquals(1, a.view.value.rejections.size + b.view.value.rejections.size)
            t.assertConverged(a, b)
        }
    }

    @Test
    fun undoBustAfterTheRoundClosed_isRefused() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.perform(Bust(anna.id, 1))
        t.settle()
        t.host.perform(CloseRound(1))
        t.settle()
        a.perform(UndoBust(anna.id, 1))
        t.settle()
        assertEquals(ResultStatus.BUST, t.result(anna, 1).status)
        assertEquals(1, a.view.value.rejections.size)
    }

    // ---- Round / game lifecycle races ----------------------------------------------------------

    @Test
    fun scanInFlight_whenTheHostClosesAndStartsTheNextRound_isRefused_notInRound2() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 9))
        t.host.perform(CloseRoundAndStartNext(1))
        t.settle()
        assertEquals(ResultStatus.BUST, t.result(anna, 1).status)
        assertTrue(t.result(anna, 2).isOpen)
        assertEquals(1, a.view.value.rejections.size)
        t.assertConverged(a)
    }

    @Test
    fun scanInFlight_whenTheHostEndsTheGame_isRefused() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 9))
        t.host.perform(EndGame(1))
        t.settle()
        assertTrue(t.host.state.finishedAt != null)
        assertTrue(t.result(anna, 1).points != 9)
        assertEquals(1, a.view.value.rejections.size)
        t.assertConverged(a)
    }

    @Test
    fun scanInFlight_whenTheHostStartsTheNextGame_doesNotLandInTheNewGame() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        t.host.perform(EndGame(1))
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 9)) // round 1 again in the next game!
        t.host.newGame(GameState.newGame(players, startedAt = 2), players)
        t.settle()
        assertTrue(t.result(anna, 1).isOpen)
        t.assertConverged(a)
    }

    @Test
    fun reopenedRound_guestMayEditItsOwnEntryAgain() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 9))
        t.settle()
        t.host.perform(CloseRound(1))
        t.host.perform(ReopenRound(1))
        t.settle()
        assertTrue(a.mayEdit(anna.id))
        assertEquals("a", t.host.authors[ResultKey(1, anna.id)])
        a.perform(ScorePoints(anna.id, 1, 19))
        t.settle()
        assertEquals(19, t.result(anna).points)
        t.assertConverged(a)
    }

    @Test
    fun guestEntriesStayItsOwnAcrossAReconnect() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 9))
        t.settle()
        t.drop(a)
        t.connect(a)
        t.settle()
        assertTrue(a.mayEdit(anna.id))
        a.perform(ScorePoints(anna.id, 1, 10))
        t.settle()
        assertEquals(10, t.result(anna).points)
    }

    @Test
    fun guestEntriesStayItsOwnAcrossAHostRestart() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 9))
        t.settle()
        t.restartHost()
        t.connect(a)
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 10))
        t.settle()
        assertEquals(10, t.result(anna).points)
        assertTrue(a.view.value.rejections.isEmpty())
    }

    @Test
    fun retriedIntentAfterAHostRestart_isAppliedOnce() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 9))
        t.net.deliverNext() // the intent reaches the host; the event doesn't reach the guest
        t.restartHost()
        t.connect(a)
        t.settle()
        assertEquals(1L, t.host.seq)
        assertEquals(9, t.result(anna).points)
        t.assertConverged(a)
    }

    // ---- Leave / remove / end ------------------------------------------------------------------

    @Test
    fun leaveWithAScanWaiting_theScanIsDropped_notAppliedLater() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        t.drop(a)
        a.perform(ScorePoints(anna.id, 1, 9))
        a.leave()
        val again = t.phone("a")
        t.settle()
        assertTrue(t.result(anna).isOpen)
        assertEquals(ClientStatus.JOINED, again.view.value.status)
    }

    @Test
    fun removedPhone_itsIntentInFlight_isNotApplied() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 9))
        t.host.remove("a")
        t.settle()
        assertTrue(t.result(anna).isOpen)
        assertEquals(JoinRejection.REMOVED, a.view.value.joinRejection)
    }

    @Test
    fun removedPhone_freesItsSlot() {
        val t = Table(maxDevices = 2)
        val a = t.phone("a")
        t.phone("b")
        t.settle()
        t.host.remove("a")
        t.settle()
        val c = t.phone("c")
        t.settle()
        assertEquals(ClientStatus.JOINED, c.view.value.status)
        assertEquals(JoinRejection.REMOVED, a.view.value.joinRejection)
    }

    @Test
    fun offlinePhonesKeepTheirSlot_aNewPhoneIsFull() {
        val t = Table(maxDevices = 1)
        val a = t.phone("a")
        t.settle()
        t.drop(a)
        val b = t.phone("b")
        t.settle()
        assertEquals(JoinRejection.SESSION_FULL, b.view.value.joinRejection)
        t.connect(a)
        t.settle()
        assertEquals(ClientStatus.JOINED, a.view.value.status)
    }

    @Test
    fun stopSharing_withAnIntentInFlight_isNotApplied_guestEnded() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 9))
        t.host.end()
        t.settle()
        assertTrue(t.result(anna).isOpen)
        assertEquals(ClientStatus.ENDED, a.view.value.status)
    }

    @Test
    fun leftPhone_rejoining_canStillEditItsEntries() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 9))
        t.settle()
        a.leave()
        t.settle()
        val again = t.phone("a")
        t.settle()
        again.perform(ScorePoints(anna.id, 1, 10))
        t.settle()
        assertEquals(10, t.result(anna).points)
    }

    @Test
    fun anotherGuest_cannotEditTheEntriesOfAPhoneThatLeft() {
        val t = Table()
        val a = t.phone("a")
        val b = t.phone("b")
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 9))
        t.settle()
        a.leave()
        t.settle()
        b.perform(ScorePoints(anna.id, 1, 1))
        t.settle()
        assertEquals(9, t.result(anna).points)
        assertEquals(1, b.view.value.rejections.size)
    }

    // ---- Lineup / new game -----------------------------------------------------------------------

    @Test
    fun playerRemoved_intentInFlightForThem_isRefused_noCrash() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.claimMe(anna)
        t.settle()
        a.perform(ScorePoints(anna.id, 1, 9))
        t.host.perform(ChangeLineup.of(t.host.state.seats.filter { it.playerId != anna.id }, emptyList()))
        t.settle()
        assertEquals(1, a.view.value.rejections.size)
        assertEquals("Anna", a.view.value.formerMe)
        assertNull(a.me?.me)
        t.assertConverged(a)
    }

    @Test
    fun playerRemovedAndAddedAgain_comesBackUnclaimed() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.claimMe(anna)
        t.settle()
        val seats = t.host.state.seats
        t.host.perform(ChangeLineup.of(seats.filter { it.playerId != anna.id }, emptyList()))
        t.host.perform(ChangeLineup.of(seats, emptyList()))
        t.settle()
        assertTrue(anna.id in t.host.state.playerIds)
        assertTrue(t.host.roster.none { it.me == anna.id || anna.id in it.scans })
    }

    @Test
    fun newGame_keepsClaimsOfPlayersStillSeated_otherScansStay() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.claimMe(anna, anna, cleo)
        t.settle()
        t.host.perform(EndGame(1))
        t.host.newGame(GameState.newGame(listOf(philip, ben, cleo), startedAt = 2), players)
        t.settle()
        assertEquals("Anna", a.view.value.formerMe)
        assertEquals(listOf(cleo.id), a.myScans)
        t.assertConverged(a)
    }

    @Test
    fun newGame_whileAGuestIsOffline_itComesAlongOnReconnect() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.claimMe(anna)
        t.settle()
        t.drop(a)
        t.host.perform(EndGame(1))
        t.host.newGame(GameState.newGame(players, startedAt = 2, id = 2), players)
        t.connect(a)
        t.settle()
        assertEquals(2L, a.view.value.game?.id)
        assertEquals(anna.id, a.me?.me)
    }

    // ---- Avatars ---------------------------------------------------------------------------------

    @Test
    fun avatar_ownAndScanned_allowed_othersNot_helperOnlyItsScans() {
        val t = Table()
        val a = t.phone("a")
        val h = t.phone("h")
        t.settle()
        a.claimMe(anna, anna, ben)
        h.claim(null, listOf(cleo.id), helperName = "Grandma")
        t.settle()
        val lime = Avatar(Avatar.DEFAULT.face, Avatar.DEFAULT.pattern, "lime")
        a.setAvatar(anna.id, lime)
        a.setAvatar(ben.id, lime)
        a.setAvatar(philip.id, lime)
        h.setAvatar(cleo.id, lime)
        h.setAvatar(anna.id, lime)
        t.settle()
        val byId = a.view.value.players
        assertEquals("lime", byId.getValue(anna.id).avatar.color)
        assertEquals("lime", byId.getValue(ben.id).avatar.color)
        assertEquals("lime", byId.getValue(cleo.id).avatar.color)
        assertTrue(byId.getValue(philip.id).avatar.color != "lime")
        assertEquals(AvatarProblem.NOT_ALLOWED, a.view.value.avatarRejection?.problem)
        assertEquals(AvatarProblem.NOT_ALLOWED, h.view.value.avatarRejection?.problem)
    }

    @Test
    fun avatar_whileOffline_isNotQueued() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.claimMe(anna)
        t.settle()
        t.drop(a)
        a.setAvatar(anna.id, Avatar(Avatar.DEFAULT.face, Avatar.DEFAULT.pattern, "lime"))
        t.connect(a)
        t.settle()
        assertTrue(a.view.value.players.getValue(anna.id).avatar.color != "lime")
        assertTrue(a.view.value.pending.isEmpty())
    }

    @Test
    fun avatar_ofARemovedPlayer_isUnknownPlayer() {
        val t = Table()
        val a = t.phone("a")
        t.settle()
        a.claimMe(anna, anna, ben)
        t.settle()
        t.host.perform(ChangeLineup.of(t.host.state.seats.filter { it.playerId != ben.id }, emptyList()))
        a.setAvatar(ben.id, Avatar(Avatar.DEFAULT.face, Avatar.DEFAULT.pattern, "lime"))
        t.settle()
        assertNotNull(a.view.value.avatarRejection)
    }

    // ---- Many phones -----------------------------------------------------------------------------

    @Test
    fun tenGuestsScoreAtOnce_inEveryOrder_converge() {
        val ten = (1L..10L).map { Player(it, "P$it") }
        repeat(10) { seed ->
            val t = Table(seed, everyone = ten)
            val phones = (1..10).map { t.phone("g$it") }
            t.settle()
            phones.forEachIndexed { i, p -> p.perform(ScorePoints(ten[i].id, 1, i + 1)) }
            t.settle()
            ten.forEachIndexed { i, p -> assertEquals(i + 1, t.host.state.result(p.id).points) }
            t.assertConverged(*phones.toTypedArray())
        }
    }

    @Test
    fun eleventhGuest_isFull_evenWhileTheOthersAreMidHandshake() {
        repeat(10) { seed ->
            val t = Table(seed)
            val phones = (1..11).map { t.phone("g$it") }
            t.settle()
            // Whichever hello arrives 11th is turned away; the other ten are in.
            assertEquals(1, phones.count { it.view.value.joinRejection == JoinRejection.SESSION_FULL })
            assertEquals(10, phones.count { it.view.value.status == ClientStatus.JOINED })
            assertEquals(10, t.host.roster.size - 1)
        }
    }

    @Test
    fun hostRestart_claimsAndHelpersKept_profileMatchStillWorks() {
        val t = Table()
        val a = t.phone("a", profile = profile("Anna"))
        val h = t.phone("h")
        t.settle()
        h.claim(null, listOf(ben.id), helperName = "Grandma")
        t.settle()
        t.restartHost()
        t.connect(a)
        t.connect(h)
        t.settle()
        assertEquals(anna.id, t.deviceOf("a").me)
        assertEquals("Grandma", t.deviceOf("h").helperName)
        t.assertConverged(a, h)
    }
}
