package net.moesli.scan7.ui.scan

import net.moesli.scan7.ui.text.formatPoints
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.moesli.scan7.R
import net.moesli.scan7.skyjo.SKYJO_SLOTS
import net.moesli.scan7.skyjo.SkyjoCard
import net.moesli.scan7.skyjo.SkyjoRules
import net.moesli.scan7.skyjo.skyjoSum
import net.moesli.scan7.ui.components.PlayerUi
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.Scan7Dialog
import net.moesli.scan7.ui.components.SecondaryButton
import net.moesli.scan7.ui.components.TextLinkButton
import net.moesli.scan7.ui.components.cappedScale
import net.moesli.scan7.ui.components.samplePlayers
import net.moesli.scan7.ui.components.scan7Clickable
import net.moesli.scan7.ui.sheet.DeltaField
import net.moesli.scan7.ui.sheet.SignToggle
import net.moesli.scan7.ui.sheet.filterDeltaInput
import net.moesli.scan7.ui.sheet.flipSign
import net.moesli.scan7.ui.sheet.parseDelta
import net.moesli.scan7.ui.theme.ScoreNumberStyle
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type
import net.moesli.scan7.ui.theme.DisplayFont

/** Value pad: −2 … 12 in rows of five. */
private const val PAD_COLUMNS = 5

/** Saves the entered cards across rotation / process death as card labels. */
private val CardsSaver = listSaver<List<SkyjoCard>, String>(
    save = { cards -> cards.map { it.label } },
    restore = { labels -> labels.mapNotNull { SkyjoCard.fromLabel(it) } },
)

/**
 * Skyjo entry: the player taps each card of their grid on the value pad, once
 * per card (three 0s = three taps on 0), in any order; a key shows how often its value is in.
 * The entered cards show as chips sorted by value (tap one to remove it); at [SKYJO_SLOTS] cards
 * the pad is disabled. Cleared columns are simply not entered. The sum updates live; Save stores
 * the cards ([onSave]). "Total only" types the round's points without cards ([onSaveTotal]).
 * [onScan] (a fresh entry that can be scanned) shows Scan right of Save.
 */
@Composable
internal fun SkyjoEntryStep(
    player: PlayerUi,
    start: List<SkyjoCard>,
    onSave: (List<SkyjoCard>) -> Unit,
    onSaveTotal: (Int) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    onScan: (() -> Unit)? = null,
) {
    val colors = Scan7Theme.colors
    var cards by rememberSaveable(start, stateSaver = CardsSaver) { mutableStateOf(start) }
    var typingTotal by rememberSaveable { mutableStateOf(false) }
    val sum = cards.skyjoSum
    val full = cards.size >= SKYJO_SLOTS

    BoxWithConstraints(modifier.pane(stringResource(R.string.manual_cards_for), player.name).fillMaxSize().background(colors.ground), contentAlignment = Alignment.TopCenter) {
        // Short screens: lower keys, so the chips, the pad and Save fit without scrolling.
        val compact = maxHeight < 760.dp
        // Short screen + large font: no hint under the pad (the "12 of 12 cards" line says when it is
        // full), so a row of the entered cards stays visible.
        val showHint = !compact || LocalDensity.current.fontScale <= ENTRY_LABEL_MAX_SCALE
        val padHeight = if (compact) Scan7Spacing.minTouch else 56.dp
        Column(modifier = Modifier.fillMaxHeight().widthIn(max = Scan7Spacing.maxContentWidth).fillMaxWidth()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = Scan7Spacing.screenMargin, vertical = Scan7Spacing.s)
                    .heightIn(min = Scan7Spacing.headerHeight),
            ) {
                PlayerHeading(player, stringResource(R.string.manual_cards_for), Modifier.weight(1f))
                SecondaryButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = onCancel,
                    height = Scan7Spacing.minTouch,
                    cornerRadius = Scan7Radii.iconButton,
                    textStyle = Scan7Type.button.copy(fontSize = 13.sp).cappedScale(ENTRY_LABEL_MAX_SCALE),
                )
            }
            // Chips at the top, the pad anchored above the panel (like the Flip 7 entry): new chip
            // lines grow into the space between them, so the keys never move under the finger.
            Column(
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Scan7Spacing.screenMargin, vertical = Scan7Spacing.s),
            ) {
                Label(stringResource(R.string.skyjo_your_cards))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
                    verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
                    modifier = Modifier.fillMaxWidth().heightIn(min = ChipHeight),
                ) {
                    if (cards.isEmpty()) {
                        Text(
                            stringResource(R.string.skyjo_empty),
                            color = colors.textMuted,
                            style = Scan7Type.text13,
                            modifier = Modifier.align(Alignment.CenterVertically),
                        )
                    }
                    cards.sortedBy { it.value }.forEach { card ->
                        ValueChip(card, onRemove = { cards = cards.withoutOne(card) })
                    }
                }
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Scan7Spacing.screenMargin, vertical = Scan7Spacing.s),
            ) {
                Label(stringResource(R.string.skyjo_add))
                ValuePad(cards, height = padHeight, enabled = !full) { cards = cards + it }
                if (showHint) Text(
                    stringResource(if (full) R.string.skyjo_full else R.string.skyjo_hint, SKYJO_SLOTS),
                    color = if (full) colors.accent else colors.textMuted,
                    style = Scan7Type.text12.cappedScale(1.4f),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            val shape = RoundedCornerShape(topStart = Scan7Radii.cardLarge, topEnd = Scan7Radii.cardLarge)
            Column(
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(colors.surface)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(start = Scan7Spacing.screenMargin, end = Scan7Spacing.screenMargin, top = Scan7Spacing.l, bottom = Scan7Spacing.xl),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            pluralStringResource(R.plurals.skyjo_cards_count, cards.size, cards.size, SKYJO_SLOTS),
                            color = colors.textMuted,
                            style = Scan7Type.text13,
                        )
                        TextLinkButton(stringResource(R.string.skyjo_total_only), { typingTotal = true })
                    }
                    val pointsDescription = pluralStringResource(R.plurals.points, sum, formatPoints(sum))
                    Text(
                        formatPoints(sum),
                        color = colors.accent,
                        style = ScoreNumberStyle.copy(fontSize = 40.sp, lineHeight = 44.sp),
                        maxLines = 1,
                        modifier = Modifier.semantics {
                            contentDescription = pointsDescription
                            liveRegion = LiveRegionMode.Polite
                        },
                    )
                }
                SaveRow(onScan) {
                    ConfirmButton(stringResource(R.string.action_save), { onSave(cards) }, Modifier.weight(1f), enabled = cards.isNotEmpty())
                }
            }
        }
    }
    if (typingTotal) {
        TotalDialog(
            name = player.name,
            onCancel = { typingTotal = false },
            onSave = {
                typingTotal = false
                onSaveTotal(it)
            },
        )
    }
}

/** [this] with one copy of [card] removed. */
private fun List<SkyjoCard>.withoutOne(card: SkyjoCard): List<SkyjoCard> =
    toMutableList().apply { remove(card) }

@Composable
private fun Label(text: String) {
    Text(
        text.uppercase(),
        color = Scan7Theme.colors.textMuted,
        style = Scan7Type.capsLabel.cappedScale(ENTRY_LABEL_MAX_SCALE),
        modifier = Modifier.semantics { heading() },
    )
}

/** One entered card; a tap removes it. */
@Composable
private fun ValueChip(card: SkyjoCard, onRemove: () -> Unit) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.actionRow)
    val removeLabel = stringResource(R.string.action_remove)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(ChipHeight)
            .defaultMinSize(minWidth = ChipHeight)
            .clip(shape)
            .background(colors.ground)
            .border(1.5.dp, colors.line, shape)
            .scan7Clickable(onRemove, onClickLabel = removeLabel)
            .padding(horizontal = Scan7Spacing.m),
    ) {
        Text(formatPoints(card.value), color = colors.text, style = ChipLabel.cappedScale(1.3f), maxLines = 1)
    }
}

/** −2 … 12; a tap adds one card of that value, the key shows that it is in (cyan) and how often ("×3"). */
@Composable
private fun ValuePad(cards: List<SkyjoCard>, height: Dp, enabled: Boolean, onAdd: (SkyjoCard) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s)) {
        SkyjoCard.entries.chunked(PAD_COLUMNS).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
                row.forEach { card ->
                    PadKey(
                        card = card,
                        count = cards.count { it == card },
                        enabled = enabled,
                        onClick = { onAdd(card) },
                        modifier = Modifier.weight(1f).height(height),
                    )
                }
                repeat(PAD_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Off: `surface` tile with a line border. Entered: cyan fill and a dark label, from two cards a "×n" badge. */
@Composable
private fun PadKey(card: SkyjoCard, count: Int, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.iconButton)
    val on = count > 0
    val value = formatPoints(card.value)
    val spoken = if (on) pluralStringResource(R.plurals.skyjo_key_spoken, count, value, count) else value
    val ink = when {
        on -> colors.onAccent
        enabled -> colors.text
        else -> colors.textMuted
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (on) colors.accent else colors.surface)
            .then(if (on) Modifier else Modifier.border(1.5.dp, colors.line, shape))
            .scan7Clickable(onClick, enabled = enabled)
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                if (!enabled) disabled()
            },
    ) {
        if (count >= 2) {
            Box(Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 4.dp)) {
                // Fixed size (the key doesn't grow with the font scale), so it never covers the value.
                Text("×$count", color = colors.onAccent, style = Scan7Type.tag12.cappedScale(1f), maxLines = 1)
            }
        }
        BasicText(
            value,
            style = PadLabel.cappedScale(1.3f).copy(color = ink),
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = PadLabel.cappedScale(1.3f).fontSize),
            modifier = Modifier.align(Alignment.Center).padding(horizontal = Scan7Spacing.xxs),
        )
    }
}

/** "Total only": the round's points typed (± for negative, number keyboards often lack a minus). */
@Composable
private fun TotalDialog(name: String, onCancel: () -> Unit, onSave: (Int) -> Unit) {
    val colors = Scan7Theme.colors
    var input by rememberSaveable { mutableStateOf("") }
    val points = parseDelta(input)?.takeIf { it >= SkyjoRules.minPoints }
    val save = { if (points != null) onSave(points) }
    val focus = remember { FocusRequester() }
    // The field takes focus at once: the keyboard opens and Done saves.
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Scan7Dialog(onDismiss = onCancel) {
        Text(
            stringResource(R.string.skyjo_total_title, name),
            color = colors.text,
            style = Scan7Type.buttonName,
            modifier = Modifier.semantics { heading() },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            SignToggle(onClick = { input = flipSign(input) })
            DeltaField(
                input,
                onChange = { input = filterDeltaInput(it) },
                onDone = save,
                errorText = null,
                modifier = Modifier.weight(1f).focusRequester(focus),
                description = stringResource(R.string.skyjo_total_field),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s)) {
            SecondaryButton(stringResource(R.string.action_cancel), onCancel, Modifier.weight(1f), height = 56.dp, textStyle = Scan7Type.button.copy(fontSize = 14.sp))
            PrimaryButton(stringResource(R.string.action_save), { save() }, Modifier.weight(1.4f), enabled = points != null, height = 56.dp, textStyle = Scan7Type.button.copy(fontSize = 14.sp))
        }
    }
}

private val ChipHeight = 44.dp
private val ChipLabel = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
private val PadLabel = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)

@Preview(widthDp = 390, heightDp = 860)
@Composable
private fun SkyjoEntryPreview() {
    Scan7Theme {
        val cards = listOf(12, -2, 4, 0, 0, 0).map(SkyjoCard::of)
        SkyjoEntryStep(samplePlayers(1).first(), cards, {}, {}, {})
    }
}
