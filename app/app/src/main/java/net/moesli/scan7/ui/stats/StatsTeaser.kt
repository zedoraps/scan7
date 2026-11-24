package net.moesli.scan7.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import net.moesli.scan7.R
import net.moesli.scan7.game.Player
import net.moesli.scan7.stats.StatsFilter
import net.moesli.scan7.stats.StatsPeriod
import net.moesli.scan7.stats.StatsSummary
import net.moesli.scan7.stats.computeStats
import net.moesli.scan7.ui.components.ChevronRightIcon
import net.moesli.scan7.ui.components.SectionLabel
import net.moesli.scan7.ui.components.scan7Clickable
import net.moesli.scan7.ui.home.HomeDateFormat
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.text.uiPlural
import net.moesli.scan7.ui.text.uiText
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/**
 * Home's stats card: the last game night ([night] = its start): [played] games (or rounds), who won
 * most ([won], spoken as [wonSpoken]). Without a [night], [played] says that the next game counts
 * (after "Reset statistics"; the card stays the way to Stats and to counting all games again).
 */
data class StatsTeaserUi(val night: Long?, val played: UiText, val won: UiText?, val wonSpoken: UiText?, val top: List<Player>)

/** The stats of [data]'s last game night. */
fun lastNightStats(data: StatsData): StatsSummary = computeStats(data.games, StatsFilter(period = StatsPeriod.LAST_NIGHT))

/** The teaser for [data] ([s] = its last game night), `null` while nothing was played (a statistics reset doesn't hide it). Several players tied for the most wins are all named (up to two). */
fun statsTeaser(data: StatsData, s: StatsSummary = lastNightStats(data)): StatsTeaserUi? {
    val night = s.lastNight
        ?: return if (data.onlyHidden) StatsTeaserUi(null, uiText(R.string.stats_teaser_restart), null, null, emptyList()) else null
    val most = s.records.mostWins
    val names = most.map { data.name(it.playerId) }
    val wins = most.firstOrNull()?.count ?: 0
    val won = when (most.size) {
        0 -> null
        1 -> uiText(R.string.stats_teaser_won, names[0], wins)
        2 -> uiText(R.string.stats_teaser_won_each, UiText.Names(names), wins)
        else -> uiText(R.string.stats_teaser_won_many, most.size, wins)
    }
    val top = most.ifEmpty { null }?.map { it.playerId } ?: s.players.map { it.playerId }
    return StatsTeaserUi(
        night = night.start,
        played = if (s.games > 0) uiPlural(R.plurals.story_games, s.games) else uiPlural(R.plurals.rounds, s.rounds),
        won = won,
        wonSpoken = if (most.isEmpty()) null else uiText(R.string.stats_teaser_won_spoken, UiText.Names(names), wins),
        top = top.take(3).mapNotNull { data.players[it] },
    )
}

/** "Sat, Nov 21 · 4 games · Philip won 2". */
@Composable
internal fun StatsTeaserUi.line(dates: HomeDateFormat, now: Long): String =
    listOfNotNull(night?.let { dates.day(it, now) }, played.resolve(), won?.resolve()).joinToString(" · ")

@Composable
internal fun StatsTeaserUi.spoken(dates: HomeDateFormat, now: Long): String =
    listOfNotNull(night?.let { stringResource(R.string.stats_night_date, dates.day(it, now)) }, played.resolve(), wonSpoken?.resolve()).joinToString(". ")

/** [quiet] = next to the Resume card, which is the more important one: the plain surface instead of the accent tint. */
@Composable
fun StatsTeaserCard(ui: StatsTeaserUi, now: Long, dates: HomeDateFormat, onOpen: () -> Unit, modifier: Modifier = Modifier, quiet: Boolean = false) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.card)
    val title = stringResource(R.string.stats_title)
    val spoken = title + ". " + ui.spoken(dates, now)
    val open = stringResource(R.string.stats_open_action)
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(shape)
            .background(if (quiet) colors.surfaceDone else colors.accentTint)
            .border(1.5.dp, if (quiet) colors.lineSubtleDone else colors.line, shape)
            .scan7Clickable(onOpen)
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                onClick(open) { onOpen(); true }
            }
            .padding(horizontal = Scan7Spacing.l, vertical = Scan7Spacing.m),
    ) {
        AvatarStack(ui.top)
        Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs), modifier = Modifier.weight(1f)) {
            SectionLabel(title, color = if (quiet) colors.textMuted else colors.accentText)
            // "Sat, Nov 21 · 4 games · Philip won 2"
            Text(ui.line(dates, now), color = colors.text, style = Scan7Type.text14)
        }
        ChevronRightIcon(if (quiet) colors.textMuted else colors.accentText, size = 20.dp)
    }
}
