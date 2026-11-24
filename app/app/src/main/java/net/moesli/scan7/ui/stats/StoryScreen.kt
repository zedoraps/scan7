package net.moesli.scan7.ui.stats

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.moesli.scan7.Brand
import net.moesli.scan7.R
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.game.Player
import net.moesli.scan7.stats.StatsFilter
import net.moesli.scan7.stats.StoryArt
import net.moesli.scan7.stats.StoryCard
import net.moesli.scan7.stats.StoryTone
import net.moesli.scan7.stats.StoryTopic
import net.moesli.scan7.stats.computeStats
import net.moesli.scan7.stats.gameStoryOf
import net.moesli.scan7.stats.statsStory
import net.moesli.scan7.ui.components.CONFIRM_ARM_DELAY_MS
import net.moesli.scan7.ui.components.FitText
import net.moesli.scan7.ui.components.IconButton
import net.moesli.scan7.ui.components.LeaderBadge
import net.moesli.scan7.ui.components.PlayerAvatar
import net.moesli.scan7.ui.components.SectionLabel
import net.moesli.scan7.ui.components.ShareSheetIcon
import net.moesli.scan7.ui.components.TextLinkButton
import net.moesli.scan7.ui.components.avatarSizeForHeight
import net.moesli.scan7.ui.components.bottomButtonsInsets
import net.moesli.scan7.ui.components.cappedScale
import net.moesli.scan7.ui.components.centeredMaxWidth
import net.moesli.scan7.ui.components.colorValue
import net.moesli.scan7.ui.components.headerInsets
import net.moesli.scan7.ui.components.rememberRemoveAnimations
import net.moesli.scan7.ui.components.scan7Clickable
import net.moesli.scan7.ui.home.rememberHomeDateFormat
import net.moesli.scan7.ui.round.ToastPanel
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.theme.DisplayFont
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/** How long a card stays before the story moves on by itself. */
private const val CARD_MS = 6_000

/** The race card plays its race first. */
private const val RACE_CARD_MS = 8_000

/** "And the winner is…" stands alone for this long. */
private const val SUSPENSE_MS = 1_000L

/** A big number counts up this long. */
private const val COUNT_MS = 900

/** Frames until a settled card is drawn (Share). */
private const val SETTLE_FRAMES = 4

/** Round chips of a streak card: the last ones, so a long game stays in two rows. */
private const val MAX_MARKS = 20

/** Swipe down this far closes the story. */
private val CloseDrag = 96.dp

/** The rewind of game [gameId], or (null) of the stats with [filter]. The cards are made once, so nothing changes mid-story. */
@Composable
fun StoryRoute(gameId: Long?, filter: StatsFilter, onClose: () -> Unit) {
    val repository = AppGraph.repository(LocalContext.current)
    var story by remember { mutableStateOf<Pair<List<StoryCard>, Map<Long, Player>>?>(null) }
    LaunchedEffect(gameId, filter) {
        story = withContext(Dispatchers.Default) {
            val data = StatsData.of(repository.pastGames.first(), repository.statsSince.first())
            val snap = gameId?.let { repository.observeGame(it).first() }
            when {
                gameId != null && snap == null -> emptyList<StoryCard>() to emptyMap()
                snap != null -> gameStoryOf(snap.state, if (snap.isJoined) emptyList() else data.games + data.hidden) { snap.players[it]?.name.orEmpty() } to snap.players
                else -> statsStory(computeStats(data.games, filter), data.name, data.since) to data.players
            }
        }
    }
    val (cards, players) = story ?: run {
        Box(Modifier.fillMaxSize().background(Scan7Theme.colors.ground))
        return
    }
    if (cards.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    StoryScreen(cards, players, onClose)
}

/**
 * The Rewind story (docs/dev/STATS.md): full-screen cards, one fact each. Tap right = next, left =
 * back, hold = pause, swipe down or Back = close; the same as visible buttons. Cards move on by
 * themselves except with "Remove animations" or a screen reader (then nothing moves on its own);
 * the last card stays. Share sends the card as an image through Android's share sheet.
 */
@Composable
fun StoryScreen(cards: List<StoryCard>, players: Map<Long, Player>, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Scan7Theme.colors
    val context = LocalContext.current
    val reader = rememberTouchExploration()
    val still = rememberRemoveAnimations()
    val auto = !still && !reader
    var index by rememberSaveable { mutableIntStateOf(0) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    val current = index.coerceIn(0, cards.lastIndex)
    val card = cards[current]
    val close by rememberUpdatedState(onClose)
    val closeDrag = with(LocalDensity.current) { CloseDrag.toPx() }
    // Per card: one that is replaced under the finger never ends its drag.
    val swipeDown = remember(closeDrag, current) { SwipeDownToClose(closeDrag) { close() } }
    // Lambdas, not local functions: references to a local function compare equal whatever it captured,
    // so rememberUpdatedState would keep the first card's.
    // The last card closes with Done only, and not at once: a quick tapper's next taps would close the
    // story and hit Game over's New game, right under Next.
    var doneArmed by remember(current) { mutableStateOf(false) }
    LaunchedEffect(current) {
        delay(CONFIRM_ARM_DELAY_MS)
        doneArmed = true
    }
    val next: () -> Unit = { if (current < cards.lastIndex) index = current + 1 }
    val back: () -> Unit = { if (current > 0) index = current - 1 }
    val goNext by rememberUpdatedState(next)
    val goBack by rememberUpdatedState(back)
    val progress = remember(current) { Animatable(0f) }
    LaunchedEffect(current, paused, held, auto) {
        if (!auto || paused || held) return@LaunchedEffect
        val total = if (card.art == StoryArt.RACE) RACE_CARD_MS else CARD_MS
        progress.animateTo(1f, tween(((1f - progress.value) * total).toInt(), easing = LinearEasing))
        // The reveal at the end stays until it's closed.
        if (current < cards.lastIndex) index = current + 1
    }
    // Nothing on the card moves (any more): "Remove animations", a screen reader, or Share, which finishes
    // the entrance, race and confetti first (or the image would show them half way).
    var settled by remember(current, auto) { mutableStateOf(!auto) }
    var sharing by remember { mutableStateOf(false) }
    val layer = rememberGraphicsLayer()
    var softwareCard by remember { mutableStateOf<SoftwareCard?>(null) }
    val tint = storyTint(card, players)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val shareLabel = stringResource(R.string.story_share)
    val shareFailed = stringResource(R.string.story_share_failed)
    val stamp = rememberShareStamp(cards)
    val spoken = spokenCard(card, players, current + 1, cards.size)
    Box(modifier.fillMaxSize().background(colors.ground).drawBehind { storyBackdrop(tint, card.tone) }) {
        Column(Modifier.fillMaxSize().centeredMaxWidth().padding(horizontal = Scan7Spacing.screenMargin)) {
            Column(Modifier.headerInsets(), verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xs)) {
                StoryProgress(cards.size, current, if (auto) progress.value else 1f)
                Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.weight(1f))
                    if (auto) {
                        IconButton({ paused = !paused }, stringResource(if (paused) R.string.story_play else R.string.story_pause)) { PlayPauseGlyph(paused, colors.text) }
                    }
                    IconButton(onClose, stringResource(R.string.story_close)) { CloseGlyph(colors.text) }
                }
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    // One node for all cards (outside the key below): a live region speaks when its text
                    // changes, a node that is replaced with the card would not.
                    .clearAndSetSemantics {
                        contentDescription = spoken
                        liveRegion = LiveRegionMode.Polite
                    }
                    .nestedScroll(swipeDown)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                held = true
                                tryAwaitRelease()
                                held = false
                            },
                            // A hold pauses; its release must not turn the page.
                            onLongPress = { },
                            onTap = { at -> if (at.x < size.width / 3f) goBack() else goNext() },
                        )
                    }
                    .drawWithContent {
                        // What Share sends (and only that): the card on its own backdrop, signed below.
                        if (sharing) {
                            // Outside record: in there this scope's density is the scope itself, so a toPx() never returns.
                            val margin = Scan7Spacing.l.toPx()
                            val footer = stamp.height + 2 * margin
                            layer.record(IntSize(size.width.roundToInt(), (size.height + footer).roundToInt())) {
                                storyBackdrop(tint, card.tone)
                                this@drawWithContent.drawContent()
                                stamp.draw(this, margin)
                            }
                            softwareCard?.takeIf { !it.isDrawn }?.let { target ->
                                drawInto(target.image) {
                                    storyBackdrop(tint, card.tone)
                                    this@drawWithContent.drawContent()
                                    stamp.draw(this, margin)
                                }
                                target.setDrawn()
                            }
                        }
                        drawContent()
                    },
            ) {
                // A fresh card per page, so its entrance and the race play again.
                key(current) { CardContent(card, players, settled) }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().bottomButtonsInsets(),
            ) {
                Box(Modifier.weight(1f)) {
                    if (current > 0) TextLinkButton(stringResource(R.string.story_back), back, color = colors.text)
                }
                ShareButton(shareLabel) {
                    if (sharing) return@ShareButton
                    scope.launch {
                        paused = true
                        settled = true
                        sharing = true
                        val done = try {
                            // Recompose, jump to the end, draw.
                            repeat(SETTLE_FRAMES) { withFrameNanos { } }
                            var image = captureCard(layer)
                            // Not drawn yet (the screen went away meanwhile): nothing to share.
                            if (image == null && layer.size != IntSize.Zero) {
                                val target = SoftwareCard(layer.size)
                                softwareCard = target
                                image = target.await()
                            }
                            shareCard(context, image, colors.ground, shareLabel)
                        } finally {
                            softwareCard = null
                            sharing = false
                        }
                        if (!done) snackbar.showSnackbar(shareFailed)
                    }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (current == cards.lastIndex) {
                        TextLinkButton(stringResource(R.string.story_done), { if (doneArmed) close() })
                    } else {
                        TextLinkButton(stringResource(R.string.story_next), next)
                    }
                }
            }
        }
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).centeredMaxWidth().padding(horizontal = Scan7Spacing.screenMargin).bottomButtonsInsets().padding(bottom = 64.dp),
        ) { ToastPanel(it.visuals.message, action = null, actionDescription = "", onAction = {}) }
    }
}

/** A screen reader explores by touch (also one turned on meanwhile): the story doesn't move on by itself and its cards don't move. */
@Composable
internal fun rememberTouchExploration(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager }
    var on by remember(manager) { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { on = it }
        manager.addTouchExplorationStateChangeListener(listener)
        on = manager.isTouchExplorationEnabled
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return on
}

/** What TalkBack reads for [card]: "Card 2 of 8. Biggest round. 78. Round 5. …". */
@Composable
private fun spokenCard(card: StoryCard, players: Map<Long, Player>, position: Int, count: Int): String {
    val dates = rememberHomeDateFormat()
    val now = remember { System.currentTimeMillis() }
    val race = card.race?.takeIf { card.art == StoryArt.RACE }?.let { raceDescription(it, players) }
    // The names under the avatars (a race's are in its description).
    val names = if (race == null) card.players.mapNotNull { players[it]?.name }.joinToString(", ").ifEmpty { null } else null
    return listOfNotNull(
        stringResource(R.string.story_position, position, count),
        card.kicker.resolve(),
        card.at?.let { dates.day(it, now) },
        card.since?.let { stringResource(R.string.stats_since, dates.date(it, withYear = true)) },
        names,
        card.value?.resolve(),
        card.detail?.resolve(),
        card.line.resolve(),
        race,
    ).joinToString(". ")
}

/** Share: an outlined button with the icon, as high as a touch target. */
@Composable
private fun ShareButton(label: String, onClick: () -> Unit) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.button)
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = Scan7Spacing.minTouch)
            .clip(shape)
            .background(colors.surface)
            .border(1.5.dp, colors.line, shape)
            .scan7Clickable(onClick)
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
            }
            .padding(horizontal = Scan7Spacing.l),
    ) {
        ShareSheetIcon(colors.text)
        Text(label, color = colors.text, style = Scan7Type.text13, maxLines = 1)
    }
}

/** The signature on a shared card: the wordmark left, the story's date ([date], or "All games") right. */
private class ShareStamp(private val mark: androidx.compose.ui.text.TextLayoutResult, private val date: androidx.compose.ui.text.TextLayoutResult) {
    val height: Float get() = mark.size.height.toFloat()

    fun draw(scope: DrawScope, margin: Float) = with(scope) {
        val y = size.height - margin - height
        drawText(mark, topLeft = Offset(margin, y))
        drawText(date, topLeft = Offset(size.width - margin - date.size.width, y + (height - date.size.height) / 2))
    }
}

/** The [ShareStamp] of this story: a game's or night's date, else "All games" ("Since …" after a reset). */
@Composable
private fun rememberShareStamp(cards: List<StoryCard>): ShareStamp {
    val colors = Scan7Theme.colors
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val dates = rememberHomeDateFormat()
    val date = cards.first().at?.let { dates.date(it, withYear = true) }
        ?: cards.first().since?.let { stringResource(R.string.stats_since, dates.date(it, withYear = true)) }
        ?: stringResource(R.string.story_all_games)
    return remember(colors, date, density) {
        val mark = buildAnnotatedString {
            withStyle(SpanStyle(color = colors.text)) { append("scan") }
            withStyle(SpanStyle(color = colors.accentText)) { append(Brand.WORDMARK_ACCENT) }
        }
        ShareStamp(
            measurer.measure(mark, TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 22.sp)),
            measurer.measure(date, Scan7Type.text13.copy(color = colors.text)),
        )
    }
}

/**
 * Closes after a drag of more than [threshold] px down. Not a drag gesture around the card: the card's
 * own vertical scroll takes every vertical drag (also when it has nothing to scroll), so this is what
 * it leaves over. A drag that scrolled the card isn't one.
 */
private class SwipeDownToClose(private val threshold: Float, private val close: () -> Unit) : NestedScrollConnection {
    private var dragged = 0f
    private var scrolled = false

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput) {
            dragged += available.y
            if (consumed.y != 0f) scrolled = true
        }
        return Offset.Zero
    }

    /** The finger is up. */
    override suspend fun onPreFling(available: Velocity): Velocity {
        val closes = !scrolled && dragged > threshold
        dragged = 0f
        scrolled = false
        if (closes) close()
        return Velocity.Zero
    }
}

/** One segment per card: done = full, current = [fraction], the rest empty. Visual (the card says "Card 2 of 8"). */
@Composable
private fun StoryProgress(count: Int, current: Int, fraction: Float) {
    val colors = Scan7Theme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs),
        modifier = Modifier.fillMaxWidth().padding(bottom = Scan7Spacing.xs).clearAndSetSemantics { },
    ) {
        repeat(count) { i ->
            val fill = if (i < current) 1f else if (i == current) fraction else 0f
            val shape = RoundedCornerShape(2.dp)
            Box(Modifier.weight(1f).height(4.dp).clip(shape).background(colors.line)) {
                Box(Modifier.fillMaxWidth(fill.coerceIn(0f, 1f)).height(4.dp).background(colors.text))
            }
        }
    }
}

/** A card's content (its text for TalkBack is the story's live region). [settled] = everything at its end, nothing moves. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardContent(card: StoryCard, players: Map<Long, Player>, settled: Boolean) {
    val colors = Scan7Theme.colors
    val dates = rememberHomeDateFormat()
    val now = remember { System.currentTimeMillis() }
    val value = card.value?.resolve()
    val race = card.race?.takeIf { card.art == StoryArt.RACE }
    val bust = card.tone == StoryTone.BUST
    val winner = card.art == StoryArt.WINNER && card.players.isNotEmpty()
    // The winner card keeps everyone waiting for a moment: first only "And the winner is…".
    var revealed by remember { mutableStateOf(settled || !winner) }
    // Pops in: the avatars and the value spring up.
    val enter = remember { Animatable(if (settled) 1f else 0f) }
    LaunchedEffect(settled) {
        if (settled) {
            revealed = true
            enter.snapTo(1f)
            return@LaunchedEffect
        }
        if (!revealed) {
            delay(SUSPENSE_MS)
            revealed = true
        }
        enter.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (winner && revealed) Confetti(card, players, settled)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.l, Alignment.CenterVertically),
            modifier = Modifier
                .fillMaxSize()
                // Large fonts: the card scrolls rather than losing its line.
                .verticalScroll(rememberScrollState())
                .padding(vertical = Scan7Spacing.l),
        ) {
            // Text color, not accent / muted / bust: the glow behind has the player's color (or is magenta).
            SectionLabel(card.kicker.resolve(), color = colors.text)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.l),
                modifier = Modifier.graphicsLayer { alpha = if (revealed) 1f else 0f },
            ) {
                card.at?.let { Text(dates.day(it, now), color = colors.text, style = Scan7Type.text15) }
                card.since?.let {
                    Text(stringResource(R.string.stats_since, dates.date(it, withYear = true)), color = colors.text, style = Scan7Type.text15)
                }
                if (race != null) {
                    RaceChart(
                        race,
                        players,
                        race.ranked.take(1).toSet(),
                        height = if (race.players.size > 7) 340.dp else 300.dp,
                        replay = true,
                        complete = settled,
                        axisColor = colors.text,
                    )
                } else {
                    Avatars(card, players, winner, Modifier.graphicsLayer {
                        val s = 0.5f + 0.5f * enter.value
                        scaleX = s
                        scaleY = s
                        rotationZ = (1f - enter.value) * -24f
                    })
                }
                if (value != null) {
                    BigValue(value, if (bust) colors.bust else colors.text, counts = card.topic != StoryTopic.LUCKY, started = revealed, settled = settled, enter = { enter.value })
                }
                card.detail?.let { Text(it.resolve(), color = colors.text, style = Scan7Type.text15, textAlign = TextAlign.Center) }
                if (card.marks.isNotEmpty()) RoundMarks(card.marks.takeLast(MAX_MARKS))
                Text(
                    card.line.resolve(),
                    color = colors.text,
                    style = Scan7Type.total18,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Scan7Spacing.s),
                )
                if (race != null) RaceNames(race.ranked.mapNotNull { players[it] })
            }
        }
    }
}

/** The number in [text] if it counts up: exactly one, worth counting (a score like "10–1" has two). */
internal fun countedNumber(text: String): MatchResult? =
    Regex("\\d+").findAll(text).toList().singleOrNull()?.takeIf { (it.value.toIntOrNull() ?: 0) >= 3 }

/** [text] with its [countedNumber] at [fraction] of the way from 0. */
internal fun countedText(text: String, fraction: Float): String {
    val number = countedNumber(text) ?: return text
    return text.replaceRange(number.range, (number.value.toInt() * fraction.coerceIn(0f, 1f)).roundToInt().toString())
}

/** The big text; its number counts up from 0, with one haptic tick when it lands (not when [settled]). */
@Composable
private fun BigValue(value: String, color: Color, counts: Boolean, started: Boolean, settled: Boolean, enter: () -> Float) {
    val counting = counts && countedNumber(value) != null
    val count = remember { Animatable(if (settled || !counting) 1f else 0f) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(started, settled) {
        if (settled) {
            count.snapTo(1f)
        } else if (started && count.value < 1f) {
            count.animateTo(1f, tween(COUNT_MS, easing = FastOutSlowInEasing))
            // Follows the system's touch feedback setting.
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }
    FitText(
        countedText(value, count.value),
        Scan7Type.roundNumberTable.copy(
            // By the final text, so the size doesn't change while it counts.
            fontSize = when {
                value.length <= 4 -> 88.sp
                value.length <= 10 -> 44.sp
                else -> 30.sp // "3 lead changes"
            },
        ),
        Modifier.graphicsLayer {
            val s = 0.7f + 0.3f * enter()
            scaleX = s
            scaleY = s
            alpha = enter().coerceIn(0f, 1f)
        },
        color = color,
        textAlign = TextAlign.Center,
        minSize = 22.dp,
    )
}

/** The player's rounds: ✓ scored, ✗ bust (magenta). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoundMarks(marks: List<Boolean>) {
    val colors = Scan7Theme.colors
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs),
        modifier = Modifier.fillMaxWidth(),
    ) {
        for (bust in marks) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(24.dp).background(if (bust) colors.bust else colors.surface, RoundedCornerShape(Scan7Radii.tagCard)),
            ) {
                Text(if (bust) "✕" else "✓", color = if (bust) colors.onBust else colors.text, style = Scan7Type.text12.cappedScale(1.2f))
            }
        }
    }
}

/** Who the race's avatars are. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RaceNames(players: List<Player>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xs),
        modifier = Modifier.fillMaxWidth(),
    ) {
        for (player in players) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs)) {
                PlayerAvatar(player.avatar, 22.dp)
                Text(player.name, color = Scan7Theme.colors.text, style = Scan7Type.text12)
            }
        }
    }
}

/** The card's avatars: one big, two side by side, more in rows; the winners wear the crown. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Avatars(card: StoryCard, players: Map<Long, Player>, winner: Boolean, modifier: Modifier) {
    val shown = card.players.mapNotNull { players[it] }
    if (shown.isEmpty()) return
    val height: Dp = when (shown.size) {
        1 -> if (winner) 128.dp else 104.dp
        2 -> 84.dp
        3, 4 -> 64.dp
        else -> 44.dp
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
        modifier = modifier.fillMaxWidth(),
    ) {
        for (p in shown) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xs)) {
                Box {
                    PlayerAvatar(p.avatar, avatarSizeForHeight(height))
                    if (winner) LeaderBadge(Modifier.align(Alignment.TopEnd), size = if (shown.size <= 2) 36.dp else 24.dp)
                }
                Text(
                    p.name,
                    color = Scan7Theme.colors.text,
                    style = if (shown.size <= 2) Scan7Type.text15 else Scan7Type.text12,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    // A crowd: names stay under their avatars, two or three to a row.
                    modifier = Modifier.widthIn(max = if (shown.size <= 2) 150.dp else 96.dp),
                )
            }
        }
    }
}

/** Little cards in the players' colors raining behind the reveal; [settled] they just lie there. */
@Composable
private fun Confetti(card: StoryCard, players: Map<Long, Player>, settled: Boolean) {
    val palette = (card.race?.players ?: players.keys.toList()).mapNotNull { players[it]?.avatar?.colorValue }.distinct().ifEmpty { listOf(Scan7Theme.colors.accent) }
    val fall = remember { Animatable(if (settled) 1f else 0f) }
    LaunchedEffect(settled) { if (settled) fall.snapTo(1f) else fall.animateTo(1f, tween(2_600, easing = LinearEasing)) }
    Canvas(Modifier.fillMaxSize()) {
        repeat(CONFETTI) { i ->
            // Fixed pseudo-random spots, so the card looks the same when shared.
            val x = ((i * 73) % 100) / 100f
            val rest = ((i * 41) % 100) / 100f
            val y = rest * size.height - (1f - fall.value) * size.height * (0.6f + (i % 5) * 0.2f)
            val w = (8 + i % 3 * 3).dp.toPx()
            rotate(-8f + (i * 37 % 60) + (1f - fall.value) * 180f, Offset(x * size.width, y)) {
                confettiCard(palette[i % palette.size], x * size.width, y, w)
            }
        }
    }
}

private fun DrawScope.confettiCard(color: Color, x: Float, y: Float, w: Float) =
    drawRoundRect(color.copy(alpha = 0.55f), Offset(x - w / 2, y - w * 0.7f), Size(w, w * 1.4f), CornerRadius(w * 0.2f))

private const val CONFETTI = 36

@Composable
internal fun PlayPauseGlyph(paused: Boolean, color: Color, glyph: Dp = 16.dp) = Canvas(Modifier.size(glyph)) {
    if (paused) {
        val play = Path().apply {
            moveTo(size.width * 0.2f, 0f)
            lineTo(size.width, size.height / 2)
            lineTo(size.width * 0.2f, size.height)
            close()
        }
        drawPath(play, color)
    } else {
        val bar = Size(size.width * 0.28f, size.height)
        drawRoundRect(color, Offset(size.width * 0.1f, 0f), bar, CornerRadius(2.dp.toPx()))
        drawRoundRect(color, Offset(size.width * 0.62f, 0f), bar, CornerRadius(2.dp.toPx()))
    }
}

@Composable
private fun CloseGlyph(color: Color) = Canvas(Modifier.size(16.dp)) {
    val w = 2.4.dp.toPx()
    drawLine(color, Offset.Zero, Offset(size.width, size.height), w)
    drawLine(color, Offset(size.width, 0f), Offset(0f, size.height), w)
}
