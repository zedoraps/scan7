package net.moesli.scan7.ui.scan

import net.moesli.scan7.ui.text.formatPoints
import net.moesli.scan7.ui.components.FitText
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import net.moesli.scan7.R
import net.moesli.scan7.ui.components.avatarSizeForHeight
import net.moesli.scan7.ui.components.PlayerAvatar
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.moesli.scan7.camera.CameraPreview
import net.moesli.scan7.camera.CapturedFrame
import net.moesli.scan7.camera.DetectionAnalyzer
import net.moesli.scan7.camera.TorchControls
import net.moesli.scan7.camera.VolumeKeyShutterEffect
import net.moesli.scan7.camera.ZoomControls
import net.moesli.scan7.camera.formatZoom
import net.moesli.scan7.camera.rememberCameraPermission
import net.moesli.scan7.camera.zoomLabel
import net.moesli.scan7.detection.rowKept
import net.moesli.scan7.ui.components.IconButton
import net.moesli.scan7.ui.components.PlayerUi
import net.moesli.scan7.ui.components.PressDim
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.SecondaryButton
import net.moesli.scan7.ui.components.TorchIcon
import net.moesli.scan7.ui.components.scan7Clickable
import net.moesli.scan7.ui.components.expandedTouchArea
import net.moesli.scan7.ui.components.centeredMaxWidth
import net.moesli.scan7.ui.components.touchSlack
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import net.moesli.scan7.ui.round.BustToastHost
import net.moesli.scan7.ui.round.BustToastState
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/** Taps on Bust within this time after the previous one are ignored (double tap). */
private const val BUST_DEBOUNCE_MS = 800L

/**
 * Camera step: header (one row: ← back to the table, then the player banner), the live preview
 * with boxes below it, bottom bar with the "cards seen" count and the row Bust (when [onBust] is
 * set) · shutter · Type; zoom pills + torch float above it. The preview shows the whole camera
 * frame (letterboxed, [ContentScale.Fit]) right under the header, so it shows exactly what the
 * detector and the review photo see; the bars are in the ground color. [bustToast] shows the
 * shared bust undo toast over the preview. [bustOverlay] (the busted player's name) covers
 * everything with the full-screen bust confirmation; Bust and the shutter are disabled meanwhile.
 * [onPermissionDenied]: the user declined the system's camera dialog (not: denied without a dialog).
 */
@Composable
internal fun ScanCameraStep(
    player: PlayerUi,
    mode: ScanMode,
    analyzer: DetectionAnalyzer,
    onCaptured: (CapturedFrame) -> Unit,
    onTypeInstead: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onBust: (() -> Unit)? = null,
    bustToast: BustToastState? = null,
    onUndoBust: (String) -> Unit = {},
    bustOverlay: String? = null,
    onUndoBustOverlay: () -> Unit = {},
    cardOf: CardOfLabel = Flip7Labels,
    backDescription: String = stringResource(R.string.camera_back),
    onPermissionDenied: () -> Unit = {},
) {
    val colors = Scan7Theme.colors
    val permission = rememberCameraPermission(onPermissionDenied)
    val stats by analyzer.stats.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var capturing by remember { mutableStateOf(false) }
    var notReady by remember { mutableStateOf(false) }
    // Torch: off by default; state read back from the camera, toggle only with a flash unit.
    var torch by remember { mutableStateOf<TorchControls?>(null) }
    var zoom by remember { mutableStateOf<ZoomControls?>(null) }
    var lastBustAt by remember { mutableLongStateOf(0L) }
    val haptics = LocalHapticFeedback.current
    // Also per player: after a camera Bust the next player's camera reuses this composition, and
    // the shutter must not pick the previous player's frames from the ring buffer.
    LaunchedEffect(analyzer, player.id) { analyzer.clearStats() }

    val busting = bustOverlay != null
    // Only the cards of the scanned row count (a neighbour's cards at the edge are left out, as on the review).
    val seen = stats?.let { s -> rowKept(s.tracks.map { it.detection }, s.uprightWidth, s.uprightHeight) }
        ?.count { cardOf(it.label)?.scoresInScan == true } ?: 0
    val canShoot = permission.granted && stats != null && stats?.error == null && !capturing && !busting

    val label = stringResource(if (mode == ScanMode.ScanNext) R.string.camera_label_next else R.string.camera_label_scanning)
    Box(modifier = modifier.pane(label, player.name).fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().background(colors.ground)) {
            // Own area above the preview (no scrim over it): no part of the frame is hidden.
            CameraHeader(player = player, mode = mode, onBack = onBack, backDescription = backDescription)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .background(colors.ground),
            ) {
                if (permission.granted) {
                    // Whole frame, top-aligned: spare height on tall phones goes below it (zoom / torch row).
                    CameraPreview(
                        modifier = Modifier.fillMaxSize(),
                        showDebugInfo = false,
                        analyzer = analyzer,
                        overlay = { s ->
                            ScanBoxesOverlay(
                                boxes = trackBoxes(s.tracks, cardOf),
                                imageWidth = s.uprightWidth,
                                imageHeight = s.uprightHeight,
                                crop = false,
                                verticalBias = -1f,
                                modifier = Modifier.fillMaxSize(),
                            )
                        },
                        onTorchControls = { torch = it },
                        onZoomControls = { zoom = it },
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.TopCenter,
                        background = colors.ground,
                    )
                } else if (permission.showPanel) {
                    PermissionMissing(
                        onAllow = permission.request.takeIf { permission.canRequest },
                        onOpenSettings = permission.openSettings,
                    )
                }
                // Hint pill (only while reading / on errors) floats over the top of the preview, so
                // the frame doesn't jump when it comes and goes.
                val hint = when {
                    !permission.granted -> null
                    capturing -> stringResource(R.string.camera_reading)
                    notReady -> stringResource(R.string.camera_starting)
                    stats?.error != null -> stringResource(R.string.camera_detector_unavailable)
                    else -> null
                }
                if (hint != null) {
                    HintPill(
                        hint,
                        Modifier
                            .align(Alignment.TopCenter)
                            .padding(horizontal = Scan7Spacing.screenMargin)
                            .padding(top = Scan7Spacing.m),
                    )
                }
                // Lens/zoom + torch float over the preview (like the system camera), centred just above the bottom bar.
                val zoomOverlay = zoom?.takeIf { permission.granted }
                val torchOverlay = torch?.takeIf { permission.granted }
                if (zoomOverlay != null || torchOverlay != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = Scan7Spacing.m),
                    ) {
                        if (zoomOverlay != null) ZoomPills(zoomOverlay)
                        if (torchOverlay != null) {
                            TorchToggle(torchOverlay.on) {
                                haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                                torchOverlay.onChange(it)
                            }
                        }
                    }
                }
                if (bustToast != null) {
                    // Above the zoom / torch row.
                    BustToastHost(
                        toast = bustToast,
                        onUndo = onUndoBust,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = Scan7Spacing.screenMargin)
                            .padding(bottom = 72.dp),
                    )
                }
            }
            // Best-frame shutter: compares the frames around the press (see DetectionAnalyzer.capture).
            val shoot = {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                val pressedAt = SystemClock.elapsedRealtime()
                scope.launch {
                    capturing = true
                    notReady = false
                    val frame = analyzer.capture(pressedAt)
                    capturing = false
                    if (frame == null) notReady = true else onCaptured(frame)
                }
                Unit
            }
            // Volume down takes the photo too (only while the shutter button could).
            VolumeKeyShutterEffect(enabled = canShoot, onPress = shoot)
            CameraBottomBar(
                seen = seen,
                showCount = permission.granted && stats != null,
                shutterEnabled = canShoot,
                onShutter = shoot,
                onBust = onBust?.let { bust ->
                    {
                        val now = SystemClock.elapsedRealtime()
                        if (!capturing && !busting && now - lastBustAt > BUST_DEBOUNCE_MS) {
                            lastBustAt = now
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            bust()
                        }
                    }
                },
                bustEnabled = !busting && !capturing,
                playerName = player.name,
                onType = onTypeInstead,
            )
        }
        if (bustOverlay != null) BustOverlay(bustOverlay, onUndoBustOverlay)
    }
}

/** Player name in the camera banner: DisplayFont SemiBold 28. */
private val BannerName = Scan7Type.button.copy(fontSize = 28.sp, lineHeight = 34.sp)

/** Token in the camera banner (38 dp tall, next to the 48 dp back button). */
/** Camera header avatar: 38 dp tall card (the old token height). */
private val BannerAvatar = avatarSizeForHeight(38.dp)

/**
 * Header above the preview, on the ground color (its own area: the preview frame is never under
 * it): one row: ← back ([backDescription]: to the table, or to the manual entry it was opened from), then the player banner (token, "SCANNING" / "NEXT" with the
 * total over the name big in Unbounded).
 */
@Composable
private fun CameraHeader(
    player: PlayerUi,
    mode: ScanMode,
    onBack: () -> Unit,
    backDescription: String,
    modifier: Modifier = Modifier,
) {
    val colors = Scan7Theme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .background(colors.ground)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = Scan7Spacing.screenMargin)
            .padding(top = Scan7Spacing.s, bottom = Scan7Spacing.s),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
        ) {
            IconButton(onClick = onBack, contentDescription = backDescription) { BackIcon(colors.text) }
            PlayerBanner(
                player = player,
                label = stringResource(if (mode == ScanMode.ScanNext) R.string.camera_label_next else R.string.camera_label_scanning),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * "⌨ Type" right of the shutter (mirrors Bust on the left): secondary style (line border),
 * at least 72 x 48 dp, opens the manual entry.
 */
@Composable
private fun TypeButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.iconButton)
    val description = stringResource(R.string.camera_type_description)
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xs, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .heightIn(min = Scan7Spacing.minTouch)
            .widthIn(min = 72.dp)
            .clip(shape)
            .border(1.5.dp, colors.line, shape)
            .scan7Clickable(onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
            }
            .padding(horizontal = Scan7Spacing.s),
    ) {
        KeyboardIcon(colors.text, size = 18.dp)
        Text(stringResource(R.string.camera_type), color = colors.text, style = Scan7Type.tag12, maxLines = 1)
    }
}

/** "SCANNING · 96 PTS" over the name (DisplayFont 28, one line), the player's avatar left of it. */
@Composable
private fun PlayerBanner(player: PlayerUi, label: String, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    val description = stringResource(
        R.string.camera_banner_description,
        label,
        player.name,
        pluralStringResource(R.plurals.points, player.total, formatPoints(player.total)),
    )
    val caps = stringResource(R.string.camera_banner, label.uppercase(), formatPoints(player.total), stringResource(R.string.points_short))
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clearAndSetSemantics {
                heading()
                contentDescription = description
            },
    ) {
        PlayerAvatar(player.avatar, BannerAvatar)
        Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs), modifier = Modifier.weight(1f)) {
            Text(
                caps,
                color = colors.textMuted,
                style = Scan7Type.capsLabel.copy(fontSize = 12.sp),
            )
            FitText(player.name, BannerName, color = colors.text, minSize = 12.dp)
        }
    }
}

/** Torch toggle: 48 dp icon button, `surface` when off, cyan with the lit icon when on. */
@Composable
private fun TorchToggle(on: Boolean, onChange: (Boolean) -> Unit) {
    val colors = Scan7Theme.colors
    val torchDescription = stringResource(R.string.camera_torch)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(Scan7Spacing.minTouch)
            .clip(RoundedCornerShape(Scan7Radii.iconButton))
            .background(if (on) colors.accent else colors.surface)
            .toggleable(
                value = on,
                interactionSource = null,
                indication = PressDim,
                role = Role.Switch,
                onValueChange = onChange,
            )
            .semantics { contentDescription = torchDescription },
    ) {
        TorchIcon(if (on) colors.onAccent else colors.text, on = on)
    }
}

@Composable
private fun HintPill(text: String, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    Text(
        text = text,
        color = colors.text,
        style = Scan7Type.text12,
        maxLines = 1,
        modifier = modifier
            .background(colors.ground.copy(alpha = 0.78f), CircleShape)
            .padding(horizontal = 14.dp, vertical = Scan7Spacing.s)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/**
 * Zoom presets as a compact pill toggle (round screen's view toggle look). The pill of the lens in
 * use is highlighted and follows pinch zoom (CameraX ZoomState).
 */
@Composable
private fun ZoomPills(zoom: ZoomControls, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    val haptics = LocalHapticFeedback.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs),
        modifier = modifier
            .background(colors.ground.copy(alpha = 0.6f), RoundedCornerShape(Scan7Radii.toggleOuter))
            .padding(Scan7Spacing.xxs)
            .selectableGroup(),
    ) {
        for (preset in zoom.presets) {
            val active = preset == zoom.selected
            // The active pill shows the real zoom (after a pinch, e.g. "1.6×").
            val label = if (active) zoomLabel(zoom.ratio) else formatZoom(preset)
            val zoomDescription = stringResource(R.string.camera_zoom, label)
            // 40×34 pill, touch area 44×48 (half the 4 dp gap sideways, so neighbours don't overlap).
            val source = remember { MutableInteractionSource() }
            val slackX = Scan7Spacing.xxs / 2
            val slackY = touchSlack(34.dp)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp, 34.dp)
                    .expandedTouchArea(slackX, slackY)
                    .selectable(
                        selected = active,
                        interactionSource = source,
                        indication = null,
                        role = Role.RadioButton,
                        onClick = {
                            if (!active) haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                            zoom.onSelect(preset)
                        },
                    )
                    .semantics { contentDescription = zoomDescription }
                    .padding(horizontal = slackX, vertical = slackY)
                    .clip(RoundedCornerShape(Scan7Radii.toggleInner))
                    .background(if (active) colors.accent else colors.surface.copy(alpha = 0f))
                    .indication(source, PressDim),
            ) {
                Text(label, color = if (active) colors.onAccent else colors.text, style = Scan7Type.tag12)
            }
        }
    }
}

/**
 * Bottom bar: "● 3 cards seen" above the row Bust (left, when [onBust] is set) · shutter (center)
 * · Type (right). Zoom pills and the torch float over the preview instead. Bust and Type sit a full
 * column away from the shutter.
 */
@Composable
private fun CameraBottomBar(
    seen: Int,
    showCount: Boolean,
    shutterEnabled: Boolean,
    onShutter: () -> Unit,
    onBust: (() -> Unit)?,
    bustEnabled: Boolean,
    playerName: String,
    onType: () -> Unit,
) {
    val colors = Scan7Theme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.ground)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = Scan7Spacing.l)
            .padding(top = Scan7Spacing.m, bottom = Scan7Spacing.xl),
    ) {
        val seenDescription = pluralStringResource(R.plurals.camera_cards_seen, seen, seen)
        Row(
            horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .heightIn(min = 18.dp) // grows with the font scale instead of clipping the count
                .alpha(if (showCount) 1f else 0f)
                .clearAndSetSemantics { if (showCount) contentDescription = seenDescription },
        ) {
            Box(Modifier.size(8.dp).background(colors.accent, CircleShape))
            Text(seen.toString(), color = colors.text, style = Scan7Type.total15)
            Text(pluralStringResource(R.plurals.camera_cards_seen_label, seen), color = colors.textMuted, style = Scan7Type.text12)
        }
        // Phone width at most: on a landscape tablet Bust and Type stay near the shutter.
        Box(Modifier.centeredMaxWidth().height(84.dp)) {
            if (onBust != null) BustButton(playerName, onBust, bustEnabled, Modifier.align(Alignment.CenterStart))
            Shutter(enabled = shutterEnabled, onClick = onShutter, modifier = Modifier.align(Alignment.Center))
            TypeButton(onType, Modifier.align(Alignment.CenterEnd))
        }
    }
}

/** Bust left of the shutter: magenta outline + the word (never color alone), 72 x 48 dp. */
@Composable
private fun BustButton(playerName: String, onClick: () -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.iconButton)
    val description = stringResource(R.string.action_bust_player, playerName)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            // Grows a little with large font scales (never into the shutter's column), then shrinks the label.
            .widthIn(min = 72.dp, max = 104.dp)
            .heightIn(min = Scan7Spacing.minTouch)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .border(1.5.dp, colors.bust, shape)
            .scan7Clickable(onClick, enabled = enabled)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
            }
            .padding(horizontal = Scan7Spacing.s),
    ) {
        BasicText(
            stringResource(R.string.label_bust_tag),
            style = Scan7Type.tag12.copy(color = colors.bust),
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = Scan7Type.tag12.fontSize),
        )
    }
}

/** Big shutter: 84 dp ring in the text color around a 64 dp cyan disc. */
@Composable
private fun Shutter(enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    val description = stringResource(R.string.camera_shutter)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(84.dp)
            .clip(CircleShape)
            .border(4.dp, colors.text.copy(alpha = if (enabled) 1f else 0.4f), CircleShape)
            .scan7Clickable(onClick, enabled = enabled)
            .semantics {
                contentDescription = description
                role = Role.Button
            },
    ) {
        Box(
            Modifier
                .size(64.dp)
                .background(colors.accent.copy(alpha = if (enabled) 1f else 0.4f), CircleShape),
        )
    }
}

/**
 * Camera permission missing: explanation + allow / open settings ("Type" stays in the header).
 * [onAllow] is null once the permission is permanently denied (the system dialog no longer shows):
 * then only the app settings can turn it on, and that is the primary button.
 */
@Composable
private fun BoxScope.PermissionMissing(onAllow: (() -> Unit)?, onOpenSettings: () -> Unit) {
    val colors = Scan7Theme.colors
    Column(
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.l),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .align(Alignment.Center)
            .centeredMaxWidth()
            .padding(horizontal = Scan7Spacing.xl),
    ) {
        Text(stringResource(R.string.camera_permission_title), color = colors.text, style = Scan7Type.headline16, textAlign = TextAlign.Center)
        Text(
            stringResource(if (onAllow != null) R.string.camera_permission_body else R.string.camera_permission_body_settings),
            color = colors.textMuted,
            style = Scan7Type.text14,
            textAlign = TextAlign.Center,
        )
        if (onAllow != null) {
            PrimaryButton(stringResource(R.string.camera_permission_allow), onAllow, Modifier.fillMaxWidth())
            SecondaryButton(stringResource(R.string.camera_permission_settings), onOpenSettings, Modifier.fillMaxWidth())
        } else {
            PrimaryButton(stringResource(R.string.camera_permission_settings), onOpenSettings, Modifier.fillMaxWidth())
        }
    }
}
