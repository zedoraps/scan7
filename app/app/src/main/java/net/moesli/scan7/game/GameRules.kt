package net.moesli.scan7.game

import kotlinx.serialization.Serializable
import net.moesli.scan7.scoring.Deck
import net.moesli.scan7.scoring.RowRules
import net.moesli.scan7.scoring.scoreRow
import net.moesli.scan7.skyjo.SkyjoRules

/** A card of one game's card set; [label] is the detector class label (stable, stored in the DB and on the wire). */
interface GameCard {
    val label: String
}

/**
 * Points of one result from its cards; [bust] = the result is a bust (Flip 7 only); [flip7] = the
 * points include the Flip 7 bonus (Brutal mode may give it away instead, [PlayerResult.bonusTarget]).
 */
data class CardsScore(val points: Int, val bust: Boolean = false, val flip7: Boolean = false)

/**
 * What differs between the games Scan7 keeps score for. [GameState] asks these instead of knowing
 * the games itself; everything else (players, rounds, totals, seating, adjustments) is shared.
 */
interface GameRules {
    /** Total that ends the game (New game default). */
    val defaultTarget: Int

    /** The lowest total wins (Skyjo); else the highest (Flip 7). */
    val lowestWins: Boolean

    /** Results can be bust; closing a round busts the open players. Without: they score 0. */
    val hasBust: Boolean

    /** One player ends each round and may be penalised for it ([EnderPenalty]). */
    val hasRoundEnder: Boolean

    /** Lowest points of one round result (a negative minimum allows negative rounds). */
    val minPoints: Int

    /** The scan camera can read this game's cards; without a detector every entry is typed in. */
    val hasDetector: Boolean

    /**
     * Fewest players of a game: 1 = it has a solo challenge (Flip 7's "how many rounds to reach the
     * target", started from Home → Solo challenge). New game always asks for at least two
     * (ui/newgame NEW_GAME_MIN_PLAYERS).
     */
    val minPlayers: Int

    /**
     * The game has the "On a tie" option ([TieRule]): Flip 7's rule book plays one more round until
     * someone has clearly won. Games without it always share the win on a tie (Skyjo).
     */
    val hasTieRule: Boolean

    /** The card for a detector / stored [label], `null` if this game has no such card. */
    fun cardFromLabel(label: String): GameCard?

    /** Scores one player's confirmed [cards] of a round. */
    fun score(cards: List<ConfirmedCard>): CardsScore
}

/** The games. Stored by name (DB, wire): never rename the constants. */
enum class GameKind(val rules: GameRules) {
    FLIP7(Flip7Rules),
    SKYJO(SkyjoRules),
    VENGEANCE(VengeanceRules),
}

/** The Flip 7 card set of this game (scan review, manual entry), `null` for Skyjo (its own cards and grid). */
val GameKind.deck: Deck?
    get() = when (this) {
        GameKind.FLIP7 -> Deck.FLIP7
        GameKind.VENGEANCE -> Deck.VENGEANCE
        GameKind.SKYJO -> null
    }

/**
 * Skyjo's rule for the player who ended the round ([RoundState.endedBy]), chosen per game. Stored by
 * name: never rename the constants.
 */
enum class EnderPenalty {
    /** Doubled if they don't have the strictly lowest round score and it is positive (the printed rules). */
    OFFICIAL,

    /** Doubled whenever they don't have the strictly lowest round score, also a negative one. */
    ALWAYS,

    /** No penalty. */
    OFF,

    /**
     * House rule "Crazy ×2": without the strictly lowest round score they get double the round's
     * highest score (their own, if that is the highest).
     */
    CRAZY,
    ;

    /** Whether the ender with [enderPoints] is penalised, given everyone else's [others] points of the round. */
    fun doubles(enderPoints: Int, others: Collection<Int>): Boolean {
        val lowest = others.all { enderPoints < it }
        return when (this) {
            OFFICIAL -> !lowest && enderPoints > 0
            ALWAYS, CRAZY -> !lowest
            OFF -> false
        }
    }

    /** The ender's counted points: [enderPoints], or the penalty when [doubles]. */
    fun enderPoints(enderPoints: Int, others: Collection<Int>): Int = when {
        !doubles(enderPoints, others) -> enderPoints
        this == CRAZY -> 2 * maxOf(enderPoints, others.maxOrNull() ?: enderPoints)
        else -> 2 * enderPoints
    }
}

/** Flip 7: highest total wins, a duplicate number busts, scored by [scoreRow]. */
object Flip7Rules : GameRules {
    override val defaultTarget = DEFAULT_TARGET
    override val lowestWins = false
    override val hasBust = true
    override val hasRoundEnder = false
    override val minPoints = 0
    override val hasDetector = true
    override val minPlayers = 1
    override val hasTieRule = true

    override fun cardFromLabel(label: String): GameCard? = Deck.FLIP7.cardFromLabel(label)

    override fun score(cards: List<ConfirmedCard>): CardsScore {
        val row = scoreRow(cards.countedCards())
        return CardsScore(row.total, row.bust)
    }
}

/**
 * Flip 7: With a Vengeance: Flip 7's race to 200 with its own cards (0–13, Lucky 13, Unlucky 7,
 * The Zero, ÷2 and minus cards; [scoreRow] knows them). Its own detector model (assets/vengeance/).
 * A game may play Brutal mode rules ([BrutalOptions], [GameState.brutal]): [withBrutal] gives the
 * rules for them.
 */
open class VengeanceGameRules(val brutal: BrutalOptions) : GameRules {
    override val defaultTarget = DEFAULT_TARGET
    override val lowestWins = false
    override val hasBust = true
    override val hasRoundEnder = false

    /** Typed-in points ("points only"): negative with Brutal mode's negative points. */
    override val minPoints = if (brutal.negativePoints) -MAX_ADJUSTMENT else 0
    override val hasDetector = true
    override val minPlayers = 1
    override val hasTieRule = true

    override fun cardFromLabel(label: String): GameCard? = Deck.VENGEANCE.cardFromLabel(label)

    override fun score(cards: List<ConfirmedCard>): CardsScore {
        val row = scoreRow(cards.countedCards(), brutal.rowRules)
        return CardsScore(row.total, row.bust, flip7 = !row.bust && row.flip7Bonus > 0)
    }

    /** These rules with the game's Brutal mode [options]. */
    fun withBrutal(options: BrutalOptions): VengeanceGameRules =
        if (options == brutal) this else if (options == BrutalOptions.OFF) VengeanceRules else VengeanceGameRules(options)
}

/** With a Vengeance by the printed rules (no Brutal mode). */
object VengeanceRules : VengeanceGameRules(BrutalOptions.OFF)

/**
 * What happens when the game would end (someone reached the target after a full round) but the best
 * total is shared, chosen per game on New game (games with [GameRules.hasTieRule]). Stored by name
 * (DB, wire): never rename the constants.
 */
enum class TieRule {
    /** The rule book ("Only one person can win"): everyone plays one more round until one player leads. */
    ONE_MORE_ROUND,

    /** The tied players share the win. */
    SHARED_WIN,
}

/**
 * With a Vengeance's Brutal mode (German edition: "Mega-Fies-Variante"), each rule its own option
 * per game (chosen on New game; the "Brutal mode" switch turns all three on or off). Serializable
 * for the New game route ("Same players"); the wire uses its own DTO (multiplayer/Snapshot.kt).
 */
@Serializable
data class BrutalOptions(
    /** Rule 1: a round can score below 0 (no floor) and the total may go negative. */
    val negativePoints: Boolean = false,
    /** Rule 2: minus cards can be played against busted players: a bust scores −(its minus cards). */
    val bustMinus: Boolean = false,
    /** Rule 3: a Flip 7 may give "−15 for someone else" instead of "+15 for me" ([PlayerResult.bonusTarget]). */
    val stealBonus: Boolean = false,
) {
    /** At least one Brutal mode rule is on. */
    val any: Boolean get() = negativePoints || bustMinus || stealBonus

    /** How one row scores with these options. */
    val rowRules: RowRules get() = RowRules(floorAtZero = !negativePoints, bustKeepsMinus = bustMinus)

    /**
     * These options for a game of [players] players: "−15 for another player" ([stealBonus]) needs
     * another player, so a solo game never has it.
     */
    fun forPlayers(players: Int): BrutalOptions = if (players < 2 && stealBonus) copy(stealBonus = false) else this

    companion object {
        val OFF = BrutalOptions()
        val ALL = BrutalOptions(negativePoints = true, bustMinus = true, stealBonus = true)
    }
}
