package net.moesli.scan7.stats

import net.moesli.scan7.R
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.formatPoints
import net.moesli.scan7.ui.text.uiText

/*
 * The facts of Home's rotating stats banner (docs/dev/STATS.md "Home banner"): one playful sentence
 * each, from the same games as Stats. Plain Kotlin, JVM unit tested (BannerFactsTest): which facts
 * there are ([bannerCandidates], each with a minimum of data), and which of them are shown in which
 * order ([bannerDeck], fair to the players and different for every seed).
 */

/** What a fact is about. At most one fact of each kind is shown. */
enum class FactKind {
    /** Home's stats line: date, games, most wins (the screen writes it, it needs the date format). */
    LAST_NIGHT,
    HOT_STREAK,
    WIN_STREAK,
    HIGH_SCORER,
    GAMBLER,
    CAREFUL,
    COMEBACK,
    CHAMPION,
    RIVALS,
    BIG_ROUND,
    CATCH_UP,
    TIED_TOP,
    MILESTONE_WINS,
    MILESTONE_BUSTS,
    MILESTONE_GAMES,

    /** A milestone of wins or games, reached on the last game night. */
    WINS_REACHED,
    GAMES_REACHED,
    DRY_SPELL,
    NEWCOMER,
    FLIP7S,
    MINIMALIST,

    /** Only for players without any other fact, so that everybody turns up sometimes. */
    REGULAR,
}

/** One fact: [line] (`null` = [FactKind.LAST_NIGHT]) about [players], with a [kicker] and an optional big [value]. */
data class BannerFact(
    val kind: FactKind,
    val players: List<Long>,
    val kicker: UiText,
    val line: UiText?,
    val value: UiText? = null,
    /** [value] is a bust count or rate: magenta (it carries the word). */
    val bust: Boolean = false,
    /** From the newest games: preferred over facts that are true forever. */
    val recent: Boolean = false,
)

/** Facts that tease about busts: at most one per player (the careful one's is praise). */
private val BustTeases = setOf(FactKind.GAMBLER, FactKind.MILESTONE_BUSTS)

/** Facts about winning lately: one per player, the last night's line tells it already. */
private val RecentWins = setOf(FactKind.CHAMPION, FactKind.WIN_STREAK, FactKind.WINS_REACHED)

/** At most this many facts are shown (48 s for a round at six seconds each). */
const val MAX_BANNER_FACTS = 8

/** Nobody is in more than this many of the shown facts. */
const val MAX_FACTS_PER_PLAYER = 2

/** "Lately" and "now" = the newest games, this many. */
const val BANNER_RECENT_GAMES = 5

/** "Watch out": the average of this many last rounds. */
const val BANNER_FORM_ROUNDS = 20

/** A high scorer is at least this many points a round ahead of the next one, or [BANNER_FORM_GAP_PART] of them. */
const val BANNER_FORM_GAP = 3.0
const val BANNER_FORM_GAP_PART = 0.1

/** Averages (and the biggest round) are told from two points on: "1 points", 0 and Brutal mode's negative ones aren't. */
const val BANNER_MIN_POINTS = 2

/** A gambler busts in at least this part of the rounds (percent). */
const val GAMBLER_MIN_PERCENT = 30

/** The careful one busts at least this many percentage points less often than the bust magnet. */
const val CAREFUL_MIN_GAP = 10

/** Wins in a row from two. */
const val WIN_STREAK_MIN = 2

/** The last night's champion won at least two games. */
const val CHAMPION_MIN_WINS = 2

/** Games with others that "who leads", comebacks and streaks of wins need; games a newcomer's table played before. */
const val BANNER_MIN_GAMES = 3

/** Rounds the biggest round needs to be a record. */
const val BANNER_MIN_ROUNDS = 20

/**
 * A win is due after this many games without one, and after twice as many as there were players at the
 * table on average (never for somebody who has not won yet).
 */
const val DRY_SPELL_MIN = 5

/** A newcomer has at most this many games. */
const val NEWCOMER_MAX_GAMES = 2

/** A newcomer's first game is among the newest, this many. */
const val NEWCOMER_NEWEST = 3

/** Flip 7s a collector has. */
const val FLIP7_COLLECTOR_MIN = 3

/** Skyjo: the minimalist is at least this many points a round below the next one. */
const val MINIMALIST_GAP = 1.0

/** Games with others of the fallback fact. */
const val REGULAR_MIN_GAMES = 5

/** Rivals are neck and neck with at most this many games between them. */
const val NECK_AND_NECK_MAX = 1

/**
 * Every fact [games] (the counted ones) have to tell, in no order. [eligible] players only (stored
 * ones, not deleted). [hidden] = games a statistics reset hides: their players are no newcomers.
 * [playing] = players of a running game: it isn't counted yet, so they have no streak up to now.
 * [night] = [games]' last game night. [seed] picks the sentences.
 */
fun bannerCandidates(
    games: List<GameState>,
    seed: Long,
    hidden: List<GameState> = emptyList(),
    eligible: (Long) -> Boolean = { true },
    playing: Set<Long> = emptySet(),
    night: StatsSummary = computeStats(games, StatsFilter(period = StatsPeriod.LAST_NIGHT)),
    name: (Long) -> String,
): List<BannerFact> {
    val counted = games.filter { it.closedRounds.isNotEmpty() }.sortedWith(compareBy({ it.endedAt }, { it.startedAt }, { it.id }))
    if (counted.isEmpty()) return emptyList()
    val b = Banner(counted, night, seed, name)
    val known = hidden.filter { it.closedRounds.isNotEmpty() }.flatMap { it.everyoneIds }.toSet()
    val single = listOfNotNull(
        b.highScorer(), b.gambler(), b.careful(), b.comeback(), b.champion(), b.rivals(), b.bigRound(), b.flip7s(), b.minimalist(),
    )
    val several = b.hotStreaks(playing) + b.winStreaks() + b.verge() + b.milestones() + b.reached() + b.drySpells() + b.newcomers(known)
    val facts = (single + several).filter { f -> f.players.all(eligible) }
    val told = facts.flatMap { it.players }.toSet()
    val lastNight = BannerFact(FactKind.LAST_NIGHT, emptyList(), uiText(R.string.stats_period_night), line = null, recent = true)
    return listOf(lastNight) + facts + b.regulars().filter { f -> f.players.all { it !in told && eligible(it) } }
}

/**
 * The facts to show, in order: every kind once, nobody more than [MAX_FACTS_PER_PLAYER] times (and at
 * most once teased about busts, at most once praised for winning lately), at most [MAX_BANNER_FACTS].
 * The last night is always one of them and the first; then players without a fact come in first, recent
 * facts before eternal ones, the rest by [seed] (the app start and the day). Recent facts are shown
 * first, and nobody twice in a row if it can be helped (also around the end).
 */
fun bannerDeck(candidates: List<BannerFact>, seed: Long): List<BannerFact> {
    fun rank(f: BannerFact): Long = mixed(seed, f.players.fold(1_000L + f.kind.ordinal) { acc, p -> acc * 31 + p })
    val shown = candidates.filter { it.kind == FactKind.LAST_NIGHT }.take(1).toMutableList()
    val rest = candidates.filter { it.kind != FactKind.LAST_NIGHT }.toMutableList()
    val times = mutableMapOf<Long, Int>()
    while (shown.size < MAX_BANNER_FACTS) {
        rest.removeAll { f ->
            shown.any { it.kind == f.kind || it.repeats(f) } || f.players.any { (times[it] ?: 0) >= MAX_FACTS_PER_PLAYER }
        }
        val next = rest.minWithOrNull(
            compareBy<BannerFact> { f -> f.players.maxOf { times[it] ?: 0 } }.thenBy { !it.recent }.thenBy { rank(it) },
        ) ?: break
        rest -= next
        shown += next
        next.players.forEach { times[it] = (times[it] ?: 0) + 1 }
    }
    val order = spread(shown.sortedWith(compareBy<BannerFact> { !it.recent }.thenBy { rank(it) }))
    // Turned round (the neighbours stay): every visit starts with the last night.
    val first = order.indexOfFirst { it.kind == FactKind.LAST_NIGHT }.coerceAtLeast(0)
    return order.drop(first) + order.take(first)
}

/** Both say the same kind of thing about the same player. */
private fun BannerFact.repeats(other: BannerFact): Boolean =
    listOf(BustTeases, RecentWins).any { kind in it && other.kind in it } && players.any { it in other.players }

/** The seed of an app start ([start], random per process) on [epochDay]: another order every start and every day. */
fun bannerSeed(start: Long, epochDay: Long): Long = mixed(start, epochDay)

/** [facts], moved as little as needed so that neighbours (the last and the first too) share no player. */
private fun spread(facts: List<BannerFact>): List<BannerFact> {
    fun clashes(order: List<BannerFact>): Int = order.indices.count { i -> order[i].players.any { it in order[(i + 1) % order.size].players } }
    var order = facts
    while (order.size > 2 && clashes(order) > 0) {
        val moves = order.indices.flatMap { from ->
            order.indices.filter { it != from }.map { to -> order.toMutableList().apply { add(to, removeAt(from)) } }
        }
        val best = moves.minByOrNull { clashes(it) } ?: break
        if (clashes(best) >= clashes(order)) break
        order = best
    }
    return order
}

/** The candidates of [counted] (oldest first). */
private class Banner(
    private val counted: List<GameState>,
    private val night: StatsSummary,
    private val seed: Long,
    private val name: (Long) -> String,
) {
    private val all = computeStats(counted)
    private val versus = counted.filter { it.isFinished && it.isVersus }
    private val recent = counted.takeLast(BANNER_RECENT_GAMES).map { it.id }.toSet()
    private val everyone = all.players.map { it.playerId }.sorted()

    /** One of the [lines] (a sentence of three, by the seed) about [players]; [args] = its format args. */
    private fun fact(
        kind: FactKind,
        players: List<Long>,
        kicker: Int,
        lines: List<Int>,
        vararg args: Any,
        value: UiText? = null,
        bust: Boolean = false,
        recent: Boolean = true,
    ): BannerFact {
        val line = pick(seed, 1_000 + kind.ordinal * 101 + players.first().toInt(), *lines.toIntArray())
        return BannerFact(kind, players, uiText(kicker), UiText.Res(line, args.toList()), value, bust, recent)
    }

    private fun number(n: Int): UiText = UiText.Raw(formatPoints(n))

    private fun versusOf(p: Long): List<GameState> = versus.filter { p in it.playerIds }

    private fun GameState.isRecent() = id in recent

    private fun playsLately(p: Long): Boolean = counted.lastOrNull { p in it.everyoneIds }?.isRecent() == true

    /** Rounds without a bust up to now, over all games with busts. */
    fun hotStreaks(playing: Set<Long>): List<BannerFact> = everyone.filter { it !in playing }.mapNotNull { p ->
        val mine = counted.filter { it.rules.hasBust }.flatMap { g -> g.doneResults().filter { it.second == p }.map { g to it.third } }
        val n = mine.reversed().takeWhile { it.second.status != ResultStatus.BUST }.size
        if (n < HOT_STREAK_MIN || !mine.last().first.isRecent()) return@mapNotNull null
        fact(
            FactKind.HOT_STREAK,
            listOf(p),
            R.string.stats_record_hot_streak,
            listOf(R.string.banner_hot_streak_1, R.string.banner_hot_streak_2, R.string.banner_hot_streak_3),
            name(p),
            n,
            value = number(n),
        )
    }

    fun winStreaks(): List<BannerFact> = if (versus.size < BANNER_MIN_GAMES) {
        emptyList()
    } else {
        everyone.mapNotNull { p ->
            val mine = versusOf(p)
            val n = mine.reversed().takeWhile { p in it.winners }.size
            if (n < WIN_STREAK_MIN || !mine.last().isRecent()) return@mapNotNull null
            fact(
                FactKind.WIN_STREAK,
                listOf(p),
                R.string.banner_kicker_win_streak,
                listOf(R.string.banner_win_streak_1, R.string.banner_win_streak_2, R.string.banner_win_streak_3),
                name(p),
                n,
                value = number(n),
            )
        }
    }

    /** Average of the last rounds, highest-wins games only. */
    fun highScorer(): BannerFact? {
        val form = everyone.mapNotNull { p ->
            val mine = counted.filter { !it.rules.lowestWins }
                .flatMap { g -> g.doneResults().filter { it.second == p }.map { g to g.roundPoints(it.first, p) } }
                .takeLast(BANNER_FORM_ROUNDS)
            if (mine.size < MIN_ROUNDS_FOR_RATE || !mine.last().first.isRecent()) null else p to mine.map { it.second }.average()
        }.sortedByDescending { it.second }
        if (form.size < 2) return null
        val (p, average) = form[0]
        val second = form[1].second
        val ahead = average - second
        if (ahead < BANNER_FORM_GAP && (second <= 0 || ahead < BANNER_FORM_GAP_PART * second)) return null
        val n = Math.round(average).toInt()
        if (n < BANNER_MIN_POINTS) return null
        return fact(
            FactKind.HIGH_SCORER,
            listOf(p),
            R.string.banner_kicker_high_scorer,
            listOf(R.string.banner_high_scorer_1, R.string.banner_high_scorer_2, R.string.banner_high_scorer_3),
            name(p),
            formatPoints(n),
            value = number(n),
        )
    }

    private val rated = all.players.filter { it.bustRounds >= MIN_ROUNDS_FOR_RATE }

    /** Nobody else has exactly the same bust rate. */
    private fun sole(c: CountRecord): Boolean = rated.count { it.busts.toLong() * c.of == c.count.toLong() * it.bustRounds } == 1

    fun gambler(): BannerFact? {
        val m = all.records.bustMagnet ?: return null
        if (rated.size < 2 || m.percent < GAMBLER_MIN_PERCENT || !sole(m)) return null
        return fact(
            FactKind.GAMBLER,
            listOf(m.playerId),
            R.string.banner_kicker_gambler,
            listOf(R.string.banner_gambler_1, R.string.banner_gambler_2, R.string.banner_gambler_3),
            name(m.playerId),
            value = uiText(R.string.banner_bust_rate, m.percent),
            bust = true,
            recent = false,
        )
    }

    fun careful(): BannerFact? {
        val c = all.records.careful ?: return null
        val m = all.records.bustMagnet ?: return null
        if (m.percent - c.percent < CAREFUL_MIN_GAP || !sole(c)) return null
        return fact(
            FactKind.CAREFUL,
            listOf(c.playerId),
            R.string.banner_kicker_careful,
            listOf(R.string.banner_careful_1, R.string.banner_careful_2, R.string.banner_careful_3),
            name(c.playerId),
            // Praise: no bust rate next to it (the word is always in the bust magenta).
            recent = false,
        )
    }

    /** The biggest comeback of the newest games, else the biggest of all. */
    fun comeback(): BannerFact? {
        if (versus.size < BANNER_MIN_GAMES) return null
        val now = versus.filter { it.isRecent() && it.rules.lowestWins == all.lowestWins }.mapNotNull { it.comeback() }.maxByOrNull { it.behind }
        val c = now ?: all.records.biggestComeback ?: return null
        return fact(
            FactKind.COMEBACK,
            listOf(c.playerId),
            R.string.story_kicker_comeback,
            listOf(R.string.banner_comeback_1, R.string.banner_comeback_2, R.string.banner_comeback_3),
            name(c.playerId),
            formatPoints(c.behind),
            value = number(-c.behind),
            recent = now != null,
        )
    }

    /** Alone with the most wins of the last game night. */
    fun champion(): BannerFact? {
        val c = night.records.mostWins.singleOrNull() ?: return null
        if (c.count < CHAMPION_MIN_WINS) return null
        return fact(
            FactKind.CHAMPION,
            listOf(c.playerId),
            R.string.banner_kicker_champion,
            listOf(R.string.banner_champion_1, R.string.banner_champion_2, R.string.banner_champion_3),
            name(c.playerId),
            c.count,
        )
    }

    fun rivals(): BannerFact? = all.records.rivals?.let { r ->
        fact(
            FactKind.RIVALS,
            listOf(r.player, r.opponent),
            R.string.stats_record_rivals,
            listOfNotNull(
                R.string.banner_rivals_1,
                R.string.banner_rivals_2.takeIf { r.ahead - r.behind <= NECK_AND_NECK_MAX },
                R.string.banner_rivals_3,
            ),
            name(r.player),
            name(r.opponent),
            value = uiText(R.string.stats_score, r.ahead, r.behind),
            recent = false,
        )
    }

    fun bigRound(): BannerFact? {
        val r = all.records.bestRound ?: return null
        if (all.lowestWins || all.rounds < BANNER_MIN_ROUNDS || all.players.size < 2 || r.points < BANNER_MIN_POINTS) return null
        if (all.players.count { it.bestRound?.points == r.points } > 1) return null
        return fact(
            FactKind.BIG_ROUND,
            listOf(r.playerId),
            R.string.story_kicker_best_round,
            listOf(R.string.banner_big_round_1, R.string.banner_big_round_2, R.string.banner_big_round_3),
            name(r.playerId),
            formatPoints(r.points),
            value = number(r.points),
            recent = r.gameId in recent,
        )
    }

    /** One win behind the only leader, or two tied at the top. */
    fun verge(): List<BannerFact> {
        val top = all.players.maxOfOrNull { it.wins } ?: 0
        if (versus.size < BANNER_MIN_GAMES || top < 2) return emptyList()
        val leaders = all.players.filter { it.wins == top }.map { it.playerId }
        return when (leaders.size) {
            1 -> all.players.filter { it.wins == top - 1 && playsLately(it.playerId) }.map { c ->
                fact(
                    FactKind.CATCH_UP,
                    listOf(c.playerId, leaders[0]),
                    R.string.banner_kicker_verge,
                    listOf(R.string.banner_catch_up_1, R.string.banner_catch_up_2, R.string.banner_catch_up_3),
                    name(c.playerId),
                    name(leaders[0]),
                )
            }
            2 -> if (leaders.none { playsLately(it) }) {
                emptyList()
            } else {
                listOf(
                    fact(
                        FactKind.TIED_TOP,
                        leaders,
                        R.string.banner_kicker_tied,
                        listOf(R.string.banner_tied_1, R.string.banner_tied_2, R.string.banner_tied_3),
                        name(leaders[0]),
                        name(leaders[1]),
                        top,
                    ),
                )
            }
            else -> emptyList()
        }
    }

    /** A round number is near: the next win, the next game, or at most three busts away. */
    fun milestones(): List<BannerFact> = all.players.filter { playsLately(it.playerId) }.flatMap { s ->
        val p = s.playerId
        listOfNotNull(
            milestoneAhead(s.wins, within = 1, first = 5)?.let {
                fact(
                    FactKind.MILESTONE_WINS,
                    listOf(p),
                    R.string.banner_kicker_verge,
                    listOf(R.string.banner_milestone_wins_1, R.string.banner_milestone_wins_2, R.string.banner_milestone_wins_3),
                    name(p),
                    it,
                    value = number(s.wins),
                )
            },
            milestoneAhead(s.busts, within = 3, first = 25)?.let {
                fact(
                    FactKind.MILESTONE_BUSTS,
                    listOf(p),
                    R.string.banner_kicker_verge,
                    listOf(R.string.banner_milestone_busts_1, R.string.banner_milestone_busts_2, R.string.banner_milestone_busts_3),
                    name(p),
                    it,
                    value = uiText(R.string.story_bust_count, s.busts),
                    bust = true,
                )
            },
            milestoneAhead(s.games, within = 1, first = 10)?.let {
                fact(
                    FactKind.MILESTONE_GAMES,
                    listOf(p),
                    R.string.banner_kicker_anniversary,
                    listOf(R.string.banner_milestone_games_1, R.string.banner_milestone_games_2, R.string.banner_milestone_games_3),
                    name(p),
                    it,
                    value = number(it),
                )
            },
        )
    }

    /** Milestones of wins and games passed on the last game night. */
    fun reached(): List<BannerFact> = night.players.flatMap { n ->
        val p = n.playerId
        val total = all.player(p) ?: return@flatMap emptyList()
        listOfNotNull(
            milestoneReached(total.wins - n.wins, total.wins, first = 5)?.let {
                fact(
                    FactKind.WINS_REACHED,
                    listOf(p),
                    R.string.banner_kicker_reached,
                    // Already past it: only "win number 5" is still true.
                    if (total.wins == it) {
                        listOf(R.string.banner_wins_reached_1, R.string.banner_wins_reached_2, R.string.banner_wins_reached_3)
                    } else {
                        listOf(R.string.banner_wins_reached_2)
                    },
                    name(p),
                    it,
                    value = number(it),
                )
            },
            milestoneReached(total.games - n.games, total.games, first = 10)?.let {
                fact(
                    FactKind.GAMES_REACHED,
                    listOf(p),
                    R.string.banner_kicker_reached,
                    if (total.games == it) {
                        listOf(R.string.banner_games_reached_1, R.string.banner_games_reached_2, R.string.banner_games_reached_3)
                    } else {
                        listOf(R.string.banner_games_reached_2)
                    },
                    name(p),
                    it,
                    value = number(it),
                )
            },
        )
    }

    /** Due for a win: somebody who has won before, but not for long enough at tables of their size. */
    fun drySpells(): List<BannerFact> = everyone.filter { playsLately(it) }.mapNotNull { p ->
        val mine = versusOf(p)
        val since = mine.reversed().indexOfFirst { p in it.winners }
        if (since < DRY_SPELL_MIN || since < 2 * mine.map { it.playerIds.size }.average()) return@mapNotNull null
        fact(
            FactKind.DRY_SPELL,
            listOf(p),
            R.string.banner_kicker_dry_spell,
            listOf(R.string.banner_dry_spell_1, R.string.banner_dry_spell_2, R.string.banner_dry_spell_3),
            name(p),
            since,
        )
    }

    /** [known] = played before a statistics reset. */
    fun newcomers(known: Set<Long>): List<BannerFact> = everyone.filter { it !in known }.mapNotNull { p ->
        val first = counted.indexOfFirst { p in it.everyoneIds }
        val played = counted.count { p in it.everyoneIds }
        if (first < BANNER_MIN_GAMES || first < counted.size - NEWCOMER_NEWEST || played > NEWCOMER_MAX_GAMES) return@mapNotNull null
        // At somebody's table, not a new group of their own.
        val before = counted.take(first).flatMap { it.everyoneIds }.toSet()
        if (counted[first].everyoneIds.none { it in before }) return@mapNotNull null
        fact(
            FactKind.NEWCOMER,
            listOf(p),
            R.string.banner_kicker_newcomer,
            listOf(R.string.banner_newcomer_1, R.string.banner_newcomer_2, R.string.banner_newcomer_3),
            name(p),
        )
    }

    fun flip7s(): BannerFact? {
        val m = all.records.mostFlip7s ?: return null
        if (m.count < FLIP7_COLLECTOR_MIN || all.players.count { it.flip7s == m.count } > 1) return null
        return fact(
            FactKind.FLIP7S,
            listOf(m.playerId),
            R.string.stats_record_flip7s,
            listOf(R.string.banner_flip7s_1, R.string.banner_flip7s_2, R.string.banner_flip7s_3),
            name(m.playerId),
            m.count,
            value = number(m.count),
            recent = false,
        )
    }

    /** Skyjo: the lowest average per round. */
    fun minimalist(): BannerFact? {
        val skyjo = counted.filter { it.rules.lowestWins }.ifEmpty { return null }
        val rated = computeStats(skyjo).players.filter { it.pointRounds >= MIN_ROUNDS_FOR_RATE }.sortedBy { it.pointsPerRound }
        if (rated.size < 2) return null
        val average = rated[0].pointsPerRound ?: return null
        val second = rated[1].pointsPerRound ?: return null
        if (second - average < MINIMALIST_GAP) return null
        val p = rated[0].playerId
        val n = Math.round(average).toInt()
        return fact(
            FactKind.MINIMALIST,
            listOf(p),
            R.string.banner_kicker_minimalist,
            // Without the sentence that counts points when it would be "1 points" or less.
            listOfNotNull(R.string.banner_minimalist_1.takeIf { n >= BANNER_MIN_POINTS }, R.string.banner_minimalist_2, R.string.banner_minimalist_3),
            name(p),
            formatPoints(n),
            value = number(n),
            recent = false,
        )
    }

    fun regulars(): List<BannerFact> = all.players.filter { it.games >= REGULAR_MIN_GAMES && playsLately(it.playerId) }.map { s ->
        fact(
            FactKind.REGULAR,
            listOf(s.playerId),
            R.string.banner_kicker_regular,
            listOf(R.string.banner_regular_1, R.string.banner_regular_2, R.string.banner_regular_3),
            name(s.playerId),
            s.games,
            value = number(s.games),
            recent = false,
        )
    }
}

/** The round numbers that are told: 5, 10, 25, 50, 75, 100, then every 50. */
private fun milestones(first: Int): Sequence<Int> = (sequenceOf(5, 10, 25, 50, 75) + generateSequence(100) { it + 50 }).filter { it >= first }

/** The round number ahead of [count], from [first] on, if at most [within] away; `null` = none near. */
internal fun milestoneAhead(count: Int, within: Int, first: Int): Int? = milestones(first).first { it > count }.takeIf { it - count <= within }

/** The biggest round number from [first] on that lies after [before], up to [after]; `null` = none. */
internal fun milestoneReached(before: Int, after: Int, first: Int): Int? = milestones(first).takeWhile { it <= after }.lastOrNull { it > before }
