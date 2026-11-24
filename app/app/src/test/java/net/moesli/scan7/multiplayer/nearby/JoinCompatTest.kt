package net.moesli.scan7.multiplayer.nearby

import net.moesli.scan7.multiplayer.PROTOCOL_VERSION
import net.moesli.scan7.multiplayer.nearby.JoinCompat.AppFamily
import net.moesli.scan7.multiplayer.nearby.JoinCompat.Mismatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The QR code names the sharing app and protocol, so a phone that can't join says so at once (field test 2026-10-25). */
class JoinCompatTest {
    private val play = "net.moesli.scan7"
    private val dev = "net.moesli.scan7.dev"

    private fun code(appId: String?, version: Int? = PROTOCOL_VERSION, scheme: String = "scan7") =
        JoinLink.parse(JoinLink("abc234defg", "tok", version, appId, scheme).toUri())!!

    @Test
    fun theCodeCarriesAppIdAndProtocol() {
        val link = JoinLink.create(appId = dev)
        val parsed = JoinLink.parse(link.toUri())!!
        assertEquals(dev, parsed.appId)
        assertEquals(PROTOCOL_VERSION, parsed.version)
        assertTrue(parsed.sameSession(JoinLink(link.sessionId, link.token)))
        assertFalse(parsed.sameSession(JoinLink(link.sessionId, "other")))
    }

    @Test
    fun sameBuild_joins() {
        assertNull(JoinCompat.check(code(play), play))
        assertNull(JoinCompat.check(code(dev), dev))
    }

    @Test
    fun devAndPlay_sayTheyAreDifferentVersions() {
        assertEquals(Mismatch.OtherBuild(dev, play, hostIsTest = true, ownIsTest = false, app = AppFamily.SCAN7), JoinCompat.check(code(dev), play))
        assertEquals(Mismatch.OtherBuild(play, dev, hostIsTest = false, ownIsTest = true, app = AppFamily.SCAN7), JoinCompat.check(code(play), dev))
    }

    @Test
    fun scan7AndScanjo_sayWhichApp() {
        assertEquals(Mismatch.OtherApp(AppFamily.SCANJO, AppFamily.SCAN7), JoinCompat.check(code("net.moesli.scanjo", scheme = "scanjo"), play))
        // An old Scanjo code without an app id: the scheme tells.
        assertEquals(Mismatch.OtherApp(AppFamily.SCANJO, AppFamily.SCAN7), JoinCompat.check(code(null, scheme = "scanjo"), dev))
        assertEquals(Mismatch.OtherApp(AppFamily.SCAN7, AppFamily.SCANJO), JoinCompat.check(code(play), "net.moesli.scanjo.dev"))
    }

    @Test
    fun otherProtocol_saysWhoMustUpdate() {
        val newer = JoinCompat.check(code(play, version = PROTOCOL_VERSION + 1), play) as Mismatch.OtherProtocol
        assertTrue(newer.hostNewer)
        val older = JoinCompat.check(code(play, version = PROTOCOL_VERSION - 1), play) as Mismatch.OtherProtocol
        assertFalse(older.hostNewer)
    }

    @Test
    fun oldCodesWithoutTheFields_areTried() {
        val old = JoinLink.parse("scan7://join?s=abc234defg&t=tok")!!
        assertNull(old.version)
        assertNull(old.appId)
        assertNull(JoinCompat.check(old, dev))
        assertNull(JoinCompat.check(JoinLink.parse("scan7://join?v=$PROTOCOL_VERSION&s=abc234defg&t=tok")!!, play))
    }

    /** A v0.1.x / v0.2.0 host's code (protocol 1, no app id), as printed on its screen: the host must update. */
    @Test
    fun codeOfAV020Host_isRefusedBeforeAnyRadio_theHostMustUpdate() {
        val link = JoinLink.parse("scan7://join?v=1&s=abc234defg&t=dG9r")!!
        val mismatch = JoinCompat.check(link, play) as Mismatch.OtherProtocol
        assertEquals(Mismatch.OtherProtocol(hostVersion = 1, ownVersion = PROTOCOL_VERSION, app = AppFamily.SCAN7), mismatch)
        assertFalse(mismatch.hostNewer)
    }

    @Test
    fun appFamilies() {
        assertEquals(AppFamily.SCAN7, AppFamily.ofAppId("net.moesli.scan7.uitest"))
        assertEquals(AppFamily.SCANJO, AppFamily.ofAppId("net.moesli.scanjo"))
        assertNull(AppFamily.ofAppId("net.moesli.scan77"))
        assertTrue(JoinCompat.isTestBuild("net.moesli.scan7.b"))
        assertFalse(JoinCompat.isTestBuild("net.moesli.scan7"))
    }
}
