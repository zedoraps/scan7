package net.moesli.scan7.ui.share

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import net.moesli.scan7.ui.components.BetaTag
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.SurfaceRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import net.moesli.scan7.R
import net.moesli.scan7.camera.rememberCameraPermission
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.PlayerProfile
import net.moesli.scan7.multiplayer.nearby.JoinCompat
import net.moesli.scan7.multiplayer.nearby.JoinLink
import kotlinx.coroutines.flow.map
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import net.moesli.scan7.share.RadioRole
import net.moesli.scan7.share.LinkMode
import net.moesli.scan7.share.ShareText
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.ScreenHeader
import net.moesli.scan7.ui.components.headerInsets
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type
import java.util.concurrent.Executors

/**
 * Home → "Join a game" (or a `scan7://join` deep link, [initialLink]): the camera reads the host's
 * QR code (CameraX + ZXing), then the phone connects ([LinkMode.RADIO] after the "Nearby devices"
 * permission; without a radio only the debug in-process demo can be joined) and opens the joined
 * game ([onJoined] with the local game id). Rejections ("update Scan7", "game full") show here.
 */
@Composable
fun JoinRoute(initialLink: String?, onBack: () -> Unit, onJoined: (Long) -> Unit) {
    val context = LocalContext.current
    val runtime = remember { AppGraph.share(context) }
    val share by runtime.state.collectAsStateWithLifecycle()
    val permissions = rememberRadioPermissionRequest()
    var link by rememberSaveable { mutableStateOf(initialLink) }
    var notAGame by remember { mutableStateOf(false) }
    val parsed = link?.let(JoinLink::parse)
    // Another app or build shared it (their radios never find each other): say so before searching.
    val mismatch = parsed?.let { JoinCompat.check(it, context.packageName) }
    // "My profile" is asked once, before the first join (the host recognises the person by it).
    val repository = remember { AppGraph.repository(context) }
    val profileState by remember { repository.myProfile.map { ProfileLoaded(it) } }.collectAsStateWithLifecycle(initialValue = null)
    val needsProfile = profileState?.let { it.profile == null } ?: false
    val ready = profileState?.profile != null && mismatch == null
    LaunchedEffect(parsed, ready) {
        if (parsed == null || !ready) return@LaunchedEffect
        if (runtime.radioAvailable) permissions.run(RadioRole.GUEST, onCancel = onBack) { runtime.join(parsed, LinkMode.RADIO) } else runtime.join(parsed, LinkMode.IN_PROCESS)
    }
    val guest = share.guest?.takeIf { parsed != null && it.link.sameSession(parsed) }
    LaunchedEffect(guest?.localGameId) { guest?.localGameId?.let(onJoined) }
    // The search idled in the background (SharePolicy): back on this screen it goes on.
    LaunchedEffect(guest?.paused) { if (guest?.paused == true) runtime.retryJoin() }
    // Back before the join connected cancels it: discovery and the "Joining" notification went on
    // as a ghost session. A joined game stays joined (its round screen has Leave).
    val back: () -> Unit = {
        parsed?.let(runtime::cancelJoin)
        onBack()
    }
    // System back too (the header's arrow calls [back]); only while a join could still be pending.
    BackHandler(enabled = parsed != null && guest?.status != ClientStatus.JOINED, onBack = back)
    var editProfile by rememberSaveable { mutableStateOf(true) }
    var suggestion by remember { mutableStateOf<net.moesli.scan7.game.Player?>(null) }
    LaunchedEffect(needsProfile) { if (needsProfile) suggestion = repository.suggestedProfile() }
    if (needsProfile && mismatch == null && editProfile) {
        MyProfileSheet(profile = null, suggestion = suggestion, onDismiss = { editProfile = false })
    }

    val colors = Scan7Theme.colors
    Column(
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
        modifier = Modifier
            .fillMaxSize()
            .background(colors.ground)
            .padding(horizontal = Scan7Spacing.screenMargin),
    ) {
        ScreenHeader(stringResource(R.string.join_title), back, trailing = { BetaTag() }, modifier = Modifier.headerInsets())
        when {
            mismatch != null -> {
                Text(stringResource(R.string.join_mismatch_title), color = colors.text, style = Scan7Type.headline16, modifier = Modifier.semantics { heading() })
                Text(ShareText.joinMismatch(mismatch).resolve(), color = colors.text, style = Scan7Type.text15)
                // Both ids only when they differ (another protocol of the same build says nothing new here).
                parsed.appId?.takeIf { it != context.packageName }?.let { hostId ->
                    Text(stringResource(R.string.join_mismatch_ids, hostId, context.packageName), color = colors.textMuted, style = Scan7Type.text12)
                }
                PrimaryButton(stringResource(R.string.action_back), back, Modifier.fillMaxWidth())
            }
            needsProfile -> {
                Text(stringResource(R.string.profile_intro_title), color = colors.text, style = Scan7Type.headline16, modifier = Modifier.semantics { heading() })
                Text(stringResource(R.string.profile_intro_body), color = colors.textMuted, style = Scan7Type.text15)
                PrimaryButton(stringResource(R.string.profile_set_up), { editProfile = true }, Modifier.fillMaxWidth())
            }
            profileState == null -> Unit
            guest?.joinRejection != null -> {
                Text(ShareText.joinRejection(guest.joinRejection, guest.hostProtocol).resolve(), color = colors.text, style = Scan7Type.text15)
                PrimaryButton(stringResource(R.string.action_back), back, Modifier.fillMaxWidth())
            }
            parsed != null -> {
                // A radio that can't start says why and offers the fix, instead of "Connecting…" forever.
                // Try again = a fresh radio link for the same join (no leave: that deleted the saved
                // session and restarted the foreground service on every try).
                val retry: () -> Unit = {
                    if (guest == null) permissions.run(RadioRole.GUEST) { runtime.join(parsed, LinkMode.RADIO) } else runtime.retryJoin()
                }
                // Back from a settings screen a button opened: one fresh try (never keyed on the status).
                OnReturnFromSettings(permissions, retry)
                if (runtime.radioAvailable) {
                    // Clear of the 3-button navigation bar: "Copy log" sat under it.
                    Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = Scan7Spacing.l)) {
                        RadioPanel(RadioRole.GUEST, guest?.transport, guest?.radioStats, runtime, permissions, onRetry = retry)
                    }
                } else {
                    Text(stringResource(R.string.join_connecting), color = colors.text, style = Scan7Type.text15)
                }
            }
            else -> Column(
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
                modifier = Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = Scan7Spacing.l),
            ) {
                Text(stringResource(if (notAGame) R.string.join_not_a_game else R.string.join_hint), color = colors.textMuted, style = Scan7Type.text15)
                QrScanner(onCode = { text ->
                    if (JoinLink.parse(text) != null) link = text else notAGame = true
                })
                // Fix the switches before scanning (the join asks again for whatever still blocks it).
                if (runtime.radioAvailable) ConnectionChecklistPanel(RadioRole.GUEST, permissions)
            }
        }
    }
}

/** Camera preview that reports every QR code it reads (ZXing on the luminance plane). */
@Composable
private fun QrScanner(onCode: (String) -> Unit) {
    val permission = rememberCameraPermission()
    val colors = Scan7Theme.colors
    if (!permission.granted) {
        Text(stringResource(R.string.join_camera_needed), color = colors.text, style = Scan7Type.text15)
        if (permission.asked) PrimaryButton(stringResource(R.string.permission_settings), permission.openSettings, Modifier.fillMaxWidth())
        return
    }
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }
    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider { request -> surfaceRequest = request } }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(executor, QrAnalyzer { text -> ContextCompat.getMainExecutor(context).execute { onCode(text) } }) }
            provider.unbindAll()
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            runCatching { future.get().unbindAll() }
            executor.shutdown()
        }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(Scan7Radii.cardLarge)),
    ) {
        surfaceRequest?.let { CameraXViewfinder(surfaceRequest = it, modifier = Modifier.fillMaxSize()) }
    }
}

/** Reads QR codes from the camera's Y plane (CameraX YUV_420_888). */
private class QrAnalyzer(private val onText: (String) -> Unit) : ImageAnalysis.Analyzer {
    private val reader = QRCodeReader()

    override fun analyze(image: ImageProxy) {
        image.use {
            val plane = it.planes[0]
            val buffer = plane.buffer
            val data = ByteArray(buffer.remaining()).also(buffer::get)
            val source = PlanarYUVLuminanceSource(data, plane.rowStride, it.height, 0, 0, it.width, it.height, false)
            runCatching { reader.decode(BinaryBitmap(HybridBinarizer(source))).text }.getOrNull()?.let(onText)
            reader.reset()
        }
    }
}

/** The stored profile once read (`null` profile = none yet), so "not loaded" isn't taken for "no profile". */
private data class ProfileLoaded(val profile: PlayerProfile?)
