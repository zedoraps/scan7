package net.moesli.scan7.data.upgrade

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

/*
 * Invented data as an old app version stored it, written straight into the old tables (never through
 * today's code). A game is written when its `since` is at most the schema's version; columns the old
 * schema didn't have yet are skipped. The expectations in UpgradeTest are worked out by hand from the
 * rules (see the comments here), not taken from the app.
 */

internal const val DAY = 86_400_000L
internal const val HOUR = 3_600_000L

/** Day 0 of the fixture, in the evening. */
internal const val T0 = 1_760_900_400_000L

// Players. 1–5 are the regulars; 6 was deleted but played; 7 is a joined game's hidden stand-in.
internal const val ANNA = 1L
internal const val BEN = 2L
internal const val ZOE = 3L
internal const val LONG = 4L
internal const val LI = 5L
internal const val GONE = 6L
internal const val HIDDEN = 7L
internal const val LATE = 13L
internal const val PLAYER_COUNT = 40L

internal const val ZOE_NAME = "Zoë 🦊"
internal const val LONG_NAME = "Maximiliane-Sophie A" // 20 characters, the limit
internal const val LI_NAME = "李雷 \"O'Brien\""

// Games.
internal const val G_CARDS = 1L
internal const val G_TIE = 2L
internal const val G_ABANDONED = 3L
internal const val G_EARLY = 4L
internal const val G_NO_POINTS = 5L
internal const val G_TEN = 6L
internal const val G_VENGEANCE = 7L
internal const val G_SKYJO = 8L
internal const val G_CRAZY = 9L
internal const val G_JOINED = 10L
internal const val G_RUNNING = 11L
internal const val G_BRUTAL = 12L

private class Cards(val labels: List<String>, val ignored: Set<String>)

private class Res(
    val status: String,
    val points: Int,
    val source: String?,
    val cards: Cards? = null,
    val bonusTarget: Long? = null,
)

private fun scan(points: Int, vararg labels: String, ignored: Set<String> = emptySet(), bonusTarget: Long? = null) =
    Res("SCORED", points, "SCAN", Cards(labels.toList(), ignored), bonusTarget)

private fun typed(points: Int, vararg labels: String) =
    Res("SCORED", points, "MANUAL", labels.takeIf { it.isNotEmpty() }?.let { Cards(it.toList(), emptySet()) })

private fun scanBust(vararg labels: String) = Res("BUST", 0, "SCAN", Cards(labels.toList(), emptySet()))

private val tapBust = Res("BUST", 0, "BUST_TAP")
private val closedBust = Res("BUST", 0, "CLOSE_ROUND")
private val open = Res("OPEN", 0, null)

private class Round(val results: List<Pair<Long, Res>>, val closed: Boolean, val endedBy: Long?)

private fun closed(vararg results: Pair<Long, Res>, endedBy: Long? = null) = Round(results.toList(), true, endedBy)

private fun running(vararg results: Pair<Long, Res>) = Round(results.toList(), false, null)

private class Adj(val player: Long, val delta: Int, val note: String?, val round: Int)

private class FixtureSeat(val player: Long, val x: Float?, val y: Float?, val joined: Int = 1, val left: Int? = null)

private class Game(
    val id: Long,
    /** First DB version the fixture has this game in. */
    val since: Int,
    val startedAt: Long,
    val minutes: Int,
    val seats: List<FixtureSeat>,
    val rounds: List<Round>,
    val target: Int = 200,
    val finished: Boolean = true,
    val abandoned: Boolean = false,
    val endedEarly: Boolean = false,
    val viewMode: String? = null,
    val kind: String = "FLIP7",
    val enderPenalty: String = "OFFICIAL",
    val joinedFrom: String? = null,
    val gameUid: String? = null,
    val brutal: Boolean = false,
    val onTie: String = "SHARED_WIN",
    val hostProfileId: String? = null,
    val adjustments: List<Adj> = emptyList(),
)

/** Table spot of the [i]-th seat (arranged by hand, not the default ring). */
internal fun spotX(i: Int): Float = 0.1f + 0.08f * i
internal fun spotY(i: Int): Float = 0.9f - 0.07f * i

private fun seats(vararg players: Long) = players.mapIndexed { i, p -> FixtureSeat(p, spotX(i), spotY(i)) }

private val games = listOf(
    // Cards of every kind. Anna 42 + 36 + 43 + 41 + 40 = 202; Ben 0 + 76 + 47 + 42 + 33 = 198, + 3 = 201;
    // Zoë 25 + 0 + 0 + 30 + 0 = 55, − 5 = 50. Anna wins by 1.
    Game(
        G_CARDS, 1, T0, 60, seats(ANNA, BEN, ZOE),
        listOf(
            closed(ANNA to scan(42, "12", "11", "10", "9"), BEN to scanBust("5", "5"), ZOE to typed(25)),
            // A Flip 7: 0+1+2+3+4+5+6 = 21 + 15. Ben: (12+11+10) × 2 + 10 = 76.
            closed(
                ANNA to scan(36, "0", "1", "2", "3", "4", "5", "6"),
                BEN to scan(76, "12", "11", "10", "x2", "plus10"),
                ZOE to tapBust,
            ),
            closed(
                ANNA to typed(43, "12", "10", "8", "7", "6"),
                BEN to scan(47, "12", "11", "9", "8", "7", "freeze", ignored = setOf("freeze")),
                ZOE to closedBust,
            ),
            // The Second Chance (stored as ignored) cancels the second 8: 8+12+11+10 = 41.
            closed(
                ANNA to scan(41, "8", "8", "second_chance", "12", "11", "10", ignored = setOf("second_chance")),
                BEN to scan(42, "12", "11", "10", "9"),
                ZOE to typed(30),
            ),
            closed(ANNA to typed(40), BEN to scan(33, "12", "11", "10"), ZOE to tapBust),
        ),
        viewMode = "TABLE",
        adjustments = listOf(Adj(BEN, 3, "Strafe zurück 🎲", 2), Adj(ZOE, -5, null, 4)),
    ),
    // The same evening: a tie at 210, both won (there was no other rule).
    Game(
        G_TIE, 1, T0 + 2 * HOUR, 20, seats(BEN, ANNA),
        listOf(
            closed(BEN to typed(100), ANNA to typed(90)),
            closed(BEN to typed(110), ANNA to typed(120)),
        ),
    ),
    // Abandoned in round 2: only round 1 was closed.
    Game(
        G_ABANDONED, 1, T0 + 2 * DAY, 30, seats(ANNA, ZOE),
        listOf(
            closed(ANNA to typed(20), ZOE to tapBust),
            running(ANNA to typed(10), ZOE to open),
        ),
        abandoned = true,
    ),
    // Ended early: Zoë 70, Anna 50.
    Game(
        G_EARLY, 2, T0 + 3 * DAY, 30, seats(ZOE, ANNA),
        listOf(
            closed(ZOE to typed(60), ANNA to typed(50)),
            closed(ZOE to typed(10), ANNA to closedBust),
        ),
        target = 300, endedEarly = true,
    ),
    // Ended early before anybody had points.
    Game(
        G_NO_POINTS, 2, T0 + 4 * DAY, 5, seats(BEN, ZOE),
        listOf(closed(BEN to closedBust, ZOE to closedBust)),
        endedEarly = true,
    ),
    // Ten at the table: GONE left in round 2, LATE joined in round 2. Ben wins with 20 + 100 + 100.
    Game(
        G_TEN, 5, T0 + 5 * DAY, 90,
        seats(ANNA, BEN, ZOE, LONG, LI, 9, 10, 11, 12) + FixtureSeat(LATE, 0.95f, 0.05f, joined = 2) + FixtureSeat(GONE, null, null, left = 2),
        listOf(
            closed(
                ANNA to typed(10), BEN to typed(20), ZOE to typed(30), LONG to typed(40), LI to typed(50), GONE to typed(60),
                9L to typed(70), 10L to typed(80), 11L to typed(90), 12L to tapBust,
            ),
            closed(
                ANNA to tapBust, BEN to typed(100), ZOE to tapBust, LONG to tapBust, LI to tapBust, 9L to tapBust, 10L to tapBust,
                11L to tapBust, 12L to tapBust, LATE to typed(60),
            ),
            closed(
                ANNA to closedBust, BEN to typed(100), ZOE to closedBust, LONG to closedBust, LI to closedBust, 9L to closedBust,
                10L to closedBust, 11L to closedBust, 12L to closedBust, LATE to closedBust,
            ),
        ),
        viewMode = "LIST",
    ),
    // With a Vengeance. LONG: 49 + 11 + 43 + 97 = 200; LI: 0 + 0 + 160 + 38 = 198 (57 ahead after round 3).
    Game(
        G_VENGEANCE, 7, T0 + 6 * DAY, 50, seats(LONG, LI),
        listOf(
            // Lucky 13: 13+13+12+11 = 49. The Zero: 0.
            closed(LONG to scan(49, "lucky13", "13", "12", "11"), LI to scan(0, "zero", "12", "11")),
            // (12+10+8) ÷ 2 − 4 = 11. 3 − 10 → 0.
            closed(LONG to scan(11, "12", "10", "8", "div2", "minus4"), LI to typed(0, "3", "minus10")),
            // A Flip 7 with the Unlucky 7: 1+2+3+4+5+6+7 = 28 + 15.
            closed(LONG to scan(43, "1", "2", "3", "4", "5", "6", "unlucky7"), LI to typed(160)),
            closed(LONG to typed(97), LI to typed(38)),
        ),
        kind = "VENGEANCE",
    ),
    // Skyjo, lowest wins. Ben ended round 1 (20, not the lowest): 40. Anna ended round 2 as the lowest.
    // Zoë ended round 3 with 40: 80. Anna 10 − 2 + 12 = 20, Ben 40 + 15 + 30 = 85, Zoë 30 + 5 + 80 = 115.
    Game(
        G_SKYJO, 7, T0 + 7 * DAY, 60, seats(ANNA, BEN, ZOE),
        listOf(
            closed(ANNA to typed(10, "10", "0"), BEN to typed(20), ZOE to typed(30), endedBy = BEN),
            closed(ANNA to typed(-2, "-2", "-1", "1"), BEN to typed(15, "12", "3"), ZOE to typed(5), endedBy = ANNA),
            closed(ANNA to typed(12), BEN to typed(30), ZOE to typed(40), endedBy = ZOE),
        ),
        target = 100, kind = "SKYJO",
    ),
    // "Crazy ×2": Anna ended round 2 with 5 against Ben's 3: 2 × the highest (5) = 10. Anna 60, Ben 63.
    Game(
        G_CRAZY, 7, T0 + 7 * DAY + 2 * HOUR, 40, seats(BEN, ANNA),
        listOf(
            closed(ANNA to typed(50), BEN to typed(60), endedBy = ANNA),
            closed(ANNA to typed(5), BEN to typed(3), endedBy = ANNA),
        ),
        target = 100, kind = "SKYJO", enderPenalty = "CRAZY", endedEarly = true,
    ),
    // A copy of a game joined on another phone, still running there; this phone is still its guest.
    Game(
        G_JOINED, 6, T0 + 8 * DAY, 0, seats(HIDDEN, 8),
        listOf(closed(HIDDEN to typed(33), 8L to tapBust), running(HIDDEN to open, 8L to typed(12))),
        finished = false, joinedFrom = "Gastgeber 🏠", gameUid = "abc:17",
    ),
    // Running, round 2 of a game to 150. Anna 23 + 40 − 10 = 53, Ben 0, Zoë 30 (bust in round 2), LONG 0 + 7.
    Game(
        G_RUNNING, 1, T0 + 9 * DAY, 0, seats(ANNA, BEN, ZOE, LONG),
        listOf(
            closed(ANNA to scan(23, "12", "11"), BEN to scanBust("7", "7"), ZOE to typed(30), LONG to typed(0)),
            running(ANNA to typed(40), BEN to open, ZOE to tapBust, LONG to open),
        ),
        target = 150, finished = false, viewMode = "LIST",
        adjustments = listOf(Adj(ANNA, -10, "zu spät 😴", 2), Adj(LONG, 7, null, 1)),
    ),
    // Brutal mode, all rules (from DB 8 / 9 / 10). LONG's Flip 7 (28 + 15) gave LI the −15: 28, LI −4 − 15 = −19.
    // Round 2: LONG 80; LI bust with a −6 against him. LONG 108, LI −25.
    Game(
        G_BRUTAL, 8, T0 + 10 * DAY, 30, seats(LONG, LI),
        listOf(
            closed(LONG to scan(43, "1", "2", "3", "4", "5", "6", "7", bonusTarget = LI), LI to typed(-4, "minus4")),
            closed(LONG to typed(80), LI to Res("BUST", -6, "BUST_TAP", Cards(listOf("minus6"), emptySet()))),
        ),
        target = 100, kind = "VENGEANCE", brutal = true, onTie = "ONE_MORE_ROUND", hostProfileId = "profile-host",
    ),
)

/** Old settings rows: kept ones, ones today's app ignores, and the multiplayer device id. */
internal val oldSettings = mapOf(
    "view_mode" to "LIST",
    "entry_mode" to "TYPE",
    "after_scan" to "NEXT",
    "scan_direction" to "COUNTER_CLOCKWISE",
    "multiplayer_device_id" to "0b1c2d3e-device",
    "save_scans_for_training" to "true",
)

/** `share_sessions.stateJson` of the running game's host session, in the form v0.2.0 wrote it. */
internal const val HOST_STATE_V020 =
    "{\"seq\":12,\"roster\":[{\"deviceId\":\"host\",\"me\":1,\"scans\":[1,2]}," +
        "{\"deviceId\":\"guest-1\",\"helperName\":\"Oma 👵\",\"scans\":[3],\"connected\":false}]," +
        "\"authors\":[{\"round\":2,\"playerId\":3,\"deviceId\":\"guest-1\"}]," +
        "\"outcomes\":[{\"type\":\"intent_ack\",\"intentId\":\"guest-1:n:1\",\"seq\":12}," +
        "{\"type\":\"intent_rejected\",\"intentId\":\"guest-1:n:2\",\"reason\":\"STALE\",\"author\":\"host\"}]," +
        "\"touched\":[{\"round\":2,\"playerId\":3,\"seq\":12}],\"floorSeq\":3}"

/** A guest's session in the form v0.2.0 wrote it: one score the host hasn't confirmed yet. */
internal const val GUEST_CLIENT_V020 =
    "{\"nextIntent\":4,\"pending\":[{\"intentId\":\"guest-1:n:3\",\"baseSeq\":9,\"action\":" +
        "{\"type\":\"score_cards\",\"playerId\":90,\"round\":2,\"cards\":[{\"label\":\"12\",\"ignored\":false}]}}]," +
        "\"lastSeq\":9,\"nonce\":\"n\"}"

/** The joined game's `share_sessions.stateJson` around it. */
internal const val GUEST_STATE_V020 = "{\"client\":$GUEST_CLIENT_V020,\"hostToLocal\":{\"90\":7,\"91\":8},\"uid\":\"abc:17\"}"

/** Old palette index (DB 1–3) of player [id]. */
internal fun colorIndex(id: Long): Int = ((id - 1) % 10).toInt()

/** The old palette's colors as the avatar color ids that replaced them in DB 4. */
internal val OLD_COLORS = listOf("amber", "violet", "lime", "sand", "sky", "mint", "khaki", "salmon", "steel", "chartreuse")

// Written out (not read from AvatarCatalog): these ids are stored on phones since DB 4.
private val FACES = listOf("happy", "cool", "wink", "wow", "grin", "sleepy", "cheeky", "focus", "hearts", "grumpy", "silly", "dizzy")
private val PATTERNS = listOf("plain", "stripes", "dots", "zigzag", "grid", "waves")
private val COLORS = OLD_COLORS + listOf("chalk", "peach", "rose", "leaf", "olive")

/** Face, pattern, color of player [id] (DB 4+); the last player's ids are in no catalog (as after a removed option). */
internal fun avatarOf(id: Long): Triple<String, String, String> =
    if (id == PLAYER_COUNT) {
        Triple("retired", "retired", "retired")
    } else {
        Triple(FACES[(id % FACES.size).toInt()], PATTERNS[(id % PATTERNS.size).toInt()], COLORS[(id % COLORS.size).toInt()])
    }

internal fun nameOf(id: Long): String = when (id) {
    ANNA -> "Anna"
    BEN -> "Ben"
    ZOE -> ZOE_NAME
    LONG -> LONG_NAME
    LI -> LI_NAME
    GONE -> "Gone"
    HIDDEN -> "Hidden"
    else -> "Player " + id.toString().padStart(2, '0')
}

/** The stored label of a card written here as "5": Flip 7 labels have two digits ("05"), Skyjo's don't. */
private fun Game.stored(label: String): String = if (kind != "SKYJO" && label.length == 1) "0$label" else label

/** Fills [db] (made by [schema]) with the fixture as that version stored it. */
internal fun fillFixture(schema: Schema, db: SQLiteDatabase) {
    val v = schema.version
    fun insert(table: String, vararg columns: Pair<String, Any?>) {
        val known = schema.tables[table] ?: return
        val values = ContentValues()
        for ((name, value) in columns) if (name in known) values.putAny(name, value)
        db.insertOrThrow(table, null, values)
    }
    for (id in 1L..PLAYER_COUNT) {
        val (face, pattern, color) = avatarOf(id)
        insert(
            "players", "id" to id, "name" to nameOf(id), "colorIndex" to colorIndex(id), "avatarFace" to face, "avatarPattern" to pattern,
            "avatarColor" to color, "createdAt" to T0 - DAY + id, "archived" to (id == GONE), "joinedOnly" to (id == HIDDEN),
        )
    }
    var resultId = 100L
    for (g in games.filter { it.since <= v }) {
        insert(
            "games", "id" to g.id, "startedAt" to g.startedAt, "finishedAt" to (g.startedAt + g.minutes * 60_000L).takeIf { g.finished },
            "abandoned" to g.abandoned, "endedEarly" to g.endedEarly, "target" to g.target, "viewMode" to g.viewMode,
            "joinedFrom" to g.joinedFrom, "gameUid" to g.gameUid, "kind" to g.kind, "enderPenalty" to g.enderPenalty,
            "brutalNegative" to g.brutal, "brutalBustMinus" to g.brutal, "brutalStealBonus" to g.brutal, "onTie" to g.onTie,
            "hostProfileId" to g.hostProfileId, "guestProfileId" to null,
        )
        g.seats.forEachIndexed { i, s ->
            insert(
                "game_players", "gameId" to g.id, "playerId" to s.player, "seatIndex" to i, "tableX" to s.x, "tableY" to s.y,
                "joinedRound" to s.joined, "leftRound" to s.left,
            )
        }
        g.rounds.forEachIndexed { i, r ->
            val roundId = g.id * 100 + i
            val closedAt = (g.startedAt + (i + 1) * 60_000L).takeIf { r.closed }
            insert("rounds", "id" to roundId, "gameId" to g.id, "number" to i + 1, "closedAt" to closedAt, "endedBy" to r.endedBy)
            for ((player, res) in r.results) {
                val id = resultId++
                insert(
                    "round_results", "id" to id, "roundId" to roundId, "playerId" to player, "status" to res.status, "points" to res.points,
                    "source" to res.source, "updatedAt" to g.startedAt + i * 60_000L + player, "bonusTarget" to res.bonusTarget,
                )
                res.cards?.labels?.forEachIndexed { pos, label ->
                    insert(
                        "result_cards", "resultId" to id, "position" to pos, "label" to g.stored(label), "ignored" to (label in res.cards.ignored),
                        "slot" to pos.takeIf { g.kind == "SKYJO" },
                    )
                }
            }
        }
        g.adjustments.forEachIndexed { i, a ->
            insert(
                "score_adjustments", "id" to g.id * 100 + i, "gameId" to g.id, "playerId" to a.player, "delta" to a.delta, "note" to a.note,
                "createdAt" to g.startedAt + i, "roundNumber" to a.round,
            )
        }
    }
    for ((key, value) in oldSettings) insert("settings", "key" to key, "value" to value)
    insert(
        "share_sessions", "gameId" to G_RUNNING, "role" to "HOST", "sessionId" to "abcdefgh", "token" to "tok1",
        "stateJson" to HOST_STATE_V020, "updatedAt" to T0 + 9 * DAY,
    )
    insert(
        "share_sessions", "gameId" to G_JOINED, "role" to "GUEST", "sessionId" to "abc", "token" to "tok2",
        "stateJson" to GUEST_STATE_V020, "updatedAt" to T0 + 8 * DAY,
    )
    insert("player_aliases", "profileId" to "profile-guest", "playerId" to BEN, "createdAt" to T0)
}

private fun ContentValues.putAny(name: String, value: Any?) = when (value) {
    null -> putNull(name)
    is Boolean -> put(name, if (value) 1 else 0)
    is Int -> put(name, value)
    is Long -> put(name, value)
    is Float -> put(name, value)
    else -> put(name, value as String)
}
