package net.moesli.scan7.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharePolicyTest {
    private val policy = SharePolicy()
    private val min = 60_000L
    private val hour = 60 * min
    private val t0 = 1_000_000_000L
    private val front = SharePolicy.Phone(foreground = true, backgroundSince = 0)

    private fun back(since: Long = t0) = SharePolicy.Phone(foreground = false, backgroundSince = since)

    private fun host(connected: Int = 0, lastConnectedAt: Long = t0, working: Boolean = true) = SharePolicy.Host(connected, lastConnectedAt, working)

    private fun guest(connected: Boolean = false, last: Long = t0, over: Boolean = false, working: Boolean = true) =
        SharePolicy.Guest(connected, over, last, working)

    // ---- Host --------------------------------------------------------------------------------

    @Test
    fun host_inTheApp_runsWithItsNotification_howeverLongNobodyConnects() {
        assertEquals(RunDecision(service = true), policy.host(front, host(), t0 + 24 * hour))
    }

    @Test
    fun host_inTheBackground_withAPhoneConnected_neverPauses() {
        assertEquals(RunDecision(service = true), policy.host(back(), host(connected = 1), t0 + 24 * hour))
    }

    @Test
    fun host_inTheBackground_nobodyConnected_pausesAfter30Minutes() {
        assertEquals(RunDecision(service = true, checkAt = t0 + 30 * min), policy.host(back(), host(), t0 + 30 * min - 1))
        assertEquals(RunDecision.PAUSE, policy.host(back(), host(), t0 + 30 * min))
    }

    @Test
    fun host_the30MinutesCountFromTheLastPhone_orFromLeavingTheApp_whicheverIsLater() {
        // Alone in the app for hours, then the screen goes off: 30 minutes from there.
        assertEquals(t0 + 5 * hour + 30 * min, policy.host(back(t0 + 5 * hour), host(), t0 + 5 * hour).checkAt)
        // In the pocket since t0, the last phone left an hour later.
        assertEquals(t0 + hour + 30 * min, policy.host(back(), host(lastConnectedAt = t0 + hour), t0 + hour).checkAt)
    }

    @Test
    fun host_radioStopped_noNotificationThatClaimsSharing() {
        // Permission missing, setting off or too many failures: nothing advertises.
        assertEquals(RunDecision(service = false), policy.host(front, host(working = false), t0))
        // In the background it pauses: being back in the game tries afresh.
        assertEquals(RunDecision.PAUSE, policy.host(back(), host(working = false), t0))
        // Links that still stand count, whatever the advertising says.
        assertTrue(policy.host(back(), host(connected = 1, working = false), t0).service)
    }

    @Test
    fun host_serviceRefusedByAndroid_runsOnlyInTheApp() {
        assertTrue(policy.host(front.copy(serviceRefused = true), host(), t0).service)
        assertEquals(RunDecision.PAUSE, policy.host(back().copy(serviceRefused = true), host(connected = 1), t0))
    }

    // ---- Guest -------------------------------------------------------------------------------

    @Test
    fun guest_connected_runsWithItsNotification_inTheBackgroundToo() {
        assertEquals(RunDecision(service = true), policy.guest(front, guest(connected = true), t0))
        assertEquals(RunDecision(service = true), policy.guest(back(), guest(connected = true), t0 + 24 * hour))
    }

    @Test
    fun guest_hostLost_searchesInTheBackgroundFor10Minutes_inTheAppAsLongAsItTakes() {
        assertEquals(RunDecision(service = true), policy.guest(front, guest(), t0 + 5 * hour))
        assertEquals(RunDecision(service = true, checkAt = t0 + 10 * min), policy.guest(back(), guest(), t0 + 9 * min))
        assertEquals(RunDecision.PAUSE, policy.guest(back(), guest(), t0 + 10 * min))
        // Lost while in the pocket: from the loss.
        assertEquals(t0 + hour + 10 * min, policy.guest(back(), guest(last = t0 + hour), t0 + hour).checkAt)
    }

    @Test
    fun guest_over_showsNothing() {
        assertEquals(RunDecision(service = false), policy.guest(front, guest(over = true), t0))
        assertEquals(RunDecision(service = false), policy.guest(back(), guest(over = true), t0 + hour))
    }

    @Test
    fun guest_radioStopped_noNotification_andAFreshSearchOnReturn() {
        assertEquals(RunDecision(service = false), policy.guest(front, guest(working = false), t0))
        assertEquals(RunDecision.PAUSE, policy.guest(back(), guest(working = false), t0))
    }

    // ---- Continue on opening the game --------------------------------------------------------

    @Test
    fun aRunningGame_continuesItsSessionWithin12Hours() {
        assertTrue(policy.continues(null, t0, t0 + 12 * hour))
        assertFalse(policy.continues(null, t0, t0 + 12 * hour + 1))
    }

    @Test
    fun aFinishedGame_continuesFor10MinutesAfterItsEndOrTheLastPhone() {
        assertTrue(policy.continues(t0, t0 - hour, t0 + 10 * min))
        assertFalse(policy.continues(t0, t0 - hour, t0 + 11 * min))
        // The phones were still there 25 minutes after the end (app killed at Game over).
        assertTrue(policy.continues(t0, t0 + 25 * min, t0 + 30 * min))
    }

    @Test
    fun aGuestsFinishedGame_continuesWithin12Hours_itWaitsForTheHostsNextGame() {
        assertTrue(policy.continues(t0, t0, t0 + 12 * hour, guest = true))
        assertFalse(policy.continues(t0, t0, t0 + 12 * hour + 1, guest = true))
    }

    @Test
    fun playAgain_continuesAFinishedGamesShareWithin12Hours() {
        assertTrue(policy.sharesOn(t0, t0 - hour, t0 + 12 * hour))
        assertFalse(policy.sharesOn(t0, t0 - hour, t0 + 12 * hour + 1))
    }
}
