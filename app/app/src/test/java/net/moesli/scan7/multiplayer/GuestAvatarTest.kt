package net.moesli.scan7.multiplayer

import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Change avatar" on a guest: own player and scanned players only, stored and broadcast by the host. */
class GuestAvatarTest {
    private val anna = Player(1, "Anna")
    private val ben = Player(2, "Ben")
    private val cleo = Player(3, "Cleo")
    private val dan = Player(4, "Dan")
    private val players = listOf(anna, ben, cleo, dan)
    private val grin = Avatar("grin", "plain", "sand")

    private inner class Table {
        val net = FakeNetwork()
        val stored = mutableListOf<Player>()
        var storeFails = false
        val host = HostSession(
            sessionId = "s1",
            token = "secret",
            initial = GameState.newGame(players, startedAt = 1),
            players = players,
            transport = net.host,
            clock = { 1_000L },
            playerStore = { p ->
                check(!storeFails) { "disk full" }
                stored += p
            },
        ).also { it.start() }

        fun join(device: String) = ClientSession("s1", "secret", device).also {
            it.attach(net.connect())
            net.deliverAll()
        }
    }

    @Test
    fun rule_selfAndScannedOnly() {
        val state = GameState.newGame(players, startedAt = 1)
        val annaPhone = DeviceInfo("a", me = anna.id, scans = listOf(anna.id, cleo.id))
        assertTrue(GuestRules.mayChangeAvatar(annaPhone, anna.id)) // self
        assertTrue(GuestRules.mayChangeAvatar(annaPhone, cleo.id)) // scanned
        assertFalse(GuestRules.mayChangeAvatar(annaPhone, ben.id)) // someone else
        assertFalse(GuestRules.mayChangeAvatar(null, anna.id)) // not in the roster
        // "Me" counts even when this phone doesn't scan itself.
        assertTrue(GuestRules.mayChangeAvatar(DeviceInfo("a", me = anna.id), anna.id))

        val helper = DeviceInfo("g", helperName = "Grandma", scans = listOf(dan.id))
        assertTrue(GuestRules.mayChangeAvatar(helper, dan.id))
        assertFalse(GuestRules.mayChangeAvatar(helper, anna.id))

        assertNull(GuestRules.avatarRefusal(state, annaPhone, cleo.id))
        assertEquals(AvatarProblem.NOT_ALLOWED, GuestRules.avatarRefusal(state, annaPhone, ben.id))
        assertEquals(AvatarProblem.UNKNOWN_PLAYER, GuestRules.avatarRefusal(state, annaPhone, 99))
    }

    @Test
    fun hostStoresAndBroadcasts_ownAndScannedPlayer() {
        val t = Table()
        val a = t.join("anna")
        val b = t.join("ben")
        a.claim(anna.id, listOf(anna.id, cleo.id))
        t.net.deliverAll()
        assertTrue(a.mayChangeAvatar(anna.id))
        assertTrue(a.mayChangeAvatar(cleo.id))
        assertFalse(a.mayChangeAvatar(ben.id))

        val seq = t.host.seq
        a.setAvatar(cleo.id, grin)
        t.net.deliverAll()

        assertEquals(listOf(cleo.copy(avatar = grin)), t.stored)
        assertEquals(seq, t.host.seq) // not a game action
        listOf(a, b).forEach { assertEquals(grin, it.view.value.players.getValue(cleo.id).avatar) }
        assertNull(a.view.value.avatarRejection)

        // The database echo of the same change (ShareRuntime's player flow) sends nothing new.
        val frames = t.net.delivered.size
        t.host.updatePlayers(listOf(cleo.copy(avatar = grin, createdAt = 5)))
        t.net.deliverAll()
        assertEquals(frames, t.net.delivered.size)
    }

    @Test
    fun othersAvatar_isRefused_andNothingChanges() {
        val t = Table()
        val a = t.join("anna")
        a.claim(anna.id, listOf(anna.id))
        t.net.deliverAll()

        a.setAvatar(ben.id, grin)
        t.net.deliverAll()
        assertEquals(AvatarRejected(ben.id, AvatarProblem.NOT_ALLOWED), a.view.value.avatarRejection)
        assertEquals(emptyList<Player>(), t.stored)
        assertEquals(ben.avatar, a.view.value.players.getValue(ben.id).avatar)

        // Not yet claimed anyone (just joined): refused too.
        val c = t.join("cleo")
        c.setAvatar(cleo.id, grin)
        t.net.deliverAll()
        assertEquals(AvatarProblem.NOT_ALLOWED, c.view.value.avatarRejection?.problem)

        // A failed write on the host is refused, nothing is broadcast.
        t.storeFails = true
        a.setAvatar(anna.id, grin)
        t.net.deliverAll()
        assertEquals(AvatarProblem.UNKNOWN_PLAYER, a.view.value.avatarRejection?.problem)
        assertEquals(anna.avatar, a.view.value.players.getValue(anna.id).avatar)

        a.clearAvatarRejection()
        assertNull(a.view.value.avatarRejection)
    }

    @Test
    fun helperWithoutMe_changesOnlyItsScans() {
        val t = Table()
        val g = t.join("grandma")
        g.claim(me = null, scans = listOf(dan.id), helperName = "Grandma")
        t.net.deliverAll()

        g.setAvatar(dan.id, grin)
        g.setAvatar(anna.id, grin)
        t.net.deliverAll()
        assertEquals(listOf(dan.copy(avatar = grin)), t.stored)
        assertEquals(grin, g.view.value.players.getValue(dan.id).avatar)
        assertEquals(AvatarRejected(anna.id, AvatarProblem.NOT_ALLOWED), g.view.value.avatarRejection)
    }

    @Test
    fun hostEdits_reachTheGuests() {
        val t = Table()
        val a = t.join("anna")
        t.host.updatePlayers(listOf(dan.copy(avatar = grin), Player(77, "Not in this game")))
        t.net.deliverAll()
        assertEquals(grin, a.view.value.players.getValue(dan.id).avatar)
        assertFalse(77L in a.view.value.players)
    }
}
