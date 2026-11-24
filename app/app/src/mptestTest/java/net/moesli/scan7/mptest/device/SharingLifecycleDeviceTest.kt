package net.moesli.scan7.mptest.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * When radio and notification run (MULTI_DEVICE.md §4.9, U1, U12): nothing on app start, saved
 * sessions continue only in their game, idle sharing / searching pauses in the background and
 * nothing is lost. The limits are shortened with the `limits` op (a restarted app has the real ones).
 */
class SharingLifecycleDeviceTest : MpDeviceTest() {
    private fun notification(phone: Phone) = phone.shareNotification()

    /** The service in the foreground and its notification (Android shows it up to ~10 s later). */
    private fun awaitNotification(phone: Phone, text: String) =
        eventually("${phone.name}: notification '$text'", 30_000) { phone.shareServiceRunning() && notification(phone)?.contains(text) == true }

    private fun awaitNothing(phone: Phone) =
        eventually("${phone.name}: no service, no notification") { !phone.shareServiceRunning() && notification(phone) == null }

    @Test
    fun appStart_sharesAndShowsNothing_untilResume_thenTheHeaderAndASnackbarSaySo() {
        val link = joinedGame()
        awaitNotification(host, "Sharing your game")
        host.kill()
        eventually("guest lost the host") { guestInfo().str("status") == "DISCONNECTED" }
        host.launch()
        host.waitUi("Resume")
        stays("nothing on Home", 6_000) { host.state().obj("host") == null && !host.shareServiceRunning() }
        assertNull(notification(host))
        host.tap("Resume")
        host.waitUi("Sharing this game again")
        assertEquals(link, hostInfo().str("link"))
        eventually("guest back", 30_000) { guestInfo().str("status") == "JOINED" }
        awaitNotification(host, "1 phone connected")
    }

    @Test
    fun continuedSharing_theSnackbarOpensTheShareSheet_whereStopAsksFirst() {
        joinedGame()
        host.kill()
        host.launch()
        host.tap("Resume")
        host.waitUi("Sharing this game again")
        host.tap("Details")
        host.tap("Stop sharing")
        host.waitUi("Stop sharing?")
        assertNotNull(host.state().obj("host"))
        host.tap("Stop sharing", index = host.dump().count { it.label == "Stop sharing" } - 1) // the confirmation
        eventually("stopped") { host.state().obj("host") == null }
        awaitNothing(host)
        eventually("guest told") { guestInfo().str("status") == "ENDED" }
    }

    @Test
    fun processDeathOnTheRound_androidRestoresIt_andSharingContinues() {
        val link = joinedGame()
        host.home()
        host.killProcess()
        eventually("guest lost the host") { guestInfo().str("status") == "DISCONNECTED" }
        host.launch() // Android restores the task: straight into the round
        eventually("sharing again", 15_000) { host.state().obj("host").str("link") == link }
        eventually("guest back", 30_000) { guestInfo().str("status") == "JOINED" }
    }

    @Test
    fun guestProcessDeath_appStartSearchesNothing_untilItsGameIsOpened() {
        joinedGame()
        guest.kill()
        guest.launch()
        guest.waitUi("Resume")
        stays("nothing on Home", 6_000) { guest.state().obj("guest") == null && !guest.shareServiceRunning() }
        guest.tap("Resume")
        eventually("rejoined", 30_000) { guest.state().obj("guest").str("status") == "JOINED" }
        awaitNotification(guest, "Joined the game on Philip's phone")
    }

    @Test
    fun hostAloneInTheBackground_pauses_andContinuesBackInTheRound_sameCode() {
        val link = hostGame()
        awaitNotification(host, "No phones connected yet")
        host.op("limits", "hostIdle" to 4_000)
        stays("not while the app is open", 7_000) { host.state().obj("host") != null }
        host.home()
        eventually("paused") { host.state().obj("host") == null }
        awaitNothing(host)
        host.launch()
        eventually("sharing again", 15_000) { host.state().obj("host").str("link") == link }
        guest.openLink(link)
        eventually("the old code still works", 30_000) { guestInfo().str("status") == "JOINED" }
    }

    @Test
    fun bothInTheBackground_connected_keepTheirNotifications_andTheLink() {
        joinedGame()
        for (p in listOf(host, guest)) p.op("limits", "hostIdle" to 3_000, "guestLost" to 3_000)
        host.home()
        guest.home()
        stays("still connected", 12_000) { guestInfo().str("status") == "JOINED" && host.shareServiceRunning() && guest.shareServiceRunning() }
        guest.op("score", "player" to "Anna", "points" to 6)
        eventually("scans still arrive") { result(hostGameState(), "Anna") == "6" }
        awaitNotification(host, "1 phone connected")
        awaitNotification(guest, "Joined the game on")
    }

    @Test
    fun guestWithoutItsHost_pausesInTheBackground_keepsItsScan_andSendsItBackInTheGame() {
        joinedGame()
        guest.op("limits", "guestLost" to 5_000)
        host.kill()
        eventually("guest lost the host") { guestInfo().str("status") == "DISCONNECTED" }
        guest.op("score", "player" to "Anna", "points" to 12)
        awaitNotification(guest, "Reconnecting to Philip's phone")
        guest.home()
        eventually("paused") { guestInfo().bool("paused") == true }
        awaitNothing(guest)
        host.launch()
        host.tap("Resume")
        eventually("host shares") { host.state().obj("host") != null }
        stays("a paused phone doesn't search", 6_000) { guestInfo().bool("paused") == true && guestInfo().int("pending") == 1 }
        guest.launch()
        eventually("back, sent once", 30_000) { guestInfo().let { it.str("status") == "JOINED" && it.int("pending") == 0 } }
        assertEquals("12", result(hostGameState(), "Anna"))
        assertConverged()
    }

    @Test
    fun longBreakBetweenGames_playAgainTakesThePhonesAlong_withoutANewCode() {
        val link = joinedGame()
        val copy = guestInfo().str("localGameId")
        host.op("endgame")
        eventually("over") { guestGameState().bool("finished") == true }
        host.op("limits", "hostIdle" to 4_000, "finishedContinue" to 0)
        guest.op("limits", "guestLost" to 4_000)
        host.home()
        guest.home()
        stays("a finished game with a phone connected keeps sharing", 8_000) { host.state().obj("host") != null }
        guest.op("fault", "refuse" to true, "drop" to true) // out of reach during dinner
        eventually("host paused") { host.state().obj("host") == null }
        eventually("guest paused") { guestInfo().bool("paused") == true }
        guest.op("fault", "refuse" to false)
        host.launch()
        host.waitUi("Sharing is paused · the next game continues it")
        host.tap(host.waitUi(Regex("Play again: .*")))
        eventually("same code", 15_000) { host.state().obj("host").str("link") == link }
        guest.launch()
        eventually("guest in the next game", 30_000) { guestInfo().let { it.str("status") == "JOINED" && it.str("localGameId") != copy && it.str("me") == "Anna" } }
    }

    @Test
    fun stopSharing_andLeave_removeTheNotificationsAtOnce() {
        val link = joinedGame()
        awaitNotification(host, "1 phone connected")
        guest.op("leave")
        awaitNothing(guest)
        guest.openLink(link)
        eventually("back") { guestInfo().str("status") == "JOINED" }
        host.op("stophost")
        awaitNothing(host)
        awaitNothing(guest)
    }

    @Test
    fun joinScreenCancelled_leavesNothingBehind() {
        val link = hostGame()
        host.op("stophost")
        guest.openLink(link) // nobody there
        eventually("searching") { guest.state().obj("guest").str("status") == "CONNECTING" }
        guest.back()
        eventually("cancelled") { guest.state().obj("guest") == null }
        awaitNothing(guest)
    }

    @Test
    fun withoutNotifications_sharingWorksInTheBackground_andIsStoppedInTheApp() {
        val link = hostGame()
        host.shell("pm revoke $pkg android.permission.POST_NOTIFICATIONS") // kills the app
        host.launch()
        eventually("round open") { host.hasUi(Regex("Resume|Round 1.*")) }
        host.dump().firstOrNull { it.label == "Resume" }?.let { host.tap(it) }
        eventually("sharing", 15_000) { host.state().obj("host").str("link") == link }
        guest.openLink(link)
        eventually("joined", 30_000) { guestInfo().str("status") == "JOINED" }
        host.home()
        guest.op("score", "player" to "Anna", "points" to 3)
        eventually("scans arrive") { result(hostGameState(), "Anna") == "3" }
        assertNotNull(host.state().obj("host"))
        assertNull(notification(host))
        host.launch()
        host.tap(host.waitUi(Regex("Share this game, .*")))
        host.tap("Stop sharing")
        host.tap("Stop sharing", index = host.dump().count { it.label == "Stop sharing" } - 1) // the confirmation
        eventually("stopped") { host.state().obj("host") == null && !host.shareServiceRunning() }
    }
}
