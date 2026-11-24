package net.moesli.scan7.ui.players

import java.text.Normalizer
import java.util.Locale
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.MAX_NAME_LENGTH
import net.moesli.scan7.game.Player
import net.moesli.scan7.multiplayer.JoinMatch

/*
 * Player pickers (New game "Who's playing?", round menu → Players, Solo setup "Change", the
 * Players list): search and the RECENT / OTHER PLAYERS order. Plain Kotlin, JVM unit tested
 * (PlayerSearchTest).
 */

/**
 * Up to this many stored players a picker stays one plain list as before (no search field, no
 * sections, no chip row): everything fits on a normal phone without scrolling much.
 */
const val PICKER_SIMPLE_MAX = 8

/** RECENT holds at most this many players. */
const val RECENT_MAX = 8

/** RECENT counts the players of the last [RECENT_GAMES] games … */
const val RECENT_GAMES = 5

/** … and of every game played in the last [RECENT_DAYS] days. */
const val RECENT_DAYS = 30

private const val DAY_MS = 86_400_000L

/** Letters that don't decompose into a base letter + accent (NFD keeps them as they are). */
private val Folds = mapOf('ß' to "ss", 'ø' to "o", 'æ' to "ae", 'œ' to "oe", 'ł' to "l", 'đ' to "d", 'ð' to "d", 'þ' to "th", 'ı' to "i")

private val CombiningMarks = Regex("\\p{Mn}+")
private val Spaces = Regex("\\s+")

/**
 * The form names are compared in: accents removed ("Zoë" → "zoe", "Søren" → "soren"), lower case,
 * whitespace collapsed and trimmed.
 */
fun searchKey(text: String): String {
    val stripped = CombiningMarks.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "")
    val lower = stripped.lowercase(Locale.ROOT)
    val folded = buildString(lower.length) { lower.forEach { c -> Folds[c]?.let(::append) ?: append(c) } }
    return Spaces.replace(folded, " ").trim()
}

/** A player with the [key] ([searchKey]) of their name, computed once per list ([playerIndex]). */
data class IndexedPlayer(val player: Player, val key: String)

fun playerIndex(players: List<Player>): List<IndexedPlayer> = players.map { IndexedPlayer(it, searchKey(it.name)) }

/** A–Z by name (accents and case ignored, "Émile" next to "Emil"), then by id for equal names. */
private val AtoZ: Comparator<IndexedPlayer> = compareBy<IndexedPlayer> { it.key }.thenBy { it.player.name }.thenBy { it.player.id }

/**
 * The players this phone played with lately, most recent first: everyone who played in the last
 * [RECENT_GAMES] of [games] or in a game of the last [RECENT_DAYS] days (by when it finished, else
 * started), in seating order within a game; only ids in [stored], at most [RECENT_MAX].
 */
fun recentPlayerIds(games: List<GameState>, stored: Collection<Long>, now: Long): List<Long> {
    val keep = stored.toHashSet()
    val since = now - RECENT_DAYS * DAY_MS
    val byTime = games.sortedByDescending { it.lastPlayedAt }
    val recentGames = byTime.filterIndexed { i, g -> i < RECENT_GAMES || g.lastPlayedAt >= since }
    return recentGames.asSequence()
        .flatMap { it.everyoneIds }
        .filter { it in keep }
        .distinct()
        .take(RECENT_MAX)
        .toList()
}

private val GameState.lastPlayedAt: Long get() = finishedAt ?: startedAt

/**
 * What a picker lists. [searchable]: more than [PICKER_SIMPLE_MAX] players, so it has the search
 * field (and the chip row of the picked players). While searching ([matches] not `null`): only the
 * matches (anywhere in the name; names starting with the query first, then A–Z), and the name
 * [addName] to offer as a new player unless a stored player has exactly that name. Else [recent]
 * (the RECENT section) and [others] (OTHER PLAYERS A–Z: those not in a section above); a small list
 * is just [others] in the given order. [often] (OFTEN TOGETHER, [oftenTogether]) comes before RECENT;
 * each player is listed once.
 */
data class PickerSections(
    val searchable: Boolean,
    val recent: List<Player>,
    val others: List<Player>,
    val matches: List<Player>?,
    val addName: String?,
    val often: List<Player> = emptyList(),
)

/**
 * [PickerSections] for [players] ([playerIndex]) with the [recent] ids ([recentPlayerIds]; empty = no
 * RECENT), the search [query] and the [often] ids ([oftenTogether]; empty = no OFTEN TOGETHER).
 */
fun pickerSections(players: List<IndexedPlayer>, recent: List<Long>, query: String, often: List<Long> = emptyList()): PickerSections {
    if (players.size <= PICKER_SIMPLE_MAX) {
        return PickerSections(searchable = false, recent = emptyList(), others = players.map { it.player }, matches = null, addName = null)
    }
    val q = searchKey(query)
    if (q.isNotEmpty()) {
        val matches = players.filter { q in it.key }.sortedWith(compareBy<IndexedPlayer> { !it.key.startsWith(q) }.then(AtoZ)).map { it.player }
        val name = newPlayerName(query, MAX_NAME_LENGTH)
        // "Zoe" may be added next to "Zoë": only the very same name (ignoring case) is not offered.
        val addName = name.takeIf { n -> players.none { JoinMatch.sameName(it.player.name, n) } }
        return PickerSections(searchable = true, recent = emptyList(), others = emptyList(), matches = matches, addName = addName)
    }
    val byId = players.associateBy { it.player.id }
    val oftenPlayers = often.mapNotNull { byId[it]?.player }
    val oftenIds = oftenPlayers.mapTo(HashSet()) { it.id }
    val recentPlayers = recent.filter { it !in oftenIds }.mapNotNull { byId[it]?.player }
    val listed = recentPlayers.mapTo(HashSet(oftenIds)) { it.id }
    return PickerSections(
        searchable = true,
        recent = recentPlayers,
        others = players.filter { it.player.id !in listed }.sortedWith(AtoZ).map { it.player },
        matches = null,
        addName = null,
        often = oftenPlayers,
    )
}

/** What a long picker shows besides the search, the hint and the matches ([pickerRoom]). */
enum class PickerRoom(val button: Boolean, val header: Boolean, val chips: Boolean) {
    FULL(button = true, header = true, chips = true),

    /** Typing: the keyboard takes half the screen. */
    TYPING(button = false, header = true, chips = true),

    /** Typing on a short screen / at a large font scale. */
    TYPING_SMALL(button = false, header = false, chips = true),

    /** Typing with hardly any room left: only the search, the hint and the matches. */
    TYPING_TINY(button = false, header = false, chips = false),
}

/**
 * [PickerRoom] while [typing] into the search with [heightDp] dp left above the keyboard. Text and
 * rows grow with the [fontScale], so the same height holds less: the header goes first, then the chips.
 */
fun pickerRoom(typing: Boolean, heightDp: Float, fontScale: Float): PickerRoom {
    if (!typing) return PickerRoom.FULL
    val room = heightDp / fontScale
    return when {
        room < CHIPS_MIN_ROOM -> PickerRoom.TYPING_TINY
        room < HEADER_MIN_ROOM -> PickerRoom.TYPING_SMALL
        else -> PickerRoom.TYPING
    }
}

private const val HEADER_MIN_ROOM = 400f
private const val CHIPS_MIN_ROOM = 250f

/** The name a player added from a search starts with: the query, trimmed, at most [maxLength] characters. */
fun newPlayerName(query: String, maxLength: Int): String = Spaces.replace(query, " ").trim().take(maxLength).trim()
