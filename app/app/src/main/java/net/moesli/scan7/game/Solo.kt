package net.moesli.scan7.game

/*
 * Flip 7's solo challenge (rule book: "How many rounds do you need to reach 200 points?"): a game
 * with one player ([GameState.isSolo]) ends when they reach the target; its result is the number of
 * rounds. The best result is the fewest rounds over the player's finished solo games of the same
 * game and target. Plain Kotlin, JVM unit tested (SoloTest).
 */

/** Only one player ever played this game (none joined or left mid-game). */
val GameState.isSolo: Boolean get() = everyoneIds.size == 1

/**
 * A finished solo game counts as a solo result: one player, over (not abandoned) and they reached
 * the target (a solo game ended early below the target has no result).
 */
val GameState.hasSoloResult: Boolean
    get() = isSolo && isOver && !abandoned && total(everyoneIds.single()) >= target

/**
 * A solo game's result on Game over / in the history. [rounds] = rounds played; [reached] = the
 * target was reached (else it was ended early); [previousBest] = the player's fewest rounds in
 * earlier solo results of the same game and target (`null` = none: the first one).
 */
data class SoloResult(
    val playerId: Long,
    val kind: GameKind,
    val target: Int,
    val rounds: Int,
    val reached: Boolean,
    val previousBest: Int?,
) {
    /** Fewer rounds than ever before at this target (the first result is a best too). */
    val isNewBest: Boolean get() = reached && (previousBest == null || rounds < previousBest)

    /** As many rounds as the best so far. */
    val tiesBest: Boolean get() = reached && previousBest != null && rounds == previousBest

    /** The best result including this game. */
    val best: Int? get() = if (reached) minOf(rounds, previousBest ?: rounds) else previousBest
}

/**
 * The solo result of [game] (`null` if it isn't a finished solo game), with the best of [past]:
 * the same player's solo results ([hasSoloResult]) of the same [GameKind] and target that finished
 * before [game] ([GameState.finishedAt]; [game] itself is skipped). [past] may hold any games (the
 * history): the others are ignored.
 */
fun soloResult(game: GameState, past: List<GameState>): SoloResult? {
    if (!game.isSolo || !game.isOver || game.abandoned) return null
    val player = game.everyoneIds.single()
    val finished = game.finishedAt ?: Long.MAX_VALUE
    val previousBest = past
        .filter { it.id != game.id && it.hasSoloResult && it.kind == game.kind && it.target == game.target }
        .filter { it.everyoneIds.single() == player && (it.finishedAt ?: Long.MAX_VALUE) < finished }
        .minOfOrNull { it.rounds.size }
    return SoloResult(
        playerId = player,
        kind = game.kind,
        target = game.target,
        rounds = game.rounds.size,
        reached = game.hasSoloResult,
        previousBest = previousBest,
    )
}

/** The games of [games] with a solo challenge (one player allowed: Flip 7, With a Vengeance; not Skyjo). */
fun soloGames(games: List<GameKind>): List<GameKind> = games.filter { it.rules.minPlayers <= 1 }

/**
 * The fewest rounds [playerId] needed in a solo result ([hasSoloResult]) of [kind] to [target] among
 * [past] (any games: the others are ignored); `null` = none yet.
 */
fun bestSoloRounds(past: List<GameState>, playerId: Long, kind: GameKind, target: Int): Int? =
    past.filter { it.hasSoloResult && it.kind == kind && it.target == target && it.everyoneIds.single() == playerId }
        .minOfOrNull { it.rounds.size }

/** The most recently started solo game of [past] (the Solo challenge setup starts from it); `null` = none. */
fun lastSoloGame(past: List<GameState>): GameState? = past.filter { it.isSolo }.maxByOrNull { it.startedAt }
