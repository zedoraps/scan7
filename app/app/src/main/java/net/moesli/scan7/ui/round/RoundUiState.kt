package net.moesli.scan7.ui.round

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import net.moesli.scan7.game.TablePosition
import net.moesli.scan7.ui.components.PlayerStatus
import net.moesli.scan7.ui.components.PlayerUi
import net.moesli.scan7.ui.components.RoundView
import net.moesli.scan7.ui.components.isDone
import net.moesli.scan7.R
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.uiText

/**
 * One seat on the Round screen.
 *
 * - [player]: name, color, game total (incl. points already scored this round, like
 *   `GameState.totals`), this round's [PlayerUi.status] (round points live in
 *   [PlayerStatus.Scored]) and [PlayerUi.isLeader].
 * - [position]: free table-view position, normalized 0–1 within the arrangeable area (0 = card at
 *   the left/top edge of the area, 1 = at the right/bottom edge), same type as `Seat.position`.
 */
@Immutable
data class RoundPlayer(
    val player: PlayerUi,
    val position: TablePosition,
) {
    val id: String get() = player.id
}

/**
 * Everything the Round screen shows. Stateless input of [RoundScreen].
 *
 * @param round 1-based round number.
 * @param target winning total (ring progress, "to 200").
 * @param players all players in **seating order** (= list order = clockwise table order).
 * @param view Table or List; the caller picks the default (table ≤ 6 players, list 7+).
 * @param arranging arrange mode (seat drag, wiggle, actions hidden).
 * @param nextOpenId the player "Scan next" goes to (in seating order); defaults to the
 *   first open player in seating order.
 * @param seating the new game's seating step: seat number badges (1 = first in seating order) on
 *   the cards / rows, and no round info (no "ROUND n", totals, status tags or score rings), so a
 *   card shows only avatar, name and seat number.
 * @param typeEntry entry mode Type: the scan actions open the manual entry (keypad icon on the
 *   in-card button, "Enter next" on the bottom button).
 */
@Immutable
data class RoundUiState(
    val round: Int,
    val target: Int,
    val players: List<RoundPlayer>,
    val view: RoundView = RoundView.Table,
    val arranging: Boolean = false,
    /** `false` on a multiplayer guest: no long-press / drag arrange (only the host arranges seats). */
    val canArrange: Boolean = true,
    val nextOpenId: String? = firstOpenId(players),
    val seating: Boolean = false,
    val typeEntry: Boolean = false,
    /** Multiplayer: the share icon (host) or the guest's limits; `null` = a plain local game. */
    val share: RoundShareUi? = null,
    /** The lowest total wins (Skyjo): the strip says "lowest wins · ends at 100". */
    val lowestWins: Boolean = false,
    /**
     * Multiplayer guest: the table view turned by this many quarter turns clockwise (0–3,
     * `TableTurn.kt`), a local view setting; positions in [players] stay the host's.
     */
    val tableTurns: Int = 0,
    /**
     * One more round because of a tie (`GameState.isTieBreak`): "Tie! One more round · Anna and Ben
     * at 212" (a snackbar when the round starts; the strip says "Tie! One more round"), `null` = a
     * normal round.
     */
    val tieBreak: UiText? = null,
    /** List view order (this phone's preference, `ListSort.kt`); the table view ignores it. */
    val listSort: ListSort = ListSort.SEATS,
) {
    /** The player for "Scan next", or null when nobody is open. */
    val nextOpen: RoundPlayer?
        get() = players.firstOrNull { it.id == nextOpenId && !it.player.status.isDone }

    /** Current leader(s) (highest total). */
    val leaders: List<RoundPlayer> get() = players.filter { it.player.isLeader }

    val allDone: Boolean get() = players.all { it.player.status.isDone }

    val playerCount: Int get() = players.size
}

/**
 * Multiplayer parts of the Round screen (docs/dev/MULTI_DEVICE.md §2).
 *
 * @param guest this phone joined the game: no Close round / Next round (only the host ends a
 *   round), the bottom shows [waiting] instead when none of its players is open.
 * @param phones host: phones connected (share icon in the header; 0 = not shared yet / nobody).
 * @param waiting guest bottom text ("Waiting for Philip to close the round").
 * @param banner connection state over the table ("Connection lost · reconnecting…"), `null` = fine.
 */
@Immutable
data class RoundShareUi(
    val guest: Boolean,
    val phones: Int = 0,
    /** Host: the game is shared right now (else the icon just offers "Share this game"). */
    val sharing: Boolean = false,
    val waiting: UiText? = null,
    val banner: UiText? = null,
    /** The banner is the "not connected" warning: tapping it opens Join (scan the host's code again). */
    val rejoin: Boolean = false,
    /** Guest: the host's name ("" = unknown) for the header icon and the "Joined · Anna" line. */
    val hostName: String = "",
    /** Guest: linked to the host right now (header icon cyan, else warning). */
    val connected: Boolean = false,
    /** Host: a short note ("Anna joined the game"), shown once per [noticeKey]. */
    val notice: UiText? = null,
    val noticeKey: Int = 0,
    /** Host: the radio works (icon cyan); `false` = it stopped until the user acts. */
    val working: Boolean = true,
    /** Host: what opening the game means for its share, once ([ShareNote]). */
    val note: ShareNote? = null,
)

/** "Sharing this game again" / "This game was shared": [action] opens the share sheet; said once per [key] (a minute). */
@Immutable
data class ShareNote(val message: UiText, val action: UiText, val key: Int) {
    companion object {
        /** Opening the game continued its saved session at [at]. */
        fun continued(at: Long) = ShareNote(uiText(R.string.share_continued), uiText(R.string.share_continued_action), keyOf(at))

        /** Its share is too long ago to continue by itself. */
        fun before(at: Long) = ShareNote(uiText(R.string.share_before), uiText(R.string.share_before_action), keyOf(at))

        private fun keyOf(at: Long) = (at / 60_000).toInt()
    }
}

/**
 * Everything the Round screen can ask for. All callbacks default to no-ops so previews and partial
 * wiring stay short. Ids are [PlayerUi.id].
 */
@Stable
interface RoundActions {
    /** In-card Scan → camera for that player. */
    fun onScan(playerId: String) {}

    /** In-card Bust → mark bust immediately (the screen shows the Undo toast). */
    fun onBust(playerId: String) {}

    /** Undo in the "Anna marked bust" toast → back to open. */
    fun onUndoBust(playerId: String) {}

    /** Tap on a card body: open player → player sheet, done player → its result. */
    fun onCardClick(playerId: String) {}

    /** View toggle pill. */
    fun onToggleView(view: RoundView) {}

    /** Arrange button or long-press on a card. Must be idempotent (both may fire). */
    fun onEnterArrange() {}

    /** "Done" in the arrange header. */
    fun onDone() {}

    /** Multiplayer guest: the "not connected" banner → Join a game. */
    fun onRejoin() {}

    /** Multiplayer guest: the header's joined icon (who you are / scan, or Join again when offline). */
    fun onJoinedInfo() {}

    /**
     * A card was dropped in the table view at [position] (already clamped to 0–1). The caller
     * stores it and re-derives the seating order clockwise from the positions.
     */
    fun onMoveCard(playerId: String, position: TablePosition) {}

    /**
     * List view arrange: the row at seat [from] was dropped on seat [to]; the two players **swap**
     * seats (prototype behaviour). Also used by the TalkBack "Move up/down" actions (to = from ± 1).
     */
    fun onMoveRow(from: Int, to: Int) {}

    /** Primary "Scan next · <name>" button. */
    fun onScanNext() {}

    /**
     * "Close round" while players are open (they become bust; the caller confirms first); closing
     * also starts the next round like [onNextRound].
     */
    fun onCloseRound() {}

    /**
     * "Next round" when everyone is done: closes the round and starts the next one in one step
     * (no toast), or leads to Game over when someone reached the target.
     */
    fun onNextRound() {}

    /** Double-tap on a compact card (or its TalkBack "Scan <name>" action) → camera, like [onScan]. */
    fun onQuickScan(playerId: String) = onScan(playerId)

    /** Logo in the header → Home (the game stays resumable). */
    fun onHome() {}

    /** Header menu button. */
    fun onMenu() {}

    /** Multiplayer (host): header share icon → share sheet. */
    fun onShare() {}


    /** Multiplayer guest: the table's turn button (one more quarter turn clockwise). */
    fun onTurnTable() {}

    /** List view header: Seats | Points (an app preference of this phone). */
    fun onListSort(sort: ListSort) {}

    /** Tap on the auto-next countdown ring: stop it, the round stays as it is ("Next round" still works). */
    fun onCancelAutoNext() {}
}

/** No-op actions (previews). */
object NoRoundActions : RoundActions
