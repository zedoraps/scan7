package net.moesli.scan7.mptest.device

import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.JoinRejection
import net.moesli.scan7.multiplayer.PROTOCOL_VERSION
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Joining (MULTI_DEVICE.md §0.1 rules 27–29, §2 Join flow, §4.4 identity, U2/U11). */
class JoinDeviceTest : MpDeviceTest() {
    @Test
    fun joinByLink_profileWithASeatedName_isThatPlayerAtOnce() {
        val link = hostGame()
        guest.openLink(link)
        // Rule 28 (b): the only seated player with the profile's name becomes "me", scanned by it; no "Who are you?" step.
        guest.waitUi("Scan next: Anna")
        val g = guestInfo()
        assertEquals("JOINED", g.str("status"))
        assertEquals("Anna", g.str("me"))
        assertEquals(listOf("Anna"), g.list("scans"))
        val phone = hostInfo().arr("guests").single()
        assertEquals("Anna", phone.str("me"))
        assertEquals(true, phone.bool("connected"))
        assertConverged()
    }

    @Test
    fun noMatchingName_thisPhoneOffersAddMe_andTheHostSeatsTheProfile() {
        val link = hostGame(guestProfile = "Dora")
        guest.openLink(link)
        guest.waitUi("Who are you?")
        guest.tap("Add me to the game")
        guest.tap("Done")
        // Rule 28 (c): Dora joins the running round as a new open player, is this phone's me and in the host's list.
        eventually("Dora seated and claimed") { guestInfo().str("me") == "Dora" }
        assertTrue("Dora" in hostGameState().list("players"))
        assertEquals("open", result(hostGameState(), "Dora"))
        assertEquals("Dora", hostInfo().str("added"))
        assertTrue("Dora" in host.op("savedplayers").list("players"))
        assertConverged()
    }

    @Test
    fun imOneOfThese_claimsThePlayer_andIsRecognisedNextTime() {
        val link = hostGame(guestProfile = "Dora")
        guest.openLink(link)
        guest.waitUi("Or I'm one of these")
        guest.tap("Ben") // the first "Ben": the "I am" list
        guest.tap("Done")
        eventually("guest is Ben") { guestInfo().str("me") == "Ben" }
        // Leave, then join again with the same code: the stored alias claims Ben at once.
        guest.op("leave")
        eventually("released on the host") { hostInfo().arr("guests").isEmpty() }
        guest.openLink(link)
        eventually("recognised as Ben again") { guestInfo().let { it.str("status") == "JOINED" && it.str("me") == "Ben" } }
    }

    @Test
    fun justHelping_needsAName_andNamesThePhone() {
        val link = hostGame(guestProfile = "Dora")
        guest.openLink(link)
        guest.waitUi("Who are you?")
        guest.op("claim", "me" to "", "scans" to "Ben,Cleo")
        eventually("name missing") { guestInfo().obj("claimRejection").str("problem") == "HELPER_NAME_MISSING" }
        guest.op("claim", "me" to "", "scans" to "Ben,Cleo", "helper" to "Grandma")
        eventually("helper named") { hostInfo().arr("guests").single().str("label") == "helper:Grandma" }
        assertEquals(listOf("Ben", "Cleo"), hostInfo().arr("guests").single().list("scans"))
        assertNull(guestInfo().str("me"))
    }

    @Test
    fun anotherBuildsCode_isExplainedBeforeConnecting() {
        val link = hostGame()
        guest.openLink(link.replace("a=$pkg", "a=net.moesli.scan7"))
        guest.waitUi("Can't join this game")
        guest.waitUi(Regex(".*different Scan7 version.*"))
        stays("the host sees no phone", 2_000) { hostInfo().arr("guests").isEmpty() }
    }

    @Test
    fun newerProtocolCode_saysWhoMustUpdate() {
        val link = hostGame()
        guest.openLink(link.replace("v=$PROTOCOL_VERSION", "v=${PROTOCOL_VERSION + 1}"))
        guest.waitUi(Regex(".*newer Scan7. Update Scan7 on this phone.*"))
        assertTrue(hostInfo().arr("guests").isEmpty())
    }

    @Test
    fun wrongToken_isRefused_noGameDataReachesThePhone() {
        val link = hostGame()
        guest.openLink(link.substringBefore("&t=") + "&t=AAAAAAAAAAAAAAAAAAAAAA")
        stays("nothing joined", 5_000) { hostInfo().arr("guests").isEmpty() && guest.state().obj("guestGame") == null }
        assertTrue(guestInfo().str("status") != "JOINED")
    }

    @Test
    fun lateJoiner_inRound3_getsTheWholeGame() {
        val link = hostGame()
        host.op("score", "player" to "Philip", "points" to 20)
        host.op("closenext")
        host.op("score", "player" to "Anna", "points" to 7)
        host.op("closenext")
        guest.openLink(link)
        eventually("joined") { guestInfo().str("status") == "JOINED" }
        assertConverged()
        assertEquals(3, guestGameState().int("round"))
        assertEquals("20", guestGameState().obj("totals").str("Philip"))
    }

    @Test
    fun firstJoinWithoutAProfile_asksForTheProfileFirst() {
        val link = hostGame(guestProfile = null)
        guest.openLink(link)
        // Rule 27: asked once before the first Join.
        guest.waitUi("My profile")
        assertTrue(hostInfo().arr("guests").isEmpty())
        guest.tap("e.g. Anna")
        guest.type("Dora")
        guest.tap("Save")
        // Then the join goes on by itself: "This phone" (no seated Dora).
        guest.waitUi("Add me to the game")
        eventually("joined") { hostInfo().arr("guests").size == 1 }
    }

    @Test
    fun sameCodeOpenedAgainWhileJoined_changesNothing() {
        val link = joinedGame()
        val before = guestInfo()
        guest.openLink(link)
        stays("still joined, same copy", 3_000) {
            val g = guestInfo()
            g.str("status") == "JOINED" && g.str("localGameId") == before.str("localGameId")
        }
        assertEquals(1, hostInfo().arr("guests").size)
        assertEquals(1, guest.state().int("games"))
    }

    @Test
    fun hostIsItsProfilePlayer_guestsSeeItsName() {
        // Q-4 (decided): the host's "My profile" (Philip) plays, so the host is Philip from the start.
        joinedGame()
        assertEquals("Philip", hostInfo().obj("self").str("me"))
        eventually("guest names the host") { guestInfo().str("host") == "Philip" }
        assertEquals("Philip", guestGameState().str("joinedFrom"))
    }

    @Test
    fun hostCantPickAGuestsPerson_inYouAre() {
        // Q-2 (decided, UI): Anna is the guest's phone: greyed in the host's "You are", named by that phone.
        joinedGame()
        host.tap(host.waitUi(Regex("Share this game.*")))
        val anna = host.waitUi("Anna, on Anna's phone")
        assertEquals(false, anna.enabled)
        host.tap(anna)
        stays("the host didn't take Anna", 2_000) { hostInfo().obj("self").str("me") == "Philip" && guestInfo().str("me") == "Anna" }
    }

    @Test
    fun aFakeThirdPhoneJoins_andEveryPhoneSeesIt() {
        val link = joinedGame()
        val ben = fakeGuest(link, "ben-phone", profile = "Ben")
        eventually("fake joined") { ben.joined }
        assertEquals(ClientStatus.JOINED, ben.view.status)
        eventually("guest sees Ben's phone") { "Ben" in guestInfo().list("phones") }
        assertEquals(setOf("Anna", "Ben"), hostInfo().arr("guests").map { it.str("me") }.toSet())
        assertNull(ben.view.joinRejection as JoinRejection?)
    }
}
