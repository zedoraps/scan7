package net.moesli.scan7.share

import net.moesli.scan7.multiplayer.nearby.ApiError
import net.moesli.scan7.multiplayer.nearby.NearbyPermissions
import net.moesli.scan7.multiplayer.nearby.TransportStatus
import net.moesli.scan7.ui.text.de
import net.moesli.scan7.ui.text.en
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which items the connection checklist shows, which block Share / Join, and the help texts. */
class ConnectionChecklistTest {
    private val allOn = RadioSettings(locationOn = true, bluetoothOn = true, wifiOn = true)

    private fun checks(
        role: RadioRole = RadioRole.GUEST,
        sdk: Int = 36,
        settings: RadioSettings? = allOn,
        granted: Set<String> = NearbyPermissions.required(sdk).toSet(),
        deniedForGood: Set<String> = emptySet(),
    ) = ConnectionChecklist.checks(ConnectionChecksInput(role, sdk, settings, granted, deniedForGood))

    private fun List<ConnectionCheck>.of(item: CheckItem) = single { it.item == item }

    @Test
    fun allOn_nothingMissing() {
        val c = checks()
        assertEquals(CheckItem.entries.toList(), c.map { it.item })
        assertTrue(ConnectionChecklist.allOk(c))
        assertTrue(ConnectionChecklist.blocking(c).isEmpty())
        assertTrue(c.all { it.fix == null })
    }

    @Test
    fun noRadioInTheBuild_noChecklist() {
        assertTrue(checks(settings = null).isEmpty())
    }

    @Test
    fun apiLevels_nearbyPermissionOnlyFrom31() {
        assertFalse(checks(sdk = 30).any { it.item == CheckItem.NEARBY_PERMISSION })
        // Location permission on every level (Nearby refuses discovery without it, even on 17).
        assertTrue(checks(sdk = 29).any { it.item == CheckItem.LOCATION_PERMISSION })
        assertTrue(checks(sdk = 37).any { it.item == CheckItem.NEARBY_PERMISSION })
    }

    @Test
    fun permissions_blockAndAskFirst_thenAppSettingsWhenDeniedForGood() {
        val sdk = 33
        val noNearby = NearbyPermissions.required(sdk).toSet() - NearbyPermissions.NEARBY_WIFI_DEVICES
        val nearby = checks(sdk = sdk, granted = noNearby).of(CheckItem.NEARBY_PERMISSION)
        assertTrue(nearby.blocking)
        assertEquals(CheckFix.ALLOW, nearby.fix)
        val forGood = checks(sdk = sdk, granted = noNearby, deniedForGood = setOf(NearbyPermissions.NEARBY_WIFI_DEVICES)).of(CheckItem.NEARBY_PERMISSION)
        assertEquals(CheckFix.APP_SETTINGS, forGood.fix)
        assertTrue("app settings" in ConnectionChecklist.why(forGood, RadioRole.GUEST).en)

        val noLocation = checks(sdk = sdk, granted = NearbyPermissions.required(sdk).toSet() - NearbyPermissions.ACCESS_FINE_LOCATION)
        assertEquals(listOf(CheckItem.LOCATION_PERMISSION), ConnectionChecklist.blocking(noLocation).map { it.item })
    }

    @Test
    fun locationSetting_blocksOnlyTheGuest() {
        val off = allOn.copy(locationOn = false)
        val guest = checks(RadioRole.GUEST, settings = off).of(CheckItem.LOCATION)
        assertTrue(guest.blocking)
        assertEquals(CheckFix.LOCATION_SETTINGS, guest.fix)
        val host = checks(RadioRole.HOST, settings = off)
        assertTrue(host.of(CheckItem.LOCATION).missing)
        assertTrue(ConnectionChecklist.blocking(host).isEmpty())
        assertFalse(ConnectionChecklist.allOk(host))
    }

    @Test
    fun bluetoothAndWifi_recommended_bothOffBlocks() {
        val btOff = checks(settings = allOn.copy(bluetoothOn = false))
        assertTrue(ConnectionChecklist.blocking(btOff).isEmpty())
        assertEquals(setOf(CheckItem.BLUETOOTH), ConnectionChecklist.missingItems(btOff))
        val wifiOff = checks(settings = allOn.copy(wifiOn = false)).of(CheckItem.WIFI)
        assertFalse(wifiOff.blocking)
        assertEquals(CheckFix.WIFI_PANEL, wifiOff.fix)
        val both = checks(settings = allOn.copy(bluetoothOn = false, wifiOn = false))
        assertEquals(listOf(CheckItem.BLUETOOTH, CheckItem.WIFI), ConnectionChecklist.blocking(both).map { it.item })
    }

    @Test
    fun bluetoothFix_systemDialogOnlyWithConnectPermission() {
        val off = allOn.copy(bluetoothOn = false)
        assertEquals(CheckFix.ENABLE_BLUETOOTH, checks(sdk = 30, settings = off).of(CheckItem.BLUETOOTH).fix)
        assertEquals(CheckFix.ENABLE_BLUETOOTH, checks(sdk = 34, settings = off).of(CheckItem.BLUETOOTH).fix)
        val noConnect = NearbyPermissions.required(34).toSet() - NearbyPermissions.BLUETOOTH_CONNECT
        assertEquals(CheckFix.BLUETOOTH_SETTINGS, checks(sdk = 34, settings = off, granted = noConnect).of(CheckItem.BLUETOOTH).fix)
    }

    @Test
    fun unknownSwitch_isLeftOut() {
        val c = checks(settings = RadioSettings(locationOn = true, bluetoothOn = null, wifiOn = true))
        assertFalse(c.any { it.item == CheckItem.BLUETOOTH })
    }

    @Test
    fun texts_explainWhy() {
        val c = checks(settings = allOn.copy(wifiOn = false))
        assertEquals("Wi-Fi", ConnectionChecklist.title(CheckItem.WIFI).en)
        assertEquals("WLAN", ConnectionChecklist.title(CheckItem.WIFI).de)
        assertEquals("Off", ConnectionChecklist.state(c.of(CheckItem.WIFI)).en)
        assertEquals("Erlaubt", ConnectionChecklist.state(c.of(CheckItem.NEARBY_PERMISSION)).de)
        assertTrue("same Wi-Fi" in ConnectionChecklist.why(c.of(CheckItem.WIFI), RadioRole.GUEST).en)
        val location = ConnectionChecklist.why(c.of(CheckItem.LOCATION), RadioRole.GUEST)
        assertEquals("Android requires Location to be on to find nearby phones. Scan7 never reads or stores your location.", location.en)
        assertTrue("liest und speichert deinen Standort nie" in location.de)
        assertTrue("optional" in ConnectionChecklist.why(c.of(CheckItem.LOCATION), RadioRole.HOST).en)
        assertEquals("Turn on", ConnectionChecklist.fixLabel(CheckFix.WIFI_PANEL).en)
        assertEquals("Einschalten", ConnectionChecklist.fixLabel(CheckFix.ENABLE_BLUETOOTH).de)
    }

    @Test
    fun troubleHelp_onFailureOrLongWait() {
        assertTrue(ConnectionChecklist.showTroubleHelp(RadioRole.GUEST, TransportStatus.NotFound, waitedLong = false))
        assertTrue(ConnectionChecklist.showTroubleHelp(RadioRole.HOST, TransportStatus.Failed(ApiError.RADIO, null, 8007), waitedLong = false))
        assertTrue(ConnectionChecklist.showTroubleHelp(RadioRole.GUEST, TransportStatus.Reconnecting(5_000), waitedLong = false))
        assertFalse(ConnectionChecklist.showTroubleHelp(RadioRole.GUEST, TransportStatus.Discovering, waitedLong = false))
        assertTrue(ConnectionChecklist.showTroubleHelp(RadioRole.GUEST, TransportStatus.Discovering, waitedLong = true))
        assertFalse(ConnectionChecklist.showTroubleHelp(RadioRole.GUEST, TransportStatus.Connected("h"), waitedLong = true))
        assertFalse(ConnectionChecklist.showTroubleHelp(RadioRole.HOST, TransportStatus.Advertising, waitedLong = true))

        val guest = ConnectionChecklist.troubleTips(RadioRole.GUEST).map { it.en }
        assertTrue(guest.any { "close together" in it } && guest.any { "same Scan7 version" in it } && guest.any { "QR code open" in it })
        assertFalse(ConnectionChecklist.troubleTips(RadioRole.HOST).any { "QR code open" in it.en })
        assertTrue(ConnectionChecklist.troubleTips(RadioRole.HOST).last().de.startsWith("Hilft nichts"))
    }
}
