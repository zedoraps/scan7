package net.moesli.scan7.share

import net.moesli.scan7.R
import net.moesli.scan7.multiplayer.AvatarProblem
import net.moesli.scan7.multiplayer.ClaimProblem
import net.moesli.scan7.multiplayer.nearby.JoinCompat
import net.moesli.scan7.multiplayer.nearby.JoinLink
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.DeviceLabel
import net.moesli.scan7.multiplayer.JoinRejection
import net.moesli.scan7.multiplayer.PROTOCOL_VERSION
import net.moesli.scan7.multiplayer.RejectReason
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.uiPlural
import net.moesli.scan7.ui.text.uiText

/** Text for the multiplayer UI (plain Kotlin, JVM-tested; screens call `.resolve()`). */
object ShareText {
    /** "Philip's phone" / "Philips Handy" (German: "Klaus’ Handy" after s, ß, x, z). */
    fun phone(label: DeviceLabel?): UiText = when (label) {
        is DeviceLabel.OfPlayer -> ofName(label.name)
        is DeviceLabel.Helper -> ofName(label.name)
        DeviceLabel.Host, null -> uiText(R.string.device_host)
        DeviceLabel.Joining -> uiText(R.string.device_joining)
    }

    private fun ofName(name: String): UiText {
        val sibilant = name.trim().lastOrNull()?.lowercaseChar() in setOf('s', 'ß', 'x', 'z')
        return uiText(if (sibilant) R.string.device_phone_of_s else R.string.device_phone_of, name.trim())
    }

    /**
     * TalkBack for the guest's joined mark: "Joined Philip's game · …"; a host without a player of
     * its own ([hostName] blank) is "the host" (it said "Joined 's game").
     */
    fun joinedHeader(hostName: String): UiText =
        if (hostName.isBlank()) uiText(R.string.joined_header_description_host) else uiText(R.string.joined_header_description, hostName.trim())

    /** The guest's dialog after the host refused an action. */
    fun refusal(reason: RejectReason, by: DeviceLabel?, roundClosed: Boolean): UiText = when {
        roundClosed -> uiText(R.string.refusal_closed)
        reason == RejectReason.STALE || (reason == RejectReason.NOT_ALLOWED && by != null) ->
            uiText(R.string.refusal_scored_by, phone(by))
        reason == RejectReason.NOT_ALLOWED -> uiText(R.string.refusal_not_allowed)
        else -> uiText(R.string.refusal_invalid)
    }

    /** The guest's dialog after the host refused a "Change avatar". */
    fun avatarRefusal(problem: AvatarProblem): UiText = when (problem) {
        AvatarProblem.NOT_ALLOWED -> uiText(R.string.refusal_avatar_not_allowed)
        AvatarProblem.UNKNOWN_PLAYER -> uiText(R.string.refusal_avatar_unknown)
    }

    /**
     * The foreground-service notification while sharing: hosting wins (over the radio a phone is
     * never both); `null` = nothing runs ([HostInfo.service] / [GuestInfo.service]: stopped, paused, or
     * the radio can't work), then the service goes. Host: "Sharing your game · 2 phones connected" +
     * Stop sharing; guest: "Joined the game on Philip's phone", without the link "Reconnecting to
     * Philip's phone" (before the first join: "Joining a game") + Leave game.
     */
    fun notice(state: ShareState): ShareNotice? {
        state.host?.takeIf { it.service }?.let { h ->
            val connected = h.guests.count { it.connected }
            val text = when {
                connected > 0 -> uiPlural(R.plurals.share_phones, connected, connected)
                h.guests.isEmpty() -> uiText(R.string.share_no_phones)
                else -> uiText(R.string.share_no_phones_now)
            }
            return ShareNotice(uiText(R.string.share_notification_hosting), text, ShareNotice.Action.STOP_SHARING)
        }
        val g = state.guest?.takeIf { it.service && !it.over } ?: return null
        val (title, text) = when {
            g.status == ClientStatus.JOINED ->
                uiText(R.string.share_notification_joined, phone(g.host)) to uiText(R.string.share_notification_text)
            g.localGameId != null ->
                uiText(R.string.share_notification_reconnecting, phone(g.host)) to uiText(R.string.share_notification_reconnecting_text)
            else -> uiText(R.string.share_notification_joining) to uiText(R.string.join_connecting)
        }
        return ShareNotice(title, text, ShareNotice.Action.LEAVE)
    }

    /**
     * A refused claim that the user can't override ("Add me to the game" failed); `null` = none to
     * explain. [name]: the player it is about ([net.moesli.scan7.multiplayer.ClaimRejected.name]).
     */
    fun claimProblem(problem: ClaimProblem, name: String? = null): UiText? = when (problem) {
        ClaimProblem.CANNOT_ADD -> uiText(R.string.claim_add_me_failed)
        ClaimProblem.ALREADY_PLAYING -> uiText(R.string.claim_add_me_already_playing, name.orEmpty())
        ClaimProblem.NO_PROFILE -> uiText(R.string.claim_add_me_no_profile)
        // The claim screen never sends these (it needs a name / a seated player).
        ClaimProblem.HELPER_NAME_MISSING, ClaimProblem.UNKNOWN_PLAYER -> null
    }

    /**
     * Why this phone can't join a scanned code ([JoinCompat]): another app (Scan7 / Scanjo), another
     * build of the same app (store vs. test version), or another protocol version (who must update).
     */
    fun joinMismatch(m: JoinCompat.Mismatch): UiText = when (m) {
        is JoinCompat.Mismatch.OtherApp -> uiText(R.string.join_mismatch_app, m.hostApp.displayName, m.ownApp.displayName)
        is JoinCompat.Mismatch.OtherBuild -> uiText(
            R.string.join_mismatch_build,
            uiText(if (m.hostIsTest) R.string.join_build_test else R.string.join_build_store),
            uiText(if (m.ownIsTest) R.string.join_build_test else R.string.join_build_store),
            m.app.displayName,
        )
        is JoinCompat.Mismatch.OtherProtocol ->
            uiText(if (m.hostNewer) R.string.join_mismatch_update_me else R.string.join_mismatch_update_host, m.app.displayName)
    }

    /** Why the host refused the join. [hostProtocol]: its protocol, which says who must update ([JoinRejection.VERSION_MISMATCH]). */
    fun joinRejection(reason: JoinRejection, hostProtocol: Int? = null, ownProtocol: Int = PROTOCOL_VERSION): UiText = when (reason) {
        JoinRejection.VERSION_MISMATCH ->
            if (hostProtocol != null && hostProtocol < ownProtocol) {
                uiText(R.string.join_mismatch_update_host, JoinCompat.AppFamily.ofScheme(JoinLink.SCHEME)?.displayName.orEmpty())
            } else {
                uiText(R.string.join_rejected_version)
            }
        JoinRejection.BAD_TOKEN, JoinRejection.WRONG_SESSION -> uiText(R.string.join_rejected_token)
        JoinRejection.SESSION_FULL -> uiText(R.string.join_rejected_full)
        JoinRejection.REMOVED -> uiText(R.string.join_rejected_removed)
    }
}

/** What the sharing notification says and which button it has ([ShareText.notice]). */
data class ShareNotice(val title: UiText, val text: UiText, val action: Action) {
    enum class Action {
        /** Host: ends sharing for every phone ([ShareRuntime.stopHosting]). */
        STOP_SHARING,

        /** Guest: leaves the joined game, the copy stays in the history ([ShareRuntime.leave]). */
        LEAVE,
    }
}
