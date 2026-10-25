package net.moesli.scan7.mptest.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import net.moesli.scan7.testing.KnownBug
import org.junit.Test

/**
 * Game over, the next game with the same phones, lineup changes, avatars, Save players, host gone
 * (MULTI_DEVICE.md rules 10, 14, 18, 26, 30; U13, U14, U16, U17; §4.6, §4.7).
 */
class GameDeviceTest : MpDeviceTest() {
    @Test
    fun hostEndsTheGame_guestFollowsToGameOver() {
        joinedGame()
        host.op("score", "player" to "Anna", "points" to 50)
        host.op("endgame")
        eventually("guest copy finished") { guestGameState().bool("finished") == true }
        guest.waitUi(Regex("Waiting for the (next game on .*|host's next game)…"), 30_000)
        assertEquals("50", guestGameState().obj("totals").str("Anna"))
    }

    @Test
    fun playAgain_guestsMoveAlong_withTheirClaims_noClaimScreen() {
        joinedGame()
        val copy = guestInfo().str("localGameId")
        host.op("endgame")
        eventually("over") { guestGameState().bool("finished") == true }
        host.op("playagain")
        eventually("guest in the new game") { guestInfo().str("localGameId") != copy && guestGameState().int("round") == 1 }
        assertEquals("Anna", guestInfo().str("me"))
        assertEquals(listOf("Anna"), guestInfo().list("scans"))
        guest.waitUi("Scan next: Anna", 30_000)
        assertEquals(2, guest.state().int("games")) // the old copy stays in the history
        guest.op("score", "player" to "Anna", "points" to 8)
        eventually("scores reach the new game") { result(hostGameState(), "Anna") == "8" }
    }

    @Test
    fun nextGameWithoutTheGuestsPlayer_asksWhoAreYouNow() {
        joinedGame()
        guest.op("claim", "me" to "Anna", "scans" to "Anna,Cleo")
        host.op("endgame")
        host.op("movenew", "players" to "Philip,Ben,Cleo")
        eventually("moved, Anna gone") { guestInfo().str("formerMe") == "Anna" }
        assertNull(guestInfo().str("me"))
        assertEquals(listOf("Cleo"), guestInfo().list("scans")) // its scans of players still seated stay
        guest.waitUi("Who are you now?", 30_000)
        guest.waitUi("Anna isn't playing in this game.")
    }

    @Test
    fun playerRemovedMidGame_guestIsAskedWhoItIsNow() {
        joinedGame()
        host.op("removeplayer", "player" to "Anna")
        eventually("Anna gone on the guest") { "Anna" !in guestGameState().list("players") }
        eventually("asked") { guestInfo().str("formerMe") == "Anna" }
        guest.waitUi("Who are you now?", 30_000)
    }

    @Test
    @KnownBug("MP-6")
    fun addPlayerToGame_whileSharing_doesNotHang() {
        joinedGame()
        // GameRepository.addPlayerToGame wraps the routed action in a transaction (UI: changePlayers instead).
        try {
            host.op("addplayer", "name" to "Eve", "direct" to true)
        } catch (e: HarnessError) {
            throw AssertionError("addPlayerToGame never returned: ${e.message}")
        }
        eventually("Eve on the guest") { "Eve" in guestGameState().list("players") }
    }

    @Test
    fun playerAddedMidGame_appearsUnclaimedEverywhere() {
        joinedGame()
        host.op("addplayer", "name" to "Eve")
        eventually("Eve on the guest") { "Eve" in guestGameState().list("players") }
        assertNull(guestInfo().obj("scannedBy").str("Eve"))
        assertEquals("open", result(guestGameState(), "Eve"))
        guest.op("score", "player" to "Eve", "points" to 4) // any guest may score an open player
        eventually("applied") { result(hostGameState(), "Eve") == "4" }
    }

    @Test
    fun guestChangesItsOwnAvatar_hostStoresIt_everyCopyFollows() {
        joinedGame()
        guest.op("avatar", "player" to "Anna", "color" to "lime")
        eventually("host has it") { hostGameState().obj("avatars").str("Anna") == "lime" }
        eventually("guest copy follows") { guestGameState().obj("avatars").str("Anna") == "lime" }
    }

    @Test
    fun guestMayNotChangeAnotherPlayersAvatar() {
        joinedGame()
        val before = hostGameState().obj("avatars").str("Ben")
        guest.op("avatar", "player" to "Ben", "color" to "lime")
        eventually("refused") { guestInfo().str("avatarRefusal") == "NOT_ALLOWED" }
        assertEquals(before, hostGameState().obj("avatars").str("Ben"))
        assertEquals(listOf("Anna"), guestInfo().list("avatarPlayers"))
    }

    @Test
    fun hostChangesAnAvatarWhileSharing_guestsSeeIt() {
        joinedGame()
        host.op("avatar", "player" to "Cleo", "color" to "lime", "on" to "host")
        eventually("guest copy follows") { guestGameState().obj("avatars").str("Cleo") == "lime" }
    }

    @Test
    fun turningTheTableOnAGuest_isLocalOnly() {
        joinedGame()
        val seats = hostGameState().list("players")
        guest.tap("Turn the table")
        guest.tap("List view")
        stays("host unchanged", 2_000) { hostGameState().list("players") == seats }
        assertEquals(seats, guestGameState().list("players"))
    }

    @Test
    fun hostRearrangesSeats_guestsFollow() {
        joinedGame()
        host.op("swap", "a" to 0, "b" to 1)
        eventually("guest follows") { guestGameState().list("players") == hostGameState().list("players") }
        assertEquals(listOf("Anna", "Philip", "Ben", "Cleo"), guestGameState().list("players"))
    }

    @Test
    fun stopSharingAfterTheGame_guestOffersToGoOnWithoutTheHost() {
        joinedGame()
        host.op("endgame")
        eventually("over") { guestGameState().bool("finished") == true }
        host.op("stophost")
        guest.waitUi(Regex(".*stopped sharing the game"), 30_000)
        guest.waitUi("Take over as host")
        guest.waitUi(Regex("(?i)new game with these players"))
    }

    @Test
    fun savePlayers_onTheGuest_addsTheJoinedPlayersToItsList() {
        joinedGame()
        host.op("endgame")
        eventually("over") { guestGameState().bool("finished") == true }
        guest.tap("Save players to my list", timeoutMs = 30_000)
        guest.waitUi("Save players")
        guest.tap("Save", index = guest.dump().count { it.label == "Save" } - 1)
        eventually("saved") { guest.op("savedplayers").list("players").containsAll(listOf("Philip", "Ben", "Cleo")) }
        // Rule 23: by name: Anna (this phone's profile player) isn't added twice.
        assertEquals(1, guest.op("savedplayers").list("players").count { it == "Anna" })
    }

    @Test
    fun takeOverAsHost_afterTheHostStopped_startsAnOwnSharedGame() {
        joinedGame()
        host.op("endgame")
        eventually("over") { guestGameState().bool("finished") == true }
        host.op("stophost")
        guest.tap("Take over as host", timeoutMs = 30_000)
        guest.waitUi(Regex("Take over as host"))
        // The sheet: the game's players ticked, Next → New game on the Game step → start; its QR opens.
        guest.tap("Next")
        eventually("guest shares its own game", 60_000) {
            guest.dump().firstOrNull { Regex("(?i)(start game|start|next|play)").matches(it.label) }?.let { guest.tap(it) }
            guest.state().obj("host") != null
        }
        assertNotEquals(null, guest.state().obj("hostGame"))
        assertTrue(guest.state().obj("guest") == null || guest.state().obj("guest").str("status") != "JOINED")
    }
}
