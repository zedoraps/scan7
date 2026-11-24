package net.moesli.scan7.ui.players

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import net.moesli.scan7.R
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.game.MAX_NAME_LENGTH
import net.moesli.scan7.game.Player
import net.moesli.scan7.ui.components.CloseIcon
import net.moesli.scan7.ui.components.IconButton
import net.moesli.scan7.ui.components.PlayerAvatar
import net.moesli.scan7.ui.components.PlusIcon
import net.moesli.scan7.ui.components.PressDim
import net.moesli.scan7.ui.components.SearchIcon
import net.moesli.scan7.ui.components.SectionLabel
import net.moesli.scan7.ui.components.avatarSizeForHeight
import net.moesli.scan7.ui.components.scan7Clickable
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/*
 * The shared pieces of every player picker (New game "Who's playing?", round menu → Players, Solo
 * setup "Change", the Players list). A list of more than PICKER_SIMPLE_MAX players gets a search
 * field with "+" next to it at the top (fixed), the RECENT / OTHER PLAYERS sections and compact
 * rows; the multi-pickers also show the picked players as a row of chips above the search. A short
 * list stays the plain list it always was.
 */

/**
 * What a picker knows from the games on this phone (the unfinished one and the history) about the
 * stored players: who played lately ([recent], [recentPlayerIds]), the groups worth suggesting
 * ([groups], [playerGroups]) and who plays with whom ([often]).
 */
class PickerHistory(
    val recent: List<Long>,
    val groups: List<PlayerGroup>,
    private val lineups: List<PlayedLineup>,
    private val stored: List<Long>,
    private val now: Long,
) {
    /** OFTEN TOGETHER with [picked] ([oftenTogether]). */
    fun often(picked: Collection<Long>): List<Long> = oftenTogether(lineups, stored, picked, now)
}

/** The ids of the players this phone played with lately ([PickerHistory.recent]), `null` until loaded. */
@Composable
fun rememberRecentPlayers(repository: GameRepository, players: List<Player>?): List<Long>? =
    rememberPickerHistory(repository, players)?.recent

/**
 * [PickerHistory] of [players]; `null` until the history is loaded (so the list doesn't jump once
 * RECENT arrives). Computed off the main thread; the groups only for the picker that shows them
 * ([withGroups]: New game).
 */
@Composable
fun rememberPickerHistory(repository: GameRepository, players: List<Player>?, withGroups: Boolean = false): PickerHistory? {
    val now = remember { System.currentTimeMillis() }
    val history by remember(repository, players, withGroups) {
        val ids = players?.map { it.id } ?: return@remember flowOf(null)
        combine(repository.activeGame, repository.pastGames) { active, past ->
            val games = (listOfNotNull(active) + past).map { it.state }
            val lineups = playedLineups(games)
            val groups = if (withGroups) playerGroups(lineups, ids, now) else emptyList()
            PickerHistory(recentPlayerIds(games, ids, now), groups, lineups, ids, now)
        }.flowOn(Dispatchers.Default)
    }.collectAsStateWithLifecycle(initialValue = null)
    return history
}

/** [pickerSections] of [players], recomputed only when something changes; the search keys only with the players. */
@Composable
fun rememberPickerSections(players: List<Player>, recent: List<Long>, query: String, often: List<Long> = emptyList()): PickerSections {
    val index = remember(players) { playerIndex(players) }
    return remember(index, recent, query, often) { pickerSections(index, recent, query, often) }
}

/**
 * How much of the picker shows besides the search and the matches ([pickerRoom]): everything, or
 * less while someone types into the search (the keyboard takes half the screen).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PickerSections.room(): PickerRoom {
    if (!searchable || !WindowInsets.isImeVisible) return PickerRoom.FULL
    // The height the keyboard is animating to, so nothing flips while it slides in.
    val density = LocalDensity.current
    val height = LocalWindowInfo.current.containerSize.height - WindowInsets.imeAnimationTarget.getBottom(density)
    return pickerRoom(typing = true, heightDp = with(density) { height.toDp().value }, fontScale = density.fontScale)
}

/** Keeps the status bar and cutout clear while a picker's header is hidden ([PickerRoom.header]). */
@Composable
fun HiddenHeaderSpace() {
    Spacer(Modifier.statusBarsPadding().displayCutoutPadding())
}

/**
 * The fixed top of a long picker: the search field ([PlayerSearchField]) and a "+" button that
 * opens the editor for a new player ([onNewPlayer]; TalkBack "New player"), reachable however long
 * the list is.
 */
@Composable
fun PickerSearchRow(
    query: String,
    onQueryChange: (String) -> Unit,
    onNewPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Scan7Theme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth(),
    ) {
        PlayerSearchField(query, onQueryChange, Modifier.weight(1f))
        IconButton(
            onClick = onNewPlayer,
            contentDescription = stringResource(R.string.players_new),
        ) { PlusIcon(colors.accent) }
    }
}

/**
 * Search field (48 dp, `ground` fill, `line` border, `accent` while focused; magnifier, query,
 * ✕ to clear). Never focused on open: the keyboard only opens on a tap; the IME's search key
 * closes it again. A plain field instead of M3's SearchBar: that one expands into its own
 * full-screen view, here the list below filters in place.
 */
@Composable
fun PlayerSearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.iconButton)
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val focusManager = LocalFocusManager.current
    val label = stringResource(R.string.picker_search)
    BasicTextField(
        value = query,
        onValueChange = { onQueryChange(it.take(MAX_NAME_LENGTH)) },
        interactionSource = interactionSource,
        singleLine = true,
        textStyle = Scan7Type.text15.copy(color = colors.text),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        modifier = modifier.semantics { contentDescription = label },
        decorationBox = { inner ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .heightIn(min = Scan7Spacing.minTouch)
                    .clip(shape)
                    .background(colors.ground)
                    .border(1.5.dp, if (focused) colors.accent else colors.line, shape)
                    .padding(start = Scan7Spacing.m),
            ) {
                SearchIcon(colors.textMuted)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(label, color = colors.textMuted, style = Scan7Type.text15, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
                if (query.isNotEmpty()) {
                    val clear = stringResource(R.string.picker_search_clear)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(Scan7Spacing.minTouch)
                            .clip(shape)
                            .scan7Clickable({ onQueryChange("") })
                            .semantics { contentDescription = clear },
                    ) { CloseIcon(colors.textMuted) }
                } else {
                    Box(Modifier.size(Scan7Spacing.s))
                }
            }
        },
    )
}

/**
 * The picked players as one row of chips in tick order (avatar, name, ✕), scrolling sideways to the
 * newest one when a player is added; a tap removes that player ([onRemove]). TalkBack: "Philip,
 * playing, double-tap to remove". The chips are 36 dp high with a 48 dp touch target.
 */
@Composable
fun PickedChips(players: List<Player>, onRemove: (Player) -> Unit, modifier: Modifier = Modifier) {
    val state = rememberLazyListState()
    // A plain holder, no state: the count before this change, nothing to recompose for.
    val before = remember { intArrayOf(players.size) }
    LaunchedEffect(players.size) {
        if (players.size > before[0]) state.animateScrollToItem(players.lastIndex)
        before[0] = players.size
    }
    LazyRow(
        state = state,
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
        modifier = modifier.fillMaxWidth(),
    ) {
        items(players, key = { it.id }) { p -> PickedChip(p, onClick = { onRemove(p) }) }
    }
}

@Composable
private fun PickedChip(player: Player, onClick: () -> Unit) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.tagRow)
    val description = stringResource(R.string.picker_chip, player.name)
    val removeLabel = stringResource(R.string.picker_chip_remove)
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = Scan7Spacing.minTouch)
            // The whole 48 dp is the target, the press dim shows on the chip itself.
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            // One stop for TalkBack: "Philip, playing", double-tap to remove.
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick(label = removeLabel) {
                    onClick()
                    true
                }
            },
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .heightIn(min = ChipHeight)
                .clip(shape)
                .background(colors.surface)
                .border(1.5.dp, colors.line, shape)
                .indication(interactionSource, PressDim)
                .padding(start = Scan7Spacing.xs, end = Scan7Spacing.s),
        ) {
            PlayerAvatar(player.avatar, avatarSizeForHeight(ChipAvatarCard))
            Text(
                player.name,
                color = colors.text,
                style = Scan7Type.text13,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = ChipNameMax),
            )
            CloseIcon(colors.textMuted, size = 14.dp)
        }
    }
}

private val ChipHeight = 36.dp
private val ChipAvatarCard = 20.dp
private val ChipNameMax = 160.dp

/**
 * The scrolling list of a picker for [sections] ([pickerSections]): while searching the matches
 * ("2 players found", or "No player called “Zoe”") and below them, unless somebody has exactly that
 * name, the row "Add “Zoe” as a new player" ([onNewPlayer] with that name); else OFTEN TOGETHER,
 * RECENT and OTHER PLAYERS (those that have players; the last only below another) or the plain list. [row] draws one player (checkbox / radio /
 * edit row; compact in a long list). [top] comes first (e.g. "No players yet", the suggested groups), [bottom] last (the
 * short list's "+ New player"). [bottomPadding]: the floating bottom bar's height. Scrolls back to
 * the top when the [query] changes.
 */
@Composable
fun PlayerPickerList(
    sections: PickerSections,
    query: String,
    onNewPlayer: (name: String) -> Unit,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
    top: @Composable ColumnScope.() -> Unit = {},
    bottom: @Composable ColumnScope.() -> Unit = {},
    row: @Composable (player: Player, compact: Boolean) -> Unit,
) {
    val scroll = rememberScrollState()
    // Only when the query changes, not on the first composition (a restored position stays).
    val shown = remember { arrayOf(query) }
    LaunchedEffect(query) {
        if (query != shown[0]) scroll.scrollTo(0)
        shown[0] = query
    }
    val compact = sections.searchable

    @Composable
    fun rows(players: List<Player>) = players.forEach { p -> key(p.id) { row(p, compact) } }

    // A Column, not a LazyColumn: the release suite finds rows that are scrolled out of view.
    Column(
        verticalArrangement = Arrangement.spacedBy(if (compact) Scan7Spacing.xs else Scan7Spacing.s),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(top = if (compact) Scan7Spacing.m else Scan7Spacing.l, bottom = Scan7Spacing.l + bottomPadding),
    ) {
        top()
        val matches = sections.matches
        if (matches != null) {
            if (matches.isEmpty()) {
                Text(
                    stringResource(R.string.picker_none_found, newPlayerName(query, MAX_NAME_LENGTH)),
                    color = Scan7Theme.colors.textMuted,
                    style = Scan7Type.text13,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            } else {
                SectionHeading(pluralStringResource(R.plurals.picker_found, matches.size, matches.size), live = true)
                rows(matches)
            }
            sections.addName?.let { name ->
                AddPlayerRow(onClick = { onNewPlayer(name) }, text = stringResource(R.string.picker_add_named, name), compact = true)
            }
        } else {
            val sectionGap = Modifier.padding(top = Scan7Spacing.m)
            if (sections.often.isNotEmpty()) {
                SectionHeading(stringResource(R.string.picker_often))
                rows(sections.often)
            }
            if (sections.recent.isNotEmpty()) {
                SectionHeading(stringResource(R.string.picker_recent), if (sections.often.isEmpty()) Modifier else sectionGap)
                rows(sections.recent)
            }
            if (sections.others.isNotEmpty() && (sections.often.isNotEmpty() || sections.recent.isNotEmpty())) {
                SectionHeading(stringResource(R.string.picker_others), sectionGap)
            }
            rows(sections.others)
        }
        bottom()
    }
}

@Composable
internal fun SectionHeading(text: String, modifier: Modifier = Modifier, live: Boolean = false) {
    SectionLabel(
        text,
        modifier
            .padding(top = Scan7Spacing.xxs, bottom = Scan7Spacing.xxs)
            .then(if (live) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
    )
}

@Preview(widthDp = 390, heightDp = 400)
@Composable
private fun PickerPiecesPreview() {
    Scan7Theme {
        Column(
            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
            modifier = Modifier.background(Scan7Theme.colors.ground).padding(Scan7Spacing.screenMargin),
        ) {
            PickedChips(SampleStoredPlayers.take(4), {})
            PickerSearchRow("an", {}, {})
        }
    }
}
