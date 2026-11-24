package net.moesli.scan7.ui.scan

import net.moesli.scan7.ui.text.formatPoints
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.moesli.scan7.R
import net.moesli.scan7.ui.components.DialogPanel
import net.moesli.scan7.ui.components.PlayerAvatar
import net.moesli.scan7.ui.components.PlayerUi
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.Scan7Dialog
import net.moesli.scan7.ui.components.SecondaryButton
import net.moesli.scan7.ui.components.avatarSizeForHeight
import net.moesli.scan7.ui.components.samplePlayers
import net.moesli.scan7.ui.components.scan7Clickable
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

private val RowAvatar = avatarSizeForHeight(30.dp)

/**
 * Brutal mode, saving a Flip 7 ([net.moesli.scan7.game.BrutalOptions.stealBonus]): "+15 for <name>"
 * (first, preselected) or "−15 for …" one of the [others] of the round (avatar, name and current
 * total, highest total first). A tap only selects (radio); Save confirms ([onPick] with the
 * target's id, `null` for me). [current] preselects the stored choice when editing. Cancel / Back
 * / the scrim return to the review without saving.
 */
@Composable
fun Flip7BonusDialog(
    player: PlayerUi,
    others: List<PlayerUi>,
    current: String?,
    onPick: (targetId: String?) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(R.string.flip7_choice_title, player.name)
    Scan7Dialog(onDismiss = onCancel, modifier = modifier.semantics { paneTitle = title }) {
        Flip7BonusContent(title, player, others, current, onPick, onCancel, requestFocus = true)
    }
}

@Composable
private fun Flip7BonusContent(
    title: String,
    player: PlayerUi,
    others: List<PlayerUi>,
    current: String?,
    onPick: (String?) -> Unit,
    onCancel: () -> Unit,
    requestFocus: Boolean = false,
) {
    val colors = Scan7Theme.colors
    var picked by rememberSaveable { mutableStateOf(current) }
    // The host may remove the picked player meanwhile.
    val selected = picked?.takeIf { id -> others.any { it.id == id } }
    // The likely target first: the leader.
    val sorted = remember(others) { others.sortedByDescending { it.total } }
    val focus = remember { FocusRequester() }
    if (requestFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Text(
        title,
        color = colors.text,
        style = Scan7Type.buttonName,
        modifier = Modifier
            .focusRequester(focus)
            .focusable()
            .semantics { heading() },
    )
    Text(stringResource(R.string.flip7_choice_body), color = colors.textMuted, style = Scan7Type.text13)
    Column(
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
        modifier = Modifier
            .heightIn(max = 400.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        ChoiceRow(player, stringResource(R.string.flip7_choice_me, player.name), selected = selected == null) { picked = null }
        sorted.forEach { p ->
            ChoiceRow(p, stringResource(R.string.flip7_choice_other, p.name), selected = selected == p.id) { picked = p.id }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
        SecondaryButton(
            stringResource(R.string.action_cancel),
            onCancel,
            Modifier.weight(1f),
            height = 56.dp,
            textStyle = Scan7Type.button.copy(fontSize = 14.sp),
        )
        PrimaryButton(
            stringResource(R.string.action_save),
            { onPick(selected) },
            Modifier.weight(1f),
            height = 56.dp,
            textStyle = Scan7Type.button.copy(fontSize = 14.sp),
        )
    }
}

@Composable
private fun ChoiceRow(player: PlayerUi, label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.tagRow)
    val pointsSpoken = pluralStringResource(R.plurals.points, player.total, formatPoints(player.total))
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(if (selected) colors.accentTint else colors.ground, shape)
            .border(1.5.dp, if (selected) colors.accent else colors.line, shape)
            .scan7Clickable(onClick)
            .clearAndSetSemantics {
                contentDescription = "$label, $pointsSpoken"
                role = Role.RadioButton
                this.selected = selected
            }
            .padding(horizontal = Scan7Spacing.m),
    ) {
        PlayerAvatar(player.avatar, RowAvatar)
        Text(
            label,
            color = if (selected) colors.accentText else colors.text,
            style = Scan7Type.text14,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(formatPoints(player.total), color = colors.textMuted, style = Scan7Type.text14)
    }
}

@Preview(widthDp = 390)
@Composable
private fun Flip7BonusPreview() {
    Scan7Theme {
        val players = samplePlayers(5)
        Column(Modifier.background(Scan7Theme.colors.ground).padding(Scan7Spacing.xl)) {
            DialogPanel {
                Flip7BonusContent(stringResource(R.string.flip7_choice_title, players[0].name), players[0], players.drop(1), players[2].id, {}, {})
            }
        }
    }
}
