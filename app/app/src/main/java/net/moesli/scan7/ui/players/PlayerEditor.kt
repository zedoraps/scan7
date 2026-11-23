package net.moesli.scan7.ui.players

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import kotlinx.coroutines.launch
import net.moesli.scan7.R
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.outlivingUi
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.Player
import net.moesli.scan7.ui.components.Confirmations
import net.moesli.scan7.ui.components.Scan7ConfirmDialog
import net.moesli.scan7.ui.components.sampleAvatar
import net.moesli.scan7.ui.theme.Scan7Theme

/** What the editor opens on: a new player or an existing one. */
sealed interface EditorTarget {
    data object New : EditorTarget

    data class Edit(val player: Player) : EditorTarget

    /** Saveable form (for `rememberSaveable`): [NEW_KEY] or the player id. */
    val key: Long get() = when (this) {
        New -> NEW_KEY
        is Edit -> player.id
    }

    companion object {
        const val NEW_KEY = -1L

        /** The target behind a saved [key], with the live [players]; null if that player is gone. */
        fun fromKey(key: Long?, players: List<Player>): EditorTarget? = when (key) {
            null -> null
            NEW_KEY -> New
            else -> players.firstOrNull { it.id == key }?.let(::Edit)
        }
    }
}

/**
 * Player editor (2a): the [AvatarEditorDialog] for a new or an existing player ("avatar first, no
 * keyboard": the name field is never focused on open). Colors of [dotPlayers] get a dot (duplicates
 * are allowed); a new player starts with a color none of [players] uses. Delete asks in a
 * [Scan7ConfirmDialog]; on confirm the host deletes, then fades the editor out.
 *
 * [onSave] gets the trimmed name and the avatar; the caller closes with `state.hideThen(…)`.
 */
@Composable
fun PlayerEditorSheet(
    target: EditorTarget,
    players: List<Player>,
    onSave: (name: String, avatar: Avatar) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dotPlayers: List<Player> = emptyList(),
    onDelete: (() -> Unit)? = null,
    error: String? = null,
    busy: Boolean = false,
    state: AvatarEditorState = rememberAvatarEditorState(),
    initialName: String = "",
) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val editing = (target as? EditorTarget.Edit)?.player
    val initialAvatar = rememberSaveable(target.key, stateSaver = AvatarSaver) { mutableStateOf(editing?.avatar ?: suggestedAvatar(players)) }.value
    val usedBy = remember(dotPlayers, editing) { colorOwners(dotPlayers, editing?.id).mapValues { (_, ps) -> ps.map { it.name } } }
    val taken = remember(players, dotPlayers, editing) { (players + dotPlayers).filter { it.id != editing?.id }.map { it.avatar.color } }
    AvatarEditorDialog(
        title = stringResource(if (editing == null) R.string.editor_new_title else R.string.editor_edit_title),
        initialName = editing?.name ?: initialName,
        initialAvatar = initialAvatar,
        onSave = onSave,
        onDismiss = onDismiss,
        modifier = modifier,
        state = state,
        usedBy = usedBy,
        takenColors = taken,
        error = error,
        busy = busy,
        onDelete = onDelete?.let { { confirmDelete = true } },
    )
    if (confirmDelete && onDelete != null && editing != null) {
        Scan7ConfirmDialog(
            Confirmations.deletePlayer(editing.name),
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onCancel = { confirmDelete = false },
        )
    }
}

/**
 * [PlayerEditorSheet] wired to the [repository]: adds or updates the player, deletes (the
 * repository archives players that played) and reports errors. A new player gets a
 * color none of [players] uses; [dotPlayers] (the current game or the game being set up) mark their
 * colors with a dot. [onSaved] gets the id of the saved player; [onClose] closes the editor.
 * [initialName]: a new player's name to start with (a picker's search that found nobody).
 */
@Composable
fun PlayerEditorHost(
    target: EditorTarget,
    players: List<Player>,
    repository: GameRepository,
    onClose: () -> Unit,
    onSaved: (Long) -> Unit = {},
    dotPlayers: List<Player> = emptyList(),
    initialName: String = "",
) {
    val scope = rememberCoroutineScope()
    // Save / Delete close the editor with its fade-out once the repository call succeeded.
    val state = rememberAvatarEditorState()
    var error by remember(target) { mutableStateOf<String?>(null) }
    val saveError = stringResource(R.string.error_save)
    val deleteError = stringResource(R.string.error_delete)
    var busy by remember(target) { mutableStateOf(false) }
    val editing = (target as? EditorTarget.Edit)?.player
    PlayerEditorSheet(
        target = target,
        players = players,
        dotPlayers = dotPlayers,
        error = error,
        busy = busy,
        state = state,
        initialName = initialName,
        onDismiss = onClose,
        onSave = { name, avatar ->
            busy = true
            scope.launch {
                runCatching {
                    // The write finishes even if the editor / screen is gone meanwhile.
                    outlivingUi {
                        if (editing == null) {
                            repository.addPlayer(name, avatar)
                        } else {
                            repository.updatePlayer(editing.id, name, avatar)
                            editing.id
                        }
                    }
                }.onSuccess { id ->
                    // Stays busy while the editor fades out (no second save).
                    state.hideThen { onSaved(id) }
                }.onFailure {
                    error = saveError
                    busy = false
                }
            }
        },
        onDelete = editing?.let { p ->
            {
                busy = true
                scope.launch {
                    runCatching { outlivingUi { repository.deletePlayer(p.id) } }
                        .onSuccess { state.hideThen() }
                        .onFailure {
                            error = deleteError
                            busy = false
                        }
                }
            }
        },
    )
}

/**
 * "Change avatar" on a joined game: the avatar editor with the name locked (guests never rename)
 * and without Delete. [onSave] gets the new avatar after the editor closed; the host stores it and
 * its snapshot updates the game. Colors of [dotPlayers] (the game's other players) get a dot.
 */
@Composable
fun AvatarChangeSheet(
    player: Player,
    dotPlayers: List<Player>,
    onSave: (Avatar) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberAvatarEditorState()
    val others = remember(dotPlayers, player.id) { dotPlayers.filter { it.id != player.id } }
    AvatarEditorDialog(
        title = stringResource(R.string.sheet_change_avatar),
        initialName = player.name,
        initialAvatar = player.avatar,
        onSave = { _, a -> state.hideThen { onSave(a) } },
        onDismiss = onDismiss,
        modifier = modifier,
        state = state,
        nameMode = NameMode.LOCKED,
        usedBy = remember(others) { colorOwners(others, null).mapValues { (_, ps) -> ps.map { it.name } } },
        takenColors = remember(others) { others.map { it.avatar.color } },
        saveNeedsChange = true,
    )
}

internal val SampleStoredPlayers: List<Player> = listOf(
    Player(1, "Philip", sampleAvatar("Philip")),
    Player(2, "Anna", sampleAvatar("Anna")),
    Player(3, "Ben", sampleAvatar("Ben")),
    Player(4, "Mia", sampleAvatar("Mia")),
    Player(5, "Lena", sampleAvatar("Lena")),
    Player(6, "David", sampleAvatar("Anna").copy(face = "grumpy")),
)

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun AvatarChangePreview() {
    Scan7Theme {
        AvatarEditorContent(
            title = "Change avatar",
            initialName = SampleStoredPlayers[1].name,
            initialAvatar = SampleStoredPlayers[1].avatar,
            onSave = { _, _ -> },
            onBack = {},
            nameMode = NameMode.LOCKED,
            saveNeedsChange = true,
        )
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun PlayerEditorNewPreview() {
    Scan7Theme {
        AvatarEditorContent(title = "New player", initialName = "", initialAvatar = SampleStoredPlayers[2].avatar, onSave = { _, _ -> }, onBack = {})
    }
}
