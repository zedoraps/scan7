package net.moesli.scan7.ui.share

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.moesli.scan7.R
import net.moesli.scan7.multiplayer.nearby.TransportStatus
import net.moesli.scan7.share.CheckFix
import net.moesli.scan7.share.CheckItem
import net.moesli.scan7.share.ConnectionCheck
import net.moesli.scan7.share.ConnectionChecklist
import net.moesli.scan7.share.RadioRole
import net.moesli.scan7.ui.components.CheckIcon
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.SecondaryButton
import net.moesli.scan7.ui.components.WarningIcon
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/**
 * The connection checklist on the Join screen and the share sheet: with something missing, the
 * rows (what, on / off, why, the button) under "To connect, this phone needs:"; with everything on,
 * one green line and "Show checklist". Reads live through [permissions] ([RadioPermissionRequest.tick]).
 * When an item gets fixed, [onFixed] runs once (the caller starts a fresh radio try).
 */
@Composable
fun ConnectionChecklistPanel(
    role: RadioRole,
    permissions: RadioPermissionRequest,
    modifier: Modifier = Modifier,
    onFixed: () -> Unit = {},
) {
    val colors = Scan7Theme.colors
    val checks = remember(permissions.tick, permissions.deniedForGood) { permissions.checks(role) }
    if (checks.isEmpty()) return
    val missing = ConnectionChecklist.missingItems(checks)
    // Something that was missing is on now: one fresh try. Debounced: a switch can report twice
    // (Location's mode + providers broadcasts), and a new state cancels the wait.
    var lastMissing by remember { mutableStateOf(missing) }
    LaunchedEffect(missing) {
        if (lastMissing.any { it !in missing }) {
            delay(FIXED_DEBOUNCE_MS)
            onFixed()
        }
        lastMissing = missing
    }
    var open by rememberSaveable { mutableStateOf(false) }
    Column(
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surface, RoundedCornerShape(Scan7Radii.card))
            .border(1.dp, colors.line, RoundedCornerShape(Scan7Radii.card))
            // All on: the "Show checklist" button's own touch padding is the bottom margin.
            .padding(start = Scan7Spacing.m, end = Scan7Spacing.m, top = Scan7Spacing.m, bottom = if (missing.isEmpty()) Scan7Spacing.xxs else Scan7Spacing.m),
    ) {
        if (missing.isEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                CheckIcon(colors.accent, size = 18.dp)
                Text(stringResource(R.string.check_all_ok), color = colors.text, style = Scan7Type.text12, modifier = Modifier.weight(1f))
            }
            TextButton(onClick = { open = !open }, colors = ButtonDefaults.textButtonColors(contentColor = colors.accent)) {
                Text(stringResource(if (open) R.string.check_hide else R.string.check_show), style = Scan7Type.text12)
            }
            if (open) ConnectionChecklistRows(checks, role, onFix = permissions::fix, showAllReasons = true)
        } else {
            Text(stringResource(R.string.check_needed_title), color = colors.text, style = Scan7Type.text14, modifier = Modifier.semantics { heading() })
            ConnectionChecklistRows(checks, role, onFix = permissions::fix)
        }
    }
}

/**
 * The rows: ✓ / ⚠, the item and its state, why (always for a missing item, else with
 * [showAllReasons]) and the button that fixes it. Missing items that don't block show "Recommended".
 */
@Composable
fun ConnectionChecklistRows(
    checks: List<ConnectionCheck>,
    role: RadioRole,
    onFix: (CheckFix) -> Unit,
    modifier: Modifier = Modifier,
    showAllReasons: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.m), modifier = modifier.fillMaxWidth()) {
        checks.forEach { CheckRow(it, role, onFix, showAllReasons) }
    }
}

@Composable
private fun CheckRow(check: ConnectionCheck, role: RadioRole, onFix: (CheckFix) -> Unit, showReason: Boolean) {
    val colors = Scan7Theme.colors
    val title = ConnectionChecklist.title(check.item).resolve()
    val state = ConnectionChecklist.state(check).resolve()
    val description = stringResource(R.string.check_state_description, title, state)
    Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.padding(top = 2.dp).size(18.dp), contentAlignment = Alignment.Center) {
            if (check.missing) WarningIcon(colors.warning, size = 18.dp) else CheckIcon(colors.accent, size = 16.dp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs), modifier = Modifier.weight(1f)) {
            Column(
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs),
                modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description },
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, color = colors.text, style = Scan7Type.text14, modifier = Modifier.weight(1f, fill = false))
                    Text(state, color = if (check.missing) colors.warning else colors.accent, style = Scan7Type.tag11)
                    if (check.missing && !check.needed) {
                        Text(stringResource(R.string.check_recommended), color = colors.textMuted, style = Scan7Type.tag10)
                    }
                }
                if (check.missing || showReason) {
                    Text(ConnectionChecklist.why(check, role).resolve(), color = colors.textMuted, style = Scan7Type.text12)
                }
            }
            check.fix?.let { fix ->
                val label = ConnectionChecklist.fixLabel(fix).resolve()
                if (check.needed) {
                    PrimaryButton(label, { onFix(fix) }, height = Scan7Spacing.minTouch, cornerRadius = Scan7Radii.iconButton, textStyle = Scan7Type.text12)
                } else {
                    SecondaryButton(label, { onFix(fix) }, height = Scan7Spacing.minTouch, cornerRadius = Scan7Radii.iconButton, textStyle = Scan7Type.text12)
                }
            }
        }
    }
}

/**
 * "Trouble connecting?" with the tips, under the radio's line when a try failed or keeps
 * retrying, or a guest waited [ConnectionChecklist.TROUBLE_AFTER_MS] without a link.
 */
@Composable
fun TroubleConnecting(role: RadioRole, status: TransportStatus?, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    // The wait restarts with every new state (Discovering → Connecting → …).
    var waitedLong by remember(status) { mutableStateOf(false) }
    LaunchedEffect(status) {
        delay(ConnectionChecklist.TROUBLE_AFTER_MS)
        waitedLong = true
    }
    if (!ConnectionChecklist.showTroubleHelp(role, status, waitedLong)) return
    Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs), modifier = modifier.fillMaxWidth()) {
        Text(stringResource(R.string.trouble_title), color = colors.text, style = Scan7Type.text14, modifier = Modifier.semantics { heading() })
        ConnectionChecklist.troubleTips(role).forEach { tip ->
            Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s)) {
                Text("·", color = colors.accent, style = Scan7Type.text12, modifier = Modifier.clearAndSetSemantics {})
                Text(tip.resolve(), color = colors.textMuted, style = Scan7Type.text12)
            }
        }
    }
}

private const val FIXED_DEBOUNCE_MS = 800L

@Preview(widthDp = 390)
@Composable
private fun ChecklistRowsPreview() {
    Scan7Theme {
        Column(Modifier.background(Scan7Theme.colors.ground).padding(Scan7Spacing.l)) {
            ConnectionChecklistRows(
                listOf(
                    ConnectionCheck(CheckItem.BLUETOOTH, false, needed = false, CheckFix.ENABLE_BLUETOOTH),
                    ConnectionCheck(CheckItem.WIFI, true, needed = false, null),
                    ConnectionCheck(CheckItem.LOCATION, false, needed = true, CheckFix.LOCATION_SETTINGS),
                    ConnectionCheck(CheckItem.LOCATION_PERMISSION, true, needed = true, null),
                    ConnectionCheck(CheckItem.NEARBY_PERMISSION, false, needed = true, CheckFix.ALLOW),
                ),
                RadioRole.GUEST,
                onFix = {},
            )
        }
    }
}
