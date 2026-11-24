package net.moesli.scan7.ui.players

import kotlin.math.pow
import kotlin.math.roundToLong
import net.moesli.scan7.R
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.MAX_PLAYERS
import net.moesli.scan7.stats.closedRounds
import net.moesli.scan7.stats.lastActivity
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.uiText

/*
 * Who plays together (docs/dev/APP_FLOW.md § Players): the suggested groups of New game's step 1 and
 * the OFTEN TOGETHER section of the multi-pickers, both computed from the games on this phone (no
 * table of its own). Plain Kotlin, JVM unit tested (PlayerGroupsTest).
 */

/** A group needs this many games together, a player this many with the picked ones for OFTEN TOGETHER. */
const val TOGETHER_MIN_GAMES = 2

/** New game offers at most this many groups. */
const val GROUPS_MAX = 3

/** A short list ([PICKER_SIMPLE_MAX]) only gets groups when there are at least this many different ones. */
const val GROUPS_MIN_SIMPLE = 2

/** OFTEN TOGETHER holds at most this many players … */
const val OFTEN_MAX = 6

/** … and this many below the suggested groups. */
const val OFTEN_MAX_WITH_GROUPS = 3

/** A group that hasn't played for this long is no longer suggested. */
const val GROUP_MAX_AGE_DAYS = 365

/** A game counts half after this many days, a quarter after twice as many, … */
const val TOGETHER_HALF_LIFE_DAYS = 60

/** Only this many different lineups (the most recent ones) are candidates for a group, so the cost stays small. */
internal const val CANDIDATE_LINEUPS = 60

/** Candidates are compared with at most this many different lineups (the most recent ones). */
internal const val COMPARED_LINEUPS = 500

/** At most this many groups are kept (more than [GROUPS_MAX]: some may be picked already). */
private const val GROUPS_KEPT = 10

private const val DAY_MS = 86_400_000.0

/** Who played a game: [ids] in seating order (players who left last), [at] = its last closed round. */
data class PlayedLineup(val ids: List<Long>, val at: Long)

/** A suggested group: [ids] in their last seating order and in how many [games] they played (see [playerGroups]). */
data class PlayerGroup(val ids: List<Long>, val games: Int) {
    val key: Set<Long> get() = ids.toSet()
}

/**
 * The lineups of [games]: the players who played at least half of a game's closed rounds (so
 * somebody who left early or only joined for the end doesn't count). Games without a closed round
 * (started by mistake, abandoned at once) and solo games are left out.
 */
fun playedLineups(games: List<GameState>): List<PlayedLineup> = games.mapNotNull { g ->
    val closed = g.closedRounds
    val ids = g.everyoneIds.filter { p -> closed.count { p in it.results } * 2 >= closed.size }
    if (closed.isEmpty() || ids.size < 2) null else PlayedLineup(ids, g.lastActivity)
}

/**
 * The groups worth suggesting, best first, only with players in [stored]: a deleted or a joined
 * game's foreign player drops out of the lineup, and a lineup with fewer than three quarters of its
 * players left doesn't count (what's left never was a group of its own).
 *
 * Candidates: every lineup that was played (2–[MAX_PLAYERS] players) and the common core of two
 * near-identical ones (the same five with a different guest each time). Two lineups are
 * near-identical when they share at least three quarters of their players together (|A ∩ B| ≥ ¾ |A ∪ B|:
 * one guest more from three players on, one swapped from seven on).
 *
 * Score of a candidate G = Σ over the games with a near-identical lineup L of
 * 0.5^(age in days / [TOGETHER_HALF_LIFE_DAYS]) × |G ∩ L| / |G ∪ L|. [PlayerGroup.games] = those of
 * them in which all of G played; at least [TOGETHER_MIN_GAMES], the last one at most
 * [GROUP_MAX_AGE_DAYS] ago. Best score first (then more games, played last, more players, lower ids);
 * a group near-identical to a better one is dropped.
 *
 * Bounded: at most [CANDIDATE_LINEUPS] lineups and their pairs are compared with [COMPARED_LINEUPS]
 * lineups; [onCompare] is called per comparison (tests).
 */
fun playerGroups(lineups: List<PlayedLineup>, stored: Collection<Long>, now: Long, onCompare: () -> Unit = {}): List<PlayerGroup> {
    val ids = stored.toSortedSet().toList()
    val index = ids.withIndex().associate { (i, id) -> id to i }
    val played = lineups.asSequence()
        .mapNotNull { l ->
            val left = l.ids.filter { it in index }
            l.copy(ids = left).takeIf { left.size >= 2 && near(left.size, l.ids.size) }
        }
        // Newest first; the order of equally old games must not depend on the input's.
        .sortedWith(compareByDescending<PlayedLineup> { it.at }.then { a, b -> compareIds(a.ids, b.ids) })
        .map { l -> Bits.of(l.ids.map { index.getValue(it) }, ids.size) to l }
        .toList()
    // One entry per different lineup, the most recently played first.
    val distinct = played.groupBy({ it.first }, { it.second }).map { (bits, games) ->
        Lineup(bits, games.size, games.sumOf { weight(it.at, now) }, games.first())
    }.take(COMPARED_LINEUPS)
    val recent = distinct.take(CANDIDATE_LINEUPS).map { it.bits }
    val candidates = LinkedHashSet(recent)
    for (i in recent.indices) {
        for (j in 0 until i) {
            val core = recent[i].and(recent[j])
            if (core.size >= 2 && core.isNear(recent[i]) && core.isNear(recent[j])) candidates += core
        }
    }
    val scored = candidates.filter { it.size <= MAX_PLAYERS }.mapNotNull { g ->
        var score = 0.0
        var games = 0
        var last: PlayedLineup? = null
        for (l in distinct) {
            onCompare()
            val both = g.common(l.bits)
            val either = g.size + l.bits.size - both
            if (!near(both, either)) continue
            score += l.weight * both / either
            if (both != g.size) continue
            games += l.games
            if (last == null) last = l.last
        }
        if (games < TOGETHER_MIN_GAMES || last == null || now - last.at > GROUP_MAX_AGE_DAYS * DAY_MS) return@mapNotNull null
        val seats = last.ids.filter { g.has(index.getValue(it)) }
        Scored(g, PlayerGroup(seats, games), rounded(score), last.at)
    }.sortedWith(
        compareByDescending<Scored> { it.score }
            .thenByDescending { it.group.games }
            .thenByDescending { it.lastAt }
            .thenByDescending { it.bits.size }
            .then { a, b -> compareIds(a.group.ids.sorted(), b.group.ids.sorted()) },
    )
    val kept = mutableListOf<Scored>()
    for (s in scored) {
        if (kept.size == GROUPS_KEPT) break
        if (kept.none { it.bits.isNear(s.bits) }) kept += s
    }
    return kept.map { it.group }
}

/**
 * The groups New game's step 1 offers when its list opens with [picked]: only if nobody, the
 * [preselected] lineup or exactly one of the groups is picked (nothing hand-picked to replace), the
 * best [GROUPS_MAX] of [all] ([playerGroups]) without the one that is picked already. [simple] (a
 * short list): only if there are at least [GROUPS_MIN_SIMPLE] different groups.
 */
fun offeredGroups(all: List<PlayerGroup>, picked: List<Long>, preselected: List<Long>, simple: Boolean): List<PlayerGroup> {
    val set = picked.toSet()
    val handPicked = set.isNotEmpty() && set != preselected.toSet() && all.none { it.key == set }
    if (handPicked || (simple && all.size < GROUPS_MIN_SIMPLE)) return emptyList()
    return all.filter { it.key != set }.take(GROUPS_MAX)
}

/**
 * The OFTEN TOGETHER players for [picked], most likely first: a game counts if at least half of the
 * picked players played it; a player's score = Σ over those games of
 * 0.5^(age in days / [TOGETHER_HALF_LIFE_DAYS]) × the share of the picked ones who played. At least
 * [TOGETHER_MIN_GAMES] such games, only players in [stored], at most [OFTEN_MAX]; equal scores: more
 * games, played last, lower id.
 */
fun oftenTogether(lineups: List<PlayedLineup>, stored: Collection<Long>, picked: Collection<Long>, now: Long): List<Long> {
    val set = picked.toHashSet()
    if (set.isEmpty()) return emptyList()
    val keep = stored.filterTo(HashSet()) { it !in set }
    val found = HashMap<Long, Together>()
    for (l in lineups.sortedByDescending { it.at }) {
        val there = l.ids.count { it in set }
        if (there == 0 || there * 2 < set.size) continue
        val score = weight(l.at, now) * there / set.size
        for (id in l.ids) {
            if (id !in keep) continue
            val together = found.getOrPut(id) { Together(id, l.at) }
            together.score += score
            together.games++
        }
    }
    return found.values.filter { it.games >= TOGETHER_MIN_GAMES }
        .sortedWith(compareByDescending<Together> { rounded(it.score) }.thenByDescending { it.games }.thenByDescending { it.lastAt }.thenBy { it.id })
        .take(OFTEN_MAX)
        .map { it.id }
}

// ---- Picking a group ----------------------------------------------------------------------------

/** The last tapped group ([group]) and what was picked [before] any group was: Undo goes back to that. */
data class GroupUndo(val group: List<Long>, val before: List<Long>) {
    /** Whether [selected] still is that group: nothing was changed by hand since, so a tap on it goes back. */
    fun isLive(selected: Collection<Long>): Boolean = group.toSet() == selected.toSet()

    /** Flat form for `rememberSaveable`: the group's size, its ids, then [before]. */
    fun save(): LongArray = longArrayOf(group.size.toLong()) + group + before

    companion object {
        fun restore(a: LongArray): GroupUndo = a.drop(1).let { ids -> GroupUndo(ids.take(a[0].toInt()), ids.drop(a[0].toInt())) }
    }
}

/** What is picked after a tap on a group, and what Undo would bring back (`null` = nothing to undo). */
data class GroupPick(val selected: List<Long>, val undo: GroupUndo?)

/**
 * A tap on [group] while [selected] are picked: the group replaces them, in its seating order;
 * tapping it again brings back what was picked before ([GroupUndo.before], also after trying several
 * groups in a row, so a hand-picked selection survives). A group that is picked already without an
 * [undo] (ticked by hand) stays as it is.
 */
fun tapGroup(selected: List<Long>, undo: GroupUndo?, group: PlayerGroup): GroupPick {
    val current = selected.toSet()
    val live = undo?.takeIf { it.isLive(selected) }
    return when {
        current != group.key -> GroupPick(group.ids, GroupUndo(group.ids, live?.before ?: selected))
        live != null -> GroupPick(live.before, null)
        else -> GroupPick(selected, null)
    }
}

/** "Anna, Ben, Cleo", "Philip, Gus +6": a group's names on its card, as many as fit one line, long names cut. */
fun groupNames(names: List<String>): UiText {
    val short = names.map { if (it.length > GROUP_NAME_MAX) it.take(GROUP_NAME_MAX - 1).trim() + "…" else it }
    fun shown(count: Int) = short.take(count).joinToString(", ")
    val count = (minOf(short.size, GROUP_NAMES) downTo 1)
        .firstOrNull { shown(it).length + (if (it < short.size) GROUP_MORE_LENGTH else 0) <= GROUP_LINE } ?: 1
    return if (count >= short.size) UiText.Raw(shown(count)) else uiText(R.string.group_names_more, shown(count), short.size - count)
}

private const val GROUP_NAMES = 3
private const val GROUP_NAME_MAX = 10

/** Characters in a card's line (the card's font is monospaced), and what " +6" takes of them. */
private const val GROUP_LINE = 18
private const val GROUP_MORE_LENGTH = 3

// ---- Layout ---------------------------------------------------------------------------------------

/** How much of the suggested groups shows ([groupsLayout]): [oneLine] cards (avatars + "6 games"), the [heading]. */
data class GroupsLayout(val oneLine: Boolean, val heading: Boolean)

/**
 * The groups' layout in a window of [heightDp] at [fontScale]: one-line cards on a short window or
 * with large text, no heading where hardly any rows would be left below it.
 */
fun groupsLayout(heightDp: Float, fontScale: Float) = GroupsLayout(
    oneLine = fontScale > GROUP_FULL_MAX_FONT_SCALE || heightDp < GROUP_FULL_MIN_HEIGHT,
    heading = heightDp / fontScale >= GROUP_HEADING_MIN_ROOM,
)

private const val GROUP_FULL_MAX_FONT_SCALE = 1.3f
private const val GROUP_FULL_MIN_HEIGHT = 700f
private const val GROUP_HEADING_MIN_ROOM = 500f

// ---- Helpers --------------------------------------------------------------------------------------

private class Together(val id: Long, val lastAt: Long) {
    var score = 0.0
    var games = 0
}

private class Lineup(val bits: Bits, val games: Int, val weight: Double, val last: PlayedLineup)

private class Scored(val bits: Bits, val group: PlayerGroup, val score: Long, val lastAt: Long)

private fun weight(at: Long, now: Long): Double = 0.5.pow((now - at).coerceAtLeast(0) / DAY_MS / TOGETHER_HALF_LIFE_DAYS)

/** Scores are compared without the floating-point noise of the summing order. */
private fun rounded(score: Double): Long = (score * 1e9).roundToLong()

private fun near(both: Int, either: Int): Boolean = both * 4 >= either * 3

private fun compareIds(a: List<Long>, b: List<Long>): Int {
    for (i in 0 until minOf(a.size, b.size)) if (a[i] != b[i]) return a[i].compareTo(b[i])
    return a.size.compareTo(b.size)
}

/** A set of player indices, cheap to compare with every other one. */
private class Bits(private val words: LongArray) {
    val size = words.sumOf { it.countOneBits() }

    fun has(i: Int): Boolean = (words[i / 64] ushr (i % 64)) and 1L == 1L

    fun and(o: Bits) = Bits(LongArray(words.size) { words[it] and o.words[it] })

    fun common(o: Bits): Int {
        var n = 0
        for (i in words.indices) n += (words[i] and o.words[i]).countOneBits()
        return n
    }

    fun isNear(o: Bits): Boolean = common(o).let { near(it, size + o.size - it) }

    override fun equals(other: Any?) = other is Bits && words.contentEquals(other.words)

    override fun hashCode() = words.contentHashCode()

    companion object {
        fun of(indices: List<Int>, count: Int): Bits {
            val words = LongArray((count + 63) / 64)
            for (i in indices) words[i / 64] = words[i / 64] or (1L shl (i % 64))
            return Bits(words)
        }
    }
}
