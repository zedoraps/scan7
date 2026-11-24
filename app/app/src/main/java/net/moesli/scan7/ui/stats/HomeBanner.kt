package net.moesli.scan7.ui.stats

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import net.moesli.scan7.R
import net.moesli.scan7.game.Player
import net.moesli.scan7.stats.BannerFact
import net.moesli.scan7.stats.StatsSummary
import net.moesli.scan7.stats.bannerCandidates
import net.moesli.scan7.stats.bannerDeck
import net.moesli.scan7.stats.bannerSeed
import net.moesli.scan7.stats.endedAt
import net.moesli.scan7.ui.components.FitText
import net.moesli.scan7.ui.components.PlayerAvatar
import net.moesli.scan7.ui.components.avatarSizeForHeight
import net.moesli.scan7.ui.components.cappedScale
import net.moesli.scan7.ui.components.rememberRemoveAnimations
import net.moesli.scan7.ui.components.scan7Clickable
import net.moesli.scan7.ui.home.HomeDateFormat
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type
import java.time.LocalDate
import kotlin.random.Random

/** Settings key: the banner's pause button ("true" = it stays on a fact until played again, also after a restart). */
const val HOME_BANNER_PAUSED_KEY = "home_banner_paused"

/** A fact stays this long. */
internal const val BANNER_FACT_MS = 6_000L

/** The banner stops by itself after this many rounds through its facts without a touch. */
internal const val BANNER_ROUNDS = 2

private const val BANNER_SLIDE_MS = 350

/** A pager page far from both ends: the facts go round and round in both directions. */
private const val BANNER_PAGES = 10_000

/** From this font scale on the avatars go above the sentence, which then gets the whole width. */
private const val STACKED_FONT_SCALE = 1.5f

/** Room for two overlapping avatars. */
private val AvatarColumn = 54.dp
private val DotsHeight = 28.dp

/** Next to a Resume card, where every dp counts. */
private val QuietDotsHeight = 20.dp
private val PauseGlyph = 12.dp

/** Stacked (large font scales), a sentence has at most this many lines and shrinks to fit. */
private const val MAX_STACKED_LINES = 3

/** One fact of the banner with its [players]. */
data class BannerFactUi(val fact: BannerFact, val players: List<Player>)

/**
 * The banner's facts for [data], in this app start's and day's order; fewer than two = the plain stats
 * card. [night] = its last game night ([lastNightStats]), [teaser] = that night's line; [playing] = the
 * players of a running game.
 */
fun homeBanner(
    data: StatsData,
    night: StatsSummary,
    teaser: StatsTeaserUi?,
    playing: Set<Long> = emptySet(),
    seed: Long = BannerStart.seed(),
): List<BannerFactUi> {
    val candidates = bannerCandidates(
        data.games,
        seed,
        hidden = data.hidden,
        // Deleted players stay in Stats, but the banner doesn't talk about them.
        eligible = { data.players[it]?.archived == false },
        playing = playing,
        night = night,
        name = data.name,
    )
    return bannerDeck(candidates, seed).map { f ->
        BannerFactUi(f, if (f.line == null) teaser?.top.orEmpty() else f.players.mapNotNull { data.players[it] })
    }
}

/**
 * [homeBanner] off the main thread, after Home is there (the Resume card and the history don't wait for
 * it). Coming back to Home it starts with the facts of the last visit while nothing was played meanwhile,
 * instead of showing the plain card for a moment.
 */
@Composable
internal fun rememberHomeBanner(data: StatsData, night: StatsSummary, teaser: StatsTeaserUi?, playing: Set<Long>): List<BannerFactUi> {
    val key = remember(data, playing) { listOf(data.since, data.games.map { it.id to it.endedAt }, data.players, playing) }
    val facts by produceState(LastBanner.facts.takeIf { LastBanner.key == key }.orEmpty(), data, playing) {
        value = withContext(Dispatchers.Default) { homeBanner(data, night, teaser, playing) }
        LastBanner.key = key
        LastBanner.facts = value
    }
    return facts
}

/** The facts of the last visit to Home in this process (main thread only). */
private object LastBanner {
    var key: Any? = null
    var facts: List<BannerFactUi> = emptyList()
}

/** This process's part of the banner's seed: another order on every app start. */
private object BannerStart {
    private val start = Random.nextLong()

    fun seed(): Long = bannerSeed(start, LocalDate.now().toEpochDay())
}

/**
 * Home's stats card while there is more than one fact to tell (docs/dev/STATS.md "Home banner"):
 * one sentence at a time, the next one every [BANNER_FACT_MS]; swipe = change by hand, tap = Stats,
 * or the player's page for a fact about one player. The same height for every fact.
 *
 * Every visit starts with the first fact (the last night). It only moves by itself while Home is in
 * front (no menu or dialog over it), not touched, not [paused] (the button next to the dots, remembered)
 * and not with "Remove animations" or a screen reader; after [BANNER_ROUNDS] rounds without a touch it
 * rests. TalkBack: one button with the actions "Next fact" and "Open stats".
 */
@Composable
fun HomeBanner(
    facts: List<BannerFactUi>,
    night: StatsTeaserUi,
    now: Long,
    dates: HomeDateFormat,
    paused: Boolean,
    onPaused: (Boolean) -> Unit,
    onStats: () -> Unit,
    onPlayer: (playerId: Long) -> Unit,
    modifier: Modifier = Modifier,
    quiet: Boolean = false,
) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.card)
    val scope = rememberCoroutineScope()
    // Keyed: with another number of facts the old page would be another fact (or past the end). Not saved:
    // every visit starts at the first fact.
    val start = BANNER_PAGES / 2 * facts.size
    val pager = remember(facts.size) { PagerState(start) { BANNER_PAGES * facts.size } }
    val current = facts[pager.currentPage % facts.size]
    val reader = rememberTouchExploration()
    val auto = !rememberRemoveAnimations() && !reader
    var held by remember { mutableStateOf(false) }
    var turns by remember { mutableIntStateOf(0) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resumed = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val rested = turns >= BANNER_ROUNDS * facts.size
    val moving = auto && !paused && !rested
    // A menu or dialog over Home takes the window's focus.
    val running = moving && resumed && LocalWindowInfo.current.isWindowFocused
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    // Every visit to Home and every swipe start the rounds anew.
    LaunchedEffect(resumed, dragged) { if (resumed || dragged) turns = 0 }
    // Back from another app: a new visit too.
    LifecycleStopEffect { scope.launch { pager.scrollToPage(start) } }
    LaunchedEffect(running, pager) {
        if (!running) return@LaunchedEffect
        snapshotFlow { (held || pager.isScrollInProgress) to pager.settledPage }.collectLatest { (busy, _) ->
            if (busy) return@collectLatest
            delay(BANNER_FACT_MS)
            turns++
            // In its own job: a touch or Pause meanwhile must not leave the pager between two facts.
            scope.launch { pager.animateScrollToPage(pager.currentPage + 1, animationSpec = tween(BANNER_SLIDE_MS, easing = FastOutSlowInEasing)) }
        }
    }
    val player = current.fact.players.singleOrNull()
    val open: () -> Unit = { if (player != null) onPlayer(player) else onStats() }
    val openStats = stringResource(R.string.stats_open_action)
    val openLabel = if (player != null) stringResource(R.string.stats_player_open, current.players.firstOrNull()?.name.orEmpty()) else openStats
    val nextLabel = stringResource(R.string.banner_next)
    val line = current.fact.line?.resolve()
    val about = if (line == null) {
        night.spoken(dates, now)
    } else {
        listOfNotNull(current.fact.kicker.resolve(), current.fact.value?.resolve()).joinToString(", ") + ". " + line
    }
    val spoken = stringResource(R.string.stats_title) + ". " + about
    val dotsHeight = if (quiet) QuietDotsHeight else DotsHeight
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (quiet) colors.surfaceDone else colors.accentTint)
            .border(1.5.dp, if (quiet) colors.lineSubtleDone else colors.line, shape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    held = true
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                        } while (event.changes.any { it.pressed })
                    } finally {
                        held = false
                    }
                }
            },
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .scan7Clickable(open)
                .clearAndSetSemantics {
                    contentDescription = spoken
                    role = Role.Button
                    onClick(openLabel) { open(); true }
                    // Only a person changes facts with a screen reader (nothing moves by itself then): say the new one.
                    if (reader) liveRegion = LiveRegionMode.Polite
                    customActions = listOfNotNull(
                        CustomAccessibilityAction(nextLabel) {
                            scope.launch { pager.scrollToPage(pager.currentPage + 1) }
                            true
                        },
                        CustomAccessibilityAction(openStats) { onStats(); true }.takeIf { player != null },
                    )
                },
        ) {
            val stacked = LocalDensity.current.fontScale >= STACKED_FONT_SCALE
            val texts = facts.map { it.fact.line?.resolve() ?: night.line(dates, now) }
            val textWidth = maxWidth - Scan7Spacing.l - if (stacked) Scan7Spacing.l else Scan7Spacing.s + AvatarColumn + Scan7Spacing.s
            val lines = rememberLines(texts, textWidth).let { if (stacked) minOf(it, MAX_STACKED_LINES) else it }
            Column {
                HorizontalPager(pager, Modifier.fillMaxWidth()) { page ->
                    val i = page % facts.size
                    FactPage(facts[i], texts[i], lines, stacked, quiet)
                }
                Dots(facts.size, pager.currentPage % facts.size, dotsHeight)
            }
        }
        if (auto) {
            // Beside the card's own (cleared) semantics, so that it stays a button of its own.
            BannerPause(moving, dotsHeight, Modifier.align(Alignment.BottomEnd)) {
                turns = 0
                onPaused(moving)
            }
        }
    }
}

/** Runs [onStop] when the screen goes to the background. */
@Composable
private fun LifecycleStopEffect(onStop: () -> Unit) {
    val stop by rememberUpdatedState(onStop)
    LifecycleStartEffect(Unit) { onStopOrDispose { stop() } }
}

/** Lines of the longest of [texts] in [width], at least two: the height every fact gets. */
@Composable
private fun rememberLines(texts: List<String>, width: Dp): Int {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(texts, width, density, measurer) {
        val constraints = Constraints(maxWidth = with(density) { width.roundToPx() }.coerceAtLeast(1))
        maxOf(2, texts.maxOf { measurer.measure(it, FactStyle, constraints = constraints, density = density).lineCount })
    }
}

private val FactStyle = Scan7Type.text13

@Composable
private fun FactPage(ui: BannerFactUi, text: String, lines: Int, stacked: Boolean, quiet: Boolean) {
    val colors = Scan7Theme.colors
    val kicker = @Composable { m: Modifier ->
        FitText(
            ui.fact.kicker.resolve().uppercase(),
            Scan7Type.capsLabel,
            m,
            color = if (quiet) colors.textMuted else colors.accentText,
        )
    }
    val value = @Composable {
        ui.fact.value?.let {
            Text(it.resolve(), color = if (ui.fact.bust) colors.bust else colors.accentText, style = Scan7Type.total13.cappedScale(1.3f), maxLines = 1)
        }
    }
    val sentence = @Composable {
        if (stacked) {
            // The height of [lines] lines; a longer sentence shrinks into it.
            Box {
                Text("", style = FactStyle, minLines = lines, modifier = Modifier.fillMaxWidth().clearAndSetSemantics { })
                FitText(text, FactStyle, Modifier.matchParentSize(), color = colors.text, maxLines = lines)
            }
        } else {
            Text(text, color = colors.text, style = FactStyle, minLines = lines, maxLines = lines)
        }
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = if (stacked) Scan7Spacing.l else Scan7Spacing.s, end = Scan7Spacing.l, top = Scan7Spacing.m),
    ) {
        if (!stacked) {
            Box(Modifier.width(AvatarColumn), contentAlignment = Alignment.Center) { Avatars(ui.players) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
                verticalAlignment = Alignment.CenterVertically,
                modifier = if (stacked) Modifier.height(AvatarColumn) else Modifier,
            ) {
                if (stacked) Avatars(ui.players)
                kicker(Modifier.weight(1f))
                value()
            }
            sentence()
        }
    }
}

/**
 * Up to three overlapping avatars (a night without a winner, or with three), as wide as they look: an
 * offset alone keeps the row's full width and squeezes the last one.
 */
@Composable
private fun Avatars(players: List<Player>) {
    val shown = players.take(3)
    val size = avatarSizeForHeight(
        when (shown.size) {
            1 -> 34.dp
            2 -> 28.dp
            else -> 23.dp
        },
    )
    Row(horizontalArrangement = Arrangement.spacedBy(if (shown.size < 3) -size / 3 else -size / 2)) {
        shown.forEach { PlayerAvatar(it.avatar, size) }
    }
}

/** One dot per fact, the current one wider (not color alone). Visual. */
@Composable
private fun Dots(count: Int, current: Int, height: Dp) {
    val colors = Scan7Theme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xs, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(height),
    ) {
        repeat(count) { i ->
            val on = i == current
            Spacer(
                Modifier
                    .width(if (on) 14.dp else 6.dp)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(if (on) colors.accent else colors.textMuted.copy(alpha = 0.45f)),
            )
        }
    }
}

/** Pause (while [moving]) / play in the corner, in line with the dots. */
@Composable
private fun BannerPause(moving: Boolean, dotsHeight: Dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val label = stringResource(if (moving) R.string.banner_pause else R.string.banner_play)
    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier
            .size(Scan7Spacing.minTouch)
            .clip(RoundedCornerShape(Scan7Radii.iconButton))
            .scan7Clickable(onClick)
            .semantics { contentDescription = label }
            .padding(bottom = (dotsHeight - PauseGlyph) / 2),
    ) { PlayPauseGlyph(paused = !moving, Scan7Theme.colors.textMuted, glyph = PauseGlyph) }
}
