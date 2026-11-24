package net.moesli.scan7.stats

import net.moesli.scan7.R
import net.moesli.scan7.game.GameState
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.chipText
import net.moesli.scan7.ui.text.formatPoints
import net.moesli.scan7.ui.text.pointsPlural
import net.moesli.scan7.ui.text.uiPlural
import net.moesli.scan7.ui.text.uiText

/*
 * The "Rewind" story (Spotify-Wrapped style, docs/dev/STATS.md): the cards of a tap-through story
 * from a game's highlights or a game night's / all games' stats. Plain Kotlin: every text is a
 * UiText; the one-liners are data-driven templates, picked by a seed from the game ids so the same
 * game always tells the same story. Only cards with something to tell are made; no player gets two
 * cards in a row if it can be helped, and the winner / champion comes last.
 */

/** What a card shows: the intro, a big number, the race chart, or the winner reveal. */
enum class StoryArt { INTRO, NUMBER, RACE, WINNER }

/** [BUST] = magenta with the word (a bust card), else the accent. */
enum class StoryTone { ACCENT, BUST }

/** What a card is about. */
enum class StoryTopic {
    INTRO, BEST_ROUND, BUSTS, BUST_STREAK, BUST_MAGNET, CAREFUL, HOT_STREAK, LUCKY, FLIP7, RACE, COMEBACK, CLOSE_FINISH, RIVALS, WINNER,
}

/** One full-screen card. [value] = the big text ("78", "9× BUST", "−91"); [line] = the playful one-liner. */
data class StoryCard(
    val topic: StoryTopic,
    val art: StoryArt,
    val kicker: UiText,
    val line: UiText,
    val value: UiText? = null,
    val detail: UiText? = null,
    /** Avatars shown (in order). */
    val players: List<Long> = emptyList(),
    val tone: StoryTone = StoryTone.ACCENT,
    val race: RaceSeries? = null,
    /** When it happened (the intro's and night's date), shown by the screen. */
    val at: Long? = null,
    /** The all-games intro after "Reset statistics": only games since then are told. */
    val since: Long? = null,
    /** The player's rounds behind a streak, `true` = bust (shown as ✓ / ✗ chips); empty = none. */
    val marks: List<Boolean> = emptyList(),
)

/** A night's / all games' story has at most this many cards (intro and champion included). */
const val MAX_STATS_CARDS = 10

/** Game over lists at most this many highlights below the race. */
const val MAX_HIGHLIGHTS = 3

/**
 * A template for [salt] (the card kind), the same one for the same [seed] every time. Both are hashed
 * together (SplitMix64): with a plain sum the templates of one story moved in step.
 */
internal fun pick(seed: Long, salt: Int, vararg ids: Int): Int = ids[Math.floorMod(mixed(seed, salt.toLong()), ids.size)]

/** [seed] and [salt] hashed together (SplitMix64). */
internal fun mixed(seed: Long, salt: Long): Long {
    var h = seed * 31 + salt * -7046029254386353131L
    h = (h xor (h ushr 30)) * -4658895280553007687L
    h = (h xor (h ushr 27)) * -7723592293110705685L
    return h xor (h ushr 31)
}

/** "Rewind this game": the cards of one game's highlights, winner last. */
fun gameStory(h: GameHighlights, name: (Long) -> String): List<StoryCard> {
    val seed = h.gameId * 1_000_003 + h.startedAt
    val intro = StoryCard(
        topic = StoryTopic.INTRO,
        art = StoryArt.INTRO,
        kicker = uiText(R.string.story_kicker_rewind),
        line = uiText(R.string.story_intro_game),
        detail = UiText.Join(listOfNotNull(uiPlural(R.plurals.rounds, h.rounds), uiPlural(R.plurals.story_players, h.players).takeIf { !h.solo })),
        players = h.race.players,
        at = h.startedAt,
    )
    val facts = listOfNotNull(
        bestRoundCard(h, seed, name),
        bustsCard(h, seed, name),
        bustStreakCard(h, seed, name),
        h.hotStreak?.let { s ->
            number(
                StoryTopic.HOT_STREAK,
                R.string.stats_record_hot_streak,
                hotStreakLine(seed, s, name),
                uiPlural(R.plurals.rounds, s.length),
                listOf(s.playerId),
            ).copy(marks = h.marks[s.playerId].orEmpty())
        },
        h.flip7s.firstOrNull()?.let { f ->
            number(
                StoryTopic.FLIP7,
                R.string.game_flip7,
                uiText(pick(seed, 3, R.string.story_flip7_1, R.string.story_flip7_2), name(f.playerId)),
                uiPlural(R.plurals.story_flip7_count, f.count),
                // Only who has that many (others have fewer).
                h.flip7s.filter { it.count == f.count }.map { it.playerId },
            )
        },
        raceCard(h, name),
        h.comeback?.let { comebackCard(it, seed, name, R.string.story_kicker_comeback) },
        h.photoFinish?.let { closeFinishCard(it, seed, name, R.string.story_kicker_photo) },
    )
    val winner = winnerCard(h, seed, name)
    return listOf(intro) + varied(facts, last = winner) + winner
}

/** At most [MAX_HIGHLIGHTS] of a game story's facts for Game over, the most telling ones, in story order. */
fun topHighlights(story: List<StoryCard>): List<StoryCard> {
    val byRank = listOf(
        StoryTopic.COMEBACK, StoryTopic.CLOSE_FINISH, StoryTopic.BEST_ROUND, StoryTopic.BUSTS, StoryTopic.FLIP7, StoryTopic.HOT_STREAK, StoryTopic.BUST_STREAK,
    )
    val facts = story.filter { it.art == StoryArt.NUMBER }
    return facts.sortedBy { byRank.indexOf(it.topic) }.take(MAX_HIGHLIGHTS).sortedBy { facts.indexOf(it) }
}

private fun bestRoundCard(h: GameHighlights, seed: Long, name: (Long) -> String): StoryCard? = h.bestRound?.let { r ->
    val personal = h.personalBests.any { it.playerId == r.playerId && it.round == r.round }
    val kicker = when {
        personal -> R.string.story_kicker_personal_best
        h.race.lowestWins -> R.string.stats_record_best_round
        else -> R.string.story_kicker_best_round
    }
    number(
        StoryTopic.BEST_ROUND,
        kicker,
        if (personal) uiText(R.string.story_personal_best, name(r.playerId)) else bestRoundLine(seed, name(r.playerId), h.race.lowestWins),
        UiText.Raw(formatPoints(r.points)),
        listOf(r.playerId),
    ).copy(detail = uiText(R.string.story_detail_round, r.round))
}

/** The most busts; the longest bust streak goes on the same card when it is the same player's. */
private fun bustsCard(h: GameHighlights, seed: Long, name: (Long) -> String): StoryCard? = h.mostBusts?.takeIf { it.count >= 2 }?.let { b ->
    val streak = h.bustStreak?.takeIf { it.playerId == b.playerId }
    number(
        StoryTopic.BUSTS,
        R.string.story_kicker_busts,
        uiText(pick(seed, 2, R.string.story_busts_1, R.string.story_busts_2, R.string.story_busts_3), name(b.playerId)),
        uiText(R.string.story_bust_count, b.count),
        listOf(b.playerId),
        StoryTone.BUST,
    ).copy(detail = streak?.let { uiPlural(R.plurals.stats_value_in_a_row, it.length) }, marks = h.marks[b.playerId].orEmpty())
}

private fun bustStreakCard(h: GameHighlights, seed: Long, name: (Long) -> String): StoryCard? =
    h.bustStreak?.takeIf { it.playerId != h.mostBusts?.playerId }?.let { s ->
        number(
            StoryTopic.BUST_STREAK,
            R.string.stats_record_bust_streak,
            bustStreakLine(seed, s, name),
            uiText(R.string.story_bust_count, s.length),
            listOf(s.playerId),
            StoryTone.BUST,
        ).copy(detail = uiPlural(R.plurals.stats_value_in_a_row, s.length), marks = h.marks[s.playerId].orEmpty())
    }

private fun raceCard(h: GameHighlights, name: (Long) -> String): StoryCard? {
    if (h.solo || h.rounds < 2) return null
    val wire = h.wireToWire
    val line = when {
        wire != null -> uiText(R.string.story_race_wire, name(wire))
        h.leadChanges == 0 -> uiText(R.string.story_race_calm)
        h.leadChanges >= 3 -> uiText(R.string.story_race_wild)
        else -> uiText(R.string.story_race_some)
    }
    return StoryCard(
        topic = StoryTopic.RACE,
        art = StoryArt.RACE,
        kicker = uiText(R.string.stats_race),
        line = line,
        value = if (h.leadChanges > 0) uiPlural(R.plurals.story_lead_changes, h.leadChanges) else null,
        race = h.race,
        players = h.race.players,
    )
}

private fun winnerCard(h: GameHighlights, seed: Long, name: (Long) -> String): StoryCard {
    // Ended early, a solo game reached nothing: nobody on the card, so no crown and no confetti.
    val soloEnded = h.solo && !h.soloReached && h.winners.isNotEmpty()
    val line = when {
        soloEnded -> uiPlural(R.plurals.gameover_solo_ended, h.rounds)
        h.solo && h.winners.isNotEmpty() -> {
            val p = h.winners.first()
            UiText.Plural(R.plurals.story_solo_done, h.rounds, listOf(name(p), h.race.target, h.rounds))
        }
        h.winners.isEmpty() -> uiText(R.string.story_no_winner)
        h.winners.size == 1 -> uiText(pick(seed, 1, R.string.story_winner_1, R.string.story_winner_2, R.string.story_winner_3), name(h.winners[0]))
        else -> uiText(R.string.story_winner_shared, UiText.Names(h.winners.map(name)))
    }
    return StoryCard(
        topic = StoryTopic.WINNER,
        art = StoryArt.WINNER,
        kicker = uiText(if (h.solo) R.string.gameover_solo else R.string.story_kicker_winner),
        line = line,
        value = h.winnerTotal?.let { pointsPlural(R.plurals.points, it) },
        players = if (soloEnded) emptyList() else h.winners,
        race = h.race,
    )
}

/** [statsStory] without a statistics reset. */
fun statsStory(s: StatsSummary, name: (Long) -> String): List<StoryCard> = statsStory(s, name, since = null)

/**
 * The rewind of a game night ([StatsPeriod.LAST_NIGHT]) or of every game that counts ([since] =
 * the statistics were reset then); the champion comes last.
 */
fun statsStory(s: StatsSummary, name: (Long) -> String, since: Long?): List<StoryCard> {
    val night = s.filter.period == StatsPeriod.LAST_NIGHT
    val seed = s.gameIds.fold(17L) { acc, id -> acc * 31 + id }
    val r = s.records
    val intro = StoryCard(
        topic = StoryTopic.INTRO,
        art = StoryArt.INTRO,
        kicker = uiText(
            when {
                night -> R.string.story_kicker_game_night
                since != null -> R.string.story_kicker_since
                else -> R.string.story_kicker_all_time
            },
        ),
        line = uiText(if (night) R.string.story_intro_night else R.string.story_intro_all),
        value = if (s.games > 0) uiPlural(R.plurals.story_games, s.games) else null,
        detail = UiText.Join(listOf(uiPlural(R.plurals.rounds, s.rounds), uiPlural(R.plurals.story_players, s.players.size))),
        players = s.players.map { it.playerId },
        at = s.lastNight?.start?.takeIf { night },
        since = since?.takeIf { !night },
    )
    // The magnet's streak goes on the magnet's card.
    val magnetStreak = r.longestBustStreak?.takeIf { it.playerId == r.bustMagnet?.playerId }
    val facts = listOfNotNull(
        r.bestRound?.let {
            number(
                StoryTopic.BEST_ROUND,
                R.string.stats_record_best_round,
                bestRoundLine(seed, name(it.playerId), s.lowestWins),
                UiText.Raw(formatPoints(it.points)),
                listOf(it.playerId),
            ).copy(at = it.at)
        },
        r.bustMagnet?.let {
            number(
                StoryTopic.BUST_MAGNET,
                R.string.stats_record_bust_magnet,
                uiText(pick(seed, 6, R.string.story_magnet_1, R.string.story_magnet_2), name(it.playerId), it.count, it.of),
                uiText(R.string.stats_percent, it.percent),
                listOf(it.playerId),
                StoryTone.BUST,
            ).copy(
                detail = UiText.Join(
                    listOfNotNull(uiText(R.string.stats_bust_rate), magnetStreak?.let { m -> uiPlural(R.plurals.stats_value_in_a_row, m.length) }),
                ),
            )
        },
        r.careful?.let {
            number(
                StoryTopic.CAREFUL,
                R.string.stats_record_careful,
                uiText(pick(seed, 7, R.string.story_careful_1, R.string.story_careful_2), name(it.playerId), it.count, it.of),
                uiText(R.string.stats_percent, it.percent),
                listOf(it.playerId),
            ).copy(detail = uiText(R.string.stats_bust_rate))
        },
        r.longestBustStreak?.takeIf { magnetStreak == null }?.let {
            number(
                StoryTopic.BUST_STREAK,
                R.string.stats_record_bust_streak,
                uiText(R.string.story_bust_streak_2, name(it.playerId)),
                uiText(R.string.story_bust_count, it.length),
                listOf(it.playerId),
                StoryTone.BUST,
            ).copy(detail = uiPlural(R.plurals.stats_value_in_a_row, it.length))
        },
        r.longestHotStreak?.let {
            number(StoryTopic.HOT_STREAK, R.string.stats_record_hot_streak, hotStreakLine(seed, it, name), uiPlural(R.plurals.rounds, it.length), listOf(it.playerId))
        },
        r.luckyCard?.let {
            number(StoryTopic.LUCKY, R.string.stats_record_lucky, uiPlural(R.plurals.story_lucky, it.count), it.card.chipText(), emptyList())
        },
        r.mostFlip7s?.let {
            number(
                StoryTopic.FLIP7,
                R.string.stats_record_flip7s,
                UiText.Plural(R.plurals.story_flip7_most, it.count, listOf(name(it.playerId), it.count)),
                UiText.Raw(it.count.toString()),
                listOf(it.playerId),
            )
        },
        r.biggestComeback?.let { comebackCard(it, seed, name, R.string.stats_record_comeback) },
        r.closestFinish?.takeIf { it.margin <= PHOTO_FINISH_MAX }?.let { closeFinishCard(it, seed, name, R.string.stats_record_closest) },
        r.rivals?.let {
            number(
                StoryTopic.RIVALS,
                R.string.stats_record_rivals,
                if (it.ahead == it.behind) {
                    uiText(R.string.story_rivals_even, name(it.player), name(it.opponent), it.games)
                } else {
                    uiText(R.string.story_rivals, name(it.player), name(it.opponent), it.ahead, it.games)
                },
                uiText(R.string.stats_score, it.ahead, it.behind),
                listOf(it.player, it.opponent),
            )
        },
    )
    val champions = r.mostWins
    val champion = when (champions.size) {
        0 -> null
        1 -> champions[0].let { c ->
            uiText(pick(seed, 8, R.string.story_champion_1, R.string.story_champion_2), name(c.playerId), c.count, c.of)
        }
        else -> uiText(R.string.story_champion_tied, UiText.Names(champions.map { name(it.playerId) }))
    }?.let {
        StoryCard(
            topic = StoryTopic.WINNER,
            art = StoryArt.WINNER,
            kicker = uiText(R.string.stats_record_most_wins),
            line = it,
            value = uiPlural(R.plurals.story_wins, champions[0].count),
            players = champions.map { c -> c.playerId },
        )
    }
    val kept = facts.sortedBy { STATS_RANK.indexOf(it.topic) }.take(MAX_STATS_CARDS - 1 - listOfNotNull(champion).size)
    return listOf(intro) + varied(facts.filter { it in kept }, last = champion) + listOfNotNull(champion)
}

/** Which facts of a night / all games stay when there are too many, best first. */
private val STATS_RANK = listOf(
    StoryTopic.BUST_MAGNET, StoryTopic.COMEBACK, StoryTopic.BEST_ROUND, StoryTopic.RIVALS, StoryTopic.CLOSE_FINISH, StoryTopic.HOT_STREAK,
    StoryTopic.FLIP7, StoryTopic.CAREFUL, StoryTopic.BUST_STREAK, StoryTopic.LUCKY,
)

/**
 * [cards] with no player on two cards in a row (nor on the one before [last]), moving as few cards as
 * needed: while a single move lowers the number of such neighbours, the best one is made. Cards of a
 * crowd (three or more players) don't clash.
 */
internal fun varied(cards: List<StoryCard>, last: StoryCard?): List<StoryCard> {
    fun StoryCard.who(): Set<Long> = if (players.size <= 2) players.toSet() else emptySet()
    fun clashes(order: List<StoryCard>): Int = (order + listOfNotNull(last)).zipWithNext().count { (a, b) -> a.who().any { it in b.who() } }
    var order = cards
    while (clashes(order) > 0) {
        val moves = order.indices.flatMap { from ->
            order.indices.filter { it != from }.map { to -> order.toMutableList().apply { add(to, removeAt(from)) } }
        }
        val best = moves.minByOrNull { clashes(it) } ?: break
        if (clashes(best) >= clashes(order)) break
        order = best
    }
    return order
}

private fun number(topic: StoryTopic, kicker: Int, line: UiText, value: UiText, players: List<Long>, tone: StoryTone = StoryTone.ACCENT) =
    StoryCard(topic, StoryArt.NUMBER, uiText(kicker), line, value, players = players, tone = tone)

private fun comebackCard(c: ComebackRecord, seed: Long, name: (Long) -> String, kicker: Int) = number(
    StoryTopic.COMEBACK,
    kicker,
    uiText(pick(seed, 4, R.string.story_comeback_1, R.string.story_comeback_2), name(c.playerId), formatPoints(c.behind)),
    UiText.Raw(formatPoints(-c.behind)),
    listOf(c.playerId),
).copy(detail = uiText(R.string.story_detail_behind, c.round))

/** Only for a finish within [PHOTO_FINISH_MAX]: "by a hair" is wrong for anything else. */
private fun closeFinishCard(f: FinishRecord, seed: Long, name: (Long) -> String, kicker: Int) = number(
    StoryTopic.CLOSE_FINISH,
    kicker,
    uiText(pick(seed, 5, R.string.story_photo_1, R.string.story_photo_2), name(f.winner), name(f.runnerUp)),
    pointsPlural(R.plurals.points, f.margin),
    listOf(f.winner, f.runnerUp),
)

/** Lowest wins (Skyjo): nobody "cashes in big" with −2. */
private fun bestRoundLine(seed: Long, name: String, lowestWins: Boolean): UiText {
    val lines = listOf(R.string.story_best_round_1, R.string.story_best_round_2, R.string.story_best_round_3)
    return uiText(pick(seed, 0, *(if (lowestWins) lines.drop(1) else lines).toIntArray()), name)
}

private fun bustStreakLine(seed: Long, s: StreakRecord, name: (Long) -> String): UiText =
    when (pick(seed, 9, R.string.story_bust_streak_1, R.string.story_bust_streak_2)) {
        R.string.story_bust_streak_1 -> uiText(R.string.story_bust_streak_1, name(s.playerId), s.firstRound, s.lastRound)
        else -> uiText(R.string.story_bust_streak_2, name(s.playerId))
    }

private fun hotStreakLine(seed: Long, s: StreakRecord, name: (Long) -> String): UiText =
    uiText(pick(seed, 10, R.string.story_hot_streak_1, R.string.story_hot_streak_2), name(s.playerId), s.length)

/** The Rewind of [game]: [past] = this phone's other games (personal bests). */
fun gameStoryOf(game: GameState, past: List<GameState>, name: (Long) -> String): List<StoryCard> =
    gameStory(gameHighlights(game, past.filter { it.id != game.id }), name)
