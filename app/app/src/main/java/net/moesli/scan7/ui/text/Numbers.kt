package net.moesli.scan7.ui.text

/*
 * How numbers are shown: every negative number with the typographic minus (U+2212), never a
 * hyphen ("−7", not "-7"), so totals, results, bust tags and adjustments read the same. Display
 * only: inputs and parsing keep accepting "-". Plain Kotlin, JVM unit tested (NumbersTest).
 */

/** Typographic minus sign (U+2212). */
const val MINUS_SIGN = '−'

/** Points / a total as shown: "46", "0", "−7". */
fun formatPoints(points: Int): String = if (points < 0) "$MINUS_SIGN${-points.toLong()}" else points.toString()

/** A signed change as shown: "+10", "0", "−12" (adjustments, steps, bust minus cards). */
fun formatSigned(delta: Int): String = if (delta > 0) "+$delta" else formatPoints(delta)

/** Plural count text for the points plurals, whose `%1$s` takes [formatPoints] (e.g. "−7 points"). */
fun pointsPlural(id: Int, points: Int): UiText = uiPlural(id, points, formatPoints(points))
