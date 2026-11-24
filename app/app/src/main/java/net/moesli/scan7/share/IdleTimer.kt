package net.moesli.scan7.share

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Runs [block] in [scope] once a time is up. A coroutine's `delay` stands still in deep sleep (a phone
 * lying on the table), so [wakeAt] backs it up with an alarm (`elapsedRealtime`; `null` = cancel) that
 * asks the policy again. [block] may run twice.
 */
internal class IdleTimer(private val scope: CoroutineScope, private val wakeAt: (Long?) -> Unit, private val block: () -> Unit) {
    private var job: Job? = null
    private var at: Long? = null
    private var alarm = false

    /** Once, in [delayMs] from now; `null` = not at all. Replaces the time set before. */
    fun set(delayMs: Long?) {
        val due = delayMs?.let { SystemClock.elapsedRealtime() + it.coerceAtLeast(0) }
        val before = at
        if (due == null && before == null && !alarm) return
        // Asked after every change of a session: the same time again (± a moment) stays as it is.
        if (due != null && before != null && abs(due - before) < SAME_MS && job?.isActive == true) return
        at = due
        job?.cancel()
        job = delayMs?.let {
            scope.launch {
                delay(it)
                at = null
                block()
            }
        }
        // A phone doesn't fall into deep sleep within a minute.
        val wake = due.takeIf { delayMs != null && delayMs >= ALARM_FROM_MS }
        if (wake != null || alarm) wakeAt(wake)
        alarm = wake != null
    }

    private companion object {
        const val SAME_MS = 1_000L
        const val ALARM_FROM_MS = 60_000L
    }
}
