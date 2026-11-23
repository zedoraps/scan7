package net.moesli.scan7.ui.round

/*
 * The round screen's list view order (Seats | Points in the list header): an app preference of
 * this phone (settings table, also on a joined copy), never sent over multiplayer or stored in the
 * game. Only the list's rows follow it; Scan next, the table view, the seating step and arrange
 * mode keep seating order. Plain Kotlin, JVM unit tested (ListSortTest).
 */

/** How the list view orders its rows. */
enum class ListSort {
    /** Seating order (the default, = clockwise table order). */
    SEATS,

    /** By total, best first (highest first; lowest first when the lowest total wins). */
    POINTS,
}

/** App setting key (settings table): [ListSort.name]; missing or unknown = [ListSort.SEATS]. */
const val LIST_SORT_SETTING_KEY = "list_sort"

/** The stored setting value as a [ListSort] (default Seats). */
fun listSortFromSetting(value: String?): ListSort = ListSort.entries.firstOrNull { it.name == value } ?: ListSort.SEATS

/**
 * [players] (seating order) by their shown total, best first: highest first, or lowest first when
 * [lowestWins] (Skyjo, where the crown counts closed rounds only, so it can be on another row during
 * a round). Equal totals keep seating order (a stable sort).
 */
fun sortByPoints(players: List<RoundPlayer>, lowestWins: Boolean): List<RoundPlayer> =
    if (lowestWins) players.sortedBy { it.player.total } else players.sortedByDescending { it.player.total }

/**
 * The rows the list view shows, in order: by points only with [ListSort.POINTS] outside arrange
 * mode and the seating step (dragging seats needs seating order); else seating order.
 */
val RoundUiState.listRows: List<RoundPlayer>
    get() = if (listSorted) sortByPoints(players, lowestWins) else players

/** The list view shows points order now (see [listRows]). */
val RoundUiState.listSorted: Boolean
    get() = listSort == ListSort.POINTS && !arranging && !seating && players.size > 1
