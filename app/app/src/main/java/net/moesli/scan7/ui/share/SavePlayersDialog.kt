package net.moesli.scan7.ui.share

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.moesli.scan7.R
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.GameSnapshot
import net.moesli.scan7.data.outlivingUi
import net.moesli.scan7.game.Player
import net.moesli.scan7.multiplayer.PlayerImport
import net.moesli.scan7.ui.components.BottomSheetPanel
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.Scan7BottomSheet
import net.moesli.scan7.ui.components.Scan7InfoDialog
import net.moesli.scan7.ui.players.SetupPlayerRow
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/**
 * A joined game → "Save players to my list" (U17, docs/dev/MULTI_DEVICE.md §2): a sheet with the
 * players this phone doesn't have yet (matched by name), all ticked; untick to skip, **Save** makes
 * the ticked ones normal stored players. None new: "All players are already in your list" · OK.
 */
@Composable
fun SavePlayersDialog(snap: GameSnapshot, onDone: () -> Unit) {
    val context = LocalContext.current
    val repository = AppGraph.repository(context)
    val savedText = stringResource(R.string.save_players_done)
    // null until loaded: an empty list first offered every player, then flipped to "none".
    val mine by repository.players.collectAsStateWithLifecycle(initialValue = null)
    val loaded = mine ?: return
    // Fixed once shown: saving updates the list, and the sheet must not change while it slides down.
    val candidates = remember(snap) { PlayerImport.candidates(snap.everyone, loaded) }
    val scope = rememberCoroutineScope()
    if (candidates.isEmpty()) {
        Scan7InfoDialog(title = stringResource(R.string.save_players_none), onDismiss = onDone)
    } else {
        SavePlayersSheet(
            candidates = candidates,
            onSave = { ids ->
                scope.launch {
                    runCatching { outlivingUi { repository.keepJoinedPlayers(ids) } }
                        .onSuccess { Toast.makeText(context, savedText, Toast.LENGTH_SHORT).show() }
                }
            },
            onDismiss = onDone,
        )
    }
}

/** The sheet of [SavePlayersDialog]: player rows (avatar, name, checkbox), all ticked, and Save. */
@Composable
private fun SavePlayersSheet(candidates: List<Player>, onSave: (List<Long>) -> Unit, onDismiss: () -> Unit) {
    // Unticked ids (not ticked ones): every player starts ticked.
    var skipped by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    Scan7BottomSheet(onDismiss = onDismiss) { sheet ->
        SavePlayersContent(
            candidates = candidates,
            skipped = skipped.toSet(),
            onToggle = { id -> skipped = if (id in skipped) skipped - id else skipped + id },
            onSave = {
                val ids = candidates.map { it.id }.filter { it !in skipped }
                sheet.hideThen({ onSave(ids) })
            },
        )
    }
}

@Composable
private fun SavePlayersContent(candidates: List<Player>, skipped: Set<Long>, onToggle: (Long) -> Unit, onSave: () -> Unit) {
    val colors = Scan7Theme.colors
    Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.m), modifier = Modifier.padding(vertical = Scan7Spacing.s)) {
        Text(stringResource(R.string.save_players_title), color = colors.text, style = Scan7Type.headline16, modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.save_players_hint), color = colors.textMuted, style = Scan7Type.text13)
        // The list scrolls (10 players at font scale 2.0); Save stays below it.
        Column(
            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            candidates.forEach { p ->
                val checked = p.id !in skipped
                SetupPlayerRow(
                    player = p,
                    active = checked,
                    onClick = { onToggle(p.id) },
                    checked = checked,
                    leading = {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = null,
                            colors = CheckboxDefaults.colors(checkedColor = colors.accent, checkmarkColor = colors.onAccent, uncheckedColor = colors.textMuted),
                        )
                    },
                )
            }
        }
        PrimaryButton(stringResource(R.string.action_save), onSave, Modifier.fillMaxWidth(), enabled = candidates.any { it.id !in skipped })
    }
}

/** [SavePlayersDialog] for the joined game [gameId] (Home's long-press menu): waits for the game to load. */
@Composable
fun SavePlayersDialogFor(gameId: Long, onDone: () -> Unit) {
    val repository = AppGraph.repository(LocalContext.current)
    val snap by remember(gameId) { repository.observeGame(gameId) }.collectAsStateWithLifecycle(initialValue = null)
    snap?.let { SavePlayersDialog(it, onDone) }
}

@Preview(widthDp = 390)
@Composable
private fun SavePlayersPreview() {
    Scan7Theme {
        BottomSheetPanel {
            SavePlayersContent(listOf("Anna", "Ben", "Cleo").mapIndexed { i, n -> Player(i.toLong(), n) }, skipped = setOf(1L), onToggle = {}, onSave = {})
        }
    }
}
