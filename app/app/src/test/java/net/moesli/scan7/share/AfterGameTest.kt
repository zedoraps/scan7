package net.moesli.scan7.share

import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.DeviceLabel
import net.moesli.scan7.multiplayer.JoinRejection
import net.moesli.scan7.share.GuestAfterGame.HostGone
import net.moesli.scan7.share.GuestAfterGame.Reason
import net.moesli.scan7.share.GuestAfterGame.Waiting
import net.moesli.scan7.ui.text.de
import net.moesli.scan7.ui.text.en
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AfterGameTest {
    @Test
    fun aLiveSession_waitsForTheHostsNextGame_untilTheHostIsGone() {
        assertEquals(Waiting, GuestAfterGame.of(ClientStatus.JOINED, null, unreachableLong = true))
        // A short drop still waits (it reconnects by itself); a long one offers to go on, still trying.
        assertEquals(Waiting, GuestAfterGame.of(ClientStatus.DISCONNECTED, null, unreachableLong = false))
        assertEquals(HostGone(Reason.UNREACHABLE), GuestAfterGame.of(ClientStatus.DISCONNECTED, null, unreachableLong = true))
        assertEquals(HostGone(Reason.UNREACHABLE), GuestAfterGame.of(ClientStatus.CONNECTING, null, unreachableLong = true))
        assertEquals(HostGone(Reason.STOPPED), GuestAfterGame.of(ClientStatus.ENDED, null, unreachableLong = false))
        assertEquals(HostGone(Reason.REMOVED), GuestAfterGame.of(ClientStatus.REJECTED, JoinRejection.REMOVED, unreachableLong = false))
        assertEquals(HostGone(Reason.NO_SESSION), GuestAfterGame.of(ClientStatus.REJECTED, JoinRejection.BAD_TOKEN, unreachableLong = false))
        assertEquals(HostGone(Reason.NO_SESSION), GuestAfterGame.of(ClientStatus.LEFT, null, unreachableLong = false))
        assertEquals(HostGone(Reason.NO_SESSION), GuestAfterGame.of(null, null, unreachableLong = false))
    }

    @Test
    fun messages_nameTheHostsPhone() {
        val philip = DeviceLabel.OfPlayer("Philip")
        assertEquals("Waiting for the next game on Philip's phone…", GuestAfterGame.message(Waiting, philip)!!.en)
        assertEquals("Warte auf das nächste Spiel auf Philips Handy …", GuestAfterGame.message(Waiting, philip)!!.de)
        assertEquals("Philip's phone stopped sharing the game", GuestAfterGame.message(HostGone(Reason.STOPPED), philip)!!.en)
        assertEquals("Klaus’ Handy teilt das Spiel nicht mehr", GuestAfterGame.message(HostGone(Reason.STOPPED), DeviceLabel.OfPlayer("Klaus"))!!.de)
        assertEquals("Can't reach Philip's phone", GuestAfterGame.message(HostGone(Reason.UNREACHABLE), philip)!!.en)
        assertEquals("Das Handy des Gastgebers ist nicht erreichbar", GuestAfterGame.message(HostGone(Reason.UNREACHABLE), DeviceLabel.Host)!!.de)
        assertEquals("Waiting for the host's next game…", GuestAfterGame.message(Waiting, DeviceLabel.Host)!!.en)
        assertEquals("The host stopped sharing the game", GuestAfterGame.message(HostGone(Reason.STOPPED), null)!!.en)
        assertNull(GuestAfterGame.message(HostGone(Reason.NO_SESSION), philip))
    }
}
