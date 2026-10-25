package net.moesli.scan7.ui.players

import androidx.compose.ui.graphics.Color
import net.moesli.scan7.game.DEFAULT_TARGET
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.ui.components.PlayerStatus
import net.moesli.scan7.ui.components.PlayerUi
import net.moesli.scan7.ui.components.colorValue

/** The player's avatar color. */
val Player.color: Color get() = avatar.colorValue

/** Component model for a stored player (outside a game: total 0, open). */
fun Player.toUi(
    total: Int = 0,
    status: PlayerStatus = PlayerStatus.Open,
    target: Int = DEFAULT_TARGET,
    isLeader: Boolean = false,
    adjustment: Int? = null,
): PlayerUi = PlayerUi(
    name = name,
    avatar = avatar,
    total = total,
    status = status,
    target = target,
    isLeader = isLeader,
    id = id.toString(),
    adjustment = adjustment,
)

/**
 * Component models for a game's players (status of [round], default the running one): [ids]
 * defaults to the seated players in seating order; pass [GameState.everyoneIds] to include the
 * players who left mid-game.
 */
fun GameState.playerUis(
    players: Map<Long, Player>,
    round: Int = currentRound.number,
    ids: List<Long> = playerIds,
): List<PlayerUi> {
    val totals = totals
    val leaders = leaders.toSet()
    return ids.map { id ->
        val result = result(id, round)
        val status = when (result.status) {
            ResultStatus.OPEN -> PlayerStatus.Open
            ResultStatus.SCORED -> PlayerStatus.Scored(result.ownPoints)
            ResultStatus.BUST -> PlayerStatus.Bust(result.points)
        }
        val adjustment = adjustmentsOf(id).takeIf { it.isNotEmpty() }?.sumOf { it.delta }
        players.getValue(id).toUi(totals.getValue(id), status, target, id in leaders, adjustment)
    }
}
