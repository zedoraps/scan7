package net.moesli.scan7.ui.scan

import androidx.compose.ui.res.stringResource
import net.moesli.scan7.R
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.scan7Clickable
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type
import net.moesli.scan7.ui.theme.DisplayFont

/**
 * Confirm button of the review (OK / Confirm bust) and the manual entry (Save): a [PrimaryButton]
 * with a confirm haptic. Saving always returns to the table.
 */
@Composable
internal fun ConfirmButton(
    title: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = Scan7Theme.colors.accent,
) {
    val haptics = LocalHapticFeedback.current
    val confirm = {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        onConfirm()
    }
    PrimaryButton(title, confirm, modifier, enabled = enabled, color = color)
}

/**
 * Full-screen bust confirmation after the camera's Bust tap: magenta, "✕", the name and "BUST" in
 * big DisplayFont (never color alone), and Undo. Swallows taps and Back while it is shown (~1 s).
 */
@Composable
internal fun BustOverlay(name: String, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    val bustDescription = stringResource(R.string.bust_overlay_description, name)
    val undoDescription = stringResource(R.string.action_undo_bust_player, name)
    BackHandler {}
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.l, Alignment.CenterVertically),
        modifier = modifier
            .fillMaxSize()
            .background(colors.bust)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            .padding(horizontal = Scan7Spacing.xl),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
            modifier = Modifier.clearAndSetSemantics {
                contentDescription = bustDescription
                liveRegion = LiveRegionMode.Assertive
            },
        ) {
            CloseIcon(colors.onBust, size = 72.dp, strokeWidth = 3f)
            Text(
                name,
                color = colors.onBust,
                style = Scan7Type.button.copy(fontFamily = DisplayFont, fontSize = 40.sp, lineHeight = 48.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(stringResource(R.string.label_bust), color = colors.onBust, style = Scan7Type.roundNumberTable)
        }
        val shape = RoundedCornerShape(Scan7Radii.button)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .padding(top = Scan7Spacing.xl)
                .width(180.dp)
                .height(Scan7Spacing.minTouch + Scan7Spacing.s)
                .clip(shape)
                .border(2.dp, colors.onBust, shape)
                .scan7Clickable(onUndo)
                .clearAndSetSemantics {
                    contentDescription = undoDescription
                    role = Role.Button
                },
        ) {
            Text(stringResource(R.string.bust_overlay_undo), color = colors.onBust, style = Scan7Type.button)
        }
    }
}
