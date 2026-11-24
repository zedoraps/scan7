package net.moesli.scan7.ui.newgame

import net.moesli.scan7.ui.text.formatPoints
import net.moesli.scan7.ui.components.FitText
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import net.moesli.scan7.Brand
import net.moesli.scan7.R
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.text.description
import net.moesli.scan7.ui.text.label
import net.moesli.scan7.ui.text.title
import net.moesli.scan7.ui.text.EnderPenaltyChoices
import net.moesli.scan7.ui.text.TieRuleChoices
import net.moesli.scan7.game.TieRule
import net.moesli.scan7.ui.components.SegmentedChoice
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.EnderPenalty
import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.ui.components.PressDim
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.outlivingUi
import net.moesli.scan7.game.DEFAULT_TARGET
import net.moesli.scan7.game.MAX_PLAYERS
import net.moesli.scan7.game.Player
import net.moesli.scan7.game.TablePosition
import net.moesli.scan7.game.ViewMode
import net.moesli.scan7.ui.components.ContentWithBottomBar
import net.moesli.scan7.ui.components.CheckIcon
import net.moesli.scan7.ui.components.Confirmations
import net.moesli.scan7.ui.components.IconButton
import net.moesli.scan7.ui.components.MinusIcon
import net.moesli.scan7.ui.components.PlusIcon
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.RoundView
import net.moesli.scan7.ui.components.Scan7ConfirmDialog
import net.moesli.scan7.ui.components.ScreenHeader
import net.moesli.scan7.ui.components.SecondaryButton
import net.moesli.scan7.ui.components.SectionLabel
import net.moesli.scan7.ui.components.ViewToggle
import net.moesli.scan7.ui.components.bottomButtonsInsets
import net.moesli.scan7.ui.components.headerInsets
import net.moesli.scan7.ui.components.centeredMaxWidth
import net.moesli.scan7.ui.players.AddPlayerRow
import net.moesli.scan7.ui.players.GroupSuggestions
import net.moesli.scan7.ui.players.GroupUndo
import net.moesli.scan7.ui.players.GroupUndoSnackbar
import net.moesli.scan7.ui.players.HiddenHeaderSpace
import net.moesli.scan7.ui.players.OFTEN_MAX_WITH_GROUPS
import net.moesli.scan7.ui.players.PICKER_SIMPLE_MAX
import net.moesli.scan7.ui.players.PickedChips
import net.moesli.scan7.ui.players.PickerGroups
import net.moesli.scan7.ui.players.PickerRoom
import net.moesli.scan7.ui.players.PickerSearchRow
import net.moesli.scan7.ui.players.PlayerPickerList
import net.moesli.scan7.ui.players.room
import net.moesli.scan7.ui.players.offeredGroups
import net.moesli.scan7.ui.players.pickerSections
import net.moesli.scan7.ui.players.tapGroup
import net.moesli.scan7.ui.players.rememberPickerSections
import net.moesli.scan7.ui.players.rememberPickerHistory
import net.moesli.scan7.ui.players.EditorTarget
import net.moesli.scan7.ui.players.PlayerEditorHost
import net.moesli.scan7.ui.players.SampleStoredPlayers
import net.moesli.scan7.ui.players.SetupPlayerRow
import net.moesli.scan7.ui.players.toUi
import net.moesli.scan7.ui.round.RoundActions
import net.moesli.scan7.ui.round.RoundPlayer
import net.moesli.scan7.ui.round.RoundScreen
import net.moesli.scan7.ui.round.RoundUiState
import net.moesli.scan7.ui.round.toRoundView
import net.moesli.scan7.ui.round.toViewMode
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

// ---- Step 1: pick players -------------------------------------------------------------------

/**
 * New game, step 1 (3): stored players with checkboxes (pick order = initial seating order),
 * [minPlayers]..[MAX_PLAYERS]. Bottom: the hint (too few / the maximum) and full-width **Next**
 * (the game step). Avatar colors may repeat within a game (the editor only marks the colors the
 * selected players already use). [error] shows a failed start.
 *
 * Up to [PICKER_SIMPLE_MAX] stored players it is one plain list with "+ New player" at its end.
 * A longer list ([pickerSections]) gets a fixed top: the picked players as a row of chips in tick
 * order (tap = untick) and the search field with "+" ([onNewPlayer] with an empty name); below it
 * the list scrolls on its own: OFTEN TOGETHER ([often], the ones who play with the picked players),
 * RECENT ([recent], from the history), then OTHER PLAYERS A–Z, or while searching ([query]) only the matches and "Add “Zoe” as a new player" ([onNewPlayer] with that
 * name). Ticking a match keeps the query. The hint stays while typing, the button hides.
 *
 * Suggested [groups] (New game only) are the first thing in the list; they go while searching or typing.
 *
 * Also the round menu's "Players" step ([GamePlayersRoute]): there with its own [title] /
 * [subtitle], its own [minPlayers], a [nextLabel] "Done" and a [supporting] line
 * per row ("Joins in round 4" / "Leaves the game").
 */
@Composable
fun PickPlayersScreen(
    players: List<Player>,
    selected: List<Long>,
    onToggle: (Long) -> Unit,
    onNewPlayer: (name: String) -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    recent: List<Long> = emptyList(),
    often: List<Long> = emptyList(),
    groups: PickerGroups = PickerGroups.None,
    query: String = "",
    onQueryChange: (String) -> Unit = {},
    error: String? = null,
    starting: Boolean = false,
    title: String = stringResource(R.string.newgame_title),
    subtitle: String? = null,
    subtitleDescription: String? = null,
    nextLabel: String = stringResource(R.string.action_next),
    supporting: (Player) -> String? = { null },
    minPlayers: Int = NEW_GAME_MIN_PLAYERS,
) {
    val colors = Scan7Theme.colors
    val haptics = LocalHapticFeedback.current
    val byId = players.associateBy { it.id }
    val selectedPlayers = selected.mapNotNull { byId[it] }
    val full = selectedPlayers.size >= MAX_PLAYERS
    val hint = error ?: pickPlayersHint(selectedPlayers.size, players.isNotEmpty(), minPlayers)?.resolve()
    val canGo = canContinue(selectedPlayers.size, minPlayers) && !starting
    // Below the groups fewer of them, so the list still starts on the first screen.
    val shownOften = remember(often, groups.offered.isEmpty()) { if (groups.offered.isEmpty()) often else often.take(OFTEN_MAX_WITH_GROUPS) }
    val sections = rememberPickerSections(players, recent, query, shownOften)
    val room = sections.room()
    fun toggle(id: Long, checked: Boolean) {
        haptics.performHapticFeedback(if (checked) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
        onToggle(id)
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.ground)
            .imePadding()
            .centeredMaxWidth()
            .padding(horizontal = Scan7Spacing.screenMargin),
    ) {
        if (room.header) {
            ScreenHeader(
                title = title,
                subtitle = subtitle ?: stringResource(R.string.newgame_subtitle, selectedPlayers.size, MAX_PLAYERS),
                subtitleDescription = subtitleDescription,
                onBack = onBack,
                modifier = Modifier.headerInsets(),
            )
        } else {
            HiddenHeaderSpace()
        }
        if (sections.searchable) {
            // Fixed above the list: who is picked (so nobody gets lost in a long list) and the search.
            val chips = selectedPlayers.isNotEmpty() && room.chips
            if (chips) {
                PickedChips(selectedPlayers, onRemove = { toggle(it.id, checked = true) }, modifier = Modifier.padding(top = Scan7Spacing.xxs))
            }
            // The chips' touch target already adds 6 dp below them.
            PickerSearchRow(query, onQueryChange, onNewPlayer = { onNewPlayer("") }, modifier = Modifier.padding(top = if (chips) Scan7Spacing.xxs else Scan7Spacing.m))
        }
        ContentWithBottomBar(
            bottomBar = {
                GroupUndoSnackbar(groups, byId, visible = room == PickerRoom.FULL)
                // Floats over the list end (the list scrolls clear of it, at any font scale).
                if (hint != null) {
                    Text(hint, color = colors.textMuted, style = Scan7Type.text12, modifier = Modifier.padding(bottom = Scan7Spacing.s))
                }
                if (room.button) PrimaryButton(text = nextLabel, onClick = onNext, enabled = canGo, modifier = Modifier.fillMaxWidth())
            },
        ) { bottomPadding ->
            PlayerPickerList(
                sections = sections,
                query = query,
                onNewPlayer = onNewPlayer,
                bottomPadding = bottomPadding,
                top = {
                    if (players.isEmpty()) {
                        Text(
                            stringResource(R.string.newgame_no_players),
                            color = colors.textMuted,
                            style = Scan7Type.text13,
                            modifier = Modifier.padding(bottom = Scan7Spacing.s),
                        )
                    }
                    if (groups.offered.isNotEmpty() && sections.matches == null && room == PickerRoom.FULL) {
                        GroupSuggestions(groups, byId, selected)
                    }
                },
                bottom = {
                    if (!sections.searchable) {
                        AddPlayerRow(
                            onClick = { onNewPlayer("") },
                            text = stringResource(if (players.isEmpty()) R.string.players_add_first else R.string.players_new),
                        )
                    }
                },
            ) { p, compact ->
                val checked = p.id in selected
                SetupPlayerRow(
                    player = p,
                    active = checked,
                    enabled = checked || !full,
                    onClick = { toggle(p.id, checked) },
                    checked = checked,
                    supporting = supporting(p),
                    compact = compact,
                    leading = { Checkbox(checked) },
                )
            }
        }
    }
}

// ---- Step 2: game and its options ---------------------------------------------------------------

/**
 * New game, step 2: the game ([GameOptions]: GAME, ON A TIE, ROUND ENDER, Brutal mode, as the game
 * has them) and the TARGET row, with room to breathe (scrolls on small screens / large fonts).
 * Bottom: [hint] ([gameStepHint]: too few players for this game) and
 * **Next** (the seats step), disabled unless [canGo].
 */
@Composable
fun GameStepScreen(
    games: List<GameKind>,
    kind: GameKind,
    penalty: EnderPenalty,
    brutal: BrutalOptions,
    onTie: TieRule,
    target: Int,
    hint: String?,
    canGo: Boolean,
    onKind: (GameKind) -> Unit,
    onPenalty: (EnderPenalty) -> Unit,
    onBrutal: (BrutalOptions) -> Unit,
    onTieChange: (TieRule) -> Unit,
    onTargetChange: (Int) -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleDescription: String? = null,
) {
    val colors = Scan7Theme.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.ground)
            .centeredMaxWidth()
            .padding(horizontal = Scan7Spacing.screenMargin),
    ) {
        ScreenHeader(
            title = stringResource(R.string.newgame_title),
            subtitle = subtitle,
            subtitleDescription = subtitleDescription,
            onBack = onBack,
            modifier = Modifier.headerInsets(),
        )
        ContentWithBottomBar(
            bottomBar = {
                if (hint != null) {
                    Text(hint, color = colors.textMuted, style = Scan7Type.text12, modifier = Modifier.padding(bottom = Scan7Spacing.s))
                }
                PrimaryButton(text = stringResource(R.string.action_next), onClick = onNext, enabled = canGo, modifier = Modifier.fillMaxWidth())
            },
        ) { bottomPadding ->
            Column(
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xl),
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(top = Scan7Spacing.l, bottom = Scan7Spacing.l + bottomPadding),
            ) {
                GameOptions(
                    games = games,
                    kind = kind,
                    penalty = penalty,
                    onKind = onKind,
                    onPenalty = onPenalty,
                    brutal = brutal,
                    onBrutal = onBrutal,
                    onTie = onTie,
                    onTieChange = onTieChange,
                )
                TargetStepper(target = target, onChange = onTargetChange)
            }
        }
    }
}

/**
 * The game step's options: which game ([games]: Flip 7 | With a Vengeance | Skyjo, only with more
 * than one), ON A TIE (Flip 7 + With a Vengeance), for a game with a round ender (Skyjo) its
 * [EnderPenalty] with a line on what it does, and Brutal mode (With a Vengeance). Nothing for a
 * single game without options.
 */
@Composable
fun GameOptions(
    games: List<GameKind>,
    kind: GameKind,
    penalty: EnderPenalty,
    onKind: (GameKind) -> Unit,
    onPenalty: (EnderPenalty) -> Unit,
    modifier: Modifier = Modifier,
    brutal: BrutalOptions = BrutalOptions.OFF,
    onBrutal: (BrutalOptions) -> Unit = {},
    onTie: TieRule = TieRule.ONE_MORE_ROUND,
    onTieChange: (TieRule) -> Unit = {},
) {
    val colors = Scan7Theme.colors
    Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xl), modifier = modifier) {
        if (games.size > 1) {
            OptionSection(stringResource(R.string.newgame_game)) {
                SegmentedChoice(games, kind, { it.title() }, onKind)
            }
        }
        if (kind.rules.hasTieRule) {
            OptionSection(stringResource(R.string.newgame_on_tie)) {
                // No explanation line: its two texts differ in length and the options jumped on a switch.
                SegmentedChoice(TieRuleChoices, onTie, { it.label() }, onTieChange)
            }
        }
        if (kind.rules.hasRoundEnder) {
            OptionSection(stringResource(R.string.newgame_round_ender)) {
                SegmentedChoice(EnderPenaltyChoices, penalty, { it.label() }, onPenalty)
                // Two lines reserved: the descriptions differ in length, so the options below don't jump.
                Text(penalty.description().resolve(), color = colors.textMuted, style = Scan7Type.text12, minLines = 2)
            }
        }
        if (kind == GameKind.VENGEANCE) {
            BrutalModeOptions(brutal, onBrutal)
        }
    }
}

/** A labelled option group of the game step ("ON A TIE" + its choice). */
@Composable
private fun OptionSection(label: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s), content = {
        SectionLabel(label)
        content()
    })
}

/**
 * With a Vengeance: "Brutal mode" (the rule book's variant) as a checkbox; on, its three rules show
 * as checkboxes below it (the main one turns all of them on / off; each can be turned off on its
 * own; the main one stays checked while any of them is). [players]: a solo game (1) has no
 * "−15 for another player" rule (BrutalOptions.forPlayers).
 */
@Composable
fun BrutalModeOptions(brutal: BrutalOptions, onChange: (BrutalOptions) -> Unit, modifier: Modifier = Modifier, players: Int = 2) {
    Column(modifier = modifier) {
        OptionCheckRow(
            stringResource(R.string.brutal_mode),
            brutal.any,
            { onChange((if (it) BrutalOptions.ALL else BrutalOptions.OFF).forPlayers(players)) },
            strong = true,
        )
        if (brutal.any) {
            OptionCheckRow(stringResource(R.string.brutal_short_negative), brutal.negativePoints, { onChange(brutal.copy(negativePoints = it)) })
            OptionCheckRow(stringResource(R.string.brutal_short_bust_minus), brutal.bustMinus, { onChange(brutal.copy(bustMinus = it)) })
            if (players > 1) {
                OptionCheckRow(stringResource(R.string.brutal_short_steal_bonus), brutal.stealBonus, { onChange(brutal.copy(stealBonus = it)) })
            }
        }
    }
}

/** A setting row: the same checkbox as the player rows, then [title]; the whole row toggles. */
@Composable
private fun OptionCheckRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, strong: Boolean = false) {
    val colors = Scan7Theme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, interactionSource = null, indication = PressDim, role = Role.Checkbox, onValueChange = onChange)
            .heightIn(min = Scan7Spacing.minTouch)
            // Wrapped labels (large font, German) keep a gap to the next row; one line stays 48 dp.
            .padding(vertical = Scan7Spacing.s)
            .padding(start = if (strong) 0.dp else Scan7Spacing.xl),
    ) {
        Checkbox(checked)
        if (strong) SectionLabel(title) else Text(title, color = colors.text, style = Scan7Type.text13)
    }
}

/**
 * 24 dp checkbox: cyan with a dark check when on, `textMuted` outline when off (≥ 3:1 on the box
 * and on a recessed row in every palette). Decorative (row has the state).
 */
@Composable
private fun Checkbox(checked: Boolean) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.tagCard)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(24.dp)
            .clip(shape)
            .background(if (checked) colors.accent else colors.ground)
            .border(1.5.dp, if (checked) colors.accent else colors.textMuted, shape),
    ) {
        if (checked) CheckIcon(colors.onAccent)
    }
}

/**
 * Compact target row: "TARGET" · [−] 200 [+] in steps of [TARGET_STEP], on a `surface` strip. For
 * TalkBack it is one adjustable control ("Target, points to win"; range info + set progress: swipe
 * up / down or volume keys) instead of three stops; the buttons stay for touch.
 */
@Composable
fun TargetStepper(target: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Scan7Spacing.minTouch + Scan7Spacing.s)
            .clip(RoundedCornerShape(Scan7Radii.card))
            .background(colors.surface)
            .padding(start = Scan7Spacing.l, end = Scan7Spacing.xxs)
            .targetAdjustable(target, stringResource(R.string.newgame_target_description), onChange),
    ) {
        SectionLabel(stringResource(R.string.newgame_target), Modifier.weight(1f))
        TargetButtons(target, onChange)
    }
}

/**
 * The target as one adjustable TalkBack control ([description], "200 points"; range info + set
 * progress: swipe up / down or volume keys) instead of three stops (New game row, round menu).
 */
@Composable
fun Modifier.targetAdjustable(target: Int, description: String, onChange: (Int) -> Unit): Modifier {
    val state = pluralStringResource(R.plurals.points, target, formatPoints(target))
    return clearAndSetSemantics {
        contentDescription = description
        stateDescription = state
        progressBarRangeInfo = ProgressBarRangeInfo(
            current = target.toFloat(),
            range = MIN_TARGET.toFloat()..MAX_TARGET.toFloat(),
            steps = TARGET_STEPS,
        )
        setProgress { value ->
            val next = targetFromProgress(value)
            if (next != target) onChange(next)
            true
        }
    }
}

/** [−] 200 [+] in steps of [TARGET_STEP] between [MIN_TARGET] and [MAX_TARGET]. */
@Composable
fun TargetButtons(target: Int, onChange: (Int) -> Unit) {
    val colors = Scan7Theme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs)) {
        IconButton(
            onClick = { onChange(steppedTarget(target, -1)) },
            contentDescription = stringResource(R.string.newgame_target_lower),
            enabled = target > MIN_TARGET,
        ) { MinusIcon(colors.text) }
        Text(
            target.toString(),
            color = colors.text,
            style = Scan7Type.total18,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.widthIn(min = 56.dp),
        )
        IconButton(
            onClick = { onChange(steppedTarget(target, 1)) },
            contentDescription = stringResource(R.string.newgame_target_raise),
            enabled = target < MAX_TARGET,
        ) { PlusIcon(colors.text) }
    }
}

// ---- Step 3: seats -----------------------------------------------------------------------------

/**
 * New game, step 3 (3b): the round screen's table / list in arrange mode (same cards, drag rules
 * and Table | List toggle; seat numbers on the cards), so the spots set here are exactly the
 * game's table. Header: back · [title] "Seats" (+ [subtitle] "3/3" in New game; the round menu's
 * Players flow: "Seats") · view toggle; bottom: drag hint + Start game.
 * [players] are in seating order, [positions] their table spots. Start asks first if a game is
 * unfinished ([NewGameRoute]); [error] shows a failed start. The round menu's "Players" flow
 * reuses it with [startLabel] "Done" and the players' game [totals].
 */
@Composable
fun SeatingScreen(
    players: List<Player>,
    positions: List<TablePosition>,
    view: RoundView,
    target: Int,
    onToggleView: (RoundView) -> Unit,
    onMoveCard: (playerId: Long, position: TablePosition) -> Unit,
    onMoveRow: (from: Int, to: Int) -> Unit,
    onStart: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    starting: Boolean = false,
    startLabel: String = stringResource(R.string.seats_start),
    totals: Map<Long, Int> = emptyMap(),
    title: String = stringResource(R.string.seats_title),
    subtitle: String? = null,
    subtitleDescription: String? = null,
) {
    val colors = Scan7Theme.colors
    val haptics = LocalHapticFeedback.current
    val state = RoundUiState(
        round = 1,
        target = target,
        players = players.zip(positions) { p, pos -> RoundPlayer(p.toUi(total = totals[p.id] ?: 0, target = target), pos) },
        view = view,
        arranging = true,
        seating = true,
    )
    val actions = object : RoundActions {
        override fun onMoveCard(playerId: String, position: TablePosition) = onMoveCard(playerId.toLong(), position)

        override fun onMoveRow(from: Int, to: Int) = onMoveRow(from, to)

        // Back in arrange mode = back to the step before.
        override fun onDone() = onBack()
    }
    RoundScreen(
        state = state,
        actions = actions,
        modifier = modifier,
        header = { headerModifier ->
            ScreenHeader(
                title = title,
                subtitle = subtitle,
                subtitleDescription = subtitleDescription,
                onBack = onBack,
                modifier = headerModifier.padding(horizontal = Scan7Spacing.screenMargin),
            ) {
                ViewToggle(
                    selected = view,
                    onSelect = {
                        if (it != view) {
                            haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
                            onToggleView(it)
                        }
                    },
                )
            }
        },
        bottomBar = { barModifier ->
            Column(barModifier) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.weight(1f).fillMaxWidth()) {
                    // "…, or just start" says arranging is optional: wraps (large font scales: shrinks
                    // to fit the slot) instead of being cut.
                    FitText(
                        text = error ?: stringResource(if (view == RoundView.Table) R.string.seats_hint_table else R.string.seats_hint_list),
                        style = Scan7Type.text12,
                        color = colors.textMuted,
                        minSize = 8.dp,
                        maxLines = 4,
                        textAlign = TextAlign.Center,
                    )
                }
                PrimaryButton(
                    text = startLabel,
                    onClick = onStart,
                    enabled = !starting && players.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    )
}

// ---- Wired flow ----------------------------------------------------------------------------

/**
 * New game flow wired to the real [GameRepository]: 1 pick players (+ new player / fix a color in
 * the editor) → 2 the game, its options and the target → 3 seats (table / list arrange, starting
 * from the last game's spots when the same players played before) → Start →
 * `repository.startGame` with those positions → [onGameStarted]. Opens on [initialStep] ("Same
 * players, new game": the game step with that game's players and options); Back / ← go one step
 * back and keep every choice, Back on step 1 leaves ([onBack]).
 */
@Composable
fun NewGameRoute(
    onBack: () -> Unit,
    onGameStarted: (gameId: Long) -> Unit,
    modifier: Modifier = Modifier,
    initialSeating: List<Long>? = null,
    initialStep: NewGameStep = if (initialSeating.isNullOrEmpty()) NewGameStep.PLAYERS else NewGameStep.GAME,
    initialTarget: Int = Brand.games.first().rules.defaultTarget,
    initialKind: GameKind = Brand.games.first(),
    initialPenalty: EnderPenalty = EnderPenalty.OFFICIAL,
    initialBrutal: BrutalOptions = BrutalOptions.OFF,
    initialTie: TieRule = TieRule.ONE_MORE_ROUND,
    repository: GameRepository = AppGraph.repository(LocalContext.current),
) {
    val players by repository.players.collectAsStateWithLifecycle(initialValue = null)
    val active by repository.activeGame.collectAsStateWithLifecycle(initialValue = null)
    val preferredView by repository.preferredViewMode.collectAsStateWithLifecycle(initialValue = null)
    var step by rememberSaveable { mutableStateOf(initialStep) }
    var selected by rememberSaveable(stateSaver = LongListSaver) { mutableStateOf(initialSeating.orEmpty()) }
    var draft by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf<SeatingDraft?>(null) }
    var target by rememberSaveable { mutableIntStateOf(initialTarget) }
    // The brand's games (Scan7: Flip 7, With a Vengeance; Scanjo: Skyjo); Scan7 debug builds can add the Skyjo preview.
    val skyjoPreview by repository.skyjoPreview.collectAsStateWithLifecycle(initialValue = false)
    val games = (Brand.games + listOfNotNull(GameKind.SKYJO.takeIf { skyjoPreview })).distinct()
    var kind by rememberSaveable { mutableStateOf(initialKind.takeIf { it in Brand.games || it == GameKind.SKYJO } ?: Brand.games.first()) }
    var penalty by rememberSaveable { mutableStateOf(initialPenalty) }
    var brutal by rememberSaveable(stateSaver = BrutalSaver) { mutableStateOf(initialBrutal) }
    var onTie by rememberSaveable { mutableStateOf(initialTie) }
    // Saved as a key, so an open editor survives rotation / process death.
    var editorKey by rememberSaveable { mutableStateOf<Long?>(null) }
    // The search of step 1, and a new player's name taken from it ("Add “Zoe” as a new player").
    var query by rememberSaveable { mutableStateOf("") }
    var newName by rememberSaveable { mutableStateOf("") }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // A fresh New game (step 1) starts with the last game's players ticked, in their order; the
    // user can untick. Once only (saved), so unticking everyone doesn't tick them again.
    var preselected by rememberSaveable { mutableStateOf(!initialSeating.isNullOrEmpty()) }
    // What was ticked without the user: the suggested groups may replace it.
    var preselection by rememberSaveable(stateSaver = LongListSaver) { mutableStateOf(initialSeating.orEmpty()) }
    LaunchedEffect(Unit) {
        if (!preselected) {
            val last = runCatching { repository.lastLineup() }.getOrDefault(emptyList())
            // Only if nobody was ticked meanwhile; archived / deleted players drop out (liveSelected).
            if (selected.isEmpty()) selected = last.take(MAX_PLAYERS)
            preselection = selected
            preselected = true
        }
    }

    // The seats for [picked]: the current arrangement while the same players stay picked, else
    // the order and table spots of an earlier game with the same players, else tick order.
    suspend fun seatsFor(picked: List<Long>, current: SeatingDraft?): SeatingDraft {
        if (current != null && current.ids.toSet() == picked.toSet()) return current
        val previous = repository.previousSeating(picked)
        return if (previous != null) {
            SeatingDraft.of(previous, repository.previousPositions(picked))
        } else {
            SeatingDraft.of(seatingFor(picked, current?.ids.orEmpty()))
        }
    }

    // Waits for the history and the preselection too, so nothing pops in a frame later.
    val history = rememberPickerHistory(repository, players, withGroups = true) ?: return
    val list = players ?: return
    if (!preselected) return
    val byId = list.associateBy { it.id }
    // Players deleted meanwhile drop out of the selection and the seats.
    val liveSelected = selected.filter { it in byId }
    val liveDraft = draft?.retain(byId.keys)

    // Step 1's suggestions (OFTEN TOGETHER, the groups) follow what was picked when the list was last
    // (re)opened or the search cleared, never a tick: rows must not move under the finger.
    var orderFor by rememberSaveable(stateSaver = LongListSaver) { mutableStateOf(liveSelected) }
    var offerFor by rememberSaveable(stateSaver = LongListSaver) { mutableStateOf(liveSelected) }
    var groupUndo by rememberSaveable(stateSaver = GroupUndoSaver) { mutableStateOf<GroupUndo?>(null) }
    fun reorder(picked: List<Long> = liveSelected) {
        orderFor = picked
        offerFor = picked
    }
    fun search(text: String, picked: List<Long> = liveSelected) {
        if (query.isNotBlank() && text.isBlank()) reorder(picked)
        query = text
    }
    // A group (or its Undo): the finger is on the groups row, so the list below may follow; the row itself stays.
    fun pickFromGroup(ids: List<Long>, undo: GroupUndo?) {
        selected = ids
        groupUndo = undo
        orderFor = ids
    }
    val offered = remember(history, offerFor, preselection, list) {
        offeredGroups(history.groups, offerFor, preselection.filter { it in byId }, simple = list.size <= PICKER_SIMPLE_MAX)
    }

    // Opened on the seats step (debug hook): load the seats once.
    LaunchedEffect(step == NewGameStep.SEATS && draft == null) {
        if (step == NewGameStep.SEATS && draft == null) draft = seatsFor(liveSelected, null)
    }

    // Start while a game is unfinished asks first (starting ends that game for good).
    val startConfirm = Confirmations.startGame(active?.state?.currentRound?.number)
    val startError = stringResource(R.string.seats_error_start)
    fun start() {
        val seats = liveDraft ?: return
        if (seats.ids.isEmpty()) return
        starting = true
        error = null
        scope.launch {
            // Outlives this screen: a started transaction isn't rolled back by Back.
            runCatching { outlivingUi { repository.startGame(seats.ids, target, seats.positions, kind, penalty, brutal, onTie) } }
                .onSuccess(onGameStarted)
                .onFailure { error = startError }
            starting = false
        }
    }
    fun requestStart() {
        if (startConfirm == null) start() else confirming = true
    }
    if (confirming && step == NewGameStep.SEATS && startConfirm != null) {
        Scan7ConfirmDialog(
            startConfirm,
            onConfirm = {
                confirming = false
                start()
            },
            onCancel = { confirming = false },
        )
    }

    // One step back (keeps every choice); on step 1: leave New game.
    fun back() {
        val previous = step.previous
        if (previous == null) {
            onBack()
        } else {
            error = null
            if (previous == NewGameStep.PLAYERS) reorder()
            step = previous
        }
    }
    BackHandler(enabled = step.previous != null) { back() }
    val subtitle = newGameSubtitle(step, liveSelected.size).resolve()
    val subtitleSpoken = newGameSubtitle(step, liveSelected.size, spoken = true).resolve()
    when (step) {
        NewGameStep.PLAYERS -> PickPlayersScreen(
            players = list,
            selected = liveSelected,
            onToggle = {
                selected = toggleSelection(liveSelected, it)
                groupUndo = null
            },
            onNewPlayer = { name ->
                newName = name
                editorKey = EditorTarget.New.key
            },
            recent = history.recent,
            often = remember(history, orderFor) { history.often(orderFor) },
            groups = PickerGroups(
                offered = offered,
                undo = groupUndo,
                onTap = { group -> tapGroup(liveSelected, groupUndo, group).let { pickFromGroup(it.selected, it.undo) } },
                onUndo = { groupUndo?.let { pickFromGroup(it.before, null) } },
            ),
            query = query,
            onQueryChange = { search(it) },
            // The game comes next: the smallest minimum of the offered games (step 2 checks the chosen one).
            minPlayers = pickMinPlayers(games),
            onNext = {
                error = null
                groupUndo = null
                step = NewGameStep.GAME
            },
            onBack = onBack,
            error = error,
            starting = starting,
            subtitle = subtitle,
            subtitleDescription = subtitleSpoken,
            modifier = modifier,
        )
        NewGameStep.GAME -> GameStepScreen(
            games = games,
            kind = kind,
            penalty = penalty,
            brutal = brutal,
            onTie = onTie,
            target = target,
            hint = gameStepHint(liveSelected.size, kind)?.resolve(),
            canGo = canContinue(liveSelected.size, newGameMinPlayers(kind)) && !starting,
            // Each game starts on its own default target (Flip 7 200, Skyjo 100).
            onKind = {
                if (it != kind) {
                    kind = it
                    target = it.rules.defaultTarget
                }
            },
            onPenalty = { penalty = it },
            onBrutal = { brutal = it },
            onTieChange = { onTie = it },
            onTargetChange = { target = it },
            onNext = {
                val picked = liveSelected
                val current = liveDraft
                scope.launch {
                    draft = seatsFor(picked, current)
                    error = null
                    step = NewGameStep.SEATS
                }
            },
            onBack = { back() },
            subtitle = subtitle,
            subtitleDescription = subtitleSpoken,
            modifier = modifier,
        )
        NewGameStep.SEATS -> {
            val twoLineSeatsHeader = LocalDensity.current.fontScale <= SEATS_HEADER_MAX_FONT_SCALE
            val seats = liveDraft
            if (seats == null) {
                // Loading the previous game's spots (one frame).
                Box(modifier.fillMaxSize().background(Scan7Theme.colors.ground))
            } else {
                SeatingScreen(
                    players = seats.ids.map { byId.getValue(it) },
                    positions = seats.positions,
                    view = (preferredView ?: ViewMode.defaultFor(seats.seats.size)).toRoundView(),
                    target = target,
                    onToggleView = { v -> scope.launch { repository.setPreferredViewMode(v.toViewMode()) } },
                    onMoveCard = { id, position -> draft = seats.moveCard(id, position) },
                    onMoveRow = { from, to -> draft = seats.swapRows(from, to) },
                    onStart = { if (!starting) requestStart() },
                    onBack = { back() },
                    error = error,
                    starting = starting,
                    // "Seats" + "3/3" (the toggle leaves no room for "New game"). The round screen's
                    // header row has a fixed height: at large font scales a second line would run
                    // into the table, so there it is "Seats" alone.
                    subtitle = subtitle.takeIf { twoLineSeatsHeader },
                    subtitleDescription = subtitleSpoken.takeIf { twoLineSeatsHeader },
                    modifier = modifier,
                )
            }
        }
    }
    EditorTarget.fromKey(editorKey, list)?.let { t ->
        PlayerEditorHost(
            target = t,
            // The game being set up: a new player gets a color none of them uses; their colors get a dot.
            players = liveSelected.map { byId.getValue(it) },
            repository = repository,
            dotPlayers = liveSelected.map { byId.getValue(it) },
            initialName = newName,
            onClose = { editorKey = null },
            onSaved = { id ->
                if (t == EditorTarget.New) {
                    val picked = if (id in selected) liveSelected else toggleSelection(liveSelected, id)
                    selected = picked
                    groupUndo = null
                    search("", picked)
                }
            },
        )
    }
}

/** Up to this font scale the seats step shows "Seats" + "3/3"; above it only "Seats". */
private const val SEATS_HEADER_MAX_FONT_SCALE = 1.3f

private val BrutalSaver = Saver<BrutalOptions, BooleanArray>(
    save = { booleanArrayOf(it.negativePoints, it.bustMinus, it.stealBonus) },
    restore = { BrutalOptions(it[0], it[1], it[2]) },
)

private val GroupUndoSaver = Saver<GroupUndo?, LongArray>(
    save = { it?.save() },
    restore = { GroupUndo.restore(it) },
)

private val LongListSaver = Saver<List<Long>, LongArray>(save = { it.toLongArray() }, restore = { it.toList() })

private val DraftSaver = Saver<SeatingDraft?, LongArray>(
    save = { d -> d?.let(SeatingDraft::save) },
    restore = { SeatingDraft.restore(it) },
)

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun PickPlayersPreview() {
    Scan7Theme {
        PickPlayersScreen(SampleStoredPlayers, listOf(2, 3, 6), {}, {}, {}, {})
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun VengeanceGameStepPreview() {
    Scan7Theme {
        GameStepScreen(
            games = listOf(GameKind.FLIP7, GameKind.VENGEANCE),
            kind = GameKind.VENGEANCE,
            penalty = EnderPenalty.OFFICIAL,
            brutal = BrutalOptions.ALL.copy(bustMinus = false),
            onTie = TieRule.ONE_MORE_ROUND,
            target = 200,
            hint = null,
            canGo = true,
            onKind = {},
            onPenalty = {},
            onBrutal = {},
            onTieChange = {},
            onTargetChange = {},
            onNext = {},
            onBack = {},
        )
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun SeatingPreview() {
    Scan7Theme {
        val players = SampleStoredPlayers.take(4)
        val draft = SeatingDraft.of(players.map { it.id })
        SeatingScreen(players, draft.positions, RoundView.Table, 200, {}, { _, _ -> }, { _, _ -> }, {}, {})
    }
}
