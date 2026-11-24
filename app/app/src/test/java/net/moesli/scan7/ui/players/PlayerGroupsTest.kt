package net.moesli.scan7.ui.players

import kotlin.random.Random
import net.moesli.scan7.game.DepartedPlayer
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.game.PlayerResult
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.game.RoundState
import net.moesli.scan7.game.Seat
import net.moesli.scan7.game.TablePosition
import net.moesli.scan7.ui.text.de
import net.moesli.scan7.ui.text.en
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Suggested groups and OFTEN TOGETHER: who played together, how much it counts, what is offered, tap and undo. */
class PlayerGroupsTest {
    private val day = 86_400_000L
    private val now = 10_000 * day
    private val stored = (1L..20L).toList()

    private fun lineup(daysAgo: Int, vararg ids: Int) = PlayedLineup(ids.map { it.toLong() }, now - daysAgo * day)

    private fun ids(vararg ids: Int) = ids.map { it.toLong() }

    private fun groups(vararg lineups: PlayedLineup, of: List<Long> = stored) = playerGroups(lineups.toList(), of, now)

    private fun List<PlayerGroup>.lists() = map { it.ids }

    private fun often(picked: List<Long>, vararg lineups: PlayedLineup, of: List<Long> = stored) =
        oftenTogether(lineups.toList(), of, picked, now)

    // ---- Lineups of games -------------------------------------------------------------------

    private fun game(seated: List<Int>, rounds: List<List<Int>>, departed: List<Int> = emptyList(), at: Long = now): GameState {
        val closed = rounds.mapIndexed { i, r ->
            RoundState(i + 1, r.associate { it.toLong() to PlayerResult(ResultStatus.SCORED, 10) }, closedAt = at - rounds.size + i + 1)
        }
        val open = RoundState(rounds.size + 1, seated.associate { it.toLong() to PlayerResult.OPEN })
        return GameState(
            seats = seated.map { Seat(it.toLong(), TablePosition(0.5f, 0.5f)) },
            rounds = closed + open,
            startedAt = at - 100,
            departed = departed.map { DepartedPlayer(it.toLong(), joinedRound = 1, leftRound = 2) },
        )
    }

    @Test
    fun lineups_seatingOrder_atTheLastClosedRound() {
        val g = game(listOf(3, 1, 2), List(4) { listOf(3, 1, 2) }, at = 5_000)
        assertEquals(listOf(PlayedLineup(ids(3, 1, 2), 5_000)), playedLineups(listOf(g)))
    }

    @Test
    fun lineups_withoutAClosedRound_orSolo_areLeftOut() {
        val unplayed = GameState.newGame(listOf(Player(1, "Anna"), Player(2, "Ben")), startedAt = 1)
        assertEquals(emptyList<PlayedLineup>(), playedLineups(listOf(unplayed, unplayed.abandon(9), game(listOf(1), List(5) { listOf(1) }))))
    }

    @Test
    fun lineups_onlyWhoPlayedAtLeastHalfOfTheRounds() {
        // 4 left after 1 of 4 rounds, 5 came for the last one, 6 left after 2 of 4.
        val g = game(listOf(1, 2, 5), listOf(listOf(1, 2, 4, 6), listOf(1, 2, 6), listOf(1, 2), listOf(1, 2, 5)), departed = listOf(4, 6))
        assertEquals(ids(1, 2, 6), playedLineups(listOf(g)).single().ids)
    }

    @Test
    fun lineups_soloAfterEveryoneElseLeftEarly_isLeftOut() {
        assertEquals(emptyList<PlayedLineup>(), playedLineups(listOf(game(listOf(1), listOf(listOf(1, 2), listOf(1), listOf(1)), departed = listOf(2)))))
    }

    // ---- Groups -----------------------------------------------------------------------------

    @Test
    fun group_needsTwoGames() {
        assertEquals(emptyList<PlayerGroup>(), groups(lineup(1, 1, 2, 3)))
        assertEquals(listOf(PlayerGroup(ids(1, 2, 3), 2)), groups(lineup(1, 1, 2, 3), lineup(2, 1, 2, 3)))
    }

    @Test
    fun group_isTheSetOfPlayers_inTheLastSeatingOrder() {
        assertEquals(listOf(PlayerGroup(ids(3, 1, 2), 3)), groups(lineup(9, 1, 2, 3), lineup(1, 3, 1, 2), lineup(4, 2, 3, 1)))
    }

    @Test
    fun group_moreGamesFirst_whenEquallyRecent() {
        val g = groups(lineup(5, 1, 2), lineup(5, 1, 2), lineup(5, 3, 4), lineup(5, 3, 4), lineup(5, 3, 4))
        assertEquals(listOf(ids(3, 4), ids(1, 2)), g.lists())
    }

    @Test
    fun group_recentGamesCountMore() {
        // Two games last week beat five half a year ago, three a month ago beat those two.
        val old = Array(5) { lineup(180, 1, 2) }
        val recent = Array(2) { lineup(7, 3, 4) }
        assertEquals(listOf(ids(3, 4), ids(1, 2)), groups(*old, *recent).lists())
        assertEquals(listOf(ids(5, 6), ids(3, 4), ids(1, 2)), groups(*old, *recent, *Array(3) { lineup(30, 5, 6) }).lists())
    }

    @Test
    fun group_aGameCountsHalfAfterSixtyDays() {
        // 4 × ½ = 2 × 1: the same score, then more games first.
        assertEquals(listOf(ids(1, 2), ids(3, 4)), groups(*Array(4) { lineup(60, 1, 2) }, *Array(2) { lineup(0, 3, 4) }).lists())
        // One more game there decides.
        assertEquals(listOf(ids(3, 4), ids(1, 2)), groups(*Array(4) { lineup(60, 1, 2) }, *Array(3) { lineup(0, 3, 4) }).lists())
    }

    @Test
    fun group_deletedAndForeignPlayersDropOut() {
        // 9 is not stored: three of four are left, that is still the group.
        val g = groups(lineup(1, 1, 9, 2, 3), lineup(2, 3, 2, 1), of = ids(1, 2, 3))
        assertEquals(listOf(PlayerGroup(ids(1, 2, 3), 2)), g)
        // A game left with one stored player is no group.
        assertEquals(emptyList<PlayerGroup>(), groups(lineup(3, 3, 9), lineup(4, 3, 9), of = ids(1, 2, 3)))
    }

    @Test
    fun group_aLineupWithFewerThanThreeQuartersOfItsPlayersLeft_doesNotCount() {
        // A joined game at another phone's table: 1 and 2 of five were never a pair of their own.
        val joined = Array(3) { lineup(1 + it, 1, 7, 8, 2, 9) }
        assertEquals(emptyList<PlayerGroup>(), groups(*joined, of = ids(1, 2, 3)))
        assertEquals(emptyList<PlayerGroup>(), groups(lineup(1, 1, 2, 9), lineup(2, 1, 2, 9), of = ids(1, 2)))
        // Their own games still count as before.
        assertEquals(listOf(PlayerGroup(ids(1, 2), 2)), groups(*joined, lineup(5, 1, 2), lineup(6, 1, 2), of = ids(1, 2, 3)))
        // OFTEN TOGETHER keeps using it: they did sit together.
        assertEquals(ids(2), often(ids(1), *joined, of = ids(1, 2, 3)))
    }

    @Test
    fun group_expiresAYearAfterItsLastGame() {
        val old = arrayOf(lineup(366, 1, 2), lineup(367, 1, 2), lineup(380, 1, 2))
        assertEquals(emptyList<PlayerGroup>(), groups(*old))
        // Played again: it's back, with all its games.
        assertEquals(listOf(PlayerGroup(ids(1, 2), 4)), groups(*old, lineup(365, 1, 2)))
    }

    @Test
    fun group_tenIsTheMaximum() {
        val ten = (1..10).toList().toIntArray()
        val eleven = (1..11).toList().toIntArray()
        assertEquals(listOf(ten.map { it.toLong() }), groups(lineup(1, *ten), lineup(2, *ten)).lists())
        assertEquals(emptyList<PlayerGroup>(), groups(lineup(1, *eleven), lineup(2, *eleven)))
    }

    @Test
    fun group_aGuestNowAndThen_mergesIntoTheUsualOnes() {
        val g = groups(lineup(1, 1, 2, 3, 4, 5, 6), lineup(2, 1, 2, 3, 4, 5), lineup(3, 1, 2, 3, 4, 5), lineup(4, 1, 2, 3, 4, 5))
        // All five played in all four games; seated as in the last of them.
        assertEquals(listOf(PlayerGroup(ids(1, 2, 3, 4, 5), 4)), g)
    }

    @Test
    fun group_someoneMissingOnce_keepsThem() {
        val g = groups(lineup(1, 1, 2, 3, 4, 5), lineup(2, 1, 2, 3, 4, 5, 6), lineup(3, 1, 2, 3, 4, 5, 6), lineup(4, 1, 2, 3, 4, 5, 6))
        assertEquals(listOf(PlayerGroup(ids(1, 2, 3, 4, 5, 6), 3)), g)
    }

    @Test
    fun group_aDifferentGuestEachTime_isTheCommonCore() {
        val g = groups(lineup(1, 1, 2, 3, 4, 6), lineup(2, 1, 2, 3, 4, 7), lineup(3, 8, 4, 3, 2, 1))
        assertEquals(listOf(PlayerGroup(ids(1, 2, 3, 4), 3)), g)
    }

    @Test
    fun group_aPairOfABiggerTable_isNoGroupOfItsOwn() {
        // 1 and 2 only ever sit together at big tables.
        val g = groups(lineup(1, 1, 2, 3, 4, 5), lineup(2, 1, 2, 3, 4, 5), lineup(3, 1, 2, 6, 7, 8), lineup(4, 1, 2, 6, 7, 8))
        assertEquals(listOf(ids(1, 2, 3, 4, 5), ids(1, 2, 6, 7, 8)), g.lists())
    }

    @Test
    fun group_twoAndThreeAreDifferentGroups() {
        val g = groups(lineup(1, 1, 2), lineup(2, 1, 2), lineup(3, 1, 2, 3), lineup(4, 1, 2, 3))
        assertEquals(listOf(PlayerGroup(ids(1, 2), 2), PlayerGroup(ids(1, 2, 3), 2)), g)
    }

    @Test
    fun group_ties_largerThenLowerIds() {
        assertEquals(listOf(ids(4, 5, 6), ids(1, 2)), groups(lineup(3, 1, 2), lineup(3, 1, 2), lineup(3, 4, 5, 6), lineup(3, 4, 5, 6)).lists())
        assertEquals(listOf(ids(1, 2), ids(3, 4)), groups(lineup(3, 4, 3), lineup(3, 3, 4), lineup(3, 1, 2), lineup(3, 2, 1)).map { it.ids.sorted() })
    }

    @Test
    fun group_theInputOrderDoesNotMatter() {
        val random = Random(3)
        val all = List(120) { i -> PlayedLineup((1L..14L).shuffled(random).take(2 + random.nextInt(6)), now - (i / 3) * day) } +
            List(20) { i -> PlayedLineup((1L..5L).shuffled(random), now - i * day) }
        val expected = playerGroups(all, stored, now)
        val expectedOften = oftenTogether(all, stored, ids(1, 2), now)
        repeat(5) {
            val mixed = all.shuffled(random)
            assertEquals(expected, playerGroups(mixed, stored.shuffled(random), now))
            assertEquals(expectedOften, oftenTogether(mixed, stored.shuffled(random), ids(2, 1), now))
        }
    }

    @Test
    fun group_noGames_noPlayers() {
        assertEquals(emptyList<PlayerGroup>(), groups())
        assertEquals(emptyList<PlayerGroup>(), groups(lineup(1, 1, 2), lineup(1, 1, 2), of = emptyList()))
    }

    @Test
    fun theWorkIsBounded_whateverTheHistory() {
        val random = Random(11)
        val many = (1L..70L).toList()
        // 2000 games, each with its own lineup, and half of them near-identical (lots of common cores).
        val games = List(2000) { i ->
            val seated = if (i % 2 == 0) many.shuffled(random).take(3 + random.nextInt(6)) else (1L..8L).toList() + (9L + random.nextInt(60))
            PlayedLineup(seated, now - i * 1_000)
        }
        var compared = 0
        playerGroups(games, many, now) { compared++ }
        val candidates = CANDIDATE_LINEUPS * (CANDIDATE_LINEUPS + 1) / 2
        assertTrue("$compared comparisons", compared in 1..candidates * COMPARED_LINEUPS)
        // Twice the history: no more work.
        val before = compared
        compared = 0
        playerGroups(games + games.map { it.copy(at = it.at - 5_000_000) }, many, now) { compared++ }
        assertEquals(before, compared)
    }

    // ---- What is offered --------------------------------------------------------------------

    private val family = PlayerGroup(ids(1, 2, 3), 5)
    private val friends = PlayerGroup(ids(1, 4, 5, 6), 4)
    private val work = PlayerGroup(ids(7, 8), 3)
    private val club = PlayerGroup(ids(1, 9), 2)
    private val all = listOf(family, friends, work, club)

    @Test
    fun offered_theBestThree_notTheOnePicked() {
        assertEquals(listOf(family, friends, work), offeredGroups(all, emptyList(), emptyList(), simple = false))
        // The same players in another order are the same group.
        assertEquals(listOf(friends, work, club), offeredGroups(all, ids(3, 2, 1), ids(3, 2, 1), simple = false))
    }

    @Test
    fun offered_notOverAHandPickedSelection() {
        assertEquals(emptyList<PlayerGroup>(), offeredGroups(all, ids(1, 2), ids(1, 2, 3), simple = false))
        // The preselected lineup, also when it is no group.
        assertEquals(listOf(family, friends, work), offeredGroups(all, ids(1, 2), ids(2, 1), simple = false))
        // A group picked earlier.
        assertEquals(listOf(family, friends, club), offeredGroups(all, ids(7, 8), ids(1, 2, 3), simple = false))
    }

    @Test
    fun offered_shortList_onlyWithTwoDifferentGroups() {
        assertEquals(emptyList<PlayerGroup>(), offeredGroups(listOf(family), emptyList(), emptyList(), simple = true))
        assertEquals(listOf(family), offeredGroups(listOf(family), emptyList(), emptyList(), simple = false))
        assertEquals(listOf(family, work), offeredGroups(listOf(family, work), emptyList(), emptyList(), simple = true))
        // Two circles, one is preselected: the other one is the suggestion.
        assertEquals(listOf(work), offeredGroups(listOf(family, work), family.ids, family.ids, simple = true))
    }

    // ---- Tap and undo -------------------------------------------------------------------------

    @Test
    fun tap_picksTheGroup_again_goesBack() {
        val first = tapGroup(ids(9, 8), null, family)
        assertEquals(GroupPick(ids(1, 2, 3), GroupUndo(ids(1, 2, 3), ids(9, 8))), first)
        assertEquals(GroupPick(ids(9, 8), null), tapGroup(first.selected, first.undo, family))
    }

    @Test
    fun tap_severalGroups_undoGoesBackToTheOwnPick() {
        val first = tapGroup(ids(9, 8), null, family)
        val second = tapGroup(first.selected, first.undo, friends)
        assertEquals(GroupPick(friends.ids, GroupUndo(friends.ids, ids(9, 8))), second)
        assertEquals(GroupPick(ids(9, 8), null), tapGroup(second.selected, second.undo, friends))
    }

    @Test
    fun tap_afterTickingByHand_undoBringsThatBack() {
        // The undo of an earlier group is stale: what was picked by hand since is what Undo restores.
        val stale = GroupUndo(family.ids, ids(9, 8))
        assertEquals(GroupUndo(friends.ids, ids(1, 2, 3, 12)), tapGroup(ids(1, 2, 3, 12), stale, friends).undo)
    }

    @Test
    fun tap_aGroupTickedByHand_changesNothing() {
        assertEquals(GroupPick(ids(3, 2, 1), null), tapGroup(ids(3, 2, 1), null, family))
    }

    @Test
    fun undo_isLiveOnlyWhileExactlyThatGroupIsPicked() {
        val undo = GroupUndo(family.ids, ids(9, 8))
        assertTrue(undo.isLive(ids(3, 1, 2)))
        assertFalse(undo.isLive(ids(1, 2)))
        assertFalse(undo.isLive(ids(1, 2, 3, 4)))
    }

    @Test
    fun undo_savedAndRestored() {
        for (undo in listOf(GroupUndo(ids(1, 2, 3), ids(9, 8)), GroupUndo(ids(7, 8), emptyList()), GroupUndo(ids(4, 5), ids(4, 5, 6, 7)))) {
            assertEquals(undo, GroupUndo.restore(undo.save()))
        }
    }

    // ---- Layout ---------------------------------------------------------------------------------

    @Test
    fun layout_oneLineOnShortWindowsAndLargeText_noHeadingWhenTight() {
        assertEquals(GroupsLayout(oneLine = false, heading = true), groupsLayout(891f, 1f))
        assertEquals(GroupsLayout(oneLine = false, heading = true), groupsLayout(891f, 1.3f))
        assertEquals(GroupsLayout(oneLine = true, heading = true), groupsLayout(891f, 1.5f))
        assertEquals(GroupsLayout(oneLine = true, heading = false), groupsLayout(891f, 2f))
        assertEquals(GroupsLayout(oneLine = true, heading = true), groupsLayout(640f, 1f))
        assertEquals(GroupsLayout(oneLine = true, heading = false), groupsLayout(640f, 2f))
    }

    // ---- Often together -------------------------------------------------------------------------

    @Test
    fun often_nobodyPicked_nothing() {
        assertEquals(emptyList<Long>(), often(emptyList(), lineup(1, 1, 2), lineup(2, 1, 2)))
    }

    @Test
    fun often_mostGamesWithThePickedFirst_atLeastTwo() {
        val l = arrayOf(lineup(1, 1, 2, 3), lineup(1, 1, 3, 4), lineup(1, 1, 3, 2), lineup(1, 5, 6))
        // 4 only played once with 1; 5 and 6 never did.
        assertEquals(ids(3, 2), often(ids(1), *l))
    }

    @Test
    fun often_gamesWithMoreOfThePickedCountMore_fewerThanHalfNotAtAll() {
        val l = arrayOf(
            lineup(1, 1, 2, 5), lineup(1, 1, 2, 5), // both picked
            lineup(1, 1, 6), lineup(1, 2, 6), lineup(1, 1, 6), // half of them: 3 × ½
        )
        assertEquals(ids(5, 6), often(ids(1, 2), *l))
        // One of three picked: not enough.
        assertEquals(ids(5), often(ids(1, 2, 3), *l))
    }

    @Test
    fun often_recentFirst_thenMoreGames_thenLowerIds() {
        assertEquals(ids(3, 2), often(ids(1), lineup(90, 1, 2), lineup(90, 1, 2), lineup(90, 1, 2), lineup(2, 1, 3), lineup(3, 1, 3)))
        assertEquals(ids(2, 3), often(ids(1), lineup(4, 1, 3), lineup(4, 1, 3), lineup(4, 1, 2), lineup(4, 1, 2)))
    }

    @Test
    fun often_onlyStored_notThePicked_atMostSix() {
        val l = Array(2) { lineup(1 + it, *(1..10).toList().toIntArray()) }
        assertEquals(ids(3, 4, 5, 6, 7, 8), often(ids(1, 2), *l))
        assertEquals(ids(9, 10), often(ids(1, 2), *l, of = ids(1, 2, 9, 10)))
    }

    // ---- The list ---------------------------------------------------------------------------

    @Test
    fun sections_oftenFirst_everyoneOnce() {
        val players = playerIndex((1..12).map { Player(it.toLong(), "P%02d".format(it)) })
        val s = pickerSections(players, recent = ids(4, 2, 7), query = "", often = ids(7, 9, 77))
        assertEquals(ids(7, 9), s.often.map { it.id })
        assertEquals(ids(4, 2), s.recent.map { it.id })
        assertEquals(ids(1, 3, 5, 6, 8, 10, 11, 12), s.others.map { it.id })
        // Not while searching, not in a short list.
        assertTrue(pickerSections(players, ids(4), "p", often = ids(7)).often.isEmpty())
        assertTrue(pickerSections(players.take(8), ids(4), "", often = ids(7)).often.isEmpty())
    }

    @Test
    fun names_shortened() {
        assertEquals("Anna, Ben", groupNames(listOf("Anna", "Ben")).en)
        assertEquals("Anna, Ben, Cleo", groupNames(listOf("Anna", "Ben", "Cleo")).en)
        assertEquals("Anna, Ben, Cleo\u00A0+2", groupNames(listOf("Anna", "Ben", "Cleo", "Dan", "Eva")).de)
        // As many as fit one line of the card.
        assertEquals("Philip, Gus\u00A0+6", groupNames(listOf("Philip", "Gus", "Hana", "Ivo", "Jana", "Kai", "Eva", "Zoë")).en)
        assertEquals("Christiane\u00A0+2", groupNames(listOf("Christiane", "Friederike", "Ben")).en)
        assertEquals("Maximilia…, Ben", groupNames(listOf("Maximilian-Alexander", "Ben")).en)
    }
}
