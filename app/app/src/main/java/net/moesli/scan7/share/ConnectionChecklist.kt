package net.moesli.scan7.share

import net.moesli.scan7.R
import net.moesli.scan7.multiplayer.nearby.NearbyPermissions
import net.moesli.scan7.multiplayer.nearby.TransportStatus
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.uiText

/** One thing Nearby needs on this phone (docs/dev/MULTI_DEVICE.md §6.3). */
enum class CheckItem { BLUETOOTH, WIFI, LOCATION, LOCATION_PERMISSION, NEARBY_PERMISSION }

/** What the button of a missing [ConnectionCheck] opens. */
enum class CheckFix {
    /** The system's "Turn on Bluetooth?" dialog (`BluetoothAdapter.ACTION_REQUEST_ENABLE`). */
    ENABLE_BLUETOOTH,

    /** Bluetooth settings: the enable dialog needs BLUETOOTH_CONNECT on API 31+. */
    BLUETOOTH_SETTINGS,

    /** The Wi-Fi panel over the app (`Settings.Panel.ACTION_WIFI`, API 29+ = minSdk). */
    WIFI_PANEL,
    LOCATION_SETTINGS,

    /** The system permission dialog. */
    ALLOW,

    /** Denied for good: only the app settings can grant it now. */
    APP_SETTINGS,
}

/**
 * One row of the checklist: [ok] `null` = can't tell (no such radio on this phone; the row is
 * left out). [needed] = the try can't work without it, so Share / Join waits for it ([blocking]);
 * otherwise it is only recommended (shown, but doesn't stop the start).
 */
data class ConnectionCheck(val item: CheckItem, val ok: Boolean?, val needed: Boolean, val fix: CheckFix?) {
    val missing: Boolean get() = ok == false
    val blocking: Boolean get() = needed && missing
}

/** The phone's state as the thin Android adapter (ui/share) reads it. */
data class ConnectionChecksInput(
    val role: RadioRole,
    val sdk: Int,
    /** `null` = no radio in this build (then there is nothing to check). */
    val settings: RadioSettings?,
    val granted: Set<String>,
    /** Permissions Android won't ask for again (denied, no rationale any more). */
    val deniedForGood: Set<String> = emptySet(),
)

/**
 * The connection checklist on the share sheet, the Join screen and before Share / Join start
 * (plain Kotlin, JVM-tested): which switches and permissions Nearby needs on this API level, which
 * are missing, and which of those block the start. Rules, from the field reports:
 * - Both permission groups are needed on every level they exist on ([NearbyPermissions.required]:
 *   location on all levels, "Nearby devices" from API 31).
 * - The Location *setting* is needed to discover (the guest); the host only advertises, so there it
 *   is recommended ([NearbyPermissions.blockingSetting]).
 * - Bluetooth and Wi-Fi are each recommended; with both off nothing can carry the link, so then
 *   both are needed.
 */
object ConnectionChecklist {
    private val locationPermissions = setOf(NearbyPermissions.ACCESS_FINE_LOCATION, NearbyPermissions.ACCESS_COARSE_LOCATION)

    fun checks(input: ConnectionChecksInput): List<ConnectionCheck> {
        val s = input.settings ?: return emptyList()
        val required = NearbyPermissions.required(input.sdk)
        val bothRadiosOff = s.bluetoothOn == false && s.wifiOn == false
        val bluetoothFix = if (input.sdk < 31 || NearbyPermissions.BLUETOOTH_CONNECT in input.granted) CheckFix.ENABLE_BLUETOOTH else CheckFix.BLUETOOTH_SETTINGS
        return buildList {
            setting(CheckItem.BLUETOOTH, s.bluetoothOn, needed = bothRadiosOff, bluetoothFix)?.let(::add)
            setting(CheckItem.WIFI, s.wifiOn, needed = bothRadiosOff, CheckFix.WIFI_PANEL)?.let(::add)
            setting(
                CheckItem.LOCATION,
                s.locationOn,
                needed = NearbyPermissions.blockingSetting(discovering = input.role == RadioRole.GUEST, locationOn = false) != null,
                CheckFix.LOCATION_SETTINGS,
            )?.let(::add)
            permission(CheckItem.LOCATION_PERMISSION, required.filter { it in locationPermissions }, input)?.let(::add)
            permission(CheckItem.NEARBY_PERMISSION, required.filterNot { it in locationPermissions }, input)?.let(::add)
        }
    }

    private fun setting(item: CheckItem, on: Boolean?, needed: Boolean, fix: CheckFix): ConnectionCheck? =
        on?.let { ConnectionCheck(item, it, needed, fix.takeIf { _ -> !it }) }

    private fun permission(item: CheckItem, permissions: List<String>, input: ConnectionChecksInput): ConnectionCheck? {
        if (permissions.isEmpty()) return null
        val missing = permissions.filterNot { it in input.granted }
        val fix = when {
            missing.isEmpty() -> null
            missing.any { it in input.deniedForGood } -> CheckFix.APP_SETTINGS
            else -> CheckFix.ALLOW
        }
        return ConnectionCheck(item, missing.isEmpty(), needed = true, fix)
    }

    /** What keeps Share / Join from starting. */
    fun blocking(checks: List<ConnectionCheck>): List<ConnectionCheck> = checks.filter { it.blocking }

    fun allOk(checks: List<ConnectionCheck>): Boolean = checks.none { it.missing }

    /** The missing items, for "something got fixed → try again". */
    fun missingItems(checks: List<ConnectionCheck>): Set<CheckItem> = checks.filter { it.missing }.map { it.item }.toSet()

    fun title(item: CheckItem): UiText = uiText(
        when (item) {
            CheckItem.BLUETOOTH -> R.string.check_bluetooth
            CheckItem.WIFI -> R.string.check_wifi
            CheckItem.LOCATION -> R.string.check_location
            CheckItem.LOCATION_PERMISSION -> R.string.check_location_permission
            CheckItem.NEARBY_PERMISSION -> R.string.check_nearby_permission
        },
    )

    /** "On" / "Off" / "Allowed" / "Not allowed". */
    fun state(check: ConnectionCheck): UiText {
        val permission = check.item == CheckItem.LOCATION_PERMISSION || check.item == CheckItem.NEARBY_PERMISSION
        return uiText(
            when {
                permission && check.ok == true -> R.string.check_allowed
                permission -> R.string.check_not_allowed
                check.ok == true -> R.string.check_on
                else -> R.string.check_off
            },
        )
    }

    /** Why Nearby needs it, in plain words. */
    fun why(check: ConnectionCheck, role: RadioRole): UiText {
        val why = uiText(
            when (check.item) {
                CheckItem.BLUETOOTH -> R.string.check_why_bluetooth
                CheckItem.WIFI -> R.string.check_why_wifi
                CheckItem.LOCATION -> if (role == RadioRole.GUEST) R.string.check_why_location else R.string.check_why_location_host
                CheckItem.LOCATION_PERMISSION -> R.string.check_why_location_permission
                CheckItem.NEARBY_PERMISSION -> R.string.check_why_nearby
            },
        )
        return if (check.fix == CheckFix.APP_SETTINGS) UiText.Join(listOf(why, uiText(R.string.check_denied_for_good)), " ") else why
    }

    fun fixLabel(fix: CheckFix): UiText = uiText(
        when (fix) {
            CheckFix.ENABLE_BLUETOOTH, CheckFix.WIFI_PANEL -> R.string.check_turn_on
            CheckFix.BLUETOOTH_SETTINGS -> R.string.radio_open_bluetooth
            CheckFix.LOCATION_SETTINGS -> R.string.radio_open_location
            CheckFix.ALLOW -> R.string.action_allow
            CheckFix.APP_SETTINGS -> R.string.radio_open_app
        },
    )

    /** Waiting this long without a link counts as trouble ([showTroubleHelp]). */
    const val TROUBLE_AFTER_MS = 20_000L

    /**
     * "Trouble connecting?" goes under the radio's line when a try failed or keeps retrying, or the
     * guest is still not linked after [TROUBLE_AFTER_MS] ([waitedLong]).
     */
    fun showTroubleHelp(role: RadioRole, status: TransportStatus?, waitedLong: Boolean): Boolean = when (status) {
        is TransportStatus.Failed, is TransportStatus.Reconnecting, is TransportStatus.NearbyRefused, TransportStatus.NotFound -> true
        null, TransportStatus.Idle, TransportStatus.Discovering, is TransportStatus.Connecting -> role == RadioRole.GUEST && waitedLong
        else -> false
    }

    /** The tips, most useful first. */
    fun troubleTips(role: RadioRole): List<UiText> = listOfNotNull(
        uiText(R.string.trouble_close),
        uiText(R.string.trouble_screen_on),
        uiText(R.string.trouble_keep_share_open).takeIf { role == RadioRole.GUEST },
        uiText(R.string.trouble_same_version),
        uiText(R.string.trouble_checklist),
        uiText(if (role == RadioRole.GUEST) R.string.trouble_again_guest else R.string.trouble_again_host),
    )
}
