package net.moesli.scan7.mptest.device

import net.moesli.scan7.multiplayer.ClientStatus
import net.moesli.scan7.multiplayer.JoinRejection
import net.moesli.scan7.multiplayer.ScorePoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Up to 11 phones (host + 10 guests, helpers included; rule 19, §4.3): the emulator guest plus JVM phones. */
class ManyPhonesDeviceTest : MpDeviceTest() {
    private val ten = listOf("Philip", "Anna", "Ben", "Cleo", "Dan", "Eve", "Finn", "Gus", "Hana", "Ida")

    @Test
    fun elevenPhones_theTwelfthIsTurnedAway_aKnownPhoneAlwaysGetsBackIn() {
        val link = joinedGame(players = ten)
        // 8 players + 1 helper on the JVM: 10 guests with the emulator.
        val fakes = ten.drop(2).map { fakeGuest(link, "fake-$it", profile = it) } + fakeGuest(link, "fake-helper")
        eventually("all in", 40_000) { fakes.all { it.joined } }
        fakes.last().on { claim(null, emptyList(), "Grandma") }
        eventually("host lists 10 guests") { hostInfo().arr("guests").size == 10 }
        val twelfth = fakeGuest(link, "fake-12th", profile = "Zoe")
        eventually("full") { twelfth.view.status == ClientStatus.REJECTED }
        assertEquals(JoinRejection.SESSION_FULL, twelfth.view.joinRejection)
        // A phone of the session dropping and coming back is always let in.
        fakes[0].drop()
        eventually("back", 20_000) { fakes[0].joined && hostInfo().arr("guests").count { it.bool("connected") == true } == 10 }
        assertEquals(10, hostInfo().arr("guests").size)
    }

    @Test
    fun tenPhonesScoreTheirRowsAtOnce_everyPhoneEndsUpWithTheSameGame() {
        val link = joinedGame(players = ten)
        val fakes = ten.drop(2).map { fakeGuest(link, "fake-$it", profile = it) }
        eventually("all claimed", 40_000) { fakes.all { it.joined && it.on { me }?.me != null } }
        val actions = fakes.mapIndexed { i, f -> { f.on { perform(ScorePoints(f.playerId(ten[i + 2]), 1, 10 + i)) }; Unit } } +
            listOf({ guest.op("score", "player" to "Anna", "points" to 9); Unit }, { host.op("score", "player" to "Philip", "points" to 8); Unit })
        together(*actions.toTypedArray())
        eventually("all ten scored", 30_000) { hostGameState().obj("results").let { r -> ten.all { r.str(it) != "open" } } }
        assertConverged()
        eventually("every JVM phone converged") { fakes.all { it.view.pending.isEmpty() && it.view.seq == 10L } }
        val host = hostGameState().obj("totals")
        fakes.forEachIndexed { i, f -> assertEquals("${10 + i}", host.str(ten[i + 2])); assertTrue(f.view.rejections.isEmpty()) }
    }

    @Test
    fun threePhonesRaceForTheSamePlayer_exactlyOneValue_twoRefusals() {
        val link = joinedGame()
        val f1 = fakeGuest(link, "fake-1", profile = "Ben")
        val f2 = fakeGuest(link, "fake-2", profile = "Cleo")
        eventually("joined") { f1.joined && f2.joined }
        val philip = f1.playerId("Philip")
        together(
            { guest.op("score", "player" to "Philip", "points" to 1) },
            { f1.on { perform(ScorePoints(philip, 1, 2)) } },
            { f2.on { perform(ScorePoints(philip, 1, 3)) } },
        )
        eventually("settled") {
            guestInfo().int("pending") == 0 && f1.view.pending.isEmpty() && f2.view.pending.isEmpty()
        }
        val refusals = listOf(guestInfo().obj("refusal") != null, f1.view.rejections.isNotEmpty(), f2.view.rejections.isNotEmpty()).count { it }
        assertEquals("two phones told 'Already scored'", 2, refusals)
        assertTrue(result(hostGameState(), "Philip") in listOf("1", "2", "3"))
        assertConverged()
    }

    @Test
    fun helpersCountTowardTheLimit() {
        val link = joinedGame()
        val helpers = (1..9).map { fakeGuest(link, "helper-$it") }
        eventually("in", 40_000) { helpers.all { it.joined } }
        helpers.forEachIndexed { i, h -> h.on { claim(null, emptyList(), "Helper $i") } }
        val extra = fakeGuest(link, "helper-10")
        eventually("full") { extra.view.status == ClientStatus.REJECTED }
        assertEquals(JoinRejection.SESSION_FULL, extra.view.joinRejection)
    }
}
