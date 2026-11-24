package net.moesli.scan7.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.moesli.scan7.R
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.data.outlivingUi
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.stats.MIN_ROUNDS_FOR_RATE
import net.moesli.scan7.stats.PlayerStats
import net.moesli.scan7.stats.StatsFilter
import net.moesli.scan7.stats.StatsPeriod
import net.moesli.scan7.stats.StatsSummary
import net.moesli.scan7.stats.closedRounds
import net.moesli.scan7.stats.computeStats
import net.moesli.scan7.stats.countedSince
import net.moesli.scan7.ui.components.PlayerAvatar
import net.moesli.scan7.ui.components.LeaderBadge
import net.moesli.scan7.ui.components.Confirmations
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.Scan7ConfirmDialog
import net.moesli.scan7.ui.components.SecondaryButton
import net.moesli.scan7.ui.components.ScreenHeader
import net.moesli.scan7.ui.components.SectionLabel
import net.moesli.scan7.ui.components.SegmentedChoice
import net.moesli.scan7.ui.components.avatarSizeForHeight
import net.moesli.scan7.ui.components.FitText
import net.moesli.scan7.ui.components.bottomButtonsInsets
import net.moesli.scan7.ui.components.centeredMaxWidth
import net.moesli.scan7.ui.components.headerInsets
import net.moesli.scan7.ui.components.scan7Clickable
import net.moesli.scan7.ui.home.rememberHomeDateFormat
import net.moesli.scan7.ui.round.ToastPanel
import net.moesli.scan7.ui.text.chipText
import net.moesli.scan7.ui.text.formatPoints
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.text.title
import net.moesli.scan7.ui.text.uiText
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/**
 * What every stats screen works on: this phone's own past games (joined copies belong to the host)
 * that count, i.e. ended [since] the last "Reset statistics" (`null` = all of them), and everyone in
 * them. [hidden] = the games from before it.
 */
data class StatsData(
    val games: List<GameState>,
    val players: Map<Long, Player>,
    val since: Long? = null,
    val hidden: List<GameState> = emptyList(),
) {
    val name: (Long) -> String get() = { players[it]?.name.orEmpty() }

    /** Nothing played counts (any more), but "Count all games" would bring games back. */
    val onlyHidden: Boolean get() = games.none { it.closedRounds.isNotEmpty() } && hidden.any { it.closedRounds.isNotEmpty() }

    companion object {
        fun of(past: List<GameSnapshot>, since: Long? = null): StatsData {
            val own = past.filter { !it.isJoined }
            val states = own.map { it.state }
            val counted = states.countedSince(since)
            // Every snapshot carries all players (GameRepository.pastGames), not only its own game's.
            val ids = counted.map { it.id }.toSet()
            return StatsData(counted, own.firstOrNull()?.players.orEmpty(), since, states.filter { it.id !in ids })
        }
    }
}

/** Own past games as [StatsData], `null` until the DB answered. */
@Composable
internal fun rememberStatsData(repository: GameRepository = AppGraph.repository(LocalContext.current)): StatsData? {
    val flow = remember(repository) {
        combine(repository.pastGames, repository.statsSince) { past, since -> StatsData.of(past, since) }.flowOn(Dispatchers.Default)
    }
    val data by flow.collectAsStateWithLifecycle(initialValue = null)
    return data
}

/** [computeStats] off the main thread; keeps the last result while a new filter is computed. */
@Composable
internal fun rememberStats(data: StatsData?, filter: StatsFilter): StatsSummary? {
    val summary by produceState<StatsSummary?>(null, data, filter) {
        if (data != null) value = withContext(Dispatchers.Default) { computeStats(data.games, filter) }
    }
    return summary
}

@Composable
fun StatsRoute(onBack: () -> Unit, onPlayer: (id: Long, filter: StatsFilter) -> Unit, onRewind: (StatsFilter) -> Unit) {
    var kind by rememberSaveable { mutableStateOf<GameKind?>(null) }
    var period by rememberSaveable { mutableStateOf(StatsPeriod.ALL_TIME) }
    val filter = StatsFilter(kind, period)
    val repository = AppGraph.repository(LocalContext.current)
    val data = rememberStatsData(repository)
    val summary = rememberStats(data, filter)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val countedAll = stringResource(R.string.stats_counted_all)
    val undo = stringResource(R.string.action_undo)
    val onFilter = { f: StatsFilter -> kind = f.kind; period = f.period }
    if (data == null || summary == null) {
        Box(Modifier.fillMaxSize().background(Scan7Theme.colors.ground))
        return
    }
    StatsScreen(
        summary = summary,
        players = data.players,
        since = data.since,
        onReset = {
            // The filters may hide themselves with fewer games: nothing stays filtered out of sight.
            onFilter(StatsFilter())
            // Its Undo would bring an older date back.
            snackbar.currentSnackbarData?.dismiss()
            scope.launch { runCatching { outlivingUi { repository.resetStats() } } }
        },
        onCountAll = {
            val before = data.since
            scope.launch {
                runCatching { outlivingUi { repository.setStatsSince(null) } }.onFailure { return@launch }
                // Not asked first, so it can be taken back: the date isn't lost.
                val result = snackbar.showSnackbar(countedAll, undo, duration = SnackbarDuration.Long)
                if (result == SnackbarResult.ActionPerformed) {
                    onFilter(StatsFilter()) // as in onReset
                    runCatching { outlivingUi { repository.setStatsSince(before) } }
                }
            }
        },
        snackbar = snackbar,
        onFilter = onFilter,
        onBack = onBack,
        onPlayer = { onPlayer(it, filter) },
        onRewind = { onRewind(filter) },
    )
}

/**
 * Stats (docs/dev/STATS.md): filters (game, all time | last night), totals, Rewind, the podium and
 * the wins ranking (tap = that player's page), bust rates and the records. At the very end "Reset
 * statistics" ([onReset], asks first); after one, [since] shows on top with "Count all games"
 * ([onCountAll]).
 */
@Composable
fun StatsScreen(
    summary: StatsSummary,
    players: Map<Long, Player>,
    onFilter: (StatsFilter) -> Unit,
    onBack: () -> Unit,
    onPlayer: (Long) -> Unit,
    onRewind: () -> Unit,
    modifier: Modifier = Modifier,
    since: Long? = null,
    onReset: () -> Unit = {},
    onCountAll: () -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    Box(modifier.fillMaxSize().background(Scan7Theme.colors.ground)) {
        StatsContent(summary, players, onFilter, onBack, onPlayer, onRewind, since, onReset, onCountAll)
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).centeredMaxWidth().padding(horizontal = Scan7Spacing.screenMargin).bottomButtonsInsets(),
        ) { ToastPanel(it.visuals.message, it.visuals.actionLabel, it.visuals.actionLabel.orEmpty(), onAction = it::performAction) }
    }
}

@Composable
private fun StatsContent(
    summary: StatsSummary,
    players: Map<Long, Player>,
    onFilter: (StatsFilter) -> Unit,
    onBack: () -> Unit,
    onPlayer: (Long) -> Unit,
    onRewind: () -> Unit,
    since: Long?,
    onReset: () -> Unit,
    onCountAll: () -> Unit,
) {
    val colors = Scan7Theme.colors
    val dates = rememberHomeDateFormat()
    val now = remember { System.currentTimeMillis() }
    val sinceText = since?.let { stringResource(R.string.stats_since, dates.date(it, withYear = true)) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    if (confirmReset) {
        Scan7ConfirmDialog(
            Confirmations.resetStats(),
            onConfirm = {
                confirmReset = false
                onReset()
            },
            onCancel = { confirmReset = false },
        )
    }
    Column(
        Modifier
            .fillMaxSize()
            .centeredMaxWidth()
            .padding(horizontal = Scan7Spacing.screenMargin),
    ) {
        ScreenHeader(stringResource(R.string.stats_title), onBack, Modifier.headerInsets())
        if (summary.nights.isEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.l, Alignment.CenterVertically),
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding(),
            ) {
                val empty = stringResource(if (since == null) R.string.stats_empty else R.string.stats_empty_since)
                Text(empty, color = colors.textMuted, style = Scan7Type.text15, textAlign = TextAlign.Center)
                if (sinceText != null) {
                    Text(sinceText, color = colors.textMuted, style = Scan7Type.text13, textAlign = TextAlign.Center)
                    SecondaryButton(stringResource(R.string.stats_count_all), onCountAll, Modifier.fillMaxWidth(), height = Scan7Spacing.minTouch + Scan7Spacing.s)
                }
            }
            return@Column
        }
        val records = recordRows(summary, players, dates, now)
        LazyColumn(
            contentPadding = PaddingValues(top = Scan7Spacing.l, bottom = Scan7Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            if (sinceText != null) item(key = "since") { SinceLine(sinceText, onCountAll) }
            item(key = "filters") { Filters(summary, onFilter, summary.lastNight?.let { dates.day(it.start, now) }, since) }
            item(key = "tiles") { Tiles(summary, Modifier.padding(top = Scan7Spacing.s)) }
            item(key = "rewind") {
                val label = when {
                    summary.filter.period == StatsPeriod.LAST_NIGHT -> R.string.stats_rewind_night
                    since != null -> R.string.stats_rewind_since
                    else -> R.string.stats_rewind_all
                }
                PrimaryButton(
                    stringResource(label),
                    onRewind,
                    Modifier.fillMaxWidth().padding(top = Scan7Spacing.s),
                    height = Scan7Spacing.minTouch + Scan7Spacing.s,
                )
            }
            val ranked = summary.players.filter { it.games > 0 }
            if (ranked.isNotEmpty()) {
                item(key = "wins-label") { Section(stringResource(R.string.stats_leaderboard)) }
                val podium = ranked.take(3).filter { it.wins > 0 }
                if (podium.size == 3) item(key = "podium") { Podium(podium, players, onPlayer) }
                items(ranked, key = { "wins-${it.playerId}" }) { p -> WinsRow(p, players, onPlayer, topWins = ranked.first().wins) }
            }
            val rated = summary.players.filter { it.bustRounds >= MIN_ROUNDS_FOR_RATE }.sortedByDescending { it.bustRate }
            if (rated.isNotEmpty()) {
                item(key = "bust-label") {
                    Column {
                        Section(stringResource(R.string.stats_bust_rate))
                        Text(stringResource(R.string.stats_bust_rate_hint, MIN_ROUNDS_FOR_RATE), color = colors.textMuted, style = Scan7Type.text12)
                    }
                }
                items(rated, key = { "bust-${it.playerId}" }) { BustRow(it, players, onPlayer) }
            }
            if (records.isNotEmpty()) {
                item(key = "records-label") { Section(stringResource(R.string.stats_records)) }
                items(records, key = { "record-${it.label}" }) { r -> RecordRow(r.label, r.players, r.value, detail = r.detail, bust = r.bust) }
            }
            item(key = "reset") {
                Box(Modifier.fillMaxWidth().padding(top = Scan7Spacing.l), contentAlignment = Alignment.Center) {
                    QuietAction(stringResource(R.string.stats_reset), { confirmReset = true }, colors.textMuted)
                }
            }
        }
    }
}

/** After a reset: "Since Nov 23, 2026" and its undo (below each other when they don't fit in a line). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SinceLine(since: String, onCountAll: () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(since, color = Scan7Theme.colors.textMuted, style = Scan7Type.text13)
        QuietAction(stringResource(R.string.stats_count_all), onCountAll, Scan7Theme.colors.accent)
    }
}

/** A text action that wraps (unlike [net.moesli.scan7.ui.components.TextLinkButton], cut at large font scales), flush with its neighbours. */
@Composable
private fun QuietAction(text: String, onClick: () -> Unit, color: Color) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = Scan7Spacing.minTouch)
            .clip(RoundedCornerShape(Scan7Radii.iconButton))
            .scan7Clickable(onClick),
    ) { Text(text, color = color, style = Scan7Type.text13, textAlign = TextAlign.Center) }
}

@Composable
private fun Section(text: String) =
    SectionLabel(text, Modifier.padding(top = Scan7Spacing.l, bottom = Scan7Spacing.xxs).semantics { heading() })

@Composable
private fun Filters(summary: StatsSummary, onFilter: (StatsFilter) -> Unit, night: String?, since: Long?) {
    val filter = summary.filter
    Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s)) {
        if (summary.nights.size > 1) {
            SegmentedChoice(
                options = StatsPeriod.entries,
                selected = filter.period,
                label = {
                    uiText(
                        when {
                            it == StatsPeriod.LAST_NIGHT -> R.string.stats_period_night
                            // After a reset it isn't all the time.
                            since != null -> R.string.story_all_games
                            else -> R.string.stats_period_all
                        },
                    )
                },
                onSelect = { onFilter(filter.copy(period = it)) },
            )
            // Which night that is (of the chosen game): shown while it is the filter.
            if (filter.period == StatsPeriod.LAST_NIGHT && night != null) {
                Text(night, color = Scan7Theme.colors.textMuted, style = Scan7Type.text12, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
        if (summary.kinds.size > 1) {
            SegmentedChoice(
                options = listOf<GameKind?>(null) + summary.kinds,
                selected = filter.kind,
                label = { it?.title() ?: uiText(R.string.stats_kind_all) },
                onSelect = { onFilter(filter.copy(kind = it)) },
            )
        }
    }
}

@Composable
private fun Tiles(summary: StatsSummary, modifier: Modifier) {
    val games = stringResource(R.string.stats_games)
    val rounds = stringResource(R.string.stats_rounds)
    val busts = stringResource(R.string.stats_busts)
    val flips = stringResource(R.string.stats_flip7s)
    val tiles = mutableListOf<@Composable (Modifier) -> Unit>(
        { StatTile(games, summary.games.toString(), it) },
        { StatTile(rounds, summary.rounds.toString(), it) },
    )
    if (summary.players.any { it.bustRounds > 0 }) {
        tiles += { StatTile(busts, summary.busts.toString(), it, bust = true) }
        tiles += { StatTile(flips, summary.flip7s.toString(), it) }
    }
    TileGrid(tiles, modifier)
}

/** The top three as a podium (2nd, 1st, 3rd): avatar, wins and a step in the player's color. */
@Composable
private fun Podium(top: List<PlayerStats>, players: Map<Long, Player>, onPlayer: (Long) -> Unit) {
    val colors = Scan7Theme.colors
    val grow by rememberGrow()
    // The steps' heights follow the wins, so a tie is level.
    val steps = listOf(1, 0, 2).map { i -> top[i] to 48.dp + 56.dp * (top[i].wins.toFloat() / top[0].wins) }
    // Decorative: the rows below say the same and open the pages for TalkBack too.
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.fillMaxWidth().padding(vertical = Scan7Spacing.s).clearAndSetSemantics { },
    ) {
        for ((stats, height) in steps) {
            // Everyone with the most wins is first (a tie has several crowns).
            val first = stats.wins == top[0].wins
            val player = players[stats.playerId] ?: continue
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
                modifier = Modifier.weight(1f).scan7Clickable({ onPlayer(stats.playerId) }),
            ) {
                Box {
                    PlayerAvatar(player.avatar, avatarSizeForHeight(if (first) 64.dp else 48.dp))
                    if (first) LeaderBadge(Modifier.align(Alignment.TopEnd), size = 28.dp)
                }
                FitText(player.name, Scan7Type.text13, color = colors.text, textAlign = TextAlign.Center)
                PodiumStep(stats.wins, first, height * (0.3f + 0.7f * grow))
            }
        }
    }
}

@Composable
private fun PodiumStep(wins: Int, first: Boolean, height: Dp) {
    val colors = Scan7Theme.colors
    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(topStart = Scan7Radii.card, topEnd = Scan7Radii.card))
            .background(if (first) colors.accent else colors.accentTint),
    ) {
        Text(
            wins.toString(),
            color = if (first) colors.onAccent else colors.accentText,
            style = Scan7Type.total24,
            modifier = Modifier.padding(top = Scan7Spacing.s),
        )
    }
}

@Composable
private fun WinsRow(p: PlayerStats, players: Map<Long, Player>, onPlayer: (Long) -> Unit, topWins: Int) {
    val player = players[p.playerId] ?: return
    val grow by rememberGrow()
    val rate = p.winRate ?: 0
    val description = stringResource(R.string.stats_leader_description, player.name, p.wins, p.games, rate)
    PlayerRowButton(player, description, onPlayer = { onPlayer(p.playerId) }) {
        RankedBarRow(
            player,
            // The bar is the number next to it: wins, the leader's full width (the rate is in the text).
            fraction = if (topWins == 0) 0f else p.wins.toFloat() / topWins * grow,
            barColor = Scan7Theme.colors.accent,
            value = p.wins.toString(),
            sub = pluralStringResource(R.plurals.story_games, p.games, p.games) + " · " + stringResource(R.string.stats_percent, rate),
            crown = p.wins > 0 && p.wins == topWins,
        )
    }
}

@Composable
private fun BustRow(p: PlayerStats, players: Map<Long, Player>, onPlayer: (Long) -> Unit) {
    val player = players[p.playerId] ?: return
    val grow by rememberGrow()
    val rate = p.bustRate ?: 0
    val description = stringResource(R.string.stats_bust_rate_description, player.name, p.busts, p.bustRounds, rate)
    PlayerRowButton(player, description, onPlayer = { onPlayer(p.playerId) }) {
        RankedBarRow(
            player,
            fraction = rate / 100f * grow,
            barColor = Scan7Theme.colors.bust,
            value = stringResource(R.string.stats_percent, rate),
            sub = stringResource(R.string.story_bust_count, p.busts),
            valueColor = Scan7Theme.colors.bust,
        )
    }
}

/** A whole row as one button opening [player]'s page. */
@Composable
private fun PlayerRowButton(player: Player, description: String, onPlayer: () -> Unit, content: @Composable () -> Unit) {
    val open = stringResource(R.string.stats_player_open, player.name)
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(Scan7Radii.iconButton))
            .scan7Clickable(onPlayer)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick(open) { onPlayer(); true }
            },
    ) { content() }
}

/** One line of the records list. */
internal data class RecordUi(val label: String, val players: List<Player>, val value: String, val detail: String? = null, val bust: Boolean = false)

@Composable
internal fun recordRows(summary: StatsSummary, players: Map<Long, Player>, dates: net.moesli.scan7.ui.home.HomeDateFormat, now: Long): List<RecordUi> {
    val r = summary.records
    val rows = mutableListOf<RecordUi>()
    fun who(vararg ids: Long) = ids.toList().mapNotNull { players[it] }
    r.bestRound?.let {
        rows += RecordUi(
            stringResource(R.string.stats_record_best_round),
            who(it.playerId),
            formatPoints(it.points),
            stringResource(R.string.stats_round_of_game, it.round, dates.day(it.at, now)),
        )
    }
    r.highestTotal?.let {
        rows += RecordUi(
            stringResource(if (summary.lowestWins) R.string.stats_record_lowest_total else R.string.stats_record_highest_total),
            who(it.playerId),
            formatPoints(it.points),
            dates.day(it.at, now),
        )
    }
    r.biggestComeback?.let {
        rows += RecordUi(
            stringResource(R.string.stats_record_comeback),
            who(it.playerId),
            formatPoints(-it.behind),
            stringResource(R.string.story_detail_behind, it.round) + " · " + dates.day(it.at, now),
        )
    }
    r.closestFinish?.let {
        rows += RecordUi(
            stringResource(R.string.stats_record_closest),
            who(it.winner, it.runnerUp),
            "+${it.margin}",
            stringResource(R.string.stats_value_won_by, pluralStringResource(R.plurals.points, it.margin, formatPoints(it.margin))),
        )
    }
    r.longestHotStreak?.let {
        rows += RecordUi(stringResource(R.string.stats_record_hot_streak), who(it.playerId), pluralStringResource(R.plurals.rounds, it.length, it.length))
    }
    r.longestBustStreak?.let {
        rows += RecordUi(
            stringResource(R.string.stats_record_bust_streak),
            who(it.playerId),
            stringResource(R.string.story_bust_count, it.length),
            pluralStringResource(R.plurals.stats_value_in_a_row, it.length, it.length),
            bust = true,
        )
    }
    r.mostFlip7s?.let { rows += RecordUi(stringResource(R.string.stats_record_flip7s), who(it.playerId), it.count.toString()) }
    r.rivals?.let { rows += RecordUi(stringResource(R.string.stats_record_rivals), who(it.player, it.opponent), stringResource(R.string.stats_score, it.ahead, it.behind)) }
    r.luckyCard?.let {
        rows += RecordUi(
            stringResource(R.string.stats_record_lucky),
            emptyList(),
            it.card.chipText().resolve(),
            pluralStringResource(R.plurals.story_lucky, it.count, it.count),
        )
    }
    return rows
}
