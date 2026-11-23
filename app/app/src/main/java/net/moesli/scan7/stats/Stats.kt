package net.moesli.scan7.stats

import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.scoring.CardKind

/**
 * The statistics of [all] (this phone's own past games: finished and abandoned, joined copies
 * left out by the caller) for [filter]. Round stats (rounds, busts, best round, Flip 7s, streaks)
 * count every closed round, abandoned and solo games included; game stats (games, wins, highest
 * total, finishes, head-to-head, form) count finished games with others only. Point records follow
 * the games' direction: with Skyjo alone, the lowest is best; mixed with highest-wins games, Skyjo
 * only adds games and wins.
 */
fun computeStats(all: List<GameState>, filter: StatsFilter = StatsFilter()): StatsSummary {
    val counted = all.filter { it.closedRounds.isNotEmpty() }
    val kinds = counted.map { it.kind }.distinct().sortedBy { it.ordinal }
    val ofKind = counted.filter { filter.kind == null || it.kind == filter.kind }
    val nights = gameNights(counted)
    val lastNight = gameNights(ofKind).firstOrNull()
    val games = when (filter.period) {
        StatsPeriod.ALL_TIME -> ofKind
        StatsPeriod.LAST_NIGHT -> lastNight?.gameIds?.toSet().orEmpty().let { ids -> ofKind.filter { it.id in ids } }
    }
    val lowestWins = games.isNotEmpty() && games.all { it.rules.lowestWins }
    val acc = mutableMapOf<Long, Acc>()
    fun of(p: Long) = acc.getOrPut(p) { Acc(p) }
    val cards = mutableMapOf<Card, Int>()
    val finishes = mutableListOf<FinishRecord>()
    val comebacks = mutableListOf<ComebackRecord>()
    for (g in games) {
        val points = g.rules.lowestWins == lowestWins
        for ((r, p, res) in g.doneResults()) {
            val a = of(p)
            a.rounds++
            if (g.rules.hasBust) a.bustRounds++
            if (res.status == ResultStatus.BUST) a.busts++
            if (res.isFlip7) a.flip7s++
            if (!points) continue
            val pts = g.roundPoints(r, p)
            a.points += pts
            a.pointRounds++
            if (res.status == ResultStatus.BUST) {
                a.bucketBusts++
            } else {
                a.buckets[RoundBuckets.bucketOf(pts)]++
                val best = a.bestRound
                if (best == null || (if (lowestWins) pts < best.points else pts > best.points)) {
                    a.bestRound = RoundRecord(p, pts, g.id, r.number, r.closedAt ?: g.lastActivity)
                }
                if (g.kind == GameKind.FLIP7) res.cards.filter { !it.ignored }.mapNotNull { it.card as? Card }.filter { it.kind == CardKind.NUMBER }
                    .forEach { cards[it] = (cards[it] ?: 0) + 1 }
            }
        }
        for (p in g.everyoneIds) {
            val a = of(p)
            g.longestStreak(p, busts = true)?.let { if (it.length > (a.bustStreak?.length ?: 0)) a.bustStreak = it }
            g.longestStreak(p, busts = false)?.let { if (it.length > (a.hotStreak?.length ?: 0)) a.hotStreak = it }
        }
        if (!g.isFinished || !g.isVersus) continue
        val winners = g.winners.toSet()
        val ranks = g.standings()
        val at = g.finishedAt ?: g.lastActivity
        for (p in g.playerIds) {
            val a = of(p)
            a.games++
            if (p in winners) a.wins++
            a.form += FormGame(g.id, ranks.getValue(p), g.playerIds.size, p in winners, at)
            if (points) {
                val total = g.total(p)
                val best = a.highestTotal
                if (best == null || (if (lowestWins) total < best.points else total > best.points)) a.highestTotal = TotalRecord(p, total, g.id, at)
            }
            for (o in g.playerIds) {
                if (o == p) continue
                val h = a.h2h.getOrPut(o) { IntArray(3) }
                val (rp, ro) = ranks.getValue(p) to ranks.getValue(o)
                h[if (rp < ro) 0 else if (rp > ro) 1 else 2]++
            }
        }
        if (points) {
            g.finish()?.let { finishes += it }
            g.comeback()?.let { comebacks += it }
        }
    }
    val players = acc.values.map { it.toStats() }
        .sortedWith(compareByDescending<PlayerStats> { it.wins }.thenByDescending { it.winRate ?: -1 }.thenByDescending { it.games }.thenByDescending { it.rounds }.thenBy { it.playerId })
    val rated = players.filter { it.bustRounds >= MIN_ROUNDS_FOR_RATE }
    val magnet = rated.maxWithOrNull(compareBy<PlayerStats> { it.busts.toDouble() / it.bustRounds }.thenBy { it.busts })?.takeIf { it.busts > 0 }
    // Compared as fractions (a / b < c / d), not as rounded percentages.
    val careful = rated
        .minWithOrNull(compareBy<PlayerStats> { it.busts.toDouble() / it.bustRounds }.thenByDescending { it.bustRounds })
        ?.takeIf { c -> magnet != null && c.busts.toLong() * magnet.bustRounds < magnet.busts.toLong() * c.bustRounds }
    val topWins = players.maxOfOrNull { it.wins } ?: 0
    val records = StatsRecords(
        mostWins = if (topWins == 0) emptyList() else players.filter { it.wins == topWins }.map { CountRecord(it.playerId, it.wins, it.games) },
        bestRound = players.mapNotNull { it.bestRound }.bestBy(lowestWins) { it.points },
        highestTotal = players.mapNotNull { it.highestTotal }.bestBy(lowestWins) { it.points },
        closestFinish = finishes.minByOrNull { it.margin },
        biggestComeback = comebacks.maxByOrNull { it.behind },
        longestBustStreak = players.mapNotNull { it.longestBustStreak }.maxByOrNull { it.length }?.takeIf { it.length >= BUST_STREAK_MIN },
        longestHotStreak = players.mapNotNull { it.longestHotStreak }.maxByOrNull { it.length }?.takeIf { it.length >= HOT_STREAK_MIN },
        mostFlip7s = players.maxByOrNull { it.flip7s }?.takeIf { it.flip7s > 0 }?.let { CountRecord(it.playerId, it.flip7s, it.rounds) },
        bustMagnet = magnet?.let { CountRecord(it.playerId, it.busts, it.bustRounds) },
        careful = careful?.let { CountRecord(it.playerId, it.busts, it.bustRounds) },
        rivals = players.flatMap { it.headToHead }
            .filter { it.games >= MIN_GAMES_FOR_RIVALS && it.ahead >= it.behind && it.ahead - it.behind <= RIVALS_MAX_GAP * it.games }
            .maxWithOrNull(compareBy<HeadToHead> { it.games }.thenBy { it.behind - it.ahead }.thenBy { -it.player }),
        luckyCard = cards.filter { it.value >= LUCKY_MIN }
            .maxWithOrNull(compareBy<Map.Entry<Card, Int>> { it.value.toDouble() / flip7Copies(it.key.value ?: 0) }.thenBy { -it.key.ordinal })
            ?.let { CardCount(it.key, it.value) },
    )
    return StatsSummary(
        filter = filter,
        kinds = kinds,
        nights = nights,
        lastNight = lastNight,
        games = games.count { it.isFinished && it.isVersus },
        rounds = games.sumOf { it.closedRounds.size },
        busts = players.sumOf { it.busts },
        flip7s = players.sumOf { it.flip7s },
        players = players,
        records = records,
        lowestWins = lowestWins,
        gameIds = games.map { it.id },
    )
}

private fun <T> List<T>.bestBy(lowest: Boolean, value: (T) -> Int): T? = if (lowest) minByOrNull(value) else maxByOrNull(value)

/** Running sums of one player while [computeStats] walks the games. */
private class Acc(val playerId: Long) {
    var games = 0
    var wins = 0
    var rounds = 0
    var bustRounds = 0
    var busts = 0
    var points = 0
    var pointRounds = 0
    var flip7s = 0
    var bestRound: RoundRecord? = null
    var highestTotal: TotalRecord? = null
    var bustStreak: StreakRecord? = null
    var hotStreak: StreakRecord? = null
    val form = mutableListOf<FormGame>()
    val h2h = mutableMapOf<Long, IntArray>()
    var bucketBusts = 0
    val buckets = IntArray(RoundBuckets.LIMITS.size)

    fun toStats() = PlayerStats(
        playerId = playerId,
        games = games,
        wins = wins,
        rounds = rounds,
        busts = busts,
        points = points,
        pointRounds = pointRounds,
        bustRounds = bustRounds,
        bestRound = bestRound,
        highestTotal = highestTotal,
        flip7s = flip7s,
        longestBustStreak = bustStreak,
        longestHotStreak = hotStreak,
        form = form.sortedByDescending { it.at }.take(FORM_GAMES),
        headToHead = h2h.map { (o, h) -> HeadToHead(playerId, o, h[0], h[1], h[2]) }
            .sortedWith(compareByDescending<HeadToHead> { it.games }.thenByDescending { it.ahead - it.behind }.thenBy { it.opponent }),
        buckets = RoundBuckets(bucketBusts, buckets.toList()),
    )
}
