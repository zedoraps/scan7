package net.moesli.scan7.multiplayer

import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.AvatarCatalog
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.MAX_PLAYERS
import net.moesli.scan7.game.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** "My profile" in the join (docs/dev/MULTI_DEVICE.md §4.4): matching, aliases and "Add me to the game". */
class ProfileMatchTest {
    private val anna = Player(1, "Anna")
    private val ben = Player(2, "Ben")
    private val cleo = Player(3, "Cleo")
    private val players = listOf(anna, ben, cleo)
    private val avatar: Avatar = AvatarCatalog.examples[1].second

    private fun profile(name: String, id: String = "p-$name") = PlayerProfile(id, name, avatar)

    // ---- JoinMatch (pure) ----

    @Test
    fun match_aliasFirst_thenTheOnlySameName_neverAnotherPhonesMe() {
        assertEquals(JoinMatch.Result.Alias(2), JoinMatch.match(profile("Anna"), players, aliases = setOf(2), takenAsMe = emptySet()))
        assertEquals(JoinMatch.Result.SameName(1), JoinMatch.match(profile("  aNNa "), players, emptySet(), emptySet()))
        assertEquals(JoinMatch.Result.None, JoinMatch.match(profile("Dora"), players, emptySet(), emptySet()))
        // Anna already is another phone (or the host): never taken over silently.
        assertEquals(JoinMatch.Result.None, JoinMatch.match(profile("Anna"), players, emptySet(), takenAsMe = setOf(1)))
        assertEquals(JoinMatch.Result.SameName(1), JoinMatch.match(profile("Anna"), players, aliases = setOf(2), takenAsMe = setOf(2)))
        // Two Annas at the table: ambiguous, the guest picks.
        assertEquals(JoinMatch.Result.None, JoinMatch.match(profile("Anna"), players + Player(9, "anna"), emptySet(), emptySet()))
        // An alias of a player who isn't seated doesn't count.
        assertEquals(JoinMatch.Result.None, JoinMatch.match(profile("Dora"), players, aliases = setOf(42), takenAsMe = emptySet()))
    }

    @Test
    fun profile_jsonRoundTrip_andGarbage() {
        val p = profile("Philip").copy(id = "1b4e28ba-2fa1-11d2-883f-0016d3cca427")
        assertEquals(p, PlayerProfile.fromJson(p.toJson()))
        assertNull(PlayerProfile.fromJson(null))
        assertNull(PlayerProfile.fromJson("{nope"))
        assertNull(PlayerProfile.fromJson(PlayerProfile("", "x", avatar).toJson()))
        assertEquals("Philip", PlayerProfile("i", "  Philip  ", avatar).cleaned().name)
    }

    // ---- Sessions on the fake network ----

    private inner class Table(seats: List<Player> = players, val directory: InMemoryDirectory = InMemoryDirectory(players)) {
        val net = FakeNetwork(Random(0))
        val added = mutableListOf<Player>()
        val host = HostSession(
            sessionId = "s1",
            token = "secret",
            initial = GameState.newGame(seats, startedAt = 1),
            players = seats,
            transport = net.host,
            clock = { 1_000L },
            directory = directory,
            hostProfile = profile("Host", "p-host"),
        ).also {
            it.onPlayerAdded = { p -> added += p }
            it.start()
        }

        fun join(device: String, profile: PlayerProfile?): ClientSession =
            ClientSession("s1", "secret", device, profile = profile).also {
                it.attach(net.connect())
                net.deliverAll()
            }

        fun device(id: String) = host.roster.first { it.deviceId == id }
    }

    @Test
    fun sameName_claimsAtOnce_andStoresTheAlias() {
        val t = Table()
        val guest = t.join("phone-a", profile("anna"))
        assertEquals(ClientStatus.JOINED, guest.view.value.status)
        assertEquals(anna.id, guest.me?.me)
        assertEquals(listOf(anna.id), guest.myScans)
        assertEquals(setOf(anna.id), t.directory.aliases("p-anna"))
        // The guest learns who hosted (its copy records it).
        assertEquals("p-host", guest.view.value.hostProfile?.id)
    }

    @Test
    fun alias_winsOverTheName_nextTime() {
        val dir = InMemoryDirectory(players).apply { addAlias("p-Philip", ben.id) }
        val t = Table(directory = dir)
        val guest = t.join("phone-a", profile("Philip"))
        assertEquals(ben.id, guest.me?.me)
    }

    @Test
    fun match_theNewestAliasWins_notTheSeatOrder() {
        // Aliases come newest first; Cleo (newer) beats Ben although Ben sits earlier.
        assertEquals(JoinMatch.Result.Alias(3), JoinMatch.match(profile("Philip"), players, aliases = linkedSetOf(3L, 2L), takenAsMe = emptySet()))
        val dir = InMemoryDirectory(players).apply { addAlias("p-Philip", ben.id); addAlias("p-Philip", cleo.id) }
        assertEquals(listOf(cleo.id, ben.id), dir.aliases("p-Philip").toList())
        assertEquals(cleo.id, Table(directory = dir).join("phone-a", profile("Philip")).me?.me)
    }

    @Test
    fun aCorrection_dropsTheWrongAlias_andIsRecognisedNextTime() {
        // B2-1: an old wrong alias (or a wrong name match) must not come back after the guest corrected it.
        val dir = InMemoryDirectory(players).apply { addAlias("p-Philip", ben.id) }
        val t = Table(directory = dir)
        val guest = t.join("phone-a", profile("Philip"))
        assertEquals(ben.id, guest.me?.me)
        // "I'm one of these": Cleo.
        guest.claim(cleo.id, listOf(cleo.id))
        t.net.deliverAll()
        assertEquals(setOf(cleo.id), dir.aliases("p-Philip"))
        // Next game, Ben and Cleo both seated: Cleo.
        assertEquals(cleo.id, Table(directory = dir).join("phone-a", profile("Philip")).me?.me)
    }

    @Test
    fun aWrongNameMatch_correctedOnce_isNotMatchedAgain() {
        val t = Table()
        val guest = t.join("phone-a", profile("Anna"))
        assertEquals(anna.id, guest.me?.me)
        guest.claim(cleo.id, listOf(cleo.id))
        t.net.deliverAll()
        assertEquals(setOf(cleo.id), t.directory.aliases("p-Anna"))
        assertEquals(cleo.id, Table(directory = t.directory).join("phone-a", profile("Anna")).me?.me)
    }

    @Test
    fun becomingAHelper_keepsTheAlias() {
        val dir = InMemoryDirectory(players).apply { addAlias("p-Philip", ben.id) }
        val t = Table(directory = dir)
        val guest = t.join("phone-a", profile("Philip"))
        guest.claim(null, listOf(ben.id), helperName = "Philip")
        t.net.deliverAll()
        assertEquals(setOf(ben.id), dir.aliases("p-Philip"))
    }

    @Test
    fun aMatchAnotherPhoneScans_isClaimedWithoutTakingTheScan() {
        val t = Table()
        val helper = t.join("phone-h", null)
        helper.claim(null, listOf(anna.id), helperName = "Grandma")
        t.net.deliverAll()
        val guest = t.join("phone-a", profile("Anna"))
        assertEquals(anna.id, guest.me?.me)
        assertEquals(emptyList<Long>(), guest.myScans)
        assertEquals(listOf(anna.id), t.device("phone-h").scans)
    }

    @Test
    fun noProfile_orNoMatch_asksAsBefore() {
        val t = Table()
        assertNull(t.join("phone-x", null).me?.me)
        assertNull(t.join("phone-d", profile("Dora")).me?.me)
    }

    @Test
    fun aRejoin_keepsTheClaim_andIsNotMatchedAgain() {
        val t = Table()
        val guest = t.join("phone-a", profile("Dora"))
        guest.claim(cleo.id, listOf(cleo.id))
        t.net.deliverAll()
        // "I'm one of these": remembered for next time.
        assertEquals(setOf(cleo.id), t.directory.aliases("p-Dora"))
        // The same phone joins again (new link): still Cleo.
        guest.attach(t.net.connect())
        t.net.deliverAll()
        assertEquals(cleo.id, guest.me?.me)
    }

    @Test
    fun addMe_seatsTheProfile_inTheRunningRound_andTellsTheHost() {
        val t = Table()
        val guest = t.join("phone-d", profile("Dora"))
        guest.addMe(scans = listOf(ben.id))
        t.net.deliverAll()
        val dora = t.added.single()
        assertEquals("Dora", dora.name)
        assertEquals(avatar, dora.avatar)
        assertTrue(dora.id in t.host.state.playerIds)
        assertTrue(t.host.state.result(dora.id, 1).isOpen)
        assertEquals(dora.id, guest.me?.me)
        assertEquals(listOf(dora.id, ben.id), guest.myScans)
        assertEquals(setOf(dora.id), t.directory.aliases("p-Dora"))
        // Every phone has the new player (the lineup event carries name + avatar).
        assertEquals(t.host.state, guest.view.value.game)
        assertEquals("Dora", guest.view.value.players[dora.id]?.name)
        // The host's player list has her now.
        assertTrue(t.directory.players.any { it.id == dora.id })
    }

    @Test
    fun addMe_reusesAStoredPlayerWithThatName() {
        val dora = Player(7, "Dora", avatar)
        val t = Table(directory = InMemoryDirectory(players + dora))
        val guest = t.join("phone-d", profile("dora"))
        guest.addMe()
        t.net.deliverAll()
        assertEquals(7L, guest.me?.me)
        assertEquals(listOf(dora), t.added)
    }

    @Test
    fun addMe_onAFullTable_orWithoutAProfile_isRefused() {
        val full = (1..MAX_PLAYERS.toLong()).map { Player(it, "P$it") }
        val t = Table(seats = full, directory = InMemoryDirectory(full))
        val guest = t.join("phone-d", profile("Dora"))
        guest.addMe()
        t.net.deliverAll()
        assertEquals(ClaimProblem.CANNOT_ADD, guest.view.value.claimRejection?.problem)
        assertTrue(t.added.isEmpty())
        assertTrue(t.directory.players.none { it.name == "Dora" })

        val t2 = Table()
        val anonymous = t2.join("phone-x", null)
        anonymous.addMe()
        t2.net.deliverAll()
        assertEquals(ClaimProblem.NO_PROFILE, anonymous.view.value.claimRejection?.problem)
    }

    @Test
    fun hello_and_claim_carryTheProfile_onTheWire() {
        val codec = WireCodec()
        val hello = Hello("s", "t", "d", null, profile("Anna"))
        assertEquals(hello, (codec.decode(codec.encode(hello)) as Decoded.Message).message)
        val claim = Claim(null, listOf(2), addMe = true)
        assertEquals(claim, (codec.decode(codec.encode(claim)) as Decoded.Message).message)
        // An older hello without a profile still decodes (the field has a default).
        val old = """{"v":1,"m":{"type":"hello","sessionId":"s","token":"t","deviceId":"d"}}""".encodeToByteArray()
        assertNull(((codec.decode(byteArrayOf(WireCodec.PLAIN) + old) as Decoded.Message).message as Hello).profile)
    }
}
