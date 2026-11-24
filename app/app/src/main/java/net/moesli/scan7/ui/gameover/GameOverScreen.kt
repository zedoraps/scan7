package net.moesli.scan7.ui.gameover

import net.moesli.scan7.ui.text.formatPoints
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.resolve
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import net.moesli.scan7.R
import net.moesli.scan7.ui.components.ContentWithBottomBar
import net.moesli.scan7.ui.components.sampleAvatar
import net.moesli.scan7.ui.components.avatarSizeForHeight
import net.moesli.scan7.ui.components.PlayerAvatar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import net.moesli.scan7.ui.components.Scan7ConfirmDialog
import net.moesli.scan7.ui.components.WarningButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.SoloResult
import net.moesli.scan7.ui.text.bestLine
import net.moesli.scan7.ui.text.headline
import net.moesli.scan7.ui.components.LeaderBadge
import net.moesli.scan7.ui.components.PlayerUi
import net.moesli.scan7.ui.components.adjustmentText
import net.moesli.scan7.ui.components.ScoreRing
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.SecondaryButton
import net.moesli.scan7.ui.components.FitText
import net.moesli.scan7.ui.components.SectionLabel
import net.moesli.scan7.ui.components.TextLinkButton
import net.moesli.scan7.ui.components.bottomButtonsInsets
import net.moesli.scan7.ui.components.centeredMaxWidth
import net.moesli.scan7.ui.components.headerInsets
import net.moesli.scan7.ui.components.openCardShadow
import net.moesli.scan7.ui.components.scan7Clickable
import net.moesli.scan7.ui.players.playerUis
import net.moesli.scan7.ui.stats.GameHighlightsSection
import net.moesli.scan7.ui.stats.GameHighlightsUi
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/** One line of the final standings. */
data class StandingUi(val playerId: Long, val rank: Int, val player: PlayerUi, val isWinner: Boolean, val left: Boolean = false)

/** Game over (10) state: [standings] best first (shared ranks on ties). */
data class GameOverUi(
    val gameId: Long,
    val rounds: Int,
    val target: Int,
    val standings: List<StandingUi>,
    /** A solo game (one player): its rounds to the target and the best result so far; `null` = a game with others. */
    val solo: SoloResult? = null,
) {
    val winners: List<StandingUi> get() = standings.filter { it.isWinner }

    /** "Ben wins" / "… share the win"; a solo game: "200 in 7 rounds". */
    val headline: UiText get() = solo?.headline() ?: winnerHeadline(winners.map { it.player.name })
}

/** Game over data for a finished game; [solo] = its solo result ([net.moesli.scan7.game.soloResult]) for a solo game. */
fun GameSnapshot.toGameOverUi(solo: SoloResult? = null): GameOverUi {
    val uis = state.everyoneIds.zip(state.playerUis(players, ids = state.everyoneIds)).toMap()
    return GameOverUi(
        gameId = state.id,
        rounds = state.rounds.size,
        target = state.target,
        standings = standingsOf(state).map { s -> StandingUi(s.playerId, s.rank, uis.getValue(s.playerId).copy(isLeader = s.isWinner), s.isWinner, s.left) },
        solo = solo,
    )
}

/**
 * The host's Game over while it shares the game (docs/dev/MULTI_DEVICE.md §2): the guests stay
 * connected and follow its next game. [phones] = guests connected now.
 */
data class HostNextUi(
    val phones: Int,
    /** Same players, same game and options, starts at once. */
    val onPlayAgain: () -> Unit,
    /** New game on the game step with these players (back to "Who's playing?" to change them). */
    val onNewGame: () -> Unit,
    /** Stop sharing (asked first on the screen): the guests are told the host is gone. */
    val onStopSharing: () -> Unit,
    /** Not sharing right now (idle, app restarted): Play again / New game continue it with the same code. */
    val paused: Boolean = false,
)

/**
 * A guest's Game over: [message] = "Waiting for the next game on Philip's phone…" ([waiting]) or why
 * the host is gone; once it is gone, [onStartOwn] / [onTakeOver] play on without it (`null` hides them).
 */
data class GuestNextUi(
    val message: String?,
    val waiting: Boolean,
    val onStartOwn: (() -> Unit)? = null,
    val onTakeOver: (() -> Unit)? = null,
)

/**
 * Game over (10): winner(s) big with their token (shared win on a tie), final standings, link to
 * the scoreboard, Home (secondary) and New game with the same players (primary). While sharing
 * ([hostNext]): Play again (primary) + New game… + Stop sharing; a guest ([guestNext]): the waiting
 * line, or the host-gone options.
 */
@Composable
fun GameOverScreen(
    state: GameOverUi,
    /** `null` hides it (a joined game: only the host starts the next game; the guest follows). */
    onNewGameSamePlayers: (() -> Unit)?,
    onHome: () -> Unit,
    onScoreboard: () -> Unit,
    modifier: Modifier = Modifier,
    /** A joined game: "Save players to my list" (U17) above Home; `null` hides it. */
    onSavePlayers: (() -> Unit)? = null,
    /** A joined game whose session still runs: **Leave game** next to Home ends it; `null` hides it. */
    onLeave: (() -> Unit)? = null,
    /** This phone shares the game: the guests come along to the next one ([HostNextUi]). */
    hostNext: HostNextUi? = null,
    /** A joined game: waiting for the host's next game, or the host is gone ([GuestNextUi]). */
    guestNext: GuestNextUi? = null,
    /** Race chart and highlights below the standings; `null` while they load. */
    highlights: GameHighlightsUi? = null,
    /** "Rewind this game" (the story); `null` hides it. */
    onRewind: (() -> Unit)? = null,
) {
    val colors = Scan7Theme.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.ground)
            .centeredMaxWidth()
            .padding(horizontal = Scan7Spacing.screenMargin),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .headerInsets()
                .fillMaxWidth()
                .heightIn(min = Scan7Spacing.headerHeight),
        ) {
            SectionLabel(
                stringResource(R.string.gameover_title, pluralStringResource(R.plurals.rounds, state.rounds, state.rounds)),
                Modifier.weight(1f),
            )
            TextLinkButton(stringResource(R.string.action_scoreboard), onScoreboard)
        }
        ContentWithBottomBar(
            bottomBar = {
                Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
                    if (hostNext != null) {
                        HostNextBar(hostNext, onHome)
                    } else if (guestNext != null) {
                        GuestNextBar(guestNext, onHome, onSavePlayers, onLeave)
                    } else if (onNewGameSamePlayers != null) {
                        SecondaryButton(stringResource(R.string.gameover_home), onHome, Modifier.width(88.dp), textStyle = Scan7Type.button.copy(fontSize = 13.sp))
                        NewGameButton(onNewGameSamePlayers, Modifier.weight(1f))
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
                            if (onSavePlayers != null) {
                                SecondaryButton(stringResource(R.string.save_players_action), onSavePlayers, Modifier.fillMaxWidth())
                            }
                            if (onLeave != null) {
                                // A guest: Home keeps following the host (its next game comes along); Leave ends that.
                                Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
                                    SecondaryButton(stringResource(R.string.gameover_home), onHome, Modifier.weight(1f))
                                    PrimaryButton(stringResource(R.string.menu_leave), onLeave, Modifier.weight(1f))
                                }
                            } else {
                                SecondaryButton(stringResource(R.string.gameover_home), onHome, Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            },
        ) { bottomPadding ->
            Column(
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xl),
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(top = Scan7Spacing.l, bottom = Scan7Spacing.l + bottomPadding),
            ) {
                val solo = state.solo
                if (solo != null) SoloOutcome(state, solo) else Winners(state)
                Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s)) {
                    SectionLabel(stringResource(R.string.gameover_standings), Modifier.padding(bottom = Scan7Spacing.xxs))
                    state.standings.forEach { StandingRow(it) }
                }
                if (onRewind != null && state.rounds > 0) {
                    SecondaryButton(
                        stringResource(R.string.gameover_rewind),
                        onRewind,
                        Modifier.fillMaxWidth(),
                        height = Scan7Spacing.minTouch + Scan7Spacing.s,
                    )
                }
                highlights?.let { GameHighlightsSection(it) }
            }
        }
    }
}

@Composable
private fun Winners(state: GameOverUi) {
    val colors = Scan7Theme.colors
    val winners = state.winners
    val shared = winners.size > 1
    val ringSize: Dp = when (winners.size) {
        1 -> 128.dp
        2 -> 96.dp
        else -> 72.dp
    }
    val avatarHeight = when (winners.size) {
        1 -> 64.dp
        2 -> 48.dp
        else -> 35.dp
    }
    val total = winners.firstOrNull()?.player?.total ?: 0
    val headline = state.headline.resolve()
    // "Lena wins with 88 points" / "Lena gewinnt mit 88 Punkten" (dative plural).
    val points = pluralStringResource(R.plurals.points_with, total, formatPoints(total))
    val description = if (winners.isEmpty()) headline else stringResource(R.string.gameover_headline_description, headline, points)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = description },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
            winners.take(5).forEach { w ->
                Box {
                    ScoreRing(1f, w.player.avatar, ringSize, avatarHeight)
                    LeaderBadge(
                        size = if (winners.size == 1) 32.dp else 24.dp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 2.dp, y = (-2).dp),
                    )
                }
            }
        }
        if (shared) SectionLabel(stringResource(R.string.gameover_shared), color = colors.accent)
        Text(
            headline,
            color = colors.text,
            style = if (shared) Scan7Type.total24 else Scan7Type.roundNumberList,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            // The visible line is nominative ("200 Punkte"); only the TalkBack sentence uses the dative.
            if (shared) pluralStringResource(R.plurals.gameover_points_each, total, formatPoints(total)) else pluralStringResource(R.plurals.points, total, formatPoints(total)),
            color = colors.accent,
            style = Scan7Type.total18,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * A solo game's result instead of the winner block: the player's ring (with the leader badge once
 * the target was reached), "SOLO CHALLENGE", "200 in 7 rounds" big, the total, and the best result
 * at this target ("New best! Before: 9 rounds" in cyan, else muted).
 */
@Composable
private fun SoloOutcome(state: GameOverUi, solo: SoloResult) {
    val colors = Scan7Theme.colors
    val player = state.standings.firstOrNull()?.player ?: return
    val headline = solo.headline().resolve()
    val best = solo.bestLine()?.resolve()
    val total = pluralStringResource(R.plurals.points, player.total, formatPoints(player.total))
    val label = stringResource(R.string.gameover_solo)
    val description = listOfNotNull(label, player.name, headline, total, best).joinToString(", ")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = description },
    ) {
        Box {
            ScoreRing(1f, player.avatar, 128.dp, 64.dp)
            if (solo.reached) {
                LeaderBadge(
                    size = 32.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-2).dp),
                )
            }
        }
        SectionLabel(label, color = colors.accent)
        Text(
            headline,
            color = colors.text,
            style = Scan7Type.roundNumberList,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(total, color = colors.accent, style = Scan7Type.total18, textAlign = TextAlign.Center)
        if (best != null) {
            Text(
                best,
                color = if (solo.isNewBest) colors.accent else colors.textMuted,
                style = Scan7Type.text15,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun StandingRow(s: StandingUi) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.card)
    val ink = if (s.isWinner) colors.text else colors.textDone
    // A player who left mid-game has no rank: "left" instead.
    val rank = if (s.left) stringResource(R.string.gameover_left) else ordinal(s.rank).resolve()
    val adjusted = s.player.adjustmentText()?.resolve()?.let { ", $it" }.orEmpty()
    val description = stringResource(R.string.gameover_standing_description, rank, s.player.name, pluralStringResource(R.plurals.points, s.player.total, formatPoints(s.player.total))) +
        adjusted + if (s.isWinner) stringResource(R.string.gameover_winner) else ""
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(if (s.isWinner) colors.surface else colors.surfaceDone, shape)
            .border(1.5.dp, if (s.isWinner) colors.line else colors.lineSubtleDone, shape)
            .padding(horizontal = Scan7Spacing.l)
            .clearAndSetSemantics {
                contentDescription = description
            },
    ) {
        // Min width keeps the column aligned; grows with a large font scale instead of breaking "1st".
        Text(rank, color = colors.textMuted, style = Scan7Type.text13, maxLines = 1, softWrap = false, modifier = Modifier.widthIn(min = 36.dp))
        PlayerAvatar(s.player.avatar, avatarSizeForHeight(27.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
        ) {
            FitText(s.player.name, Scan7Type.text15, color = ink, modifier = Modifier.weight(1f, fill = false))
            if (s.isWinner) LeaderBadge(size = 20.dp)
        }
        Text(formatPoints(s.player.total), color = ink, style = Scan7Type.total18, textAlign = TextAlign.End)
    }
}

/** Primary "SAME PLAYERS / New game" (two lines like Scan next). */
@Composable
private fun NewGameButton(onClick: () -> Unit, modifier: Modifier) {
    TwoLineButton(
        caps = stringResource(R.string.gameover_same_players),
        name = stringResource(R.string.action_new_game),
        description = stringResource(R.string.gameover_same_players_description),
        onClick = onClick,
        primary = true,
        modifier = modifier,
    )
}

/** A two-line bottom button ("PLAY AGAIN / Same game"): filled cyan ([primary]) or outlined. */
@Composable
private fun TwoLineButton(caps: String, name: String, description: String, onClick: () -> Unit, primary: Boolean, modifier: Modifier) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.button)
    val ink = if (primary) colors.onAccent else colors.text
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        modifier = modifier
            .heightIn(min = Scan7Spacing.bottomButtonsHeight)
            .clip(shape)
            .then(if (primary) Modifier.background(colors.accent) else Modifier.border(1.5.dp, colors.line, shape))
            .scan7Clickable(onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
            }
            .padding(horizontal = 16.dp),
    ) {
        // Shrink (dp floors) instead of losing "game" at large font scales.
        FitText(caps, Scan7Type.capsButton, color = if (primary) ink else colors.textMuted, minSize = 8.dp)
        FitText(name, Scan7Type.buttonName, color = ink, minSize = 12.dp)
    }
}

/**
 * The host's bottom bar while sharing: "3 phones stay connected", Play again (primary) next to New
 * game… (change players or options first), then Home and Stop sharing (asks first).
 */
@Composable
private fun HostNextBar(next: HostNextUi, onHome: () -> Unit) {
    val colors = Scan7Theme.colors
    var stopping by rememberSaveable { mutableStateOf(false) }
    val phones = when {
        next.paused -> stringResource(R.string.gameover_share_paused)
        next.phones == 0 -> stringResource(R.string.gameover_phones_none)
        else -> pluralStringResource(R.plurals.gameover_phones_stay, next.phones, next.phones)
    }
    Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
        Text(
            phones,
            color = colors.textMuted,
            style = Scan7Type.text13,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
            TwoLineButton(
                caps = stringResource(R.string.gameover_play_again),
                name = stringResource(R.string.gameover_play_again_sub),
                description = stringResource(R.string.gameover_play_again_description),
                onClick = next.onPlayAgain,
                primary = true,
                modifier = Modifier.weight(1f),
            )
            TwoLineButton(
                caps = stringResource(R.string.gameover_new_game_caps),
                name = stringResource(R.string.gameover_new_game_sub),
                description = stringResource(R.string.gameover_new_game_description),
                onClick = next.onNewGame,
                primary = false,
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
            // Smaller text: "Teilen beenden" next to the ⚠ fits half the width.
            val small = Scan7Type.button.copy(fontSize = 13.sp)
            SecondaryButton(stringResource(R.string.gameover_home), onHome, Modifier.weight(1f), height = Scan7Spacing.minTouch + 8.dp, textStyle = small)
            WarningButton(stringResource(R.string.share_stop), { stopping = true }, Modifier.weight(1f), height = Scan7Spacing.minTouch + 8.dp, textStyle = small)
        }
    }
    if (stopping) {
        Scan7ConfirmDialog(
            title = stringResource(R.string.share_stop_title),
            confirmLabel = stringResource(R.string.share_stop),
            body = stringResource(R.string.gameover_stop_body),
            destructive = true,
            onConfirm = {
                stopping = false
                next.onStopSharing()
            },
            onCancel = { stopping = false },
        )
    }
}

/**
 * A guest's bottom bar: waiting for the host's next game (Save players, Home, Leave game), or the
 * host is gone: why, New game with these players (primary), Take over as host, Home and Save players.
 */
@Composable
private fun GuestNextBar(next: GuestNextUi, onHome: () -> Unit, onSavePlayers: (() -> Unit)?, onLeave: (() -> Unit)?) {
    val colors = Scan7Theme.colors
    Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
        if (next.message != null) {
            Text(
                next.message,
                color = if (next.waiting) colors.textMuted else colors.text,
                style = Scan7Type.text15,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        val gone = next.onStartOwn != null || next.onTakeOver != null
        Text(
            stringResource(if (gone) R.string.gameover_go_on_body else R.string.gameover_waiting_hint),
            color = colors.textMuted,
            style = Scan7Type.text13,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        next.onStartOwn?.let { PrimaryButton(stringResource(R.string.gameover_start_own), it, Modifier.fillMaxWidth()) }
        next.onTakeOver?.let { SecondaryButton(stringResource(R.string.gameover_take_over), it, Modifier.fillMaxWidth()) }
        if (!gone && onSavePlayers != null) SecondaryButton(stringResource(R.string.save_players_action), onSavePlayers, Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
            SecondaryButton(stringResource(R.string.gameover_home), onHome, Modifier.weight(1f))
            if (gone && onSavePlayers != null) {
                SecondaryButton(stringResource(R.string.save_players_short), onSavePlayers, Modifier.weight(1f))
            } else if (onLeave != null) {
                SecondaryButton(stringResource(R.string.menu_leave), onLeave, Modifier.weight(1f))
            }
        }
    }
}

/** Demo / preview data: 4 players, one winner or a shared win. */
internal fun sampleGameOver(shared: Boolean = false): GameOverUi {
    val names = listOf("Ben", "Philip", "Anna", "Mia")
    val totals = if (shared) listOf(214, 214, 167, 140) else listOf(226, 205, 167, 140)
    val ranks = if (shared) listOf(1, 1, 3, 4) else listOf(1, 2, 3, 4)
    return GameOverUi(
        gameId = 1,
        rounds = 9,
        target = 200,
        standings = names.indices.map { i ->
            val win = ranks[i] == 1
            StandingUi(i.toLong() + 1, ranks[i], PlayerUi(names[i], sampleAvatar(names[i]), totals[i], isLeader = win), win)
        },
    )
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun GameOverPreview() {
    Scan7Theme { GameOverScreen(sampleGameOver(), {}, {}, {}) }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun GameOverSharedPreview() {
    Scan7Theme { GameOverScreen(sampleGameOver(shared = true), {}, {}, {}) }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun GameOverSoloPreview() {
    Scan7Theme {
        val one = sampleGameOver().standings.first().copy(rank = 1)
        val state = GameOverUi(1, 7, 200, listOf(one), SoloResult(one.playerId, GameKind.FLIP7, 200, 7, reached = true, previousBest = 9))
        GameOverScreen(state, {}, {}, {})
    }
}

@Preview(widthDp = 390)
@Composable
private fun StandingRowPreview() {
    Scan7Theme {
        Column(Modifier.background(Scan7Theme.colors.ground).padding(16.dp).openCardShadow(RoundedCornerShape(14.dp))) {
            StandingRow(sampleGameOver().standings[0])
        }
    }
}
