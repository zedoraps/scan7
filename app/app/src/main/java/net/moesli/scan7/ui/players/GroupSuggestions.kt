package net.moesli.scan7.ui.players

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.moesli.scan7.R
import net.moesli.scan7.game.Player
import net.moesli.scan7.ui.components.CheckIcon
import net.moesli.scan7.ui.components.PlayerAvatar
import net.moesli.scan7.ui.components.avatarSizeForHeight
import net.moesli.scan7.ui.components.scan7Clickable
import net.moesli.scan7.ui.round.ToastPanel
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/**
 * New game's suggested groups: the [offered] ones ([offeredGroups]), a tap on one ([tapGroup]), and
 * the Undo of the last one ([undo], `null` = nothing to undo).
 */
class PickerGroups(
    val offered: List<PlayerGroup>,
    val undo: GroupUndo?,
    val onTap: (PlayerGroup) -> Unit,
    val onUndo: () -> Unit,
) {
    companion object {
        val None = PickerGroups(emptyList(), null, {}, {})
    }
}

/**
 * SUGGESTED GROUPS: one row of cards that scrolls sideways, the first thing in the picker's list (so
 * it scrolls away with it and never takes the list's room). The picked group ([selected]) has an
 * accent border and a check; a second tap on it goes back while there is something to undo. Short
 * windows and large text get one-line cards and lose the heading ([groupsLayout]).
 */
@Composable
fun GroupSuggestions(groups: PickerGroups, players: Map<Long, Player>, selected: List<Long>, modifier: Modifier = Modifier) {
    val picked = selected.toSet()
    val density = LocalDensity.current
    val height = with(density) { LocalWindowInfo.current.containerSize.height.toDp().value }
    val layout = groupsLayout(height, density.fontScale)
    Column(modifier.padding(bottom = Scan7Spacing.s)) {
        if (layout.heading) SectionHeading(stringResource(R.string.picker_groups))
        // At most three cards, as tall as the tallest (a lazy row can't do that).
        Row(
            horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = Scan7Spacing.xxs)
                .horizontalScroll(rememberScrollState())
                .height(IntrinsicSize.Max),
        ) {
            groups.offered.forEach { g ->
                val members = g.ids.mapNotNull { players[it] }
                if (members.size == g.ids.size) {
                    key(g.key) {
                        val isPicked = g.key == picked
                        val undoable = isPicked && groups.undo?.isLive(selected) == true
                        // Ticked by hand: nothing to pick and nothing to go back to.
                        GroupCard(members, g.games, isPicked, undoable, layout.oneLine, onClick = if (isPicked && !undoable) null else ({ groups.onTap(g) }))
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupCard(members: List<Player>, games: Int, picked: Boolean, undoable: Boolean, oneLine: Boolean, onClick: (() -> Unit)?) {
    val colors = Scan7Theme.colors
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(Scan7Radii.card)
    val names = members.map { it.name }
    val description = pluralStringResource(R.plurals.group_description, games, games, UiText.Names(names).resolve())
    val action = stringResource(if (undoable) R.string.group_undo_action else R.string.group_pick_action)
    val click: (() -> Unit)? = onClick?.let {
        {
            haptics.performHapticFeedback(if (undoable) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
            it()
        }
    }
    // Grows with the text, up to what still shows part of the next card at 360 dp.
    val scale = LocalDensity.current.fontScale.coerceIn(1f, GROUP_CARD_MAX_SCALE)
    val card = Modifier
        .fillMaxHeight()
        .heightIn(min = Scan7Spacing.minTouch)
        .clip(shape)
        .background(colors.surface)
        .border(1.5.dp, if (picked) colors.accent else colors.line, shape)
        .then(if (click != null) Modifier.scan7Clickable(click) else Modifier)
        // One stop for TalkBack: "Philip, Anna and Ben, 6 games as this group", double-tap to pick these players.
        .clearAndSetSemantics {
            contentDescription = description
            role = Role.Button
            selected = picked
            if (click != null) {
                onClick(label = action) {
                    click()
                    true
                }
            }
        }
    val gamesText = pluralStringResource(R.plurals.group_games, games, games)
    if (oneLine) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            modifier = card.padding(horizontal = Scan7Spacing.s, vertical = Scan7Spacing.xxs),
        ) {
            // First, so it shows even while the card's end is scrolled out of view.
            if (picked) CheckIcon(colors.accent)
            GroupAvatars(members)
            Text(gamesText, color = colors.text, style = Scan7Type.text12, maxLines = 1)
        }
        return
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs),
        modifier = card.widthIn(min = GroupCardMin, max = GroupCardMax * scale).padding(Scan7Spacing.s),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            GroupAvatars(members)
            if (picked) CheckIcon(colors.accent)
        }
        Text(groupNames(names).resolve(), color = colors.text, style = Scan7Type.text13, maxLines = 2, overflow = TextOverflow.Ellipsis)
        // The line above takes what the tallest card has left.
        Spacer(Modifier.weight(1f))
        val count = pluralStringResource(R.plurals.group_players, members.size, members.size)
        Text("$count · $gamesText", color = colors.textMuted, style = Scan7Type.text12, maxLines = 2)
    }
}

/** The members' avatars, overlapping, at most [GROUP_AVATARS_MAX]. */
@Composable
private fun GroupAvatars(members: List<Player>) {
    Row(horizontalArrangement = Arrangement.spacedBy(-GroupAvatarOverlap)) {
        members.take(GROUP_AVATARS_MAX).forEach { PlayerAvatar(it.avatar, avatarSizeForHeight(GroupAvatarCard)) }
    }
}

private const val GROUP_AVATARS_MAX = 6
private const val GROUP_CARD_MAX_SCALE = 1.4f
private val GroupAvatarCard = 22.dp
private val GroupAvatarOverlap = 9.dp
private val GroupCardMin = 128.dp
private val GroupCardMax = 164.dp

/**
 * "Picked Philip, Gus +6 · UNDO" after a tap on a group: a Material 3 snackbar (the Bust toast's
 * [ToastPanel] look), so the timing and the TalkBack announcement are the platform's. It goes as soon
 * as someone is ticked by hand (then there is no [GroupUndo] any more) or, with [visible] off, while
 * typing. Once per tap, also across a rotation.
 */
@Composable
fun GroupUndoSnackbar(groups: PickerGroups, players: Map<Long, Player>, visible: Boolean, modifier: Modifier = Modifier) {
    val host = remember { SnackbarHostState() }
    val undo by rememberUpdatedState(groups.onUndo)
    var shownFor by rememberSaveable { mutableStateOf("") }
    val current = groups.undo
    val names = groupNames(current?.group.orEmpty().mapNotNull { players[it]?.name })
    val message = stringResource(R.string.group_picked, names.resolve())
    val label = stringResource(R.string.action_undo)
    LaunchedEffect(current, visible) {
        val id = current?.toString().orEmpty()
        if (current == null) shownFor = ""
        if (current == null || !visible || shownFor == id) return@LaunchedEffect
        shownFor = id
        // Short = 4 s, stretched by the host to the user's accessibility timeout.
        if (host.showSnackbar(message, label, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) undo()
    }
    SnackbarHost(host, modifier) { data ->
        ToastPanel(
            data.visuals.message,
            data.visuals.actionLabel,
            stringResource(R.string.group_undo_description),
            onAction = data::performAction,
            modifier = Modifier.padding(bottom = Scan7Spacing.s),
        )
    }
}

@Preview(widthDp = 390)
@Composable
private fun GroupSuggestionsPreview() {
    Scan7Theme {
        val groups = listOf(PlayerGroup(listOf(1, 2, 3, 4, 5), 6), PlayerGroup(listOf(2, 3, 6), 4), PlayerGroup(listOf(1, 4), 2))
        GroupSuggestions(
            PickerGroups(groups, null, {}, {}),
            SampleStoredPlayers.associateBy { it.id },
            listOf(2, 3, 6),
            Modifier.background(Scan7Theme.colors.ground).padding(Scan7Spacing.screenMargin),
        )
    }
}
