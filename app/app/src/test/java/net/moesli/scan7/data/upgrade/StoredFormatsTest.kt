package net.moesli.scan7.data.upgrade

import net.moesli.scan7.Brand
import net.moesli.scan7.game.AvatarCatalog
import net.moesli.scan7.game.EnderPenalty
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.Player
import net.moesli.scan7.game.ResultSource
import net.moesli.scan7.game.ResultStatus
import net.moesli.scan7.game.TieRule
import net.moesli.scan7.game.ViewMode
import net.moesli.scan7.multiplayer.ClientSessionState
import net.moesli.scan7.multiplayer.Decoded
import net.moesli.scan7.multiplayer.GameDto
import net.moesli.scan7.multiplayer.GameSnapshot
import net.moesli.scan7.multiplayer.HostSessionState
import net.moesli.scan7.multiplayer.IntentAck
import net.moesli.scan7.multiplayer.IntentRejected
import net.moesli.scan7.multiplayer.ScoreCards
import net.moesli.scan7.multiplayer.Welcome
import net.moesli.scan7.multiplayer.WireCard
import net.moesli.scan7.multiplayer.WireCodec
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.skyjo.SkyjoCard
import net.moesli.scan7.stats.statsSinceFromSetting
import net.moesli.scan7.ui.nav.EntryMode
import net.moesli.scan7.ui.round.ListSort
import net.moesli.scan7.ui.round.autoNextFromSetting
import net.moesli.scan7.ui.round.listSortFromSetting
import net.moesli.scan7.ui.theme.ThemeChoice
import net.moesli.scan7.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Names released versions stored on people's phones (DB columns, settings, saved sessions). They are
 * written out here: a renamed or removed constant would make old rows unreadable (docs/dev/UPGRADE.md).
 * Add new ones, never change or remove one.
 */
class StoredFormatsTest {
    private fun assertKept(stored: List<String>, now: List<String>) =
        assertTrue("stored on phones but gone: ${stored - now.toSet()}", now.containsAll(stored))

    @Test
    fun enumNamesInTheDatabase() {
        assertKept(listOf("FLIP7", "SKYJO", "VENGEANCE"), GameKind.entries.map { it.name })
        assertKept(listOf("OFFICIAL", "ALWAYS", "OFF", "CRAZY"), EnderPenalty.entries.map { it.name })
        assertKept(listOf("OPEN", "SCORED", "BUST"), ResultStatus.entries.map { it.name })
        assertKept(listOf("SCAN", "MANUAL", "BUST_TAP", "CLOSE_ROUND"), ResultSource.entries.map { it.name })
        assertKept(listOf("TABLE", "LIST"), ViewMode.entries.map { it.name })
        assertKept(listOf("ONE_MORE_ROUND", "SHARED_WIN"), TieRule.entries.map { it.name })
    }

    @Test
    fun cardLabelsInTheDatabase() {
        // v0.1.0 had the first 23, v0.2.0 all of them. The order is the detectors' class order.
        val labels = (0..12).map { it.toString().padStart(2, '0') } + listOf("plus2", "plus4", "plus6", "plus8", "plus10", "x2", "freeze", "flip3", "second_chance", "back") +
            listOf(
                "13", "lucky13", "unlucky7", "zero", "div2", "minus2", "minus4", "minus6", "minus8", "minus10",
                "just_one_more", "swap", "steal", "discard", "flip4",
            )
        assertEquals(labels, Card.entries.map { it.label }.take(labels.size))
        assertEquals((-2..12).map { "$it" }, SkyjoCard.entries.map { it.label })
        for (label in labels.take(23)) assertEquals(label, GameKind.FLIP7.rules.cardFromLabel(label)?.label)
        for (label in labels.subList(1, 13) + labels.drop(23)) assertEquals(label, GameKind.VENGEANCE.rules.cardFromLabel(label)?.label)
    }

    @Test
    fun avatarIdsInTheDatabase() {
        assertKept(
            listOf("happy", "cool", "wink", "wow", "grin", "sleepy", "cheeky", "focus", "hearts", "grumpy", "silly", "dizzy"),
            AvatarCatalog.faces,
        )
        assertKept(listOf("plain", "stripes", "dots", "zigzag", "grid", "waves"), AvatarCatalog.patterns)
        assertKept(OLD_COLORS + listOf("chalk", "peach", "rose", "leaf", "olive"), AvatarCatalog.colors.map { it.id })
    }

    @Test
    fun settingsOfOldInstalls() {
        assertEquals(EntryMode.TYPE, EntryMode.fromSetting("TYPE"))
        assertEquals(EntryMode.SCAN, EntryMode.fromSetting("SCAN"))
        assertEquals(EntryMode.SCAN, EntryMode.fromSetting(null))
        // New settings an old install has no row for.
        assertTrue(autoNextFromSetting(null))
        assertEquals(ListSort.SEATS, listSortFromSetting(null))
        // No statistics reset: every old game counts.
        assertNull(statsSinceFromSetting(null))
        // Scan7 was always dark and stays dark until the player picks a theme; Scanjo follows the system as before.
        assertEquals(if (Brand.JOIN_SCHEME == "scan7") ThemeMode.DARK else ThemeMode.SYSTEM, ThemeChoice.Default.mode)
    }

    /** A game shared / joined when the app was updated: its saved session still reads. */
    @Test
    fun sessionsSavedByV020() {
        val host = HostSessionState.fromJson(HOST_STATE_V020)
        assertEquals(12L, host.seq)
        assertEquals(listOf("host", "guest-1"), host.roster.map { it.deviceId })
        assertEquals("Oma 👵", host.roster[1].helperName)
        assertEquals(listOf(IntentAck("guest-1:n:1", 12)), host.outcomes.filterIsInstance<IntentAck>())
        assertEquals("host", host.outcomes.filterIsInstance<IntentRejected>().single().author)
        assertEquals(1, host.touched.size)

        val guest = ClientSessionState.fromJson(GUEST_CLIENT_V020)
        assertEquals(4L, guest.nextIntent)
        assertEquals(ScoreCards(90, 2, listOf(WireCard("12", ignored = false))), guest.pending.single().action)
    }

    /**
     * A protocol 1 snapshot (a v0.2.0 host's; no longer joined since protocol 2, so it is read with that
     * version's codec) has no "On a tie": a tie there was a shared win. Read as "one more round" it would
     * turn a finished game into an unfinished one.
     */
    @Test
    fun snapshotOfAV020Host_tieIsASharedWin() {
        val json = "{\"v\":1,\"m\":{\"type\":\"welcome\",\"sessionId\":\"s\",\"seq\":3,\"snapshot\":{\"game\":{\"id\":5,\"target\":200," +
            "\"seats\":[{\"playerId\":1,\"x\":0.5,\"y\":0.0},{\"playerId\":2,\"x\":0.5,\"y\":1.0}]," +
            "\"rounds\":[{\"number\":1,\"results\":[{\"playerId\":1,\"status\":\"SCORED\",\"points\":210,\"source\":\"MANUAL\"}," +
            "{\"playerId\":2,\"status\":\"SCORED\",\"points\":210,\"source\":\"MANUAL\"}],\"closedAt\":7}],\"startedAt\":1,\"finishedAt\":7}," +
            "\"players\":[{\"id\":1,\"name\":\"A\",\"avatar\":{\"face\":\"happy\",\"pattern\":\"plain\",\"color\":\"amber\"}}," +
            "{\"id\":2,\"name\":\"B\",\"avatar\":{\"face\":\"cool\",\"pattern\":\"dots\",\"color\":\"lime\"}}]}}}"
        val bytes = byteArrayOf(WireCodec.PLAIN) + json.encodeToByteArray()
        assertEquals(Decoded.UnsupportedVersion(1, "welcome"), WireCodec().decode(bytes))
        val frame = WireCodec(version = 1).decode(bytes)
        val decoded = (frame as? Decoded.Message ?: error(frame)).message
        val game = (decoded as Welcome).snapshot.game.toState()
        assertEquals(TieRule.SHARED_WIN, game.onTie)
        assertTrue(game.isOver)
        assertEquals(listOf(1L, 2L), game.winners)
    }

    /** Both choices are always written, so a missing one can only come from a host without the option. */
    @Test
    fun snapshotAlwaysSaysTheTieRule() {
        for (rule in TieRule.entries) {
            val game = GameState.newGame(listOf(Player(1, "A"), Player(2, "B")), onTie = rule)
            val frame = WireCodec().encode(Welcome("s", 1, GameSnapshot(GameDto.of(game), emptyList())))
            val text = frame.decodeToString()
            assertTrue(text, text.contains("\"onTie\":\"${rule.name}\""))
            val decoded = (WireCodec().decode(frame) as Decoded.Message).message as Welcome
            assertEquals(rule, decoded.snapshot.game.toState().onTie)
        }
    }
}
