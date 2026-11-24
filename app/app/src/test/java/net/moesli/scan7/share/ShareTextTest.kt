package net.moesli.scan7.share

import net.moesli.scan7.multiplayer.AvatarProblem
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.DeviceInfo
import net.moesli.scan7.multiplayer.DeviceLabel
import net.moesli.scan7.multiplayer.nearby.JoinCompat
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.multiplayer.JoinRejection
import net.moesli.scan7.multiplayer.RejectReason
import net.moesli.scan7.ui.text.de
import net.moesli.scan7.ui.text.en
import org.junit.Assert.assertEquals
import org.junit.Test

class ShareTextTest {
    @Test
    fun phones_areNamedAfterPeople() {
        assertEquals("Philip's phone", ShareText.phone(DeviceLabel.OfPlayer("Philip")).en)
        assertEquals("Philips Handy", ShareText.phone(DeviceLabel.OfPlayer("Philip")).de)
        assertEquals("Klaus’ Handy", ShareText.phone(DeviceLabel.OfPlayer("Klaus")).de)
        assertEquals("Grandma's phone", ShareText.phone(DeviceLabel.Helper("Grandma")).en)
        assertEquals("Host", ShareText.phone(DeviceLabel.Host).en)
        assertEquals("Gastgeber", ShareText.phone(null).de)
        assertEquals("Joining…", ShareText.phone(DeviceLabel.Joining).en)
    }

    @Test
    fun refusals() {
        assertEquals("Already scored by Anna's phone", ShareText.refusal(RejectReason.STALE, DeviceLabel.OfPlayer("Anna"), false).en)
        assertEquals("Schon eingetragen von Gastgeber", ShareText.refusal(RejectReason.NOT_ALLOWED, DeviceLabel.Host, false).de)
        assertEquals("Only the host can change this.", ShareText.refusal(RejectReason.NOT_ALLOWED, null, false).en)
        assertEquals("The round was closed in the meantime.", ShareText.refusal(RejectReason.STALE, null, true).en)
        assertEquals("You can only change your own avatar and those of the players you scan.", ShareText.avatarRefusal(AvatarProblem.NOT_ALLOWED).en)
        assertEquals("Dieser Spieler ist nicht mehr im Spiel.", ShareText.avatarRefusal(AvatarProblem.UNKNOWN_PLAYER).de)
        assertEquals("This game is full (at most 11 phones).", ShareText.joinRejection(JoinRejection.SESSION_FULL).en)
    }

    @Test
    fun notice_hostCountsConnectedPhones_guestNamesTheHost() {
        assertEquals(null, ShareText.notice(ShareState()))
        val self = DeviceInfo("h")
        val link = JoinLink("s", "t")
        val host = HostInfo(1, link, LinkMode.RADIO, guests = emptyList(), self = self, scannedBy = emptyMap())
        val none = ShareText.notice(ShareState(host = host))!!
        assertEquals("Sharing your game", none.title.en)
        assertEquals("No phones connected yet", none.text.en)
        assertEquals(ShareNotice.Action.STOP_SHARING, none.action)
        val two = ShareText.notice(ShareState(host = host.copy(guests = listOf(DeviceInfo("a"), DeviceInfo("b"), DeviceInfo("c", connected = false)))))!!
        assertEquals("2 phones connected", two.text.en)
        assertEquals("2 Handys verbunden", two.text.de)
        // Phones were there before: not "yet".
        val away = ShareText.notice(ShareState(host = host.copy(guests = listOf(DeviceInfo("a", connected = false)))))!!
        assertEquals("No phones connected right now", away.text.en)
        assertEquals("Gerade ist kein Handy verbunden", away.text.de)
        // Nothing runs (paused, or the radio can't work): no notification.
        assertEquals(null, ShareText.notice(ShareState(host = host.copy(service = false))))
        assertEquals("Du teilst dein Spiel", two.title.de)

        val guest = GuestInfo(
            link = link, mode = LinkMode.RADIO, deviceId = "me", status = ClientStatus.JOINED,
            localGameId = 7, host = DeviceLabel.OfPlayer("Philip"), me = DeviceInfo("me"), myPlayer = null,
            othersMe = emptyMap(), myScans = emptySet(), scannedBy = emptyMap(), myEntries = emptySet(),
            players = emptyMap(), pending = 0, refusal = null, claimRejection = null, joinRejection = null, labels = emptyMap(),
        )
        val joined = ShareText.notice(ShareState(guest = guest))!!
        assertEquals("Joined the game on Philip's phone", joined.title.en)
        assertEquals("Im Spiel auf Philips Handy", joined.title.de)
        assertEquals(ShareNotice.Action.LEAVE, joined.action)
        // Reconnecting a game it joined before: says so; never joined yet: "Joining", not "Joined … Host".
        for (lost in listOf(ClientStatus.CONNECTING, ClientStatus.DISCONNECTED)) {
            val n = ShareText.notice(ShareState(guest = guest.copy(status = lost)))!!
            assertEquals("Reconnecting to Philip's phone", n.title.en)
            assertEquals("Verbinde wieder mit Philips Handy", n.title.de)
            assertEquals("Your scans wait here until it's back.", n.text.en)
        }
        val joining = ShareText.notice(ShareState(guest = guest.copy(status = ClientStatus.CONNECTING, localGameId = null, host = DeviceLabel.Host)))!!
        assertEquals("Joining a game", joining.title.en)
        assertEquals("Trete einem Spiel bei", joining.title.de)
        assertEquals("Verbinde mit dem Spiel …", joining.text.de)
        assertEquals(null, ShareText.notice(ShareState(guest = guest.copy(service = false, paused = true))))
        for (over in listOf(ClientStatus.ENDED, ClientStatus.REJECTED, ClientStatus.LEFT)) {
            assertEquals(null, ShareText.notice(ShareState(guest = guest.copy(status = over))))
        }
    }

    @Test
    fun joinMismatch_saysWhatDiffers() {
        val dev = JoinCompat.Mismatch.OtherBuild("net.moesli.scan7.dev", "net.moesli.scan7", hostIsTest = true, ownIsTest = false, app = JoinCompat.AppFamily.SCAN7)
        assertEquals(
            "This game was shared from a different Scan7 version (test version; this phone has the store version). Install the same version on both phones.",
            ShareText.joinMismatch(dev).en,
        )
        assertEquals(
            "Dieses Spiel wurde aus einer anderen Scan7-Version geteilt (Testversion; dieses Handy hat die Store-Version). Installiere auf beiden Handys dieselbe Version.",
            ShareText.joinMismatch(dev).de,
        )
        val scanjo = JoinCompat.Mismatch.OtherApp(JoinCompat.AppFamily.SCANJO, JoinCompat.AppFamily.SCAN7)
        assertEquals("This game was shared from Scanjo. Scan7 can't join it: open the game in the same app on both phones.", ShareText.joinMismatch(scanjo).en)
        assertEquals(
            "This game was shared from a newer Scan7. Update Scan7 on this phone.",
            ShareText.joinMismatch(JoinCompat.Mismatch.OtherProtocol(2, 1, JoinCompat.AppFamily.SCAN7)).en,
        )
        assertEquals(
            "Dieses Spiel wurde aus einer älteren Scan7-Version geteilt. Aktualisiere Scan7 auf dem Handy des Hosts.",
            ShareText.joinMismatch(JoinCompat.Mismatch.OtherProtocol(1, 2, JoinCompat.AppFamily.SCAN7)).de,
        )
        assertEquals("Anna spielt jetzt mit", net.moesli.scan7.ui.text.uiText(net.moesli.scan7.R.string.share_player_added, "Anna").de)
        assertEquals(null, ShareText.claimProblem(net.moesli.scan7.multiplayer.ClaimProblem.UNKNOWN_PLAYER))
        val already = ShareText.claimProblem(net.moesli.scan7.multiplayer.ClaimProblem.ALREADY_PLAYING, "Dora")!!
        assertEquals("Dora is already in the game on another phone. Pick who you are instead, or just help.", already.en)
        assertEquals("Dora spielt schon auf einem anderen Handy mit. Wähl stattdessen, wer du bist, oder hilf einfach mit.", already.de)
    }

    /** A host on another protocol (e.g. a saved session's rejoin): the older phone must update. */
    @Test
    fun versionMismatch_saysWhichPhoneMustUpdate() {
        val older = ShareText.joinRejection(JoinRejection.VERSION_MISMATCH, hostProtocol = 1, ownProtocol = 2)
        assertEquals("This game was shared from an older Scan7. Update Scan7 on the host's phone.", older.en)
        assertEquals("Dieses Spiel wurde aus einer älteren Scan7-Version geteilt. Aktualisiere Scan7 auf dem Handy des Hosts.", older.de)
        val newer = ShareText.joinRejection(JoinRejection.VERSION_MISMATCH, hostProtocol = 2, ownProtocol = 1)
        assertEquals("Update Scan7 on this phone to join this game.", newer.en)
    }
}
