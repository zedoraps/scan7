package net.moesli.scan7.stats

import net.moesli.scan7.game.GameState

/*
 * "Reset statistics" (docs/dev/STATS.md): nothing is deleted, the app only remembers since when games
 * count. Stats, player pages, Home's card and the game night / all games Rewind use the games that
 * ended at that moment or later; a single game's race, highlights and Rewind don't.
 */

/** Settings key of the moment (epoch ms) since when games count; empty or unset = all of them. */
const val STATS_SINCE_SETTING_KEY = "stats_since"

/** The stored value of [STATS_SINCE_SETTING_KEY]; `null` = every game counts (also if unreadable). */
fun statsSinceFromSetting(value: String?): Long? = value?.toLongOrNull()

/**
 * When the game ended, for "counts since": its finish (a game still running at the reset counts as a
 * whole when it ends later). An abandoned game ended with its last closed round, not on the day
 * another game was started.
 */
val GameState.endedAt: Long get() = if (abandoned) lastActivity else finishedAt ?: lastActivity

/** The games that count: those that ended at [since] or later; every game without one. */
fun List<GameState>.countedSince(since: Long?): List<GameState> = if (since == null) this else filter { it.endedAt >= since }
