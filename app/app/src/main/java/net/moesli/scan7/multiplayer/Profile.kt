package net.moesli.scan7.multiplayer

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.MAX_NAME_LENGTH
import net.moesli.scan7.game.Player

/**
 * "My profile" (docs/dev/MULTI_DEVICE.md §4.4): who uses this phone, with a stable random [id] (a UUID
 * made once per install, like the device id). Stored locally; it leaves the phone only in the `hello`
 * (guest) and `welcome` (host) of a join, as is, so the host can recognise the person ([JoinMatch]) and remember them ([HostDirectory]).
 */
@Serializable
data class PlayerProfile(val id: String, val name: String, val avatar: Avatar) {
    /** Name as typed (trimmed, capped like a player name), avatar from the catalog. */
    fun cleaned(): PlayerProfile = copy(name = name.trim().take(MAX_NAME_LENGTH).trim(), avatar = avatar.normalized())

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        /** `null` for a missing or unreadable stored value. */
        fun fromJson(text: String?): PlayerProfile? =
            text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() }?.takeIf { it.id.isNotBlank() && it.name.isNotBlank() }
    }
}

/**
 * What the host knows about people across games (the app: the `player_aliases` table + the Players
 * list). Plain Kotlin so [HostSession] stays testable; [InMemoryDirectory] is the default.
 */
interface HostDirectory {
    /** Players of this phone's list that are [profileId] (stored after an earlier claim), newest first. */
    fun aliases(profileId: String): Set<Long>

    /** Remembers that [profileId] is [playerId] (claimed "I am …" or added by "Add me to the game"); it becomes the newest. */
    fun addAlias(profileId: String, playerId: Long)

    /** Forgets that [profileId] is [playerId] (the guest corrected a wrong match). */
    fun removeAlias(profileId: String, playerId: Long)

    /**
     * The stored player a guest's "Add me to the game" seats: one already aliased to [profile], else a
     * stored player with the same name, else a new one with the profile's name and avatar.
     * Throws (nothing stored) if the player can't be stored.
     */
    fun playerFor(profile: PlayerProfile, exclude: Set<Long>): Player
}

/** [HostDirectory] in memory (tests, the debug demo without a database). New ids count on from [firstNewId]. */
class InMemoryDirectory(players: Collection<Player> = emptyList(), private var firstNewId: Long = 10_000) : HostDirectory {
    private val stored = players.associateBy { it.id }.toMutableMap()
    private val aliases = mutableMapOf<String, MutableList<Long>>()

    override fun aliases(profileId: String): Set<Long> = aliases[profileId].orEmpty().toCollection(LinkedHashSet())

    override fun addAlias(profileId: String, playerId: Long) {
        aliases.getOrPut(profileId) { mutableListOf() }.apply { remove(playerId); add(0, playerId) }
    }

    override fun removeAlias(profileId: String, playerId: Long) {
        aliases[profileId]?.remove(playerId)
    }

    override fun playerFor(profile: PlayerProfile, exclude: Set<Long>): Player {
        aliases(profile.id).firstNotNullOfOrNull { id -> stored[id]?.takeIf { id !in exclude } }?.let { return it }
        stored.values.firstOrNull { it.id !in exclude && JoinMatch.sameName(it.name, profile.name) }?.let { return it }
        val p = Player(firstNewId++, profile.name, profile.avatar)
        stored[p.id] = p
        return p
    }

    /** Players this directory created or knows. */
    val players: Collection<Player> get() = stored.values
}

/**
 * Who a joining guest is, from its [PlayerProfile] (decided 2026-10-25): a seated player aliased to
 * the profile (the newest alias if several are seated), else a seated player with the same name (trimmed, ignoring case), else nobody (the
 * guest then chooses "Add me to the game" or "I'm one of these"). A player who already is another
 * phone (or the host) is never matched: that phone keeps them and the guest is asked as usual.
 */
object JoinMatch {
    sealed interface Result {
        val playerId: Long?

        /** Seated [playerId] is aliased to the profile. */
        data class Alias(override val playerId: Long) : Result

        /** Seated [playerId] has the profile's name (stored as an alias from now on). */
        data class SameName(override val playerId: Long) : Result

        data object None : Result {
            override val playerId: Long? = null
        }
    }

    fun match(profile: PlayerProfile, seated: Collection<Player>, aliases: Set<Long>, takenAsMe: Set<Long>): Result {
        val free = seated.filter { it.id !in takenAsMe }
        aliases.firstNotNullOfOrNull { id -> free.firstOrNull { it.id == id } }?.let { return Result.Alias(it.id) }
        val named = free.filter { sameName(it.name, profile.name) }
        return if (named.size == 1) Result.SameName(named.single().id) else Result.None
    }

    fun sameName(a: String, b: String) = a.trim().lowercase() == b.trim().lowercase() && a.isNotBlank()
}

private val json = Json { ignoreUnknownKeys = true }
