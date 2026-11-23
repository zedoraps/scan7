package net.moesli.scan7.stats

import net.moesli.scan7.game.GameKind
import net.moesli.scan7.scoring.Card

/*
 * Statistics over this phone's games (docs/dev/STATS.md). Plain Kotlin, JVM unit tested
 * (StatsTest). Every number comes from GameState, so totals,
 * Brutal mode's moved bonus, Skyjo's doubled round ender and adjustments count as on the
 * scoreboard.
 */

/** Which games the Stats screen counts: [kind] `null` = every game, [period] all time or the last game night. */
data class StatsFilter(val kind: GameKind? = null, val period: StatsPeriod = StatsPeriod.ALL_TIME)

enum class StatsPeriod { ALL_TIME, LAST_NIGHT }

/** Games played close together (a new night starts after [NIGHT_GAP_MS] without a game), oldest game first. */
data class GameNight(val start: Long, val end: Long, val gameIds: List<Long>)

/** One player's round: [points] as counted ([net.moesli.scan7.game.GameState.roundPoints]). */
data class RoundRecord(val playerId: Long, val points: Int, val gameId: Long, val round: Int, val at: Long)

/** A game total ([points]) of [playerId] in [gameId]. */
data class TotalRecord(val playerId: Long, val points: Int, val gameId: Long, val at: Long)

/** [winner] beat [runnerUp] by [margin] points (single winner, two or more seated players). */
data class FinishRecord(val winner: Long, val runnerUp: Long, val margin: Int, val gameId: Long, val at: Long)

/** [playerId] won although [behind] points behind the leader after [round]. */
data class ComebackRecord(val playerId: Long, val behind: Int, val round: Int, val gameId: Long, val at: Long)

/**
 * [length] played rounds in a row of [playerId] in one game (busts, or scored rounds), from
 * [firstRound] to [lastRound] (rounds they sat out in between don't break or count).
 */
data class StreakRecord(val playerId: Long, val length: Int, val gameId: Long, val firstRound: Int, val lastRound: Int)

/** [count] of something of [playerId] (e.g. Flip 7s), out of [of] where it is a rate (rounds, games). */
data class CountRecord(val playerId: Long, val count: Int, val of: Int = 0) {
    /** 0–100, rounded. */
    val percent: Int get() = if (of == 0) 0 else Math.round(100.0 * count / of).toInt()
}

/** [player] finished ahead of [opponent] [ahead] times, behind [behind] times, level [even] times. */
data class HeadToHead(val player: Long, val opponent: Long, val ahead: Int, val behind: Int, val even: Int) {
    val games: Int get() = ahead + behind + even
}

/** One finished game of a player for the form row: [rank] of [players] (shared ranks on ties). */
data class FormGame(val gameId: Long, val rank: Int, val players: Int, val won: Boolean, val at: Long)

/** Round results in buckets for the histogram: [busts] and scored rounds by points ([RoundBuckets.LIMITS]). */
data class RoundBuckets(val busts: Int, val scored: List<Int>) {
    companion object {
        /** Lower bound of each scored bucket: below 10, 10–19, …, 50+. */
        val LIMITS = listOf(Int.MIN_VALUE, 10, 20, 30, 40, 50)

        fun bucketOf(points: Int): Int = LIMITS.indexOfLast { points >= it }
    }
}

data class PlayerStats(
    val playerId: Long,
    /** Finished games with others (solo games and abandoned games don't count). */
    val games: Int,
    val wins: Int,
    /** Closed rounds with a result (every counted game, abandoned and solo ones included). */
    val rounds: Int,
    val busts: Int,
    /** Sum of the counted points of [pointRounds] (busts count their 0 or Brutal minus). */
    val points: Int,
    /** Rounds whose points count for [pointsPerRound] (the filter's direction: highest or lowest wins). */
    val pointRounds: Int,
    /** Rounds in games with busts (Flip 7, With a Vengeance): [bustRate]'s base. */
    val bustRounds: Int,
    val bestRound: RoundRecord?,
    val highestTotal: TotalRecord?,
    /** Rows with a Flip 7 (+15), as far as their cards were recorded (scan or typed cards). */
    val flip7s: Int,
    val longestBustStreak: StreakRecord?,
    /** Rounds in a row without a bust. */
    val longestHotStreak: StreakRecord?,
    /** Last finished games with others, newest first (at most [FORM_GAMES]). */
    val form: List<FormGame>,
    /** Against everyone this player finished a game with, most games first. */
    val headToHead: List<HeadToHead>,
    val buckets: RoundBuckets,
) {
    /** 0–100 (rounded), `null` without a finished game. */
    val winRate: Int? get() = if (games == 0) null else Math.round(100.0 * wins / games).toInt()

    /** 0–100 (rounded), `null` without a round. */
    val bustRate: Int? get() = if (bustRounds == 0) null else Math.round(100.0 * busts / bustRounds).toInt()

    /** Average counted points per round (one decimal is enough for the screen), `null` without a round. */
    val pointsPerRound: Double? get() = if (pointRounds == 0) null else points.toDouble() / pointRounds
}

/** The records of the counted games ("Hall of fame"); `null` = nobody has one yet. */
data class StatsRecords(
    /** Everyone tied for the most wins (at least one), in ranking order. */
    val mostWins: List<CountRecord> = emptyList(),
    val bestRound: RoundRecord? = null,
    val highestTotal: TotalRecord? = null,
    val closestFinish: FinishRecord? = null,
    val biggestComeback: ComebackRecord? = null,
    val longestBustStreak: StreakRecord? = null,
    val longestHotStreak: StreakRecord? = null,
    val mostFlip7s: CountRecord? = null,
    /** Highest bust rate among players with at least [MIN_ROUNDS_FOR_RATE] rounds. */
    val bustMagnet: CountRecord? = null,
    /** Lowest bust rate among players with at least [MIN_ROUNDS_FOR_RATE] rounds, strictly below the [bustMagnet]'s. */
    val careful: CountRecord? = null,
    /**
     * The pairing that met most often among the close ones: at least [MIN_GAMES_FOR_RIVALS] games,
     * ahead / behind at most [RIVALS_MAX_GAP] of them apart; [HeadToHead.player] is the one ahead.
     */
    val rivals: HeadToHead? = null,
    /**
     * Flip 7's number card seen most often in scored rows **for its copies in the deck** (twelve 12s,
     * one 1), from [LUCKY_MIN] times. Only Flip 7 rows: the app doesn't know the other decks' counts.
     */
    val luckyCard: CardCount? = null,
)

/** A number card and how often it was recorded in scored rows. */
data class CardCount(val card: Card, val count: Int)

data class StatsSummary(
    val filter: StatsFilter,
    /** Game kinds among all counted games (the filter's choices). */
    val kinds: List<GameKind>,
    /** Every game night of the counted games of any kind, newest first. */
    val nights: List<GameNight>,
    /** The newest night with a game of [filter]'s kind (what "Last game night" counts), `null` without games. */
    val lastNight: GameNight?,
    /** The games of [filter]: finished games with others. */
    val games: Int,
    /** Closed rounds of [filter]'s games. */
    val rounds: Int,
    val busts: Int,
    val flip7s: Int,
    /** Players of [filter]'s games, most wins first (then win rate, games, rounds). */
    val players: List<PlayerStats>,
    val records: StatsRecords,
    /** The games of [filter] have the lowest total winning (Skyjo): point records are lowest-first. */
    val lowestWins: Boolean = false,
    /** Every game of [filter] counted (finished and abandoned, solo too), by id. */
    val gameIds: List<Long> = emptyList(),
) {
    val isEmpty: Boolean get() = rounds == 0

    fun player(id: Long): PlayerStats? = players.firstOrNull { it.playerId == id }
}

/** A new game night starts after this long without a game (an evening that runs past midnight stays one night). */
const val NIGHT_GAP_MS = 6 * 3_600_000L

/** Rates (bust rate) need this many rounds, so one unlucky round doesn't make a "bust magnet". */
const val MIN_ROUNDS_FOR_RATE = 10

/** Rivals need this many finished games together. */
const val MIN_GAMES_FOR_RIVALS = 3

/** Rivals are at most this part of their games apart (a 10–1 is no rivalry). */
const val RIVALS_MAX_GAP = 1.0 / 3

/** A lucky number was seen at least this often. */
const val LUCKY_MIN = 5

/** Copies of Flip 7 number card [value] in the deck: one 0, then as many as the value says. */
fun flip7Copies(value: Int): Int = maxOf(1, value)

/** A comeback counts from this many points behind (or a quarter of the target, [comebackMin]). */
const val COMEBACK_MIN = 40

/** A bust streak is worth telling from this many busts in a row. */
const val BUST_STREAK_MIN = 3

/** A hot streak (rounds without a bust) from this many rounds. */
const val HOT_STREAK_MIN = 5

/** A finish this close (points) is a photo finish. */
const val PHOTO_FINISH_MAX = 10

/** Games in a player's form row. */
const val FORM_GAMES = 10
