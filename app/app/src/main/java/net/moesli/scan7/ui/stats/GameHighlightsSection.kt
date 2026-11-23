package net.moesli.scan7.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import net.moesli.scan7.R
import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.stats.RaceSeries
import net.moesli.scan7.stats.StoryArt
import net.moesli.scan7.stats.StoryCard
import net.moesli.scan7.stats.StoryTone
import net.moesli.scan7.stats.gameHighlights
import net.moesli.scan7.stats.gameStory
import net.moesli.scan7.stats.topHighlights
import net.moesli.scan7.ui.components.SectionLabel
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/** Game over's race chart and highlights: the same facts as the game's Rewind story. */
data class GameHighlightsUi(val race: RaceSeries, val winners: Set<Long>, val cards: List<StoryCard>, val players: Map<Long, Player>)

/** Highlights of a finished game; [past] = this phone's other games (personal bests; none for a joined copy). */
fun GameSnapshot.toHighlightsUi(past: List<GameState>): GameHighlightsUi {
    val h = gameHighlights(state, past)
    return GameHighlightsUi(h.race, h.winners.toSet(), gameStory(h) { players[it]?.name.orEmpty() }, players)
}

@Composable
fun GameHighlightsSection(ui: GameHighlightsUi, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s)) {
        if (ui.race.rounds >= 2) {
            SectionLabel(stringResource(R.string.stats_race), Modifier.semantics { heading() })
            RaceChartWithLegend(ui.race, ui.players, ui.winners)
            ui.cards.firstOrNull { it.art == StoryArt.RACE }?.let { race ->
                Text(listOfNotNull(race.value, race.line).map { it.resolve() }.joinToString(" · "), color = colors.textMuted, style = Scan7Type.text13)
            }
        }
        val facts = topHighlights(ui.cards)
        if (facts.isNotEmpty()) {
            SectionLabel(
                stringResource(R.string.gameover_highlights),
                Modifier.padding(top = Scan7Spacing.l, bottom = Scan7Spacing.xxs).semantics { heading() },
            )
            facts.forEach { f ->
                RecordRow(
                    f.kicker.resolve(),
                    f.players.mapNotNull { ui.players[it] },
                    f.value?.resolve().orEmpty(),
                    detail = f.detail?.resolve(),
                    bust = f.tone == StoryTone.BUST,
                )
            }
        }
    }
}
