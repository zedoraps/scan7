package net.moesli.scan7.ui.round

import net.moesli.scan7.ui.components.BetaTag
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.moesli.scan7.R
import net.moesli.scan7.ui.components.ArrangeIcon
import net.moesli.scan7.ui.components.LeaveIcon
import net.moesli.scan7.ui.components.PhoneIcon
import net.moesli.scan7.ui.components.ShareIcon
import net.moesli.scan7.ui.components.ScreenHeader
import net.moesli.scan7.ui.components.centeredMaxWidth
import net.moesli.scan7.ui.components.headerInsets
import net.moesli.scan7.ui.components.HomeIcon
import net.moesli.scan7.ui.components.PlayersIcon
import net.moesli.scan7.ui.components.ScoreboardIcon
import net.moesli.scan7.ui.components.SectionLabel
import net.moesli.scan7.ui.components.SegmentedChoice
import net.moesli.scan7.ui.components.WarningIcon
import net.moesli.scan7.ui.components.scan7Clickable
import net.moesli.scan7.ui.newgame.TargetButtons
import net.moesli.scan7.ui.newgame.targetAdjustable
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.text.uiText
import net.moesli.scan7.ui.nav.EntryMode
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/**
 * What the round menu's settings show: the game's [target] (`null` = not changeable, the game is
 * over), the [entry] mode (Scan | Type; `null` = not offered: a game without a
 * detector is always typed in) and [autoNext] ("Start next round automatically", app-wide;
 * `null` = not offered: a guest never starts rounds).
 */
@Immutable
data class RoundMenuSettings(
    val target: Int?,
    val entry: EntryMode?,
    /** With a Vengeance: the Brutal mode rules this game plays (set on New game), `null` = none. */
    val brutal: UiText? = null,
    val autoNext: Boolean? = null,
)

/**
 * Round menu (⋮ on the round screen): a page of its own ([net.moesli.scan7.ui.nav.Route.RoundMenu],
 * it replaced a tall bottom sheet that jumped). Header with ← and [title] ("Round 3"), then the
 * menu content scrolling normally, its end clear of the navigation bar. Back = ← / system back.
 */
@Composable
fun RoundMenuScreen(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Scan7Theme.colors.ground)
            .centeredMaxWidth()
            .padding(horizontal = Scan7Spacing.screenMargin),
    ) {
        ScreenHeader(title = title, onBack = onBack, modifier = Modifier.headerInsets())
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(top = Scan7Spacing.s, bottom = Scan7Spacing.xl),
        ) {
            content()
        }
    }
}

/**
 * Round menu content, an M3 list in two groups. Actions, most used first (`ListItem` rows,
 * leading icons, ≥ 56 dp touch rows with the Scan7 press dim): Scoreboard, Rearrange seats /
 * order, Players, Share (host) / Who do you scan (guest), Home, Save players / Leave game (joined
 * game), a divider and End game (warning style; [onEndGame] opens the confirmation, `null` once
 * the game is over). Then "SETTINGS": Brutal summary, Target points (− value +, steps of 10 like
 * New game), an M3 `SingleChoiceSegmentedButtonRow` for Entry (Scan | Type) and the "Start next
 * round automatically" switch. Settings change in place; [RoundMenuScreen] scrolls it.
 */
@Composable
fun RoundMenuContent(
    settings: RoundMenuSettings,
    onScoreboard: () -> Unit,
    /** `null` hides it (multiplayer guest: only the host arranges). */
    onArrange: (() -> Unit)?,
    onHome: () -> Unit,
    onEndGame: (() -> Unit)?,
    onTarget: (Int) -> Unit,
    onEntry: (EntryMode) -> Unit,
    /** "Players": add / remove players mid-game; `null` hides it (game over). */
    onPlayers: (() -> Unit)? = null,
    /** Multiplayer host: "Share this game" (share sheet); `null` hides it. */
    onShare: (() -> Unit)? = null,
    /** Multiplayer guest: "Who do you scan?" and "Leave game"; `null` hides them. */
    onWhoScan: (() -> Unit)? = null,
    onLeave: (() -> Unit)? = null,
    /** A joined game: "Save players to my list" (the players this phone doesn't have yet); `null` hides it. */
    onSavePlayers: (() -> Unit)? = null,
    /** "Start next round automatically" switched (shown when [RoundMenuSettings.autoNext] is set). */
    onAutoNext: (Boolean) -> Unit = {},
) {
    val colors = Scan7Theme.colors
    Column {
        MenuRow(stringResource(R.string.scoreboard_title), onScoreboard) { ScoreboardIcon(colors.text) }
        if (onArrange != null) MenuRow(stringResource(R.string.action_rearrange), onArrange) { ArrangeIcon(colors.text) }
        if (onPlayers != null) MenuRow(stringResource(R.string.menu_players), onPlayers) { PlayersIcon(colors.text) }
        if (onShare != null) MenuRow(stringResource(R.string.share_action), onShare, trailing = { BetaTag() }) { ShareIcon(colors.text) }
        if (onWhoScan != null) MenuRow(stringResource(R.string.menu_who_scan), onWhoScan) { PhoneIcon(colors.text, size = 20.dp) }
        MenuRow(stringResource(R.string.action_home), onHome) { HomeIcon(colors.text) }
        if (onSavePlayers != null) MenuRow(stringResource(R.string.save_players_action), onSavePlayers) { PlayersIcon(colors.text) }
        if (onLeave != null) MenuRow(stringResource(R.string.menu_leave), onLeave) { LeaveIcon(colors.text) }
        if (onEndGame != null) {
            HorizontalDivider(color = colors.line, modifier = Modifier.padding(horizontal = Scan7Spacing.l, vertical = Scan7Spacing.xs))
            MenuRow(stringResource(R.string.action_end_game), onEndGame, ink = colors.warning) { WarningIcon(colors.warning, size = 20.dp) }
        }

        SectionLabel(
            stringResource(R.string.menu_settings),
            Modifier
                .padding(start = Scan7Spacing.l, top = Scan7Spacing.l, bottom = Scan7Spacing.xs)
                .semantics { heading() },
        )
        // Chosen on New game, fixed for the game: shown, not changeable.
        settings.brutal?.let { brutal ->
            Text(
                brutal.resolve(),
                color = colors.textMuted,
                style = Scan7Type.text13,
                modifier = Modifier.padding(horizontal = Scan7Spacing.l, vertical = Scan7Spacing.xs),
            )
        }
        settings.target?.let { target ->
            val description = stringResource(R.string.menu_target_description)
            // A FlowRow, not a ListItem: at large font scales the − value + buttons move below the
            // title instead of squeezing it ("Zielpunkt / e").
            FlowRow(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = Scan7Spacing.l, vertical = Scan7Spacing.s)
                    .targetAdjustable(target, description, onTarget),
            ) {
                Text(
                    stringResource(R.string.menu_target),
                    color = Scan7Theme.colors.text,
                    style = Scan7Type.text15,
                    softWrap = false,
                    modifier = Modifier.padding(end = Scan7Spacing.m),
                )
                TargetButtons(target, onTarget)
            }
        }
        if (settings.entry != null) {
            SettingToggle(
                title = stringResource(R.string.menu_entry),
                options = EntryMode.entries,
                selected = settings.entry,
                label = { it.segmentLabel() },
                spoken = { it.spokenLabel() },
                onSelect = onEntry,
            )
        }
        settings.autoNext?.let { on ->
            SettingSwitch(stringResource(R.string.menu_auto_next), on, onAutoNext)
        }
    }
}

/** A setting as an M3 list row with a restyled M3 [Switch]; the whole row toggles (switch semantics). */
@Composable
private fun SettingSwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = Scan7Theme.colors
    ListItem(
        headlineContent = { Text(title, style = Scan7Type.text15) },
        trailingContent = {
            Switch(
                checked = checked,
                // The row is the toggleable and carries the semantics.
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = colors.onAccent,
                    checkedTrackColor = colors.accent,
                    checkedBorderColor = colors.accent,
                    uncheckedThumbColor = colors.textMuted,
                    uncheckedTrackColor = colors.lineSubtle,
                    uncheckedBorderColor = colors.line,
                ),
                modifier = Modifier.clearAndSetSemantics {},
            )
        },
        colors = menuItemColors(),
        modifier = Modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(Scan7Radii.iconButton))
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    )
}

/** One tappable list row. */
@Composable
private fun MenuRow(
    title: String,
    onClick: () -> Unit,
    ink: Color = Scan7Theme.colors.text,
    trailing: (@Composable () -> Unit)? = null,
    icon: @Composable () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title, style = Scan7Type.text15, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingContent = icon,
        trailingContent = trailing,
        colors = menuItemColors(ink),
        modifier = Modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(Scan7Radii.iconButton))
            .scan7Clickable(onClick),
    )
}

@Composable
private fun menuItemColors(ink: Color = Scan7Theme.colors.text) = ListItemDefaults.colors(
    containerColor = Color.Transparent,
    headlineColor = ink,
    supportingColor = Scan7Theme.colors.textMuted,
)

/**
 * A setting as a [title] line and M3 segmented buttons below it (radio semantics for TalkBack;
 * [spoken] overrides the segment's spoken label), restyled: selected = cyan with `onAccent` text,
 * unselected = `line` outline with text colour.
 */
@Composable
private fun <T> SettingToggle(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> UiText,
    onSelect: (T) -> Unit,
    spoken: ((T) -> UiText)? = null,
) {
    val colors = Scan7Theme.colors
    Text(
        title,
        color = colors.text,
        style = Scan7Type.text15,
        maxLines = 1,
        modifier = Modifier.padding(start = Scan7Spacing.l, end = Scan7Spacing.l, top = Scan7Spacing.s, bottom = Scan7Spacing.xs),
    )
    SegmentedChoice(
        options = options,
        selected = selected,
        label = label,
        onSelect = onSelect,
        spoken = spoken,
        modifier = Modifier.padding(start = Scan7Spacing.l, end = Scan7Spacing.l, bottom = Scan7Spacing.s),
    )
}

/** Segment label: "Scan" / "Type". */
internal fun EntryMode.segmentLabel(): UiText = when (this) {
    EntryMode.SCAN -> uiText(R.string.entry_scan)
    EntryMode.TYPE -> uiText(R.string.entry_type)
}

/** TalkBack: "Enter results by scanning" / "… by typing". */
internal fun EntryMode.spokenLabel(): UiText = when (this) {
    EntryMode.SCAN -> uiText(R.string.entry_scan_spoken)
    EntryMode.TYPE -> uiText(R.string.entry_type_spoken)
}

@Preview(widthDp = 390, heightDp = 800)
@Composable
private fun RoundMenuPreview() {
    Scan7Theme {
        var settings by remember { mutableStateOf(RoundMenuSettings(200, EntryMode.SCAN, autoNext = true)) }
        RoundMenuScreen(title = "Round 3", onBack = {}) {
            RoundMenuContent(
                settings = settings,
                onScoreboard = {},
                onArrange = {},
                onHome = {},
                onEndGame = {},
                onTarget = { settings = settings.copy(target = it) },
                onEntry = { settings = settings.copy(entry = it) },
                onPlayers = {},
                onShare = {},
                onAutoNext = { settings = settings.copy(autoNext = it) },
            )
        }
    }
}
