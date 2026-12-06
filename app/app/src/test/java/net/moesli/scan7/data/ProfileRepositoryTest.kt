package net.moesli.scan7.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.moesli.scan7.game.AvatarCatalog
import net.moesli.scan7.multiplayer.DeviceInfo
import net.moesli.scan7.multiplayer.HOST_DEVICE
import net.moesli.scan7.multiplayer.HostSessionState
import net.moesli.scan7.multiplayer.PlayerProfile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "My profile" and the host's aliases on a real Room database (DB v10). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ProfileRepositoryTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), Scan7Database::class.java)
        .allowMainThreadQueries()
        .build()
    private val repo = GameRepository(db)
    private val avatar = AvatarCatalog.examples[1].second

    @After
    fun close() = db.close()

    @Test
    fun profile_isStored_andKeepsItsIdWhenEdited() = runBlocking {
        assertNull(repo.myProfile())
        val first = repo.saveMyProfile("  Philip ", avatar)
        assertEquals("Philip", first.name)
        assertTrue(first.id.length >= 32)
        val edited = repo.saveMyProfile("Phil", AvatarCatalog.examples[2].second)
        assertEquals(first.id, edited.id)
        assertEquals(edited, repo.myProfile())
        assertEquals(edited, repo.myProfile.first())
        // A new repository on the same database (app restart) reads the same profile.
        assertEquals(edited, GameRepository(db).myProfile())
    }

    @Test
    fun aliases_newestFirst_andRemovable() = runBlocking {
        val anna = repo.addPlayer("Anna")
        val ben = repo.addPlayer("Ben")
        repo.addAlias("p1", ben)
        repo.addAlias("p1", anna)
        assertEquals(listOf(anna, ben), repo.aliases("p1").toList())
        // Confirming Ben again makes him the newest.
        repo.addAlias("p1", ben)
        assertEquals(listOf(ben, anna), repo.aliases("p1").toList())
        assertEquals(ben, repo.playerForProfile(PlayerProfile("p1", "x", avatar), exclude = emptySet()).id)
        repo.removeAlias("p1", ben)
        assertEquals(setOf(anna), repo.aliases("p1"))
    }

    @Test
    fun playerForProfile_alias_thenName_thenNew() = runBlocking {
        val anna = repo.addPlayer("Anna")
        val ben = repo.addPlayer("Ben")
        val p = PlayerProfile("p1", "anna", avatar)
        // Same name in the Players list.
        assertEquals(anna, repo.playerForProfile(p, exclude = emptySet()).id)
        // An alias wins over the name.
        repo.addAlias("p1", ben)
        repo.addAlias("p1", ben) // twice is fine
        assertEquals(setOf(ben), repo.aliases("p1"))
        assertEquals(ben, repo.playerForProfile(p, exclude = emptySet()).id)
        // Seated ones are skipped; nobody left: a new stored player with the profile's avatar.
        val dora = repo.playerForProfile(PlayerProfile("p2", "Dora", avatar), exclude = setOf(anna, ben))
        assertNotEquals(anna, dora.id)
        assertEquals(avatar.normalized(), dora.avatar)
        assertTrue(repo.players.first().any { it.id == dora.id })
        // Deleted players (and their aliases) go.
        repo.deletePlayer(ben)
        assertEquals(emptySet<Long>(), repo.aliases("p1"))
    }

    @Test
    fun suggestedProfile_isThePlayerThisPhoneSaidItWasWhenSharing() = runBlocking {
        assertNull(repo.suggestedProfile())
        val anna = repo.addPlayer("Anna")
        val game = repo.startGame(listOf(anna, repo.addPlayer("Ben")))
        val state = HostSessionState(seq = 1, roster = listOf(DeviceInfo(HOST_DEVICE, me = anna)))
        repo.saveShareSession(ShareSessionEntity(game, "HOST", "s", "t", state.toJson(), 1))
        assertEquals("Anna", repo.suggestedProfile()?.name)
    }

    @Test
    fun profile_isTheSamePersonAsAPlayer() = runBlocking {
        // A player with the profile's name is linked and takes the profile's avatar.
        val oe = repo.addPlayer("Ö", AvatarCatalog.examples[3].second)
        val saved = repo.saveMyProfile("ö", avatar)
        assertEquals(oe, repo.myPlayerId(saved))
        assertEquals(avatar, repo.players.first().single { it.id == oe }.avatar)
        assertEquals("ö", repo.players.first().single { it.id == oe }.name)
        // Editing that player changes the profile; editing someone else doesn't.
        val other = repo.addPlayer("Desi")
        repo.updatePlayer(oe, "Öz", AvatarCatalog.examples[2].second)
        repo.updatePlayer(other, "Desi", AvatarCatalog.examples[4].second)
        assertEquals("Öz", repo.myProfile()!!.name)
        assertEquals(AvatarCatalog.examples[2].second.normalized(), repo.myProfile()!!.avatar)
        // A renamed profile stays linked to the same player (no new one).
        repo.saveMyProfile("Oz", avatar)
        assertEquals(2, repo.players.first().size)
        assertEquals("Oz", repo.players.first().single { it.id == oe }.name)
    }

    @Test
    fun profile_withoutAMatchingPlayer_addsOne() = runBlocking {
        val saved = repo.saveMyProfile("Philip", avatar)
        val id = repo.myPlayerId(saved)!!
        assertEquals(listOf("Philip"), repo.players.first().map { it.name })
        assertEquals(id, repo.players.first().single().id)
    }
}
