package net.moesli.scan7.ui.players

import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Player pickers: search matching, the RECENT / OTHER PLAYERS order and what shows while typing. */
class PlayerSearchTest {
    private val day = 86_400_000L
    private val now = 1_000 * day

    private fun player(id: Int, name: String = "Player $id") = Player(id.toLong(), name)

    private fun game(daysAgo: Int, vararg ids: Int, finished: Boolean = true): GameState {
        val at = now - daysAgo * day
        return GameState.newGame(ids.map { player(it) }, startedAt = at - 1_000).copy(finishedAt = if (finished) at else null)
    }

    private fun names(players: List<Player>) = players.map { it.name }

    private fun sections(players: List<Player>, recent: List<Long> = emptyList(), query: String = "") =
        pickerSections(playerIndex(players), recent, query)

    /** Whether searching [query] in a long list with [name] shows that player. */
    private fun matchesQuery(name: String, query: String): Boolean {
        val s = sections((1..PICKER_SIMPLE_MAX).map { player(it, "#") } + Player(99, name), query = query)
        return (s.matches ?: s.others).any { it.id == 99L }
    }

    // ---- Matching ---------------------------------------------------------------------------

    @Test
    fun matches_ignoresCaseAccentsAndPosition() {
        assertTrue(matchesQuery("Anna", "AN"))
        assertTrue(matchesQuery("Jana", "an"))
        assertTrue(matchesQuery("Zoë", "zoe"))
        assertTrue(matchesQuery("Zoe", "zoë"))
        assertTrue(matchesQuery("Jürgen", "jurg"))
        assertTrue(matchesQuery("Çağla", "cagla"))
        assertTrue(matchesQuery("Maximilian-Alexander", "alex"))
        assertFalse(matchesQuery("Ben", "an"))
    }

    @Test
    fun matches_lettersThatDoNotDecompose() {
        assertTrue(matchesQuery("Søren", "soren"))
        assertTrue(matchesQuery("Łukasz", "luk"))
        assertTrue(matchesQuery("Strauß", "strauss"))
        assertTrue(matchesQuery("Strauss", "strauß"))
    }

    @Test
    fun matches_composedAndDecomposedSpellingsAreTheSame() {
        assertTrue(matchesQuery("Zoë", "Zoë"))
        assertEquals(searchKey("Zoë"), searchKey("Zoë"))
    }

    @Test
    fun matches_trimsTheQuery_blankMatchesEveryone() {
        assertTrue(matchesQuery("Anna", "  ann "))
        assertTrue(matchesQuery("Anna", "   "))
        assertTrue(matchesQuery("Ann  Kathrin", "ann kat"))
    }

    // ---- Recent -----------------------------------------------------------------------------

    @Test
    fun recent_mostRecentGameFirst_seatOrderWithin_noDuplicates() {
        val games = listOf(game(9, 1, 2), game(1, 3, 1), game(4, 4, 3))
        assertEquals(listOf(3L, 1L, 4L, 2L), recentPlayerIds(games, (1L..9L).toList(), now))
    }

    @Test
    fun recent_onlyStoredPlayers_atMostEight() {
        assertEquals(listOf(2L), recentPlayerIds(listOf(game(1, 1, 2)), listOf(2L), now))
        val ten = game(1, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
        assertEquals((1L..8L).toList(), recentPlayerIds(listOf(ten), (1L..10L).toList(), now))
    }

    @Test
    fun recent_lastFiveGamesOfAnyAge() {
        val games = (1..7).map { game(100 * it, it) }
        assertEquals((1L..5L).toList(), recentPlayerIds(games, (1L..9L).toList(), now))
    }

    @Test
    fun recent_allGamesOfTheLastThirtyDays() {
        val games = (1..5).map { game(it, 1) } + game(30, 2) + game(31, 3)
        assertEquals(listOf(1L, 2L), recentPlayerIds(games, (1L..9L).toList(), now))
    }

    @Test
    fun recent_countsTheUnfinishedGame_byItsStart() {
        val games = listOf(game(2, 1, 2), game(1, 3, 4, finished = false))
        assertEquals(listOf(3L, 4L, 1L, 2L), recentPlayerIds(games, (1L..9L).toList(), now))
    }

    @Test
    fun recent_playersWhoLeftTheGameCount() {
        val left = GameState.newGame(listOf(player(1), player(2), player(3)), startedAt = now - day).let { s ->
            val closed = s.scorePoints(1, 5, now).scorePoints(2, 5, now).scorePoints(3, 5, now).closeAndStartNext(now)
            closed.withLineup(closed.seatsFor(listOf(1L, 2L)), now)
        }
        assertEquals(listOf(1L, 2L, 3L), recentPlayerIds(listOf(left), (1L..9L).toList(), now))
    }

    // ---- Sections ---------------------------------------------------------------------------

    private val few = (1..PICKER_SIMPLE_MAX).map { player(it) }
    private val many = listOf("Émile", "Anna", "zora", "Ben", "Emil", "Jana", "Ana", "Johanna", "Cleo", "Änne")
        .mapIndexed { i, n -> player(i + 1, n) }

    @Test
    fun shortList_isPlain_evenWithHistoryOrAQuery() {
        val s = sections(few, recent = listOf(3L), query = "x")
        assertFalse(s.searchable)
        assertEquals(few, s.others)
        assertNull(s.addName)
        assertTrue(s.recent.isEmpty())
        assertNull(s.matches)
    }

    @Test
    fun longList_recentFirst_thenTheRestAtoZ_everyoneOnce() {
        val s = sections(many, recent = listOf(4L, 3L, 99L), query = " ")
        assertTrue(s.searchable)
        assertEquals(listOf("Ben", "zora"), names(s.recent))
        // Ä and É sort with A and E, capitals don't matter.
        assertEquals(listOf("Ana", "Anna", "Änne", "Cleo", "Emil", "Émile", "Jana", "Johanna"), names(s.others))
        assertNull(s.matches)
        assertNull(s.addName)
    }

    @Test
    fun search_onlyMatches_namesStartingWithItFirst() {
        val s = sections(many, recent = listOf(4L), query = "an")
        assertEquals(listOf("Ana", "Anna", "Änne", "Jana", "Johanna"), names(s.matches!!))
        assertTrue(s.recent.isEmpty() && s.others.isEmpty())
    }

    @Test
    fun withoutRecent_everyoneAtoZ() {
        val s = sections(many)
        assertTrue(s.recent.isEmpty())
        assertEquals(listOf("Ana", "Anna", "Änne", "Ben", "Cleo", "Emil", "Émile", "Jana", "Johanna", "zora"), names(s.others))
    }

    @Test
    fun search_noMatch() {
        val s = sections(many, recent = listOf(4L), query = " Quentin ")
        assertEquals(emptyList<Player>(), s.matches)
        assertEquals("Quentin", s.addName)
    }

    @Test
    fun search_offersTheNameAsNewPlayer_unlessSomebodyHasIt() {
        // "Jan" can be added although "Jana" matches.
        assertEquals("Jan", sections(many, query = "Jan").addName)
        assertNull(sections(many, query = "Jana").addName)
        assertNull(sections(many, query = " jana ").addName)
        // Found by "Emile" / "Anne", but not the same name.
        assertEquals("Emile", sections(many, query = "Emile").addName)
        assertEquals("Anne", sections(many, query = "Anne").addName)
    }

    @Test
    fun room_onlyShrinksWhileTyping() {
        assertEquals(PickerRoom.FULL, pickerRoom(typing = false, heightDp = 200f, fontScale = 2f))
        assertEquals(PickerRoom.TYPING, pickerRoom(typing = true, heightDp = 560f, fontScale = 1f))
        assertEquals(PickerRoom.TYPING, pickerRoom(typing = true, heightDp = 500f, fontScale = 1f))
        assertEquals(PickerRoom.TYPING_SMALL, pickerRoom(typing = true, heightDp = 340f, fontScale = 1f))
        assertEquals(PickerRoom.TYPING_TINY, pickerRoom(typing = true, heightDp = 240f, fontScale = 1f))
    }

    @Test
    fun room_largeFontsCountLikeAShorterScreen() {
        // 411 × 914 dp, 360 × 640 dp with the keyboard open, at font scale 2.0.
        assertEquals(PickerRoom.TYPING_SMALL, pickerRoom(typing = true, heightDp = 565f, fontScale = 2f))
        assertEquals(PickerRoom.TYPING_TINY, pickerRoom(typing = true, heightDp = 290f, fontScale = 2f))
    }

    @Test
    fun room_theHeaderGoesBeforeTheChips_theButtonFirst() {
        val order = (700 downTo 100 step 10).map { pickerRoom(typing = true, heightDp = it.toFloat(), fontScale = 1f) }.distinct()
        assertEquals(listOf(PickerRoom.TYPING, PickerRoom.TYPING_SMALL, PickerRoom.TYPING_TINY), order)
        assertTrue(order.none { it.button })
        assertEquals(listOf(true, false, false), order.map { it.header })
        assertEquals(listOf(true, true, false), order.map { it.chips })
    }

    @Test
    fun newPlayerName_isTheTrimmedQuery_cutToTheNameLength() {
        assertEquals("Ann Kathrin", newPlayerName("  Ann   Kathrin ", 20))
        assertEquals("Ann", newPlayerName("Ann Kathrin", 4))
        assertEquals("", newPlayerName("  ", 20))
    }
}
