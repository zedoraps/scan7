package net.moesli.scan7.stats

import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.game.hasSoloResult

/** The highlights of one game (Game over, "Rewind this game"); every part is `null` / empty when there is nothing to tell. */
data class GameHighlights(
    val gameId: Long,
    val kind: GameKind,
    val startedAt: Long,
    val race: RaceSeries,
    /** Closed rounds. */
    val rounds: Int,
    /** Everyone who played. */
    val players: Int,
    val solo: Boolean,
    /** A solo game that reached its target (not ended early, [hasSoloResult]). */
    val soloReached: Boolean,
    val winners: List<Long>,
    val winnerTotal: Int?,
    val bestRound: RoundRecord?,
    val comeback: ComebackRecord?,
    val leadChanges: Int,
    /** The sole leader from round 1 to the end (no lead change, a winner, two or more players). */
    val wireToWire: Long?,
    val finish: FinishRecord?,
    /** Flip 7s per player (only players with one), most first. */
    val flip7s: List<CountRecord>,
    /** The player with the most busts (`null` without any), [CountRecord.of] = their rounds. */
    val mostBusts: CountRecord?,
    val busts: Int,
    /** The longest bust streak, from [BUST_STREAK_MIN]. */
    val bustStreak: StreakRecord?,
    /** The longest run without a bust, from [HOT_STREAK_MIN] (games with busts only). */
    val hotStreak: StreakRecord?,
    /** Players whose best round of this game beats their best of every earlier game (of the same direction). */
    val personalBests: List<RoundRecord>,
    /** Each player's closed rounds in order, `true` = bust (empty for games without busts). */
    val marks: Map<Long, List<Boolean>> = emptyMap(),
) {
    /** A finish within [PHOTO_FINISH_MAX] points. */
    val photoFinish: FinishRecord? get() = finish?.takeIf { it.margin <= PHOTO_FINISH_MAX }
}

/** The highlights of [game]; personal bests compare with [past] (this phone's other games, any order). */
fun gameHighlights(game: GameState, past: List<GameState> = emptyList()): GameHighlights {
    val race = game.race()
    val done = game.doneResults()
    val bustsBy = done.filter { it.third.status == ResultStatus.BUST }.groupingBy { it.second }.eachCount()
    val roundsBy = done.groupingBy { it.second }.eachCount()
    val flips = done.filter { it.third.isFlip7 }.groupingBy { it.second }.eachCount()
    val order = game.everyoneIds
    val winners = game.winners
    val leaders = game.leadersByRound()
    val wire = winners.singleOrNull()?.takeIf { w -> game.isVersus && leaders.isNotEmpty() && leaders.all { it == setOf(w) } }
    val earlier = past.filter { it.id != game.id && it.startedAt <= game.startedAt && it.rules.lowestWins == game.rules.lowestWins }
    val personal = order.mapNotNull { p ->
        val mine = game.bestRound(p) ?: return@mapNotNull null
        val before = earlier.mapNotNull { it.bestRound(p) }
            .let { if (game.rules.lowestWins) it.minByOrNull { r -> r.points } else it.maxByOrNull { r -> r.points } }
            ?: return@mapNotNull null
        mine.takeIf { game.better(it.points, before.points) }
    }
    return GameHighlights(
        gameId = game.id,
        kind = game.kind,
        startedAt = game.startedAt,
        race = race,
        rounds = game.closedRounds.size,
        players = order.size,
        solo = !game.isVersus,
        soloReached = game.hasSoloResult,
        winners = winners,
        winnerTotal = winners.firstOrNull()?.let { game.total(it) },
        bestRound = game.bestRound(),
        comeback = game.comeback(),
        leadChanges = game.leadChanges(),
        wireToWire = wire,
        finish = game.finish(),
        flip7s = order.filter { (flips[it] ?: 0) > 0 }.map { CountRecord(it, flips.getValue(it), roundsBy[it] ?: 0) }.sortedByDescending { it.count },
        mostBusts = order.filter { (bustsBy[it] ?: 0) > 0 }.maxByOrNull { bustsBy.getValue(it) }?.let { CountRecord(it, bustsBy.getValue(it), roundsBy[it] ?: 0) },
        busts = bustsBy.values.sum(),
        bustStreak = order.mapNotNull { game.longestStreak(it, busts = true) }.maxByOrNull { it.length }?.takeIf { it.length >= BUST_STREAK_MIN },
        hotStreak = order.mapNotNull { game.longestStreak(it, busts = false) }.maxByOrNull { it.length }
            ?.takeIf { it.length >= HOT_STREAK_MIN && bustsBy.isNotEmpty() },
        personalBests = personal,
        marks = if (game.rules.hasBust) order.associateWith { game.bustMarks(it) } else emptyMap(),
    )
}
