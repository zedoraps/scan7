package net.moesli.scan7.ui.newgame

import kotlin.math.roundToInt
import net.moesli.scan7.R
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.MAX_PLAYERS
import net.moesli.scan7.game.MIN_PLAYERS
import net.moesli.scan7.game.PlayerResult
import net.moesli.scan7.game.RoundState
import net.moesli.scan7.game.Seat
import net.moesli.scan7.game.TablePosition
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.title
import net.moesli.scan7.ui.text.uiText

/** Target stepper: step and bounds. */
const val TARGET_STEP = 10
const val MIN_TARGET = 50
const val MAX_TARGET = 1000

/**
 * Toggles [id] in the selection. The selection keeps the order players were picked in (that is the
 * initial seating order). Adding beyond [max] is ignored.
 */
fun toggleSelection(selected: List<Long>, id: Long, max: Int = MAX_PLAYERS): List<Long> = when {
    id in selected -> selected - id
    selected.size >= max -> selected
    else -> selected + id
}

/** Seating order for the seating step: kept order of [previous] players still selected, then newly picked ones. */
fun seatingFor(selected: List<Long>, previous: List<Long>): List<Long> =
    previous.filter { it in selected } + selected.filter { it !in previous }

/** Target after [steps] presses of the stepper (negative = minus), on the [TARGET_STEP] grid and clamped. */
fun steppedTarget(current: Int, steps: Int): Int {
    val snapped = if (steps >= 0) {
        (current / TARGET_STEP) * TARGET_STEP
    } else {
        ((current + TARGET_STEP - 1) / TARGET_STEP) * TARGET_STEP
    }
    return (snapped + steps * TARGET_STEP).coerceIn(MIN_TARGET, MAX_TARGET)
}

/** Stepper positions between [MIN_TARGET] and [MAX_TARGET] (for the adjustable semantics' `steps`). */
const val TARGET_STEPS = (MAX_TARGET - MIN_TARGET) / TARGET_STEP - 1

/** Target for a TalkBack "set progress" [value]: nearest [TARGET_STEP], clamped. */
fun targetFromProgress(value: Float): Int {
    if (value.isNaN()) return MIN_TARGET
    return ((value / TARGET_STEP).roundToInt() * TARGET_STEP).coerceIn(MIN_TARGET, MAX_TARGET)
}

/**
 * "Next" is enabled with [minPlayers] (the game's [net.moesli.scan7.game.GameRules.minPlayers]: 1 =
 * solo possible)..[MAX_PLAYERS] players (avatar colors may repeat).
 */
fun canContinue(selectedCount: Int, minPlayers: Int): Boolean =
    selectedCount in maxOf(minPlayers, MIN_PLAYERS)..MAX_PLAYERS

/**
 * The hint over the pick-players buttons: too few ("Pick at least 2 players."; a game that can be
 * played solo: "Pick the players, or just yourself for a solo game."), the maximum, or on New game
 * ([soloTarget] = the target) with one player picked the solo challenge ("… how many rounds do you
 * need to reach 200?"). `null` = no hint (also without any stored [hasPlayers]).
 */
fun pickPlayersHint(selectedCount: Int, hasPlayers: Boolean, minPlayers: Int, soloTarget: Int?): UiText? = when {
    !hasPlayers -> null
    selectedCount < minPlayers -> if (minPlayers <= 1) uiText(R.string.newgame_pick_players) else uiText(R.string.newgame_min_players, minPlayers)
    selectedCount >= MAX_PLAYERS -> uiText(R.string.newgame_max_players, MAX_PLAYERS)
    selectedCount == 1 && soloTarget != null -> uiText(R.string.newgame_solo_hint, soloTarget)
    else -> null
}

/**
 * The New game steps, in order: who plays, the game and its options (+ target), the seats. Saved
 * in the screen state and named by [net.moesli.scan7.ui.nav.Route.NewGame.step] (the step it opens on).
 */
enum class NewGameStep {
    PLAYERS,
    GAME,
    SEATS,
    ;

    /** 1-based, for "2/3". */
    val number: Int get() = ordinal + 1

    /** The step before this one (`null` on the first: Back leaves New game). */
    val previous: NewGameStep? get() = entries.getOrNull(ordinal - 1)

    companion object {
        val COUNT: Int get() = entries.size
    }
}

/**
 * The New game header subtitle for [step]: "1/3 · Who's playing? · 3 of 10", "2/3 · Game"; on the
 * seats step (its title is "Seats") just "3/3". [spoken] gives the TalkBack form ("Step 2 of 3:
 * Game"; "2/3" would be read as a fraction).
 */
fun newGameSubtitle(step: NewGameStep, selectedCount: Int, spoken: Boolean = false): UiText {
    val name = when (step) {
        NewGameStep.PLAYERS -> uiText(R.string.newgame_subtitle, selectedCount, MAX_PLAYERS)
        NewGameStep.GAME -> uiText(R.string.newgame_game)
        NewGameStep.SEATS -> return uiText(if (spoken) R.string.newgame_step_number_spoken else R.string.newgame_step_number, step.number, NewGameStep.COUNT)
    }
    return uiText(if (spoken) R.string.newgame_step_spoken else R.string.newgame_step, step.number, NewGameStep.COUNT, name)
}

/**
 * Step 1's minimum: the smallest [net.moesli.scan7.game.GameRules.minPlayers] of the offered
 * [games] (the game is chosen on step 2, which checks that game's own minimum, see [gameStepHint]).
 */
fun pickMinPlayers(games: List<GameKind>): Int = games.minOfOrNull { it.rules.minPlayers } ?: MIN_PLAYERS

/**
 * The hint over the game step's Next: too few players for [kind] ("Skyjo needs at least 2 players.
 * Go back and pick more."; Next is then disabled, see [canContinue]), the solo challenge with one
 * player and the chosen [target], else `null`.
 */
fun gameStepHint(selectedCount: Int, kind: GameKind, target: Int): UiText? = when {
    selectedCount < kind.rules.minPlayers -> uiText(R.string.newgame_game_min_players, kind.title(), kind.rules.minPlayers)
    selectedCount == 1 -> uiText(R.string.newgame_solo_hint, target)
    else -> null
}

/**
 * The seating step's seats before the game exists: player ids in seating order with their table
 * positions. Moves follow the game's own rules ([GameState.movePosition]: order re-derived
 * clockwise; [GameState.swapSeats]: list drop swaps), so the arranged table is exactly what the
 * game starts with.
 */
data class SeatingDraft(val seats: List<Seat>) {
    val ids: List<Long> get() = seats.map { it.playerId }
    val positions: List<TablePosition> get() = seats.map { it.position }

    /** Table view drop of [playerId] at [position]. */
    fun moveCard(playerId: Long, position: TablePosition): SeatingDraft =
        if (playerId in ids) SeatingDraft(asGame().movePosition(playerId, position).seats) else this

    /** List view drop: the players at seats [from] and [to] swap. */
    fun swapRows(from: Int, to: Int): SeatingDraft =
        if (from in seats.indices && to in seats.indices) SeatingDraft(asGame().swapSeats(from, to).seats) else this

    /** Without players that no longer exist (deleted meanwhile); the others keep their spots. */
    fun retain(existing: Set<Long>): SeatingDraft =
        if (ids.all { it in existing }) this else SeatingDraft(seats.filter { it.playerId in existing })

    private fun asGame() = GameState(seats = seats, rounds = listOf(RoundState(1, ids.associateWith { PlayerResult.OPEN })))

    companion object {
        /**
         * [order] on the spots of [previousPositions] (same player set only, as at game start),
         * else on the default ring (tick order).
         */
        fun of(order: List<Long>, previousPositions: Map<Long, TablePosition>? = null) =
            SeatingDraft(GameState.initialSeats(order, previousPositions))

        /** Flat form for `rememberSaveable`: ids, then x / y per seat. */
        fun save(d: SeatingDraft): LongArray = d.seats.flatMap { s ->
            listOf(s.playerId, s.position.x.toRawBits().toLong(), s.position.y.toRawBits().toLong())
        }.toLongArray()

        fun restore(a: LongArray): SeatingDraft = SeatingDraft(
            a.toList().chunked(3).filter { it.size == 3 }.map { (id, x, y) ->
                Seat(id, TablePosition(Float.fromBits(x.toInt()), Float.fromBits(y.toInt())))
            },
        )
    }
}
