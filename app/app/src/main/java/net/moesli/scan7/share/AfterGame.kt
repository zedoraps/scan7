package net.moesli.scan7.share

import net.moesli.scan7.R
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.DeviceLabel
import net.moesli.scan7.multiplayer.JoinRejection
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.uiText

/**
 * What a guest's Game over offers (docs/dev/MULTI_DEVICE.md §2, "Several games in a row"): while the
 * session lives it waits for the host's next game (and follows it by itself); once the host is gone
 * it says why and offers to play on without it.
 */
sealed interface GuestAfterGame {
    /** "Waiting for the next game on Philip's phone…": this phone switches over when it starts. */
    data object Waiting : GuestAfterGame

    /**
     * The host is gone ([reason]): "New game with these players" (on this phone) and "Take over as
     * host" (that game, shared: the others scan this phone's code; nobody moves over by themselves).
     * [UNREACHABLE][Reason.UNREACHABLE] keeps trying in the background: a next game still comes along.
     */
    data class HostGone(val reason: Reason) : GuestAfterGame

    enum class Reason {
        /** The host stopped sharing ([net.moesli.scan7.multiplayer.SessionEnded]). */
        STOPPED,

        /** Not connected for a while ([UNREACHABLE_AFTER_MS]): the host's phone is off, gone or out of range. */
        UNREACHABLE,

        /** The host removed this phone. */
        REMOVED,

        /** No live session on this phone (left, or a copy without its session after a restart). */
        NO_SESSION,
    }

    companion object {
        /** How long a guest's Game over waits for its host before offering to go on without it. */
        const val UNREACHABLE_AFTER_MS = 20_000L

        /**
         * [status] `null` = no live session for this copy; [unreachableLong] = not connected for
         * [UNREACHABLE_AFTER_MS] (the screen's timer).
         */
        fun of(status: ClientStatus?, rejection: JoinRejection?, unreachableLong: Boolean): GuestAfterGame = when (status) {
            null, ClientStatus.LEFT -> HostGone(Reason.NO_SESSION)
            ClientStatus.ENDED -> HostGone(Reason.STOPPED)
            ClientStatus.REJECTED -> HostGone(if (rejection == JoinRejection.REMOVED) Reason.REMOVED else Reason.NO_SESSION)
            ClientStatus.JOINED -> Waiting
            ClientStatus.CONNECTING, ClientStatus.DISCONNECTED -> if (unreachableLong) HostGone(Reason.UNREACHABLE) else Waiting
        }

        /** The guest's Game over line: waiting, or why the host is gone (`null`: nothing to say). */
        fun message(state: GuestAfterGame, host: DeviceLabel?): UiText? {
            // A host without a player of its own is "the host" ("on Host…" read oddly).
            val named = host is DeviceLabel.OfPlayer || host is DeviceLabel.Helper
            return when (state) {
                Waiting -> if (named) uiText(R.string.gameover_waiting_next, ShareText.phone(host)) else uiText(R.string.gameover_waiting_next_host)
                is HostGone -> hostGone(state.reason, host, named)
            }
        }

        private fun hostGone(reason: Reason, host: DeviceLabel?, named: Boolean): UiText? = when (reason) {
                Reason.STOPPED -> if (named) uiText(R.string.gameover_host_stopped, ShareText.phone(host)) else uiText(R.string.gameover_host_stopped_host)
                Reason.UNREACHABLE -> if (named) uiText(R.string.gameover_host_unreachable, ShareText.phone(host)) else uiText(R.string.gameover_host_unreachable_host)
                Reason.REMOVED -> uiText(R.string.join_rejected_removed)
                Reason.NO_SESSION -> null
        }
    }
}
