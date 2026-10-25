package net.moesli.scan7.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.TimeZone

/** The debug builds' connection log file: line format, rotation at the cap, one old file, tail. */
class RotatingFileLogTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val utc = TimeZone.getTimeZone("UTC")

    @Test
    fun appendsTimestampedLines() {
        val log = RotatingFileLog(tmp.root.resolve("logs/nearby_log.txt"), clock = { 1_761_400_981_123L }, timeZone = utc)
        log.append('I', "Scan7Nearby", "startDiscovery ok")
        log.append('W', "Scan7Nearby", "two\nlines")
        assertEquals(
            listOf("2025-10-25 14:03:01.123 I Scan7Nearby: startDiscovery ok", "2025-10-25 14:03:01.123 W Scan7Nearby: two lines"),
            log.file.readLines(),
        )
    }

    @Test
    fun rotatesAtTheCap_keepsOneOldFile() {
        val log = RotatingFileLog(tmp.root.resolve("nearby_log.txt"), maxBytes = 200, clock = { 0L }, timeZone = utc)
        repeat(30) { log.append('I', "Scan7Frames", "line $it") }
        assertEquals("nearby_log.1.txt", log.oldFile.name)
        assertTrue(log.oldFile.exists())
        assertTrue(log.file.length() <= 200 + 60)
        assertEquals(listOf("nearby_log.1.txt", "nearby_log.txt"), tmp.root.list()!!.sorted())
        assertTrue(log.sizeBytes() <= 2 * (200 + 60))
        // Newest last, across both files.
        val tail = log.tail(6)
        assertEquals(6, tail.size)
        assertTrue(tail.last().endsWith("line 29"))
        assertTrue(tail.first().endsWith("line 24"))
        assertTrue(log.readAll().contains("line 29"))
    }

    @Test
    fun clearRemovesBoth() {
        val log = RotatingFileLog(tmp.root.resolve("nearby_log.txt"), maxBytes = 50)
        repeat(10) { log.append('I', "t", "message $it") }
        log.clear()
        assertFalse(log.file.exists() || log.oldFile.exists())
        assertEquals(emptyList<String>(), log.tail(10))
    }
}
