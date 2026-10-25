package net.moesli.scan7.mptest.device

import net.moesli.scan7.multiplayer.ScorePoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import net.moesli.scan7.testing.KnownBug
import org.junit.Test

/**
 * Drops, offline outbox, process death, leave / remove / stop, delays and lost frames
 * (MULTI_DEVICE.md P5, P8, U9, U10, U12, U15, §4.5, §4.6, §10 Process death / Drops).
 */
class ConnectionDeviceTest : MpDeviceTest() {
    /** The guest's radio goes (and stays) away until [back]. */
    private fun guestOffline() {
        guest.op("fault", "refuse" to true, "drop" to true)
        eventually("guest disconnected") { guestInfo().str("status") == "DISCONNECTED" }
    }

    private fun back() = guest.op("fault", "refuse" to false)

    @Test
    fun guestDrop_scansWaitInTheOutbox_andAreAppliedOnce() {
        joinedGame()
        guestOffline()
        eventually("host shows it offline") { hostInfo().arr("guests").single().bool("connected") == false }
        guest.op("score", "player" to "Anna", "points" to 21)
        assertEquals(1, guestInfo().int("pending"))
        guest.waitUi(Regex("Connection lost · reconnecting….*|1 scan waiting to be sent"))
        back()
        eventually("rejoined and sent") { guestInfo().let { it.str("status") == "JOINED" && it.int("pending") == 0 } }
        assertEquals("21", result(hostGameState(), "Anna"))
        assertConverged()
        assertEquals(true, hostInfo().arr("guests").single().bool("connected"))
        assertEquals("Anna", guestInfo().str("me")) // claims survive a drop (P8)
    }

    @Test
    fun offlineScanOfAPlayerTheHostScoredMeanwhile_isRefusedOnReconnect() {
        joinedGame()
        guestOffline()
        guest.op("score", "player" to "Ben", "points" to 3)
        host.op("score", "player" to "Ben", "points" to 33)
        back()
        eventually("refused") { guestInfo().obj("refusal") != null }
        assertEquals("STALE", guestInfo().obj("refusal").str("reason"))
        assertEquals("33", result(hostGameState(), "Ben"))
        assertConverged()
    }

    @Test
    fun hostProcessDeath_reopeningSharesTheSameCode_andTheGuestComesBackByItself() {
        val link = joinedGame()
        host.kill()
        eventually("guest lost the host") { guestInfo().str("status") == "DISCONNECTED" }
        guest.waitUi(Regex("Connection lost · reconnecting….*"))
        host.launch()
        host.tap("Resume")
        eventually("sharing again") { hostInfo().str("link") == link }
        eventually("guest back", 30_000) { guestInfo().str("status") == "JOINED" }
        assertEquals("Anna", hostInfo().arr("guests").single().str("me"))
        assertConverged()
    }

    @Test
    fun hostProcessDeath_withAGuestScanWaiting_itIsAppliedOnceAfterTheRestart() {
        joinedGame()
        host.kill()
        eventually("guest lost the host") { guestInfo().str("status") == "DISCONNECTED" }
        guest.op("score", "player" to "Anna", "points" to 9)
        assertEquals(1, guestInfo().int("pending"))
        host.launch()
        host.tap("Resume")
        eventually("sent after the rejoin", 30_000) { guestInfo().let { it.str("status") == "JOINED" && it.int("pending") == 0 } }
        assertEquals("9", result(hostGameState(), "Anna"))
        assertConverged()
    }

    @Test
    @KnownBug("MP-4")
    fun hostReopensTheAppToHome_sharingResumesWithoutOpeningTheRound() {
        // U12: "Reopening Scan7 resumes sharing with the same QR, and guests reconnect."
        val link = joinedGame()
        host.kill()
        eventually("guest lost the host") { guestInfo().str("status") == "DISCONNECTED" }
        host.launch()
        eventually("sharing again from Home", 15_000) { host.state().obj("host").str("link") == link }
        eventually("guest back", 30_000) { guestInfo().str("status") == "JOINED" }
    }

    @Test
    fun guestProcessDeath_reopeningTheJoinedGameRejoins_sameCopyAndClaims() {
        joinedGame()
        val copy = guestInfo().str("localGameId")
        guest.kill()
        eventually("host shows it offline") { hostInfo().arr("guests").single().bool("connected") == false }
        guest.launch()
        guest.tap("Resume")
        eventually("rejoined", 30_000) { guest.state().obj("guest").str("status") == "JOINED" }
        assertEquals(copy, guestInfo().str("localGameId"))
        assertEquals("Anna", guestInfo().str("me"))
        assertEquals(1, hostInfo().arr("guests").size)
        assertEquals(true, hostInfo().arr("guests").single().bool("connected"))
    }

    @Test
    fun guestProcessDeath_withAScanInTheOutbox_itSurvivesAndIsSentOnce() {
        joinedGame()
        host.op("fault", "refuse" to true)
        guest.op("fault", "drop" to true)
        eventually("guest disconnected") { guestInfo().str("status") == "DISCONNECTED" }
        guest.op("score", "player" to "Anna", "points" to 13)
        assertEquals(1, guestInfo().int("pending"))
        guest.kill()
        host.op("fault", "refuse" to false)
        guest.launch()
        guest.tap("Resume")
        eventually("sent once", 30_000) { guest.state().obj("guest")?.int("pending") == 0 && result(hostGameState(), "Anna") == "13" }
        assertConverged()
    }

    @Test
    fun leaveAndRejoin_releasesTheClaims_keepsTheCopy_newScansWork() {
        val link = joinedGame()
        guest.op("leave")
        eventually("host released Anna") { hostInfo().arr("guests").isEmpty() }
        assertEquals(1, guest.state().int("games")) // the copy stays in the history (U9)
        guest.openLink(link)
        eventually("back as Anna") { guestInfo().let { it.str("status") == "JOINED" && it.str("me") == "Anna" } }
        guest.op("score", "player" to "Anna", "points" to 15)
        eventually("new scan applied (not swallowed as an old retry)") { result(hostGameState(), "Anna") == "15" }
        eventually("one copy (rejoin updates the same copy)") { guest.state().int("games") == 1 }
    }

    @Test
    fun hostRemovesAPhone_itIsToldAndStaysOut_untilItScansTheCodeAgain() {
        val link = joinedGame()
        host.op("removeguest", "device" to "Anna")
        eventually("removed") { guestInfo().str("joinRejection") == "REMOVED" }
        guest.waitUi(Regex(".*removed.*", RegexOption.IGNORE_CASE))
        stays("doesn't come back by itself", 5_000) { hostInfo().arr("guests").isEmpty() }
        guest.openLink(link)
        eventually("back in after scanning") { guestInfo().str("status") == "JOINED" && hostInfo().arr("guests").size == 1 }
    }

    @Test
    @KnownBug("MP-5")
    fun stopSharing_guestsAreTold_andTheOldCodeNoLongerWorks() {
        val link = joinedGame()
        host.op("stophost")
        eventually("guest ended") { guestInfo().str("status") == "ENDED" }
        guest.waitUi(Regex(".* stopped sharing · this is only a copy|.*stopped sharing.*"))
        guest.openLink(link)
        stays("nobody gets back in", 5_000) { host.state().obj("host") == null && guest.state().obj("guest")?.str("status") != "JOINED" }
    }

    @Test
    fun hostUnreachableFor20s_guestSaysItIsOnlyACopy() {
        joinedGame()
        guestOffline()
        guest.waitUi(Regex("Not connected · this is only a copy.*"), 35_000)
        back()
        eventually("back") { guestInfo().str("status") == "JOINED" }
    }

    @Test
    fun latency_bothWays_concurrentScoring_converges() {
        val link = joinedGame()
        val fake = fakeGuest(link, "fake-1", profile = "Ben")
        eventually("fake joined") { fake.joined }
        host.op("fault", "delay" to 800)
        guest.op("fault", "delay" to 800)
        fake.faults.delayMs = 500
        together(
            { guest.op("score", "player" to "Anna", "points" to 12) },
            { val ben = fake.playerId("Ben"); fake.on { perform(ScorePoints(ben, 1, 13)) } },
            { host.op("score", "player" to "Philip", "points" to 14) },
            { host.op("bust", "player" to "Cleo") },
        )
        eventually("all four in", 30_000) { hostGameState().obj("results").let { it.str("Anna") == "12" && it.str("Ben") == "13" && it.str("Philip") == "14" && it.str("Cleo") == "bust" } }
        assertConverged(30_000)
        eventually("fake converged") { fake.view.seq == 4L && fake.view.pending.isEmpty() }
    }

    @Test
    fun lostFrames_areRepairedByAResync() {
        joinedGame()
        guest.op("fault", "lose" to 1)
        host.op("score", "player" to "Ben", "points" to 2)
        host.op("score", "player" to "Cleo", "points" to 3)
        host.op("score", "player" to "Philip", "points" to 4)
        assertConverged()
    }

    @Test
    fun flappingLink_fiveDropsWhileScoring_everyScanAppliedOnce() {
        joinedGame()
        guest.op("claim", "me" to "Anna", "scans" to "Anna,Ben,Cleo")
        val values = listOf("Anna" to 1, "Ben" to 2, "Cleo" to 3, "Anna" to 4, "Ben" to 5)
        for ((p, v) in values) {
            guest.op("score", "player" to p, "points" to v)
            guest.op("fault", "drop" to true)
            Thread.sleep(300)
        }
        eventually("all sent", 30_000) { guestInfo().let { it.str("status") == "JOINED" && it.int("pending") == 0 } }
        val r = hostGameState().obj("results")
        assertEquals(listOf("4", "5", "3"), listOf(r.str("Anna"), r.str("Ben"), r.str("Cleo")))
        assertConverged()
        assertTrue(guestInfo().obj("refusal") == null)
    }

    @Test
    fun pausedSharing_guestsKeepTrying_andComeBackWithTheSameCode() {
        val link = joinedGame()
        host.op("retryhost") // the share sheet's Try again: paused, then shared again
        eventually("same code") { hostInfo().str("link") == link }
        eventually("guest back") { guestInfo().str("status") == "JOINED" && hostInfo().arr("guests").single().bool("connected") == true }
        assertNotEquals("ENDED", guestInfo().str("status"))
    }
}
