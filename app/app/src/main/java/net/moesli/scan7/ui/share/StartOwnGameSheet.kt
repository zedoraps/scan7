package net.moesli.scan7.ui.share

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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import net.moesli.scan7.R
import net.moesli.scan7.game.Player
import net.moesli.scan7.ui.components.BottomSheetPanel
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.Scan7BottomSheet
import net.moesli.scan7.ui.players.SetupPlayerRow
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/**
 * A guest's Game over after the host is gone → "New game with these players" / "Take over as host"
 * (docs/dev/MULTI_DEVICE.md §2): the joined game's players, all ticked (untick who isn't playing).
 * The sheet says that players not in this phone's list yet are saved to it: **Next** is that consent
 * ([onNext] gets the ticked local ids in seating order). [takeOver] adds that the game is then shared
 * and the other phones scan its code (they don't move over by themselves).
 */
@Composable
fun StartOwnGameSheet(players: List<Player>, takeOver: Boolean, onNext: (List<Long>) -> Unit, onDismiss: () -> Unit) {
    // Unticked ids: everyone starts ticked.
    var skipped by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    Scan7BottomSheet(onDismiss = onDismiss) { sheet ->
        StartOwnGameContent(
            players = players,
            skipped = skipped.toSet(),
            takeOver = takeOver,
            onToggle = { id -> skipped = if (id in skipped) skipped - id else skipped + id },
            onNext = {
                val ids = players.map { it.id }.filter { it !in skipped }
                sheet.hideThen({ onNext(ids) })
            },
        )
    }
}

@Composable
private fun StartOwnGameContent(players: List<Player>, skipped: Set<Long>, takeOver: Boolean, onToggle: (Long) -> Unit, onNext: () -> Unit) {
    val colors = Scan7Theme.colors
    Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.m), modifier = Modifier.padding(vertical = Scan7Spacing.s)) {
        Text(
            stringResource(if (takeOver) R.string.start_own_title_take_over else R.string.start_own_title),
            color = colors.text,
            style = Scan7Type.headline16,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.start_own_hint), color = colors.textMuted, style = Scan7Type.text13)
        if (takeOver) Text(stringResource(R.string.start_own_take_over_hint), color = colors.textMuted, style = Scan7Type.text13)
        // The list scrolls (10 players at font scale 2.0); Next stays below it.
        Column(
            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            players.forEach { p ->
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
        PrimaryButton(stringResource(R.string.action_next), onNext, Modifier.fillMaxWidth(), enabled = players.any { it.id !in skipped })
    }
}

@Preview(widthDp = 390)
@Composable
private fun StartOwnGamePreview() {
    Scan7Theme {
        BottomSheetPanel {
            StartOwnGameContent(listOf("Anna", "Ben", "Cleo").mapIndexed { i, n -> Player(i.toLong(), n) }, skipped = setOf(1L), takeOver = true, onToggle = {}, onNext = {})
        }
    }
}
