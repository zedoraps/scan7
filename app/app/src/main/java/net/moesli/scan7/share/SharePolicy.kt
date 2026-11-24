package net.moesli.scan7.share

/**
 * When a shared or joined game's radio and notification run, and when a saved session continues by
 * itself (docs/dev/MULTI_DEVICE.md §4.9). Plain Kotlin without a clock of its own: [ShareRuntime] asks
 * with the current facts after every change and at [RunDecision.checkAt], and does what it says.
 *
 * One idea behind all rules: **no radio work without somebody who wants it.** While the app is in the
 * background the notification and the radio live and die together; a pause keeps the saved session
 * (code, claims, outbox) and never tells the other phones that sharing ended.
 */
class SharePolicy(val limits: Limits = Limits()) {
    data class Limits(
        /** Opening a game continues its saved session only if a phone was connected (or the user shared / joined) this recently. */
        val continueMs: Long = 12 * HOUR,
        /** The host's finished game continues by itself only this shortly after; later with a tap on Play again / New game ([sharesOn]). */
        val finishedContinueMs: Long = 10 * MINUTE,
        /** Host, app in the background: nobody connected for this long → pause. */
        val hostIdleMs: Long = 30 * MINUTE,
        /** Guest, app in the background: the host is out of reach (or not found yet) for this long → pause. */
        val guestLostMs: Long = 10 * MINUTE,
    )

    /** Facts both sides share. All times in ms of one clock. */
    data class Phone(
        /** The app is on screen. */
        val foreground: Boolean,
        /** When the app last left the screen (ignored while [foreground]). */
        val backgroundSince: Long,
        /** Android refused the foreground service: then nothing may run in the background at all. */
        val serviceRefused: Boolean = false,
    )

    data class Host(
        /** Phones connected right now. */
        val connected: Int,
        /** When a phone was last connected; the start of sharing before the first one. */
        val lastConnectedAt: Long,
        /** Advertising or trying to; `false` = stopped at a missing permission, a switched-off setting or too many failures. */
        val radioWorking: Boolean = true,
    )

    data class Guest(
        val connected: Boolean,
        /** Refused, removed, left, or the host stopped sharing: nothing searches any more. */
        val over: Boolean = false,
        /** When the host was last connected; the start of joining before that. */
        val lastConnectedAt: Long,
        val radioWorking: Boolean = true,
    )

    fun host(phone: Phone, h: Host, now: Long): RunDecision {
        val working = h.connected > 0 || h.radioWorking
        if (phone.foreground) return RunDecision(service = working)
        // Nothing advertises any more: pause, so being back in the game tries afresh.
        if (phone.serviceRefused || !working) return RunDecision.PAUSE
        // Never with a phone connected, also after the game: the next one may follow after dinner.
        val idle = if (h.connected == 0) maxOf(h.lastConnectedAt, phone.backgroundSince) + limits.hostIdleMs else null
        return until(idle, now)
    }

    fun guest(phone: Phone, g: Guest, now: Long): RunDecision {
        if (g.over) return RunDecision(service = false)
        val working = g.connected || g.radioWorking
        if (phone.foreground) return RunDecision(service = working)
        // Nothing searches any more: pause, so being back in the game starts a fresh search.
        if (phone.serviceRefused || !working) return RunDecision.PAUSE
        val lost = if (g.connected) null else maxOf(g.lastConnectedAt, phone.backgroundSince) + limits.guestLostMs
        return until(lost, now)
    }

    /**
     * Whether a saved session continues by itself now that the user is in its game ([finishedAt] =
     * that game's end, [lastUsedAt] = when a phone was last connected or the user last shared / joined).
     * A [guest] waits for the host's next game on its finished one, so it has no shorter limit there.
     * Otherwise the game just opens; Share this game / scanning the code still continues the session.
     */
    fun continues(finishedAt: Long?, lastUsedAt: Long, now: Long, guest: Boolean = false): Boolean =
        if (finishedAt == null || guest) now - lastUsedAt <= limits.continueMs else now - maxOf(finishedAt, lastUsedAt) <= limits.finishedContinueMs

    /** Whether Play again / New game from a finished game's Game over continue its paused or saved share (the tap counts as sharing). */
    fun sharesOn(finishedAt: Long?, lastUsedAt: Long, now: Long): Boolean = now - maxOf(finishedAt ?: 0, lastUsedAt) <= limits.continueMs

    private fun until(deadline: Long?, now: Long) = when {
        deadline == null -> RunDecision(service = true)
        now >= deadline -> RunDecision.PAUSE
        else -> RunDecision(service = true, checkAt = deadline)
    }

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}

/**
 * What to do now. [service]: the foreground service with its notification. [pause]: stop the radio
 * and the service, keep the session. [checkAt]: ask again then at the latest.
 */
data class RunDecision(val service: Boolean, val pause: Boolean = false, val checkAt: Long? = null) {
    companion object {
        val PAUSE = RunDecision(service = false, pause = true)
    }
}
