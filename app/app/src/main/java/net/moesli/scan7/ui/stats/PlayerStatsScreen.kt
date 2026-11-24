package net.moesli.scan7.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.moesli.scan7.R
import net.moesli.scan7.game.Player
import net.moesli.scan7.stats.FormGame
import net.moesli.scan7.stats.HeadToHead
import net.moesli.scan7.stats.PlayerStats
import net.moesli.scan7.stats.RoundBuckets
import net.moesli.scan7.stats.StatsFilter
import net.moesli.scan7.stats.StatsPeriod
import net.moesli.scan7.stats.StatsSummary
import net.moesli.scan7.ui.components.CrownIcon
import net.moesli.scan7.ui.components.FitText
import net.moesli.scan7.ui.components.PlayerAvatar
import net.moesli.scan7.ui.components.ScreenHeader
import net.moesli.scan7.ui.components.SectionLabel
import net.moesli.scan7.ui.components.avatarSizeForHeight
import net.moesli.scan7.ui.components.centeredMaxWidth
import net.moesli.scan7.ui.components.colorValue
import net.moesli.scan7.ui.components.headerInsets
import net.moesli.scan7.ui.gameover.ordinal
import net.moesli.scan7.ui.home.rememberHomeDateFormat
import net.moesli.scan7.ui.text.formatPoints
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.text.title
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type
import java.util.Locale

@Composable
fun PlayerStatsRoute(playerId: Long, filter: StatsFilter, onBack: () -> Unit) {
    val data = rememberStatsData()
    val summary = rememberStats(data, filter)
    val player = data?.players?.get(playerId)
    if (data == null || summary == null || player == null) {
        Box(Modifier.fillMaxSize().background(Scan7Theme.colors.ground))
        return
    }
    PlayerStatsScreen(player, summary, data.players, onBack, since = data.since)
}

/**
 * One player's stats with the Stats screen's filter: key numbers, the last games' places, how
 * their rounds end (BUST or points in tens), records and head-to-head.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerStatsScreen(player: Player, summary: StatsSummary, players: Map<Long, Player>, onBack: () -> Unit, modifier: Modifier = Modifier, since: Long? = null) {
    val colors = Scan7Theme.colors
    val stats = summary.player(player.id)
    Column(
        modifier
            .fillMaxSize()
            .background(colors.ground)
            .centeredMaxWidth()
            .padding(horizontal = Scan7Spacing.screenMargin),
    ) {
        val night = summary.lastNight?.takeIf { summary.filter.period == StatsPeriod.LAST_NIGHT }
            ?.let { stringResource(R.string.stats_night_date, rememberHomeDateFormat().day(it.start, System.currentTimeMillis())) }
        val counted = since?.takeIf { night == null }?.let { stringResource(R.string.stats_since, rememberHomeDateFormat().date(it, withYear = true)) }
        ScreenHeader(
            stringResource(R.string.stats_title),
            onBack,
            Modifier.headerInsets(),
            subtitle = listOfNotNull(summary.filter.kind?.title()?.resolve(), night, counted).joinToString(" · ").ifEmpty { null },
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.l),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(top = Scan7Spacing.l, bottom = Scan7Spacing.xl),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.l), verticalAlignment = Alignment.CenterVertically) {
                PlayerAvatar(player.avatar, avatarSizeForHeight(72.dp))
                FitText(player.name, Scan7Type.roundNumberList, Modifier.weight(1f).semantics { heading() }, color = colors.text, maxLines = 2, minSize = 16.dp)
            }
            if (stats == null || stats.rounds == 0) {
                Text(stringResource(R.string.stats_player_no_games), color = colors.textMuted, style = Scan7Type.text15)
                return@Column
            }
            KeyNumbers(stats)
            if (stats.form.isNotEmpty()) {
                Part(stringResource(R.string.stats_player_form)) { FormChips(stats.form) }
            } else {
                Text(stringResource(R.string.stats_player_no_games), color = colors.textMuted, style = Scan7Type.text13)
            }
            if (stats.pointRounds > 0 && !summary.lowestWins) Part(stringResource(R.string.stats_player_round_results)) { Histogram(stats.buckets, player) }
            PlayerRecords(stats, player, summary.lowestWins)
            if (stats.headToHead.isNotEmpty()) {
                Part(stringResource(R.string.stats_player_h2h)) {
                    stats.headToHead.forEach { h -> players[h.opponent]?.let { HeadToHeadRow(player, it, h) } }
                }
            }
        }
    }
}

@Composable
private fun Part(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s)) {
        SectionLabel(title, Modifier.semantics { heading() })
        content()
    }
}

@Composable
private fun KeyNumbers(stats: PlayerStats) {
    val wins = stringResource(R.string.stats_leaderboard)
    val winRate = stringResource(R.string.stats_player_win_rate)
    val perRound = stringResource(R.string.stats_player_points_per_round)
    val bustRate = stringResource(R.string.stats_bust_rate)
    val winsValue = stringResource(R.string.stats_wins_of, stats.wins, stats.games)
    val tiles = mutableListOf<@Composable (Modifier) -> Unit>()
    if (stats.games > 0) {
        tiles += { StatTile(wins, winsValue, it) }
        tiles += { StatTile(winRate, stringResource(R.string.stats_percent, stats.winRate ?: 0), it) }
    }
    stats.pointsPerRound?.let { v ->
        // One decimal with the app language's separator ("15.2" / "15,2").
        val locale: Locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
        val text = String.format(locale, "%.1f", v).replace('-', '−')
        tiles += { StatTile(perRound, text, it) }
    }
    stats.bustRate?.let { rate -> tiles += { StatTile(bustRate, stringResource(R.string.stats_percent, rate), it, bust = true) } }
    TileGrid(tiles)
}

/** The places of the last games, newest first; a won game is filled with the accent and has the crown. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormChips(form: List<FormGame>) {
    val colors = Scan7Theme.colors
    val won = stringResource(R.string.stats_player_form_won)
    val spoken = form.map { ordinal(it.rank).resolve() + if (it.won) " ($won)" else "" }.joinToString(", ")
    val description = stringResource(R.string.stats_player_form_description, spoken)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
        modifier = Modifier.clearAndSetSemantics { contentDescription = description },
    ) {
        for (g in form) {
            val shape = RoundedCornerShape(Scan7Radii.tagRow)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 40.dp)
                    .background(if (g.won) colors.accent else colors.surface, shape)
                    .border(1.5.dp, if (g.won) colors.accent else colors.line, shape)
                    .padding(Scan7Spacing.xs),
            ) {
                if (g.won) CrownIcon(colors.onAccent, size = 14.dp)
                Text(ordinal(g.rank).resolve(), color = if (g.won) colors.onAccent else colors.text, style = Scan7Type.text13, maxLines = 1)
                if (!g.won) Text("/${g.players}", color = colors.textMuted, style = Scan7Type.text10, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Histogram(b: RoundBuckets, player: Player) {
    val colors = Scan7Theme.colors
    val grow by rememberGrow()
    val bust = stringResource(R.string.bust_word)
    val limits = RoundBuckets.LIMITS
    val labels = limits.mapIndexed { i, from -> if (i == 0) "<${limits[1]}" else if (i == limits.lastIndex) "$from+" else "$from–${limits[i + 1] - 1}" }
    val spokenLabels = labels.mapIndexed { i, l -> if (i == 0) stringResource(R.string.stats_bucket_below, limits[1]) else l }
    val columns = (if (b.busts > 0) listOf(bust to b.busts) else emptyList()) + spokenLabels.zip(b.scored)
    val description = columns.map { (label, n) -> stringResource(R.string.stats_bucket_description, label, n) }.joinToString(", ")
    val max = (b.scored + b.busts).max().coerceAtLeast(1)
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
    ) {
        if (b.busts > 0) HistogramColumn(bust, b.busts, grow * b.busts / max, colors.bust, Modifier.weight(1f), labelColor = colors.bust)
        labels.forEachIndexed { i, label ->
            HistogramColumn(label, b.scored[i], grow * b.scored[i] / max, colors.accent, Modifier.weight(1f))
        }
    }
}

@Composable
private fun PlayerRecords(stats: PlayerStats, player: Player, lowestWins: Boolean) {
    val dates = rememberHomeDateFormat()
    val now = remember { System.currentTimeMillis() }
    val who = listOf(player)
    Part(stringResource(R.string.stats_records)) {
        stats.bestRound?.let {
            RecordRow(stringResource(R.string.stats_record_best_round), emptyList(), formatPoints(it.points), detail = stringResource(R.string.stats_round_of_game, it.round, dates.day(it.at, now)))
        }
        stats.highestTotal?.let {
            RecordRow(
                stringResource(if (lowestWins) R.string.stats_record_lowest_total else R.string.stats_record_highest_total),
                emptyList(),
                formatPoints(it.points),
                detail = dates.day(it.at, now),
            )
        }
        stats.longestHotStreak?.takeIf { it.length >= 2 }?.let {
            RecordRow(stringResource(R.string.stats_record_hot_streak), emptyList(), pluralStringResource(R.plurals.rounds, it.length, it.length))
        }
        stats.longestBustStreak?.takeIf { it.length >= 2 }?.let {
            RecordRow(
                stringResource(R.string.stats_record_bust_streak),
                emptyList(),
                stringResource(R.string.story_bust_count, it.length),
                detail = pluralStringResource(R.plurals.stats_value_in_a_row, it.length, it.length),
                bust = true,
            )
        }
        if (stats.flip7s > 0) RecordRow(stringResource(R.string.stats_flip7s), emptyList(), stats.flip7s.toString())
    }
}

/** "Bo · 3–1" over a bar of the games the player finished ahead in (of all against Bo). */
@Composable
private fun HeadToHeadRow(player: Player, opponent: Player, h: HeadToHead) {
    val description = stringResource(R.string.stats_h2h_description, opponent.name, h.ahead, h.behind, h.even)
    RankedBarRow(
        opponent,
        fraction = if (h.games == 0) 0f else h.ahead.toFloat() / h.games,
        barColor = Scan7Theme.colors.accent,
        value = stringResource(R.string.stats_score, h.ahead, h.behind),
        modifier = Modifier.clearAndSetSemantics { contentDescription = description },
    )
}
