package net.moesli.scan7.ui.round

import kotlin.math.ceil
import net.moesli.scan7.game.GameState

/*
 * "Start next round automatically" (round menu setting, app-wide, default on): once everyone of
 * the running round is done, a ring around the round number counts down [AUTO_NEXT_MS], then the
 * next round starts as if "Next round" was tapped. Tapping the ring cancels it for that round.
 * The decisions and the countdown arithmetic live here (plain Kotlin, JVM unit tested); the round
 * route drives the clock and the screen only draws the ring.
 */

/** App setting key (settings table): "false" = off; anything else (or missing: never set) = on. */
const val AUTO_NEXT_SETTING_KEY = "auto_next_round"

/** Countdown length before the next round starts by itself. */
const val AUTO_NEXT_MS = 8_000L

/** The stored setting value as on / off (default on: only an explicit "off" turns it off). */
fun autoNextFromSetting(value: String?): Boolean = value != false.toString()

/** The value [AUTO_NEXT_SETTING_KEY] stores for [on]. */
fun autoNextSettingValue(on: Boolean): String = on.toString()

/**
 * Whether the countdown runs now.
 *
 * @param enabled the app setting.
 * @param mayStartNext this phone starts rounds: a local game or the host, never a guest / joined copy.
 * @param busy something is on top of the round (a sheet, the menu, a dialog, arrange mode): the
 *   countdown waits and starts again from the full time once it is gone.
 * @param cancelledRound the round whose countdown was tapped away (`null` = none).
 * @param undoShowing an Undo toast is up (the bust toast): the countdown waits for it and then
 *   starts from the full time, so the next round never ends the undo window.
 */
fun autoNextRuns(
    enabled: Boolean,
    mayStartNext: Boolean,
    state: GameState,
    busy: Boolean,
    cancelledRound: Int?,
    undoShowing: Boolean = false,
): Boolean {
    if (!enabled || !mayStartNext || busy || undoShowing) return false
    val round = state.currentRound
    if (round.isClosed || state.abandoned || !state.isRoundComplete) return false
    if (cancelledRound == round.number) return false
    // Closing this round ends the game: no countdown, the player sees the last round and taps on.
    return !state.closingEndsGame()
}

/**
 * Remaining part of the countdown ring (1 = full, 0 = done) after [elapsedMs] of [totalMs].
 * [stepped] (reduce motion): whole seconds only, so the ring changes once a second instead of
 * moving smoothly.
 */
fun autoNextRemaining(elapsedMs: Long, totalMs: Long = AUTO_NEXT_MS, stepped: Boolean = false): Float {
    if (totalMs <= 0) return 0f
    val left = (totalMs - elapsedMs).coerceIn(0L, totalMs)
    if (!stepped) return left.toFloat() / totalMs
    val totalSeconds = ceil(totalMs / 1000.0)
    return (ceil(left / 1000.0) / totalSeconds).toFloat()
}

/** Whole seconds left (rounded up: 8 at the start, 1 in the last second, 0 when done). */
fun autoNextSecondsLeft(elapsedMs: Long, totalMs: Long = AUTO_NEXT_MS): Int =
    ceil((totalMs - elapsedMs).coerceAtLeast(0L) / 1000.0).toInt()
