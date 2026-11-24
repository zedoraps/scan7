package net.moesli.scan7.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.moesli.scan7.R
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/**
 * Clickable with the theme's indication (the Scan7 press dim, see `Scan7Theme`) and the button
 * role by default. Clip to the shape before calling it.
 */
internal fun Modifier.scan7Clickable(
    onClick: () -> Unit,
    enabled: Boolean = true,
    role: Role? = Role.Button,
    onClickLabel: String? = null,
): Modifier = clickable(enabled = enabled, onClickLabel = onClickLabel, role = role, onClick = onClick)

/** "Close round" label in the 88 dp secondary button (DisplayFont 600 12, line height 1.3). */
private val SmallButtonStyle = Scan7Type.button.copy(fontSize = 12.sp, lineHeight = 15.6.sp)

/**
 * Primary button: cyan fill, `onAccent` label in DisplayFont 600. Default is the 64 dp bottom
 * button (radius 16); the header "Done" uses height 48, radius 12, 15 sp.
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = Scan7Spacing.bottomButtonsHeight,
    cornerRadius: Dp = Scan7Radii.button,
    textStyle: TextStyle = Scan7Type.button,
    color: Color = Scan7Theme.colors.accent,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = height)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(shape)
            .background(color)
            .scan7Clickable(onClick, enabled)
            .padding(horizontal = Scan7Spacing.xl),
    ) {
        ButtonLabel(text, textStyle.copy(color = Scan7Theme.colors.onAccent))
    }
}

/** Secondary button: transparent with a 1.5 dp `line` border, text color label (DisplayFont 600). */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = Scan7Spacing.bottomButtonsHeight,
    cornerRadius: Dp = Scan7Radii.button,
    textStyle: TextStyle = Scan7Type.button,
    contentDescription: String? = null,
    /** Shown after the label, e.g. the BETA tag on Home's "Join a game". */
    trailing: (@Composable () -> Unit)? = null,
    /** Icon before the label, e.g. the player sheet's small Scan. */
    leading: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = height)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(shape)
            .border(1.5.dp, Scan7Theme.colors.line, shape)
            .scan7Clickable(onClick, enabled)
            .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier)
            .padding(horizontal = Scan7Spacing.m),
    ) {
        if (trailing == null && leading == null) {
            ButtonLabel(text, textStyle.copy(color = Scan7Theme.colors.text))
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                leading?.invoke()
                Box(Modifier.weight(1f, fill = false)) { ButtonLabel(text, textStyle.copy(color = Scan7Theme.colors.text)) }
                trailing?.invoke()
            }
        }
    }
}

/**
 * Warning (destructive) button, e.g. "Delete" in a confirm dialog: transparent with a 1.5 dp
 * outline, a warning triangle and the label, all in `Scan7Theme.colors.warning` (the text colour).
 * Deliberately neither cyan (primary / safe) nor bust magenta (bust only), and red-free.
 */
@Composable
fun WarningButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = Scan7Spacing.bottomButtonsHeight,
    cornerRadius: Dp = Scan7Radii.button,
    textStyle: TextStyle = Scan7Type.button,
) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(cornerRadius)
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .heightIn(min = height)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(shape)
            .border(1.5.dp, colors.warning, shape)
            .scan7Clickable(onClick, enabled)
            .padding(horizontal = Scan7Spacing.m),
    ) {
        WarningIcon(colors.warning, size = 18.dp)
        Text(text, color = colors.warning, style = textStyle, textAlign = TextAlign.Center, maxLines = 1)
    }
}

/**
 * Button label: as many lines as [text] has ("Close\nround"), shrinking to fit instead of
 * breaking a word ("Clo / se") at a large font scale or in a narrow button.
 */
@Composable
private fun ButtonLabel(text: String, style: TextStyle) {
    // The floor is in dp, not sp: an 8 sp floor doubles at font scale 2 and "Runde / beenden" got cut.
    val minSize = with(LocalDensity.current) { MIN_LABEL_TEXT.toSp() }
    BasicText(
        text,
        style = style.copy(textAlign = TextAlign.Center),
        maxLines = text.count { it == '\n' } + 1,
        // Only the explicit line breaks: a wrapped word ("Enter / manually") would be cut by maxLines
        // instead of shrinking.
        softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = minSize, maxFontSize = if (style.fontSize.value > minSize.value) style.fontSize else minSize),
    )
}

private val MIN_LABEL_TEXT = 8.dp

/** Square icon button on `surface` (48 dp, radius 12), e.g. Arrange and Menu in the header. */
@Composable
fun IconButton(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = Scan7Spacing.minTouch,
    enabled: Boolean = true,
    icon: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(Scan7Radii.iconButton)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(shape)
            .background(Scan7Theme.colors.surface)
            .scan7Clickable(onClick, enabled)
            .semantics { this.contentDescription = contentDescription },
    ) {
        icon()
    }
}

/**
 * Entry mode Type (round menu "Entry"): the scan buttons open the manual entry, so they show the
 * keypad / "Enter next" instead of the scan icon / "Scan next". Provided by the round screen.
 */
val LocalTypeEntry = compositionLocalOf { false }

/** `false` in a game without bust (Skyjo): no Bust buttons (in-card, list row, player sheet). Provided by the round screen. */
val LocalBustAllowed = compositionLocalOf { true }

/**
 * In-card / in-row Scan + Bust pair: two equal columns, 6 dp apart. Scan is cyan with the scan
 * icon (keypad in Type mode, [LocalTypeEntry]), Bust is a magenta outline with the word "BUST".
 * Labelled "Scan Mia" ("Enter cards for Mia") / "Mark Mia as bust". Without bust ([LocalBustAllowed])
 * Scan takes the full width.
 */
@Composable
fun ScanBustActions(
    playerName: String,
    onScan: () -> Unit,
    onBust: () -> Unit,
    height: Dp,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(cornerRadius)
    val type = LocalTypeEntry.current
    val scanLabel = stringResource(if (type) R.string.action_enter_player else R.string.action_scan_player, playerName)
    val bustLabel = stringResource(R.string.action_bust_player, playerName)
    // Touch areas reach 48 dp where the card allows: half the gap sideways (the two never overlap),
    // up to 48 dp tall (cut at the card edge by its clip). The press dim stays on the visible button.
    val gap = Scan7Spacing.xs
    val slackX = gap / 2
    val slackY = touchSlack(height)
    val scanSource = remember { MutableInteractionSource() }
    val bustSource = remember { MutableInteractionSource() }
    Row(horizontalArrangement = Arrangement.spacedBy(gap), modifier = modifier.fillMaxWidth()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .height(height)
                .expandedTouchArea(slackX, slackY)
                .clickable(scanSource, indication = null, role = Role.Button, onClick = onScan)
                .semantics { contentDescription = scanLabel }
                .padding(horizontal = slackX, vertical = slackY)
                .clip(shape)
                .background(colors.accent)
                .indication(scanSource, PressDim),
        ) {
            if (type) KeypadIcon(colors.onAccent) else ScanIcon(colors.onAccent)
        }
        if (!LocalBustAllowed.current) return@Row
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .height(height)
                .expandedTouchArea(slackX, slackY)
                .clickable(bustSource, indication = null, role = Role.Button, onClick = onBust)
                .clearAndSetSemantics {
                    contentDescription = bustLabel
                    role = Role.Button
                }
                .padding(horizontal = slackX, vertical = slackY)
                .clip(shape)
                .border(1.5.dp, colors.bust, shape)
                .indication(bustSource, PressDim),
        ) {
            Text(stringResource(R.string.label_bust), color = colors.bust, style = Scan7Type.tag10, maxLines = 1)
        }
    }
}

/** Primary "SCAN NEXT · Ben ▢" button: caps label + name on the left, the player's avatar on a dark disc right. */
@Composable
fun ScanNextButton(
    next: PlayerUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.button)
    val type = LocalTypeEntry.current
    val label = stringResource(if (type) R.string.action_enter_next_player else R.string.action_scan_next_player, next.name)
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .heightIn(min = Scan7Spacing.bottomButtonsHeight)
            .clip(shape)
            .background(colors.accent)
            .scan7Clickable(onClick)
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
            }
            .padding(start = 20.dp, end = Scan7Spacing.l),
    ) {
        // Weighted so a long name ellipsizes before the token instead of running under it.
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(end = Scan7Spacing.s),
        ) {
            // Large font scales: both lines shrink (dp floors) before anything is cut; only a
            // genuinely long name still ellipsizes.
            FitText(stringResource(if (type) R.string.label_enter_next else R.string.label_scan_next), Scan7Type.capsButton, color = colors.onAccent, minSize = MIN_LABEL_TEXT)
            FitText(next.name, Scan7Type.buttonName, color = colors.onAccent, minSize = 13.dp)
        }
        AvatarBadge(next)
    }
}

/**
 * The next player's avatar on a ground-coloured disc, so any player colour (orange, green …)
 * stands on dark instead of clashing with the cyan button. No ring: a player-colour ring would
 * put the clashing colour right back against the cyan, a white one adds a third tone.
 */
@Composable
private fun AvatarBadge(next: PlayerUi) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(ScanNextBadgeSize)
            .background(Scan7Theme.colors.ground, CircleShape),
    ) {
        PlayerAvatar(next.avatar, avatarSizeForHeight(38.dp))
    }
}

/** Scan next avatar badge diameter (fits the 64 dp button with 6 dp to spare top and bottom). */
private val ScanNextBadgeSize = 52.dp

/**
 * Bottom buttons of the round screen (64 high, 8 apart). While someone is open ([next] != null):
 * secondary "Close round" (88 wide) + primary "Scan next". When everyone is done: one full-width
 * primary "Close round".
 */
@Composable
fun BottomButtons(
    next: PlayerUi?,
    onCloseRound: () -> Unit,
    onScanNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = modifier.fillMaxWidth()) {
        if (next != null) {
            SecondaryButton(
                text = stringResource(R.string.action_close_round_two_lines),
                onClick = onCloseRound,
                textStyle = SmallButtonStyle,
                contentDescription = stringResource(R.string.action_close_round),
                modifier = Modifier.width(88.dp),
            )
            ScanNextButton(next, onScanNext, Modifier.weight(1f))
        } else {
            PrimaryButton(stringResource(R.string.action_close_round), onCloseRound, Modifier.fillMaxWidth())
        }
    }
}

/** Round screen layout. */
enum class RoundView { Table, List }

/**
 * View toggle pill (Table | List): `surface` pill (radius 14, 4 dp padding/gap), 56×40 segments
 * (radius 10); the active one is cyan with a dark icon, the inactive one shows a muted icon.
 */
@Composable
fun ViewToggle(
    selected: RoundView,
    onSelect: (RoundView) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Scan7Theme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs),
        modifier = modifier
            .background(colors.surface, RoundedCornerShape(Scan7Radii.toggleOuter))
            .padding(Scan7Spacing.xxs)
            .selectableGroup(),
    ) {
        RoundView.entries.forEach { view ->
            val active = view == selected
            val ink = if (active) colors.onAccent else colors.textMuted
            val description = stringResource(if (view == RoundView.Table) R.string.view_table else R.string.view_list)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(56.dp, 40.dp)
                    .clip(RoundedCornerShape(Scan7Radii.toggleInner))
                    .background(if (active) colors.accent else colors.surface)
                    .selectable(
                        selected = active,
                        interactionSource = null,
                        indication = PressDim,
                        role = Role.Tab,
                        onClick = { onSelect(view) },
                    )
                    .semantics { contentDescription = description },
            ) {
                when (view) {
                    RoundView.Table -> TableIcon(ink)
                    RoundView.List -> ListIcon(ink)
                }
            }
        }
    }
}

private const val DISABLED_ALPHA = 0.4f

@Preview(widthDp = 390)
@PreviewFontScale
@Composable
private fun ButtonsPreview() {
    Scan7Theme {
        var view by remember { mutableStateOf(RoundView.Table) }
        Column(
            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.l),
            modifier = Modifier
                .background(Scan7Theme.colors.ground)
                .padding(Scan7Spacing.screenMargin),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                ViewToggle(view, { view = it })
                IconButton({}, "Arrange seats") { ArrangeIcon(Scan7Theme.colors.text) }
                IconButton({}, "Menu") { MenuIcon(Scan7Theme.colors.text) }
                PrimaryButton("Done", {}, height = 48.dp, cornerRadius = Scan7Radii.iconButton, textStyle = Scan7Type.button.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
            }
            ScanBustActions("Mia", {}, {}, height = 36.dp, cornerRadius = Scan7Radii.actionCard, modifier = Modifier.width(96.dp))
            BottomButtons(next = SamplePlayers[2], onCloseRound = {}, onScanNext = {})
            BottomButtons(next = null, onCloseRound = {}, onScanNext = {})
        }
    }
}
