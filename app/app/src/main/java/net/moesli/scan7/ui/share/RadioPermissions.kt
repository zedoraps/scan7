package net.moesli.scan7.ui.share

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import net.moesli.scan7.R
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.multiplayer.nearby.NearbyPermissions
import net.moesli.scan7.share.CheckFix
import net.moesli.scan7.share.ConnectionCheck
import net.moesli.scan7.share.ConnectionChecklist
import net.moesli.scan7.share.ConnectionChecksInput
import net.moesli.scan7.share.RadioRole
import net.moesli.scan7.ui.components.Scan7Dialog
import net.moesli.scan7.ui.components.SecondaryButton
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/**
 * What multiplayer needs on this phone, asked only when the user taps Share or Join
 * (docs/dev/MULTI_DEVICE.md §6.3): the "Nearby devices" and location permissions and the
 * Bluetooth / Wi-Fi / Location switches ([ConnectionChecklist], plain Kotlin; this class is the thin
 * Android adapter). [run] calls `then` at once when nothing blocks the start; otherwise the
 * checklist dialog says what is missing and why, with a button per item, and goes on by itself as
 * soon as everything needed is on. `onCancel` when the user backs out, so the caller can close its UI.
 * [tick] changes whenever a switch or permission may have changed (back in the app, the system's
 * radio broadcasts, a permission result), so the checklists on screen stay live.
 */
@Stable
class RadioPermissionRequest internal constructor(private val context: Context) {
    internal var pending: (() -> Unit)? by mutableStateOf(null)
    internal var cancelled: (() -> Unit)? by mutableStateOf(null)

    /** The checklist dialog is open for this side (Location blocks only discovery, the guest). */
    internal var gate: RadioRole? by mutableStateOf(null)

    /** Permissions Android won't show its dialog for any more (denied, no rationale). */
    internal var deniedForGood: Set<String> by mutableStateOf(emptySet())

    /** Bumped on every possible change of a switch or permission. */
    var tick by mutableIntStateOf(0)
        internal set
    internal var launch: (Array<String>) -> Unit = {}
    internal var launchBluetooth: (Intent) -> Unit = {}

    /**
     * Set when a button sent the user to the system settings (app, Location, Bluetooth, Wi-Fi):
     * [OnReturnFromSettings] then tries the radio again once. Not keyed on the radio's status: that
     * retried on every status change and, with Nearby refusing a granted permission, made the Join
     * screen flicker between "Connecting" and "permissions" forever (field report 2026-10-19).
     */
    internal var sentToSettings = false

    /** Opens a settings screen ([action], e.g. `Settings.ACTION_LOCATION_SOURCE_SETTINGS`); the return tries again. */
    fun openSettings(action: String) {
        sentToSettings = true
        startSettings(action)
    }

    fun openAppSettings() = openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)

    private fun startSettings(action: String) {
        val intent = if (action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS) {
            Intent(action, Uri.fromParts("package", context.packageName, null))
        } else {
            Intent(action)
        }
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }

    private fun isGranted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun missing(): List<String> = NearbyPermissions.missing(Build.VERSION.SDK_INT, ::isGranted)

    /** [missing] plus the optional ones not granted yet (the notification), for the system dialog. */
    internal fun toRequest(): List<String> = missing() + NearbyPermissions.optional(Build.VERSION.SDK_INT).filterNot(::isGranted)

    /** The checklist for [role] as the phone is now (empty without a radio in the build). */
    fun checks(role: RadioRole): List<ConnectionCheck> {
        val sdk = Build.VERSION.SDK_INT
        return ConnectionChecklist.checks(
            ConnectionChecksInput(
                role = role,
                sdk = sdk,
                settings = AppGraph.share(context).radioSettings(),
                granted = NearbyPermissions.required(sdk).filter(::isGranted).toSet(),
                deniedForGood = deniedForGood,
            ),
        )
    }

    /**
     * Starts [then] once nothing blocks [role] (default: the host, which only advertises; pass
     * [RadioRole.GUEST] to join: discovery also needs Location on).
     */
    fun run(role: RadioRole = RadioRole.HOST, onCancel: () -> Unit = {}, then: () -> Unit) {
        if (ConnectionChecklist.blocking(checks(role)).isEmpty()) return then()
        pending = then
        cancelled = onCancel
        gate = role
    }

    /** One checklist button. The checklist re-reads by itself afterwards ([tick]). */
    @SuppressLint("MissingPermission") // ENABLE_BLUETOOTH is only offered with BLUETOOTH_CONNECT granted on API 31+ (ConnectionChecklist).
    fun fix(fix: CheckFix) {
        when (fix) {
            CheckFix.ENABLE_BLUETOOTH -> runCatching { launchBluetooth(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                .onFailure { startSettings(Settings.ACTION_BLUETOOTH_SETTINGS) }
            CheckFix.BLUETOOTH_SETTINGS -> startSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
            // The system's Wi-Fi panel over the app (API 29+ = minSdk): turns Wi-Fi on without leaving Scan7.
            CheckFix.WIFI_PANEL -> startSettings(Settings.Panel.ACTION_WIFI)
            CheckFix.LOCATION_SETTINGS -> startSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            CheckFix.APP_SETTINGS -> startSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            CheckFix.ALLOW -> launch(toRequest().toTypedArray())
        }
    }

    /** Something may have changed: redraw the checklists, and go on when the gate has nothing left. */
    internal fun refresh() {
        tick++
        val role = gate ?: return
        if (ConnectionChecklist.blocking(checks(role)).isNotEmpty()) return
        val then = pending
        pending = null
        cancelled = null
        gate = null
        then?.invoke()
    }

    /** After the system dialog: the still-missing ones it won't show again are "denied for good". */
    internal fun onPermissionResult(activity: Activity?, requested: Array<String>) {
        val stillMissing = requested.filterNot(::isGranted)
        deniedForGood = deniedForGood.filterNot(::isGranted).toSet() + stillMissing.filter { p ->
            activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, p)
        }
        refresh()
    }

    internal fun cancel() {
        pending = null
        gate = null
        cancelled?.invoke()
        cancelled = null
    }
}

@Composable
fun rememberRadioPermissionRequest(): RadioPermissionRequest {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val request = remember { RadioPermissionRequest(context) }
    var requested by remember { mutableStateOf(emptyArray<String>()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        request.onPermissionResult(activity, requested)
    }
    val bluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { request.refresh() }
    request.launch = {
        requested = it
        launcher.launch(it)
    }
    request.launchBluetooth = { bluetooth.launch(it) }
    // Live statuses: back from any settings screen, and the system's broadcasts for the switches
    // (they also arrive while the Wi-Fi panel or the Bluetooth dialog is over the app).
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { request.refresh() }
    DisposableEffect(request) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) = request.refresh()
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(LocationManager.MODE_CHANGED_ACTION)
            addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
        }
        // System broadcasts reach a not-exported receiver.
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    request.gate?.let { role -> ConnectionGateDialog(request, role) }
    return request
}

/** Before Share / Join: what is missing, why, and the buttons; Cancel (or Back) backs out. */
@Composable
private fun ConnectionGateDialog(request: RadioPermissionRequest, role: RadioRole) {
    val colors = Scan7Theme.colors
    val title = stringResource(R.string.check_gate_title)
    val checks = remember(request.tick, request.deniedForGood) { request.checks(role) }
    Scan7Dialog(onDismiss = request::cancel, modifier = Modifier.semantics { paneTitle = title }) {
        Column(
            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
            modifier = Modifier
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(title, color = colors.text, style = Scan7Type.buttonName, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.check_gate_body), color = colors.textMuted, style = Scan7Type.text14)
            ConnectionChecklistRows(checks, role, onFix = request::fix)
        }
        SecondaryButton(stringResource(R.string.action_cancel), request::cancel, Modifier.fillMaxWidth(), height = 56.dp)
    }
}

/** Back from a settings screen [request] opened: [onReturn] once (a fresh radio try). */
@Composable
fun OnReturnFromSettings(request: RadioPermissionRequest, onReturn: () -> Unit) {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (request.sentToSettings) {
            request.sentToSettings = false
            onReturn()
        }
    }
}
