package net.moesli.scan7.ui.scan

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
 * Brutal mode, saving a Flip 7 ([net.moesli.scan7.game.BrutalOptions.stealBonus]): "+15 for me"
 * (first, cyan outline: the default) or "−15 for …" one of the [others] of the round (avatar +
 * name). [current] marks the stored choice when editing (player id, `null` = +15 for me). A tap
 * saves ([onPick] with the target's id, `null` for me); Cancel / Back / the scrim return to the
 * review without saving.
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
        ChoiceRow(player, stringResource(R.string.flip7_choice_me), mine = true, selected = current == null) { onPick(null) }
        others.forEach { p ->
            ChoiceRow(p, stringResource(R.string.flip7_choice_other, p.name), mine = false, selected = current == p.id) { onPick(p.id) }
        }
    }
    SecondaryButton(
        stringResource(R.string.action_cancel),
        onCancel,
        Modifier.fillMaxWidth(),
        height = 56.dp,
        textStyle = Scan7Type.button.copy(fontSize = 14.sp),
    )
}

@Composable
private fun ChoiceRow(player: PlayerUi, label: String, mine: Boolean, selected: Boolean, onClick: () -> Unit) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.tagRow)
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(if (mine) colors.accentTint else colors.ground, shape)
            .border(1.5.dp, if (mine || selected) colors.accent else colors.line, shape)
            .scan7Clickable(onClick)
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                this.selected = selected
            }
            .padding(horizontal = Scan7Spacing.m),
    ) {
        PlayerAvatar(player.avatar, RowAvatar)
        Text(
            label,
            color = if (mine) colors.accentText else colors.text,
            style = Scan7Type.text14,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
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
