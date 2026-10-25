package net.moesli.scan7.ui.share

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.moesli.scan7.R
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.outlivingUi
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.Player
import net.moesli.scan7.multiplayer.PlayerProfile
import net.moesli.scan7.ui.players.AvatarEditorDialog
import net.moesli.scan7.ui.players.AvatarEditorState
import net.moesli.scan7.ui.players.rememberAvatarEditorState
import net.moesli.scan7.ui.players.suggestedAvatar

/**
 * "My profile" (Home ⋮ → My profile, and once on the first Join): name + avatar of the person on this
 * phone, saved with [net.moesli.scan7.data.GameRepository.saveMyProfile] (the random profile id is made
 * on the first save). Starts from [profile], else from [suggestion] (the player this phone last said
 * it is). [onSaved] runs after the editor closed.
 */
@Composable
fun MyProfileSheet(
    profile: PlayerProfile?,
    onDismiss: () -> Unit,
    onSaved: (PlayerProfile) -> Unit = {},
    suggestion: Player? = null,
) {
    val repository = AppGraph.repository(LocalContext.current)
    val stored by repository.players.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val editorState = rememberAvatarEditorState()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val saveError = stringResource(R.string.error_save)
    val start = profile?.let { Player(PROFILE_EDITOR_ID, it.name, it.avatar) } ?: suggestion?.copy(id = PROFILE_EDITOR_ID)
    ProfileEditor(
        start = start,
        players = stored,
        busy = busy,
        error = error,
        state = editorState,
        onDismiss = onDismiss,
        onSave = { name, avatar ->
            busy = true
            scope.launch {
                runCatching { outlivingUi { repository.saveMyProfile(name, avatar) } }
                    .onSuccess { saved -> editorState.hideThen { onSaved(saved) } }
                    .onFailure {
                        error = saveError
                        busy = false
                    }
            }
        },
    )
}

/** The profile in the shared "avatar first" editor (ui/players), titled "My profile". */
@Composable
private fun ProfileEditor(
    start: Player?,
    players: List<Player>,
    busy: Boolean,
    error: String?,
    state: AvatarEditorState,
    onDismiss: () -> Unit,
    onSave: (String, Avatar) -> Unit,
) {
    val avatar = remember(start) { start?.avatar ?: suggestedAvatar(players) }
    AvatarEditorDialog(
        title = stringResource(R.string.profile_title),
        initialName = start?.name.orEmpty(),
        initialAvatar = avatar,
        onSave = onSave,
        onDismiss = onDismiss,
        state = state,
        error = error,
        busy = busy,
    )
}

/** Id of the profile in the player editor (never a stored player; the editor only uses it as its key). */
private const val PROFILE_EDITOR_ID = -2L
