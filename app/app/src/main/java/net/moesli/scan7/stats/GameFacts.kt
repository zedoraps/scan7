package net.moesli.scan7.stats

import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.PlayerResult
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.game.RoundState

/*
 * Facts about one game that both the cross-game stats and Game over's highlights use. Only closed
 * rounds count (the running round of an abandoned game is not a result).
 */

/** Closed rounds, in order (always a prefix of the rounds). */
val GameState.closedRounds: List<RoundState> get() = rounds.filter { it.isClosed }

/** Over with a winner: not abandoned, and not ended before anybody had points (ended early otherwise counts; its leaders won). */
val GameState.isFinished: Boolean get() = isOver && !abandoned && winners.isNotEmpty()

/** The game has a Rewind story: played to an end (a winner or not) with at least one closed round. Abandoned games have none. */
val GameState.hasRewind: Boolean get() = isOver && !abandoned && closedRounds.isNotEmpty()

/** Played with others (two or more players ever): counts for games, wins and head-to-head. */
val GameState.isVersus: Boolean get() = everyoneIds.size >= 2

/** Last moment something happened: the last round closed, else the finish, else the start. */
val GameState.lastActivity: Long get() = closedRounds.mapNotNull { it.closedAt }.maxOrNull() ?: finishedAt ?: startedAt

/** A scored row with the Flip 7 bonus, as far as its cards were recorded. */
val PlayerResult.isFlip7: Boolean get() = status == ResultStatus.SCORED && (breakdown?.flip7Bonus ?: 0) > 0

/** [a] is a better score than [b] in this game (lowest wins: smaller). */
internal fun GameState.better(a: Int, b: Int): Boolean = if (rules.lowestWins) a < b else a > b

/**
 * Totals of everyone after each closed round, for the race chart: [totals] per player, index = round
 * (0 = start). A player who joined later or left has a line only for [spans] (round indices).
 */
data class RaceSeries(
    val target: Int,
    val lowestWins: Boolean,
    val players: List<Long>,
    val totals: Map<Long, List<Int>>,
    val spans: Map<Long, IntRange> = emptyMap(),
    /** [GameState.leadChanges]. */
    val leadChanges: Int = 0,
) {
    val rounds: Int get() = totals.values.firstOrNull()?.size?.minus(1) ?: 0

    fun final(playerId: Long): Int = totals.getValue(playerId).last()

    fun span(playerId: Long): IntRange = spans[playerId] ?: 0..rounds

    /** Best final total first. */
    val ranked: List<Long> get() = players.sortedByDescending { if (lowestWins) -final(it) else final(it) }
}

fun GameState.race(): RaceSeries {
    val closed = closedRounds.size
    val steps = (0..closed).map { totalsThrough(it) }
    val spans = everyoneIds.associateWith { p ->
        val from = (joinedRound(p) - 1).coerceIn(0, closed)
        val until = ((leftRound(p) ?: (closed + 1)) - 1).coerceIn(from, closed)
        from..until
    }
    return RaceSeries(target, rules.lowestWins, everyoneIds, everyoneIds.associateWith { p -> steps.map { it.getValue(p) } }, spans, leadChanges())
}

/** The player(s) with the best total after each closed round among those who played it (index 0 = round 1). */
internal fun GameState.leadersByRound(): List<Set<Long>> = closedRounds.map { r ->
    val t = totalsThrough(r.number).filterKeys { playedIn(it, r.number) }
    if (t.isEmpty()) {
        emptySet()
    } else {
        val best = if (rules.lowestWins) t.values.min() else t.values.max()
        t.filterValues { it == best }.keys
    }
}

/** How often a different player took the lead alone (a shared lead keeps the last sole leader). */
fun GameState.leadChanges(): Int {
    var last: Long? = null
    var changes = 0
    for (leaders in leadersByRound()) {
        val sole = leaders.singleOrNull() ?: continue
        if (last != null && sole != last) changes++
        last = sole
    }
    return changes
}

/** The sole winner's and the runner-up's final gap (finished games with two or more seated players). */
fun GameState.finish(): FinishRecord? {
    if (!isFinished || playerIds.size < 2) return null
    val winner = winners.singleOrNull() ?: return null
    val t = totals.filterKeys { it in playerIds }
    val others = t.filterKeys { it != winner }
    val second = (if (rules.lowestWins) others.minByOrNull { it.value } else others.maxByOrNull { it.value }) ?: return null
    val margin = if (rules.lowestWins) second.value - t.getValue(winner) else t.getValue(winner) - second.value
    return FinishRecord(winner, second.key, margin, id, finishedAt ?: lastActivity)
}

/** Points behind that make a win a comeback: a quarter of the target, at least [COMEBACK_MIN]. */
val GameState.comebackMin: Int get() = maxOf(COMEBACK_MIN, target / 4)

/**
 * The sole winner's biggest gap to the leader after a round, if at least [min] points. Round 1
 * doesn't count: everybody is behind somebody's lucky first round.
 */
fun GameState.comeback(min: Int = comebackMin): ComebackRecord? {
    if (!isFinished) return null
    val winner = winners.singleOrNull() ?: return null
    var best: ComebackRecord? = null
    for (r in closedRounds.drop(1)) {
        val t = totalsThrough(r.number).filterKeys { playedIn(it, r.number) }
        val mine = t[winner] ?: continue
        val lead = if (rules.lowestWins) t.values.min() else t.values.max()
        val behind = if (rules.lowestWins) mine - lead else lead - mine
        if (behind >= min && behind > (best?.behind ?: 0)) best = ComebackRecord(winner, behind, r.number, id, finishedAt ?: lastActivity)
    }
    return best
}

/**
 * [playerId]'s longest run of rounds in this game that are busts ([busts] = true) or scored rows
 * (rounds they didn't play don't break it); `null` without one or in a game without busts.
 */
fun GameState.longestStreak(playerId: Long, busts: Boolean): StreakRecord? {
    if (!rules.hasBust) return null
    var run = 0
    var first = 0
    var best: StreakRecord? = null
    for (r in closedRounds) {
        val res = r.results[playerId]?.takeIf { it.isDone } ?: continue
        val hit = (res.status == ResultStatus.BUST) == busts
        if (hit && run == 0) first = r.number
        run = if (hit) run + 1 else 0
        if (run > (best?.length ?: 0)) best = StreakRecord(playerId, run, id, first, r.number)
    }
    return best
}

/** [playerId]'s closed rounds in order: `true` = bust, `false` = scored (rounds they didn't play are left out). */
fun GameState.bustMarks(playerId: Long): List<Boolean> =
    closedRounds.mapNotNull { r -> r.results[playerId]?.takeIf { it.isDone }?.let { it.status == ResultStatus.BUST } }

/** Every done result of the closed rounds: round, player, result. */
internal fun GameState.doneResults(): List<Triple<RoundState, Long, PlayerResult>> =
    closedRounds.flatMap { r -> r.results.filter { it.value.isDone }.map { (p, res) -> Triple(r, p, res) } }

/** [playerId]'s best counted round of this game (scored rows only). */
fun GameState.bestRound(playerId: Long? = null): RoundRecord? {
    var best: RoundRecord? = null
    for ((r, p, res) in doneResults()) {
        if (playerId != null && p != playerId) continue
        if (res.status != ResultStatus.SCORED) continue
        val pts = roundPoints(r, p)
        if (best == null || better(pts, best.points)) best = RoundRecord(p, pts, id, r.number, r.closedAt ?: lastActivity)
    }
    return best
}

/**
 * Game nights of [games] (games with a closed round), newest first: a game starting more than
 * [gap] after the previous game's [lastActivity] starts a new night.
 */
fun gameNights(games: List<GameState>, gap: Long = NIGHT_GAP_MS): List<GameNight> {
    val nights = mutableListOf<GameNight>()
    for (g in games.filter { it.closedRounds.isNotEmpty() }.sortedBy { it.startedAt }) {
        val last = nights.lastOrNull()
        if (last != null && g.startedAt - last.end <= gap) {
            nights[nights.lastIndex] = last.copy(end = maxOf(last.end, g.lastActivity), gameIds = last.gameIds + g.id)
        } else {
            nights += GameNight(g.startedAt, g.lastActivity, listOf(g.id))
        }
    }
    return nights.reversed()
}
