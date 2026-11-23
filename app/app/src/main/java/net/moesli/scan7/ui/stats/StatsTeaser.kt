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

/** Home's stats card: the last game night ([night] = its start): [played] games (or rounds), who won most ([won], spoken as [wonSpoken]). */
data class StatsTeaserUi(val night: Long, val played: UiText, val won: UiText?, val wonSpoken: UiText?, val top: List<Player>)

/** The teaser for [data], `null` while nothing was played. Several players tied for the most wins are all named (up to two). */
fun statsTeaser(data: StatsData): StatsTeaserUi? {
    val s = computeStats(data.games, StatsFilter(period = StatsPeriod.LAST_NIGHT))
    val night = s.lastNight ?: return null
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

/** [quiet] = next to the Resume card, which is the more important one: the plain surface instead of the accent tint. */
@Composable
fun StatsTeaserCard(ui: StatsTeaserUi, now: Long, dates: HomeDateFormat, onOpen: () -> Unit, modifier: Modifier = Modifier, quiet: Boolean = false) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.card)
    val title = stringResource(R.string.stats_title)
    val day = dates.day(ui.night, now)
    val played = ui.played.resolve()
    val won = ui.won?.resolve()
    val spoken = listOfNotNull(title, stringResource(R.string.stats_night_date, day), played, ui.wonSpoken?.resolve()).joinToString(". ")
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
            Text(listOfNotNull(day, played, won).joinToString(" · "), color = colors.text, style = Scan7Type.text14)
        }
        ChevronRightIcon(if (quiet) colors.textMuted else colors.accentText, size = 20.dp)
    }
}
