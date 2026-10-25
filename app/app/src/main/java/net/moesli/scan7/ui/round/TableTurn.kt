package net.moesli.scan7.ui.round

import net.moesli.scan7.game.TablePosition

/*
 * Turning the table view of a joined game (multiplayer guest): the seats rotate around the table
 * center in quarter turns so the guest sees the players where they really sit from their side of
 * the table. Only the positions turn; cards, avatars and texts stay upright. A local view setting
 * of that phone (never sent to the host, never stored in the game). Plain Kotlin, JVM unit tested.
 */

/** Quarter turns of the table view: 0 → 90 → 180 → 270 → 0 degrees clockwise. */
const val TABLE_TURNS = 4

/** The next step of the rotate button: one quarter turn further, back to 0 after 270°. */
fun nextTableTurn(turns: Int): Int = (turns + 1).mod(TABLE_TURNS)

/** Degrees clockwise shown for [turns] quarter turns (0, 90, 180, 270). */
fun tableTurnDegrees(turns: Int): Int = turns.mod(TABLE_TURNS) * 90

/**
 * This normalized table position (0–1 in the arrangeable area) turned [turns] quarter turns
 * clockwise around the area center (negative = counter-clockwise). One clockwise turn maps
 * (x, y) → (1 − y, x): the top seat goes to the right, the right one to the bottom. Normalized
 * coordinates, so the default ellipse maps onto the default ellipse whatever the area's aspect.
 */
fun TablePosition.turned(turns: Int): TablePosition = when (turns.mod(TABLE_TURNS)) {
    1 -> TablePosition(1f - y, x)
    2 -> TablePosition(1f - x, 1f - y)
    3 -> TablePosition(y, 1f - x)
    else -> this
}
