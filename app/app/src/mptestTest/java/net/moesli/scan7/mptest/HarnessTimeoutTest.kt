package net.moesli.scan7.mptest

import net.moesli.scan7.mptest.device.HarnessError
import net.moesli.scan7.mptest.device.runProcess
import net.moesli.scan7.mptest.device.runTogether
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The device harness never waits forever: hung adb calls and hung threads fail (JVM, no device). */
class HarnessTimeoutTest {
    private fun sh(script: String, timeoutS: Long = 20, input: ByteArray? = null, mergeStderr: Boolean = true) =
        runProcess(listOf("/bin/sh", "-c", script), timeoutS, input, mergeStderr).decodeToString()

    private fun assertEndsWithin(seconds: Int, block: () -> Unit) {
        val start = System.nanoTime()
        block()
        val took = (System.nanoTime() - start) / 1e9
        assertTrue("took $took s", took < seconds)
    }

    @Test
    fun aHungCall_isKilledAtItsTimeout() = assertEndsWithin(10) {
        val e = assertThrows(HarnessError::class.java) { sh("echo started; exec sleep 60", timeoutS = 1) }
        assertTrue(e.message, e.message!!.startsWith("timed out after 1 s"))
    }

    @Test
    fun aHungChildHoldingTheOutput_doesNotBlockEither() = assertEndsWithin(10) {
        assertThrows(HarnessError::class.java) { sh("sleep 20; echo done", timeoutS = 1) }
    }

    @Test
    fun aHungCallNotReadingItsInput_isKilledToo() = assertEndsWithin(10) {
        assertThrows(HarnessError::class.java) { sh("exec sleep 60", timeoutS = 1, input = ByteArray(1_000_000)) }
    }

    @Test
    fun outputLargerThanThePipe_isComplete() {
        assertEquals(400_000, sh("head -c 400000 /dev/zero").length)
    }

    @Test
    fun input_stderrMergedOrDropped() {
        assertEquals("in", sh("cat", input = "in".toByteArray()))
        assertEquals("out\nerr\n", sh("echo out; echo err >&2"))
        assertEquals("out\n", sh("echo out; echo err >&2", mergeStderr = false))
    }

    @Test
    fun together_failsWhenABlockHangs() = assertEndsWithin(10) {
        val e = assertThrows(HarnessError::class.java) { runTogether(500, listOf({}, { Thread.sleep(60_000) })) }
        assertTrue(e.message, e.message!!.startsWith("together: 1 of 2 still running"))
    }

    @Test
    fun together_rethrowsABlocksError() {
        val error = IllegalArgumentException("x")
        assertSame(error, assertThrows(Throwable::class.java) { runTogether(5_000, listOf({}, { throw error })) })
        runTogether(5_000, listOf({}, {}))
    }
}
