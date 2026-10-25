package net.moesli.scan7.mptest.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Claims, "who do you scan", badges and Scan next (MULTI_DEVICE.md P1, §4.3, rules 4, 16, 28; P6). */
class ClaimDeviceTest : MpDeviceTest() {
    @Test
    fun twoGuestsClaimTheSameMe_atTheSameTime_oneGetsItTheOtherIsAsked() {
        val link = joinedGame(guestProfile = "Dora")
        val fake = fakeGuest(link, "fake-1")
        eventually("fake joined") { fake.joined }
        val ben = fake.playerId("Ben")
        together(
            { guest.op("claim", "me" to "Ben", "scans" to "Ben") },
            { fake.on { claim(ben, listOf(ben)) } },
        )
        eventually("one phone is Ben, the other was asked") {
            val guests = hostInfo().arr("guests")
            guests.count { it.str("me") == "Ben" } == 1 &&
                (guestInfo().obj("claimRejection") != null || fake.view.claimRejection != null)
        }
        val guestWon = guestInfo().str("me") == "Ben"
        if (guestWon) {
            assertTrue(fake.view.claimRejection!!.conflicts.any { it.isMe })
            assertNull(fake.on { me }?.me)
        } else {
            assertTrue(guestInfo().obj("claimRejection").list("conflicts").any { it.endsWith(":true") })
            assertNull(guestInfo().str("me"))
        }
        assertEquals(1, hostInfo().arr("guests").flatMap { it.list("scans") }.count { it == "Ben" })
    }

    @Test
    fun theAskedPhone_takesOverWithForce_theOtherLosesItsMe() {
        val link = joinedGame(guestProfile = "Dora")
        val fake = fakeGuest(link, "fake-1")
        eventually("fake joined") { fake.joined }
        val ben = fake.playerId("Ben")
        fake.on { claim(ben, listOf(ben)) }
        eventually("fake is Ben") { hostInfo().arr("guests").any { it.str("me") == "Ben" } }
        guest.op("claim", "me" to "Ben", "scans" to "Ben")
        eventually("asked first") { guestInfo().obj("claimRejection") != null }
        assertNull(guestInfo().str("me"))
        guest.op("claim", "me" to "Ben", "scans" to "Ben", "force" to true)
        eventually("moved to the guest") { guestInfo().str("me") == "Ben" && guestInfo().list("scans") == listOf("Ben") }
        eventually("fake lost Ben") { fake.on { me }?.me == null && fake.on { myScans }.isEmpty() }
        // Ben is still seated: the other phone isn't asked "Who are you now?" (rule 30).
        assertNull(fake.view.formerMe)
    }

    @Test
    fun hostClaimingAGuestsPlayer_alwaysWins() {
        joinedGame()
        assertEquals(listOf("Anna"), guestInfo().list("scans"))
        host.op("hostclaim", "me" to "Philip", "scans" to "Philip,Anna")
        eventually("guest lost Anna's scan") { guestInfo().list("scans").isEmpty() }
        assertEquals("Anna", guestInfo().str("me")) // still Anna (the host isn't Anna)
        assertEquals(listOf("Anna", "Philip"), hostInfo().obj("self").list("scans"))
        eventually("guest's badge: Anna scanned by the host") { guestInfo().obj("scannedBy").str("Anna") == "Philip" }
    }

    @Test
    fun hostScanNext_skipsPlayersAGuestScans() {
        joinedGame()
        host.waitUi("Scan next: Philip")
        host.op("score", "player" to "Philip", "points" to 10)
        // Rule 16: Anna is the guest's: the host walks on to Ben.
        host.waitUi("Scan next: Ben")
    }

    @Test
    fun guestScanNext_walksOnlyItsOwnPlayers() {
        joinedGame()
        guest.op("claim", "me" to "Anna", "scans" to "Anna,Cleo")
        guest.waitUi("Scan next: Anna")
        guest.op("score", "player" to "Anna", "points" to 9)
        guest.waitUi("Scan next: Cleo")
        guest.op("score", "player" to "Cleo", "points" to 4)
        // P6 / §2: all mine done while others are open.
        guest.waitUi("All your players are done")
        assertEquals(listOf("Anna", "Cleo"), hostInfo().arr("guests").single().list("scans"))
    }

    @Test
    fun claimingAnotherPhonesScan_asksFirst_thenMovesIt() {
        val link = joinedGame()
        val fake = fakeGuest(link, "fake-1", profile = "Ben")
        eventually("fake is Ben") { fake.joined && fake.on { me }?.me != null }
        val cleo = fake.playerId("Cleo")
        fake.on { claim(fake.playerId("Ben"), listOf(fake.playerId("Ben"), cleo)) }
        eventually("fake scans Cleo") { guestInfo().obj("scannedBy").str("Cleo") == "Ben" }
        guest.op("claim", "me" to "Anna", "scans" to "Anna,Cleo")
        eventually("asked") { guestInfo().obj("claimRejection") != null }
        assertEquals(listOf("Anna"), guestInfo().list("scans"))
        guest.op("claim", "me" to "Anna", "scans" to "Anna,Cleo", "force" to true)
        eventually("moved") { guestInfo().list("scans") == listOf("Anna", "Cleo") }
        eventually("fake lost Cleo") { cleo !in fake.on { myScans } }
    }

    @Test
    fun samePersonOnASecondPhone_isNotMatchedToAPlayerAnotherPhoneIs() {
        val link = joinedGame()
        val second = fakeGuest(link, "annas-tablet", profile = "Anna")
        eventually("joined") { second.joined }
        Thread.sleep(1_000)
        // Rule 28: a player who already is another phone is never matched.
        assertNull(second.on { me }?.me)
        assertEquals("Anna", guestInfo().str("me"))
    }

    @Test
    fun guestsBadges_showOnTheHostsRoster() {
        val link = joinedGame()
        val fake = fakeGuest(link, "fake-1", profile = "Ben")
        eventually("both claimed") { hostInfo().arr("guests").map { it.str("me") }.toSet() == setOf("Anna", "Ben") }
        val byPhone = hostInfo().arr("guests").associate { it.str("me") to it.list("scans") }
        assertEquals(listOf("Anna"), byPhone["Anna"])
        assertEquals(listOf("Ben"), byPhone["Ben"])
        eventually("guest sees Ben's phone scanning Ben") { guestInfo().obj("scannedBy").str("Ben") == "Ben" }
        assertTrue(fake.joined)
    }
}
