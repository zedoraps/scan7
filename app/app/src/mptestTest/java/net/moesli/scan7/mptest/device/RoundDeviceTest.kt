package net.moesli.scan7.mptest.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import net.moesli.scan7.testing.KnownBug
import org.junit.Test

/** Rounds closing and the game ending while guests are mid-entry (MULTI_DEVICE.md §2 Scan flow, §4.1 explicit round, §10 Conflicts). */
class RoundDeviceTest : MpDeviceTest() {
    @Test
    fun hostClosesTheRound_whileTheGuestIsOnManualEntry_theEntryIsRefused_notPutIntoTheNextRound() {
        joinedGame()
        openManualEntry(guest, "Anna", listOf(8, 7))
        host.op("closenext")
        eventually("guest copy in round 2") { guestGameState().int("round") == 2 }
        guest.tap("Save")
        guest.waitUi("The round was closed in the meantime.")
        assertEquals(true, guestInfo().obj("refusal").bool("roundClosed"))
        val h = hostGameState()
        assertEquals("bust", h.arr("rounds")[0].str("Anna")) // closed open = bust (APP_FLOW)
        assertEquals("open", result(h, "Anna")) // round 2: nothing landed
        guest.tap("OK")
        assertConverged()
    }

    @Test
    fun hostClosesTheRound_whileTheGuestsScanIsOnTheWay_itIsRefused() {
        joinedGame()
        guest.op("fault", "delay" to 1500)
        guest.op("score", "player" to "Anna", "points" to 14)
        host.op("closenext")
        eventually("refused", 15_000) { guestInfo().obj("refusal") != null }
        guest.op("fault", "delay" to 0)
        assertEquals(true, guestInfo().obj("refusal").bool("roundClosed"))
        assertEquals("open", result(hostGameState(), "Anna"))
        assertConverged()
    }

    @Test
    fun hostEndsTheGame_whileTheGuestIsMidEntry_refusedAndTheGuestFollowsToGameOver() {
        joinedGame()
        openManualEntry(guest, "Anna", listOf(3))
        host.op("endgame")
        eventually("guest copy finished") { guestGameState().bool("finished") == true }
        guest.tap("Save")
        eventually("refused") { guestInfo().obj("refusal") != null }
        assertTrue(hostGameState().arr("rounds")[0].str("Anna") != "3")
        guest.waitUi(Regex("Waiting for the (next game on .*|host's next game)…"), 30_000)
    }

    @Test
    fun closeAndNext_guestsFollowIntoTheNextRound_andScanNextStartsOver() {
        joinedGame()
        guest.op("score", "player" to "Anna", "points" to 5)
        eventually("scored") { result(hostGameState(), "Anna") == "5" }
        host.op("closenext")
        eventually("round 2") { guestGameState().int("round") == 2 }
        assertConverged()
        guest.waitUi("Scan next: Anna")
        assertEquals(emptyList<String>(), guestInfo().list("myEntries"))
    }

    @Test
    fun guestWaitingLine_mineDone_thenWaitingForTheHost() {
        joinedGame()
        guest.op("score", "player" to "Anna", "points" to 5)
        guest.waitUi("All your players are done")
        listOf("Philip", "Ben", "Cleo").forEach { host.op("score", "player" to it, "points" to 1) }
        guest.waitUi(Regex("Waiting for .* to close the round"))
    }

    @Test
    fun closedRound_guestCanNoLongerChangeIt() {
        // §3 / P9: results of closed rounds are the host's only (the host's round screen moves on to
        // the next round at once: a closed round is never "running").
        joinedGame()
        guest.op("score", "player" to "Anna", "points" to 5)
        eventually("scored") { result(hostGameState(), "Anna") == "5" }
        host.op("closenext")
        eventually("guest in round 2") { guestGameState().int("round") == 2 }
        guest.op("score", "player" to "Anna", "points" to 9, "round" to 1)
        eventually("refused") { guestInfo().obj("refusal") != null }
        assertEquals("5", hostGameState().arr("rounds")[0].str("Anna"))
        assertConverged()
    }

    @Test
    @KnownBug("MP-7")
    fun hostCloseRoundConfirmation_saysWhoIsStillScanning() {
        joinedGame()
        host.tap("Close round")
        // §2 Round screen host: "Anna's phone is still scanning Anna."
        host.waitUi(Regex(".*still scanning.*"))
    }
}
