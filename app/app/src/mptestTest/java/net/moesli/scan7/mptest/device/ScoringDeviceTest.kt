package net.moesli.scan7.mptest.device

import net.moesli.scan7.multiplayer.CloseRound
import net.moesli.scan7.multiplayer.RejectReason
import net.moesli.scan7.multiplayer.ScorePoints
import net.moesli.scan7.multiplayer.UndoBust
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Scoring from several phones, conflicts and guest limits (MULTI_DEVICE.md §3, §4.2, P3, rules 6, 15, 25). */
class ScoringDeviceTest : MpDeviceTest() {
    @Test
    fun guestScoresItsPlayer_everyPhoneShowsIt() {
        joinedGame()
        guest.op("score", "player" to "Anna", "points" to 25)
        eventually("host has it") { result(hostGameState(), "Anna") == "25" }
        assertConverged()
        assertEquals(listOf("Anna"), guestInfo().list("myEntries"))
        assertEquals(0, guestInfo().int("pending"))
    }

    @Test
    fun guestManualEntry_throughTheUi_reachesTheHost() {
        joinedGame()
        openManualEntry(guest, "Anna", listOf(5, 7))
        guest.tap("Save")
        eventually("host has 12") { result(hostGameState(), "Anna") == "12" }
        assertConverged()
    }

    @Test
    fun twoGuestsScoreTheSamePlayerAtOnce_firstWins_theOtherIsTold() {
        val link = joinedGame()
        val fake = fakeGuest(link, "fake-1", profile = "Ben")
        eventually("fake joined") { fake.joined }
        val cleo = fake.playerId("Cleo")
        together(
            { guest.op("score", "player" to "Cleo", "points" to 11) },
            { fake.on { perform(ScorePoints(cleo, 1, 22)) } },
        )
        eventually("one value stands, the other phone got a refusal") {
            val r = result(hostGameState(), "Cleo")
            (r == "11" && fake.view.rejections.isNotEmpty()) || (r == "22" && guestInfo().obj("refusal") != null)
        }
        val winner = result(hostGameState(), "Cleo")
        if (winner == "11") {
            assertEquals("Anna", fake.view.rejections.single().author?.let { a -> fake.on { label(a) } }?.let { (it as? net.moesli.scan7.multiplayer.DeviceLabel.OfPlayer)?.name })
        } else {
            assertEquals("Ben", guestInfo().obj("refusal").str("by"))
        }
        assertConverged()
        eventually("fake copy equals the host's") { fake.view.game?.round(1)?.result(cleo)?.points == winner!!.toInt() }
        assertEquals(0, guestInfo().int("pending"))
        assertTrue(fake.view.pending.isEmpty())
    }

    @Test
    fun hostAndGuestScoreTheSamePlayerAtOnce_theHostsValueStands() {
        joinedGame()
        together(
            { host.op("score", "player" to "Anna", "points" to 30) },
            { guest.op("score", "player" to "Anna", "points" to 10) },
        )
        // The host can always replace (P3); a guest never replaces the host's value (rule 15).
        eventually("settled") { guestInfo().int("pending") == 0 }
        assertConverged()
        assertEquals("30", result(hostGameState(), "Anna"))
    }

    @Test
    fun guestNeverReplacesAValueTheHostEntered_andIsToldWhy() {
        joinedGame()
        host.op("score", "player" to "Anna", "points" to 40)
        assertConverged()
        guest.op("score", "player" to "Anna", "points" to 5)
        eventually("refused") { guestInfo().obj("refusal") != null }
        // Q-4: the host is its profile player Philip.
        assertEquals("Philip", guestInfo().obj("refusal").str("by"))
        guest.waitUi("Already scored by Philip's phone")
        guest.tap("OK")
        assertEquals("40", result(hostGameState(), "Anna"))
        assertConverged()
    }

    @Test
    fun guestEditsItsOwnEntry() {
        joinedGame()
        guest.op("score", "player" to "Anna", "points" to 10)
        assertConverged()
        guest.op("score", "player" to "Anna", "points" to 20)
        eventually("edited") { result(hostGameState(), "Anna") == "20" }
        assertTrue(guestInfo().obj("refusal") == null)
    }

    @Test
    fun hostResetsAGuestEntry_whileTheGuestsEditIsOnTheWay_theEditIsStale() {
        joinedGame()
        guest.op("score", "player" to "Anna", "points" to 10)
        assertConverged()
        guest.op("fault", "delay" to 1500)
        guest.op("score", "player" to "Anna", "points" to 20)
        host.op("reset", "player" to "Anna")
        // §4.2.3: the result changed after the edit's baseSeq: STALE, the reset stands.
        eventually("refused", 15_000) { guestInfo().obj("refusal") != null }
        assertEquals("STALE", guestInfo().obj("refusal").str("reason"))
        assertEquals("open", result(hostGameState(), "Anna"))
        guest.op("fault", "delay" to 0)
        assertConverged()
    }

    @Test
    fun guestMayBustAPlayerItDoesNotScan_onlyItOrTheHostUndoes() {
        val link = joinedGame()
        val fake = fakeGuest(link, "fake-1", profile = "Ben")
        eventually("fake joined") { fake.joined }
        guest.op("bust", "player" to "Ben")
        eventually("Ben bust") { result(hostGameState(), "Ben") == "bust" }
        eventually("fake saw it") { fake.view.seq >= 1 }
        val ben = fake.playerId("Ben")
        fake.on { perform(UndoBust(ben, 1)) }
        eventually("fake's undo refused") { fake.view.rejections.isNotEmpty() }
        assertEquals(RejectReason.NOT_ALLOWED, fake.view.rejections.single().reason)
        assertEquals("bust", result(hostGameState(), "Ben"))
        host.op("undobust", "player" to "Ben")
        eventually("host undid it") { result(hostGameState(), "Ben") == "open" }
        assertConverged()
    }

    @Test
    fun guestUndoesItsOwnBust() {
        joinedGame()
        guest.op("bust", "player" to "Anna")
        eventually("bust") { result(hostGameState(), "Anna") == "bust" }
        guest.op("undobust", "player" to "Anna")
        eventually("open again") { result(hostGameState(), "Anna") == "open" }
        assertConverged()
    }

    @Test
    fun guestCannotCloseTheRoundOrAdjustTotals() {
        val link = joinedGame()
        val close = guest.op("close", allowFail = true)
        val adjust = guest.op("adjust", "player" to "Anna", "delta" to 50, allowFail = true)
        assertEquals("not allowed on the guest", false to false, close.bool("ok") to adjust.bool("ok"))
        // A (hand-made) close intent from another phone is refused by the host.
        val fake = fakeGuest(link, "fake-1")
        eventually("fake joined") { fake.joined }
        fake.on { perform(CloseRound(1)) }
        eventually("refused") { fake.view.rejections.isNotEmpty() }
        assertEquals(RejectReason.NOT_ALLOWED, fake.view.rejections.single().reason)
        val h = hostGameState()
        assertEquals(false, h.bool("closed"))
        assertEquals("0", h.obj("totals").str("Anna"))
    }

    @Test
    fun guestResetsItsOwnEntryToOpen() {
        joinedGame()
        guest.op("score", "player" to "Anna", "points" to 17)
        eventually("scored") { result(hostGameState(), "Anna") == "17" }
        guest.op("reset", "player" to "Anna")
        eventually("open") { result(hostGameState(), "Anna") == "open" }
        assertConverged()
    }

    @Test
    fun guestCannotResetAnotherPhonesEntry() {
        val link = joinedGame()
        val fake = fakeGuest(link, "fake-1", profile = "Ben")
        eventually("fake joined") { fake.joined }
        val ben = fake.playerId("Ben")
        fake.on { perform(ScorePoints(ben, 1, 8)) }
        eventually("Ben 8") { result(guestGameState(), "Ben") == "8" }
        guest.op("reset", "player" to "Ben")
        eventually("refused") { guestInfo().obj("refusal") != null }
        assertEquals("Ben", guestInfo().obj("refusal").str("by"))
        assertEquals("8", result(hostGameState(), "Ben"))
        assertNotNull(fake.view.game)
    }
}
