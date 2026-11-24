package net.moesli.scan7.ui.e2e

import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.test.espresso.Espresso
import kotlinx.coroutines.flow.first
import net.moesli.scan7.R
import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.game.EnderPenalty
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.GameState
import net.moesli.scan7.game.TieRule
import net.moesli.scan7.scoring.Card
import net.moesli.scan7.scoring.CardKind
import net.moesli.scan7.ui.flow.FlowTest
import net.moesli.scan7.ui.flow.TIMEOUT_MS
import net.moesli.scan7.ui.flow.syntheticCapture
import net.moesli.scan7.ui.nav.AppNavHost
import net.moesli.scan7.ui.nav.DebugLaunch
import net.moesli.scan7.ui.nav.EntryMode
import net.moesli.scan7.ui.round.AUTO_NEXT_SETTING_KEY
import net.moesli.scan7.ui.round.autoNextSettingValue
import net.moesli.scan7.ui.theme.Scan7Theme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/** The games, as the New game step names them. */
enum class Game(val kind: GameKind) { FLIP7(GameKind.FLIP7), VENGEANCE(GameKind.VENGEANCE), SKYJO(GameKind.SKYJO) }

/** Brutal mode choices of the New game step (With a Vengeance). */
val BRUTAL_ALL = BrutalOptions.ALL

/** What a Brutal mode Flip 7 does with its bonus ([ScenarioTest.type] / [ScenarioTest.scan]). */
sealed interface Bonus {
    /** "+15 for <me>" (the preselected row). */
    data object Keep : Bonus

    /** "−15 for <name>". */
    data class GiveTo(val name: String) : Bonus
}

/**
 * The release test suite's scenario DSL (README in this package): drives the real app like a
 * browser test, by the texts and content descriptions a player (or TalkBack) sees, on a fresh
 * in-memory database per test ([FlowTest]). Camera scans review a synthetic photo of the cards
 * given to [scan]; everything else is typed in.
 *
 * Expected values in the scenarios are computed by hand from the rule book / docs/dev/APP_FLOW.md,
 * never read back from the app. Setup shortcuts through the repository ([seed], [io]) are fine
 * where the UI part is not what the scenario tests.
 */
@ReleaseTest
abstract class ScenarioTest : FlowTest() {
    @get:Rule
    val knownBugs: TestRule = KnownBugRule()

    private var tester: StateRestorationTester? = null

    /** The game the scenario plays (set by [newGame], [soloChallenge], [seed]). */
    protected var gameId: Long = 0L

    /**
     * The app setting "Start next round automatically" is on by default; most scenarios turn it off
     * so a finished round waits for "Next round". Set to false before [startApp] to keep the default.
     */
    protected var autoNextOff = true

    // ---- App ----------------------------------------------------------------------------------

    /** Starts the app on Home (once per test). */
    protected fun startApp() {
        if (tester != null) return
        if (autoNextOff) io { putSetting(AUTO_NEXT_SETTING_KEY, autoNextSettingValue(false)) }
        val t = StateRestorationTester(rule)
        val debug = DebugLaunch(gamePhotoCapture = { _, _ -> syntheticCapture(captureCards, captureNeighbour) })
        t.setContent { Scan7Theme { AppNavHost(debug = debug, models = emptyList()) } }
        rule.waitForIdle()
        tester = t
    }

    /**
     * The app is killed and comes back (rotation / process death): the composition is rebuilt from
     * the saved state, the screens reload their game from the (kept) database.
     */
    protected fun restartApp() {
        checkNotNull(tester) { "startApp first" }.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
    }

    /** System back. */
    protected fun back() {
        Espresso.pressBack()
        rule.waitForIdle()
    }

    // ---- Setup --------------------------------------------------------------------------------

    /** Stored players (repository shortcut: the player editor is not what the scenarios test). */
    protected fun ensurePlayers(names: List<String>): List<Long> = io {
        val stored = players.first().associate { it.name to it.id }
        names.map { stored[it] ?: addPlayer(it) }
    }

    /**
     * Setup shortcut: a game started through the repository (players stored as needed), the app
     * started on its round screen. For scenarios whose subject is not the New game flow, or that
     * need a target below the New game minimum.
     */
    protected fun seed(
        game: Game,
        vararg names: String,
        target: Int = if (game == Game.SKYJO) 100 else 200,
        onTie: TieRule = TieRule.ONE_MORE_ROUND,
        brutal: BrutalOptions = BrutalOptions.OFF,
        ender: EnderPenalty = EnderPenalty.OFFICIAL,
        open: Boolean = true,
    ): List<Long> {
        val ids = ensurePlayers(names.toList())
        if (game == Game.SKYJO) io { setSkyjoPreview(true) }
        gameId = io { startGame(ids, target, kind = game.kind, enderPenalty = ender, brutal = brutal, onTie = onTie) }
        if (open) {
            startApp()
            clickLabel(str(R.string.home_resume))
            waitFor(cardStarting("${names.first()}, "))
        }
        return ids
    }

    /**
     * Setup shortcut: closed rounds of [gameId] through the repository, one map per round (player
     * name → points typed without cards; `null` = bust). Use before the round screen shows them.
     */
    protected fun seedRounds(vararg rounds: Map<String, Int?>) {
        val ids = io { players.first().associate { it.name to it.id } }
        io {
            for (r in rounds) {
                for ((n, p) in r) if (p == null) bust(gameId, ids.getValue(n)) else scorePoints(gameId, ids.getValue(n), p)
                closeRoundAndStartNext(gameId)
            }
        }
    }

    /** Opens the round screen of the unfinished game from Home. */
    protected fun resumeFromHome() {
        startApp()
        clickLabel(str(R.string.home_resume))
        waitForRoundScreen()
    }

    /** Ids of the named players (stored). */
    protected fun idOf(name: String): Long = io { players.first().first { it.name == name }.id }

    /**
     * Home → New game → who's playing (ticked in seating order) → the game and its options → Seats →
     * Start game, all through the UI (players are stored first if missing).
     */
    protected fun newGame(
        game: Game,
        vararg names: String,
        target: Int? = null,
        onTie: TieRule? = null,
        brutal: BrutalOptions? = null,
        ender: EnderPenalty? = null,
        confirmStart: Boolean = false,
    ) {
        ensurePlayers(names.toList())
        if (game == Game.SKYJO) io { setSkyjoPreview(true) }
        startApp()
        clickLabel(str(R.string.action_new_game))
        pickPlayers(names.toList())
        clickLabel(str(R.string.action_next))
        gameStep(game, target, onTie, brutal, ender)
        clickLabel(str(R.string.action_next))
        waitForText(str(R.string.newgame_step_number, 3, 3))
        startGameButton(confirmStart)
        waitFor(cardStarting("${names.first()}, "))
        waitForRoundScreen()
        gameId = io { activeGame.first() }!!.state.id
    }

    /** Step 1: exactly [names] ticked, in this order. */
    protected fun pickPlayers(names: List<String>) {
        waitFor(playerRow(names.first()))
        val all = io { players.first() }.map { it.name }
        for (n in all) if (rule.onAllNodes(playerRow(n) and isOn()).fetchSemanticsNodes().isNotEmpty()) tapRow(playerRow(n))
        for (n in names) tapRow(playerRow(n))
    }

    /** Step 2: game, On a tie, Brutal mode, round ender, target (each only when given). */
    protected fun gameStep(game: Game, target: Int? = null, onTie: TieRule? = null, brutal: BrutalOptions? = null, ender: EnderPenalty? = null) {
        waitForText(str(R.string.newgame_step, 2, 3, str(R.string.newgame_game)))
        tap(hasContentDescription(gameTitle(game)))
        onTie?.let { tap(hasContentDescription(str(if (it == TieRule.ONE_MORE_ROUND) R.string.tie_one_more_round else R.string.tie_shared_win))) }
        ender?.let { tap(hasContentDescription(enderLabel(it))) }
        brutal?.let { setBrutal(it) }
        target?.let { setTarget(it, R.string.newgame_target_description) }
    }

    protected fun gameTitle(game: Game): String = str(
        when (game) {
            Game.FLIP7 -> R.string.game_flip7
            Game.VENGEANCE -> R.string.game_vengeance
            Game.SKYJO -> R.string.game_skyjo
        },
    )

    protected fun enderLabel(e: EnderPenalty): String = str(
        when (e) {
            EnderPenalty.OFFICIAL -> R.string.ender_official
            EnderPenalty.ALWAYS -> R.string.ender_always
            EnderPenalty.OFF -> R.string.ender_off
            EnderPenalty.CRAZY -> R.string.ender_crazy
        },
    )

    private fun setBrutal(b: BrutalOptions) {
        val main = hasText(str(R.string.brutal_mode).uppercase()) and isToggleable()
        val isOnNow = rule.onAllNodes(main and isOn()).fetchSemanticsNodes().isNotEmpty()
        if (b.any != isOnNow) tap(main)
        if (!b.any) return
        fun sub(@StringRes id: Int, want: Boolean) {
            val m = hasText(str(id)) and isToggleable()
            val on = rule.onAllNodes(m and isOn()).fetchSemanticsNodes().isNotEmpty()
            if (on != want) tap(m)
        }
        sub(R.string.brutal_short_negative, b.negativePoints)
        sub(R.string.brutal_short_bust_minus, b.bustMinus)
        if (rule.onAllNodes(hasText(str(R.string.brutal_short_steal_bonus))).fetchSemanticsNodes().isNotEmpty()) {
            sub(R.string.brutal_short_steal_bonus, b.stealBonus)
        }
    }

    /** Sets a target control (New game, Solo setup, round menu) by its accessibility "set progress". */
    protected fun setTarget(target: Int, @StringRes description: Int) {
        val m = hasContentDescription(str(description))
        waitFor(m)
        rule.onNode(m).performScrollToSafely().performSemanticsAction(SemanticsActions.SetProgress) { it(target.toFloat()) }
        rule.waitForIdle()
    }

    /** Seats → Start game (confirms "Start a new game?" when an unfinished game exists and [confirm]). */
    protected fun startGameButton(confirm: Boolean = false) {
        clickLabel(str(R.string.seats_start))
        if (confirm) confirmDialog(str(R.string.action_start))
    }

    /** Home → Solo challenge → [name] → [game] (+ Brutal) → [target] → Start game. */
    protected fun soloChallenge(name: String, game: Game = Game.FLIP7, target: Int? = null, brutal: BrutalOptions? = null, pick: Boolean = true) {
        ensurePlayers(listOf(name))
        startApp()
        clickLabel(str(R.string.home_solo))
        waitForText(str(R.string.solo_title))
        if (pick) {
            val row = hasContentDescription("$name, ", substring = true) and hasClickActionMatcher()
            val change = hasClickActionMatcher() and hasAnyDescendant(hasText(str(R.string.solo_change)))
            // Someone else preselected: Change opens the list.
            if (exists(change) && !exists(row)) tap(change)
            // The list (nobody chosen yet, or after Change): pick the row.
            if (!exists(change)) tap(row)
        }
        tap(hasContentDescription(gameTitle(game)))
        brutal?.let { setBrutal(it) }
        target?.let { setTarget(it, R.string.newgame_target_description) }
        clickLabel(str(R.string.seats_start))
        waitFor(cardStarting("$name, "))
        waitForRoundScreen()
        gameId = io { activeGame.first() }!!.state.id
    }

    // ---- Entering results ---------------------------------------------------------------------

    /**
     * Types [cards] for [name] on the manual entry ("Enter manually" from the player sheet; a done
     * player: Edit) and saves. The grid never adds a second copy of a card: duplicates are a scan
     * thing ([scan]). [bonus]: the Brutal mode Flip 7 choice, when the game asks for it.
     */
    protected fun type(name: String, vararg cards: Card, bonus: Bonus? = null) {
        openEntry(name)
        enterCards(*cards)
        saveEntry(name, bonus)
    }

    /** Opens the manual entry for [name]: open → sheet → Enter manually; done → sheet → Edit. */
    protected fun openEntry(name: String) {
        openSheet(name)
        val manual = labeled(str(R.string.action_enter_manually)) and hasClickActionMatcher()
        val edit = hasContentDescription(str(R.string.sheet_edit_cards, name))
        waitForAny(manual, edit)
        if (exists(manual)) tapFirst(manual) else tap(edit)
        waitFor(manualHeading(name))
    }

    protected fun manualHeading(name: String) = hasContentDescription(str(R.string.player_heading, str(R.string.manual_cards_for), name))

    /** Taps the grid toggles of [cards] on the open manual entry (each toggles one copy). */
    protected fun enterCards(vararg cards: Card) {
        for (c in cards) tap(hasContentDescription(spoken(c)) and isToggleable())
    }

    /** Save (or Confirm bust) on the manual entry, the Flip 7 choice if [bonus], back on the table. */
    protected fun saveEntry(name: String, bonus: Bonus? = null) {
        val save = labeled(str(R.string.action_save)) and hasClickActionMatcher()
        val bust = labeled(str(R.string.review_confirm_bust)) and hasClickActionMatcher()
        waitForAny(save, bust)
        if (exists(save)) tap(save) else tap(bust)
        bonus?.let { chooseBonus(name, it) }
        waitGone(manualHeading(name))
    }

    /** The Flip 7 bonus dialog (Brutal mode rule 3): pick and Save. */
    protected fun chooseBonus(name: String, bonus: Bonus) {
        waitForText(str(R.string.flip7_choice_title, name))
        val row = when (bonus) {
            Bonus.Keep -> hasContentDescription(str(R.string.flip7_choice_me, name) + ", ", substring = true)
            is Bonus.GiveTo -> hasContentDescription(str(R.string.flip7_choice_other, bonus.name) + ", ", substring = true)
        }
        tap(row)
        tap(hasText(str(R.string.action_save)) and hasAnyAncestor(isDialog()))
        waitGone(hasText(str(R.string.flip7_choice_title, name)))
    }

    /**
     * Scans [name]'s row: the camera reviews a synthetic photo of [cards] ([neighbour]: a card of the
     * next row cut by the photo edge). [leaveOut]: tap these cards on the review first. [expectPoints]:
     * the review's points before OK. Then OK (or Confirm bust) and back to the table.
     */
    protected fun scan(
        name: String,
        vararg cards: Card,
        leaveOut: List<Card> = emptyList(),
        neighbour: Card? = null,
        expectPoints: Int? = null,
        bonus: Bonus? = null,
        viaNext: Boolean = false,
    ) {
        captureCards = cards.toList()
        captureNeighbour = neighbour
        if (viaNext) {
            tap(hasContentDescription(str(R.string.action_scan_next_player, name)))
        } else {
            val inCard = hasContentDescription(str(R.string.action_scan_player, name))
            if (!exists(inCard)) openSheet(name)
            tapFirst(inCard)
        }
        reviewAndConfirm(name, leaveOut, expectPoints, bonus)
    }

    /** "Scan next · [name]" (asserts that [name] is next), then the review as in [scan]. */
    protected fun scanNext(name: String, vararg cards: Card, expectPoints: Int? = null, bonus: Bonus? = null) =
        scan(name, *cards, expectPoints = expectPoints, bonus = bonus, viaNext = true)

    private fun reviewAndConfirm(name: String, leaveOut: List<Card>, expectPoints: Int?, bonus: Bonus?) {
        val photo = hasContentDescription(str(R.string.review_photo, name))
        waitFor(photo)
        for (c in leaveOut) {
            rule.onAllNodes(chipOf(c) and hasClickActionMatcher()).onFirst().performClick()
            rule.waitForIdle()
        }
        expectPoints?.let { waitFor(hasContentDescription(pts(it))) }
        val ok = labeled(str(R.string.review_ok)) and hasClickActionMatcher()
        val bust = labeled(str(R.string.review_confirm_bust)) and hasClickActionMatcher()
        waitForAny(ok, bust)
        if (exists(ok)) tap(ok) else tap(bust)
        bonus?.let { chooseBonus(name, it) }
        waitGone(photo)
    }

    /** The review of a scan of [cards] for [name] is open (for checks on it); leave it with [leaveReview]. */
    protected fun openReview(name: String, vararg cards: Card) {
        captureCards = cards.toList()
        captureNeighbour = null
        val inCard = hasContentDescription(str(R.string.action_scan_player, name))
        if (!exists(inCard)) openSheet(name)
        tapFirst(inCard)
        waitFor(hasContentDescription(str(R.string.review_photo, name)))
    }

    /** One-tap Bust on [name]'s card (or the sheet's Bust on compact cards). */
    protected fun bust(name: String) {
        val m = hasContentDescription(str(R.string.action_bust_player, name))
        if (!exists(m)) openSheet(name)
        tapFirst(m)
        waitFor(hasText(str(R.string.toast_bust, name)))
    }

    /** Undo on the "<name> marked bust" toast. */
    protected fun undoBust(name: String) = tap(hasContentDescription(str(R.string.action_undo_bust_player, name)))

    /** Player sheet → Reset last entry → confirm. */
    protected fun resetEntry(name: String) {
        openSheet(name)
        tap(hasContentDescription(str(R.string.sheet_reset_description, name)))
        confirmDialog(str(R.string.action_reset))
        closeSheetIfOpen(name)
    }

    /** Taps [name]'s card / row (opens the player sheet). */
    protected fun openSheet(name: String) {
        tap(cardStarting("$name, "))
        rule.waitForIdle()
    }

    /** Closes an open bottom sheet (system back). */
    protected fun closeSheetIfOpen(name: String) {
        rule.waitForIdle()
        if (exists(hasContentDescription(str(R.string.sheet_adjust_description, name)))) back()
        rule.waitForIdle()
    }

    // ---- Skyjo --------------------------------------------------------------------------------

    /** Skyjo: [name]'s round points typed with "Total only" (sheet → Enter manually → Total only → Save). */
    protected fun skyjoTotal(name: String, points: Int) {
        openEntry(name)
        tap(hasText(str(R.string.skyjo_total_only)))
        val field = hasContentDescription(str(R.string.skyjo_total_field)) and hasSetTextAction()
        waitFor(field)
        rule.onNode(field).performTextInput(if (points < 0) "-${-points}" else "$points")
        tap(hasText(str(R.string.action_save)) and hasAnyAncestor(isDialog()))
        waitGone(manualHeading(name))
    }

    /** Skyjo: the "Who ended round N?" dialog: tap [name]. */
    protected fun pickRoundEnder(round: Int, name: String) {
        waitForText(str(R.string.ender_title, round))
        tap(hasContentDescription("$name, ", substring = true) and hasAnyAncestor(isDialog()))
        waitGone(hasText(str(R.string.ender_title, round)))
    }

    // ---- Round lifecycle ----------------------------------------------------------------------

    /**
     * Close round: the bottom "Close round" (confirming "… marked BUST" when someone is open), or
     * "Next round" once everyone is done.
     */
    protected fun closeRound() {
        val next = hasText(str(R.string.round_next)) and hasClickActionMatcher()
        val close = hasContentDescription(str(R.string.action_close_round)) and hasClickActionMatcher()
        waitForAny(next, close)
        if (exists(next)) {
            tap(next)
            return
        }
        tap(close)
        val confirm = hasText(str(R.string.action_close_round)) and hasAnyAncestor(isDialog())
        if (appears(confirm, 3_000)) confirmDialog(str(R.string.action_close_round))
    }

    /** "Next round" (everyone is done). */
    protected fun nextRound() = tap(hasText(str(R.string.round_next)) and hasClickActionMatcher())

    /** Plays one round by typing: [rows] = name to cards; closes it. */
    protected fun round(vararg rows: Pair<String, List<Card>>) {
        for ((n, c) in rows) type(n, *c.toTypedArray())
        closeRound()
    }

    // ---- Menu ---------------------------------------------------------------------------------

    protected fun openMenu() {
        tap(hasContentDescription(str(R.string.action_menu)))
        waitForText(str(R.string.scoreboard_title))
    }

    /** Round menu → Target points → [target] (confirms lowering it to / below the leader with [confirmLower]). */
    protected fun menuTarget(target: Int, confirmLower: Boolean? = null) {
        openMenu()
        setTarget(target, R.string.menu_target_description)
        when (confirmLower) {
            true -> confirmDialog(str(R.string.action_lower_target))
            false -> {
                waitForText(str(R.string.confirm_lower_target_title, target))
                tap(hasText(str(R.string.action_cancel)) and hasAnyAncestor(isDialog()))
            }
            null -> Unit
        }
        back()
        waitGone(hasText(str(R.string.scoreboard_title)))
    }

    /** Round menu → Entry → Scan / Type. */
    protected fun entryMode(mode: EntryMode) {
        openMenu()
        tap(hasContentDescription(str(if (mode == EntryMode.TYPE) R.string.entry_type_spoken else R.string.entry_scan_spoken)))
        back()
        waitGone(hasText(str(R.string.scoreboard_title)))
    }

    /** Round menu → End game → confirm. */
    protected fun endGame() {
        openMenu()
        tap(labeled(str(R.string.action_end_game)) and hasClickActionMatcher())
        confirmDialog(str(R.string.action_end_game))
    }

    /** Round menu → Scoreboard. */
    protected fun openScoreboard() {
        openMenu()
        tap(labeled(str(R.string.scoreboard_title)) and hasClickActionMatcher())
        waitFor(hasContentDescription(str(R.string.scoreboard_total)))
    }

    /** Round menu → Players: tick [add], untick [remove] (confirmed), Done → Seats → Done. */
    protected fun changePlayers(add: List<String> = emptyList(), remove: List<String> = emptyList()) {
        ensurePlayers(add)
        openMenu()
        tap(labeled(str(R.string.menu_players)) and hasClickActionMatcher())
        waitFor(playerRow((add + remove).first()))
        for (n in add) tapRow(playerRow(n))
        for (n in remove) {
            tapRow(playerRow(n))
            confirmDialog(str(R.string.action_remove))
        }
        clickLabel(str(R.string.action_done))
        waitForText(str(R.string.seats_title))
        clickLabel(str(R.string.action_done))
        waitFor(hasContentDescription(str(R.string.action_menu)))
    }

    /** Header Table | List: the list view. */
    protected fun listView() {
        tap(hasContentDescription(str(R.string.view_list)))
        rule.waitForIdle()
    }

    /** List view: the row's TalkBack action "Move <name> down" (swaps with the next row). */
    protected fun moveDown(name: String) = customAction(str(R.string.round_move_down, name))

    protected fun moveUp(name: String) = customAction(str(R.string.round_move_up, name))

    private fun customAction(label: String) {
        val m = SemanticsMatcher("has custom action $label") { node ->
            node.config.getOrElse(SemanticsActions.CustomActions) { emptyList() }.any { it.label == label }
        }
        waitFor(m)
        val action = rule.onNode(m).fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == label }
        rule.runOnIdle { action.action() }
        rule.waitForIdle()
    }

    /** The auto-next countdown ring ("Round N, Next round starts automatically"). */
    protected val countdown: SemanticsMatcher get() = hasContentDescription(str(R.string.round_auto_next), substring = true)

    // ---- Adjust total -------------------------------------------------------------------------

    /** Player sheet → Adjust total → [delta] (+ [note]) → Apply; the sheet closes again. */
    protected fun adjustTotal(name: String, delta: Int, note: String? = null) {
        openSheet(name)
        tap(hasContentDescription(str(R.string.sheet_adjust_description, name)))
        val field = hasContentDescription(str(R.string.adjust_field_description)) and hasSetTextAction()
        waitFor(field)
        rule.onNode(field).performTextInput(if (delta < 0) "-${-delta}" else "+$delta")
        note?.let {
            val noteField = hasSetTextAction() and !hasContentDescription(str(R.string.adjust_field_description))
            rule.onAllNodes(noteField).onFirst().performTextInput(it)
        }
        tap(hasText(str(R.string.adjust_apply_delta, signed(delta))))
        waitGone(field)
        back()
        waitGone(hasContentDescription(str(R.string.sheet_adjust_description, name)))
    }

    /** "Remove adjustment minus 50, penalty, round 2" in [name]'s sheet; [undo] taps the inline Undo. */
    protected fun removeAdjustment(name: String, delta: Int, note: String?, round: Int, undo: Boolean = false) {
        openSheet(name)
        val spoken = listOfNotNull(
            if (delta > 0) str(R.string.adjust_plus, delta) else str(R.string.adjust_minus, -delta),
            note,
            str(R.string.adjust_round, round),
        ).joinToString(", ")
        tap(hasContentDescription(str(R.string.sheet_remove_adjustment, spoken)))
        waitForText(str(R.string.sheet_removed, signed(delta)))
        if (undo) tap(hasText(str(R.string.action_undo)) and hasClickActionMatcher())
        back()
        waitGone(hasContentDescription(str(R.string.sheet_adjust_description, name)))
    }

    // ---- Expectations -------------------------------------------------------------------------

    /** [name]'s card / row says [total] points. */
    protected fun expectTotal(name: String, total: Int) = waitFor(cardStarting("$name, ${pts(total)},"))

    /** Several totals at once: "Anna" to 28, … */
    protected fun expectTotals(vararg totals: Pair<String, Int>) = totals.forEach { (n, t) -> expectTotal(n, t) }

    /** [name] scored [points] this round (card description). */
    protected fun expectScored(name: String, points: Int) =
        waitFor(cardContaining("$name, ", plural(R.plurals.a11y_player_scored, points, points)))

    protected fun expectBust(name: String) = waitFor(cardContaining("$name, ", str(R.string.a11y_player_bust)))

    /** Brutal mode: a bust with minus cards (−[minus] this round). */
    protected fun expectBustMinus(name: String, minus: Int) =
        waitFor(cardContaining("$name, ", str(R.string.a11y_player_bust_points, pts(-minus))))

    protected fun expectOpen(name: String) = waitFor(cardContaining("$name, ", str(R.string.a11y_player_open)))

    /** The round screen shows round [n]. */
    protected fun expectRound(n: Int) = waitFor(hasContentDescription(str(R.string.round_number, n), substring = true) and !hasAnyAncestor(isDialog()))

    /** Exactly [names] carry the "leading" mark (others not). */
    protected fun expectLeaders(vararg names: String) {
        for (n in names) waitFor(cardContaining("$n, ", str(R.string.a11y_player_leading)))
        val all = io { activeGameOrThis().seatedNames() }
        for (n in all - names.toSet()) assertTrue("$n should not lead", !exists(cardContaining("$n, ", str(R.string.a11y_player_leading))))
    }

    /** Progress strip: "N of M scored · to T". */
    protected fun expectProgress(done: Int, of: Int, target: Int) =
        waitFor(hasContentDescription(plural(R.plurals.progress_scored, done, done, of, target)))

    /** "Scan next · [name]" is offered. */
    protected fun expectNextUp(name: String) = waitFor(hasContentDescription(str(R.string.action_scan_next_player, name)))

    /** Game over with [winners] (one: "Anna wins", several: "Anna and Ben share the win") at [points]. */
    protected fun expectGameOver(vararg winners: String, points: Int? = null) {
        val headline = if (winners.size == 1) str(R.string.gameover_wins, winners[0]) else str(R.string.gameover_share, names(winners.toList()))
        val text = if (points != null) str(R.string.gameover_headline_description, headline, plural(R.plurals.points_with, points, fmt(points))) else headline
        waitFor(hasContentDescription(text, substring = points == null))
    }

    /** Game over's standing row: "1st, Anna, 205 points[, winner]". */
    protected fun expectStanding(rank: Int?, name: String, total: Int, winner: Boolean = false) {
        val r = if (rank == null) str(R.string.gameover_left) else ordinal(rank)
        val base = str(R.string.gameover_standing_description, r, name, pts(total))
        waitFor(if (winner) hasContentDescription(base + str(R.string.gameover_winner)) else hasContentDescription(base))
    }

    /** No Game over: the round screen of round [round] runs. */
    protected fun expectGameGoesOn(round: Int) {
        expectRound(round)
        rule.waitForIdle()
        assertTrue("Game over shown", rule.onAllNodes(hasText(str(R.string.gameover_standings), ignoreCase = true)).fetchSemanticsNodes().isEmpty())
        assertTrue("game is over in the DB", !state().isOver)
    }

    /** Scoreboard cell: round [round], [name], [points] / bust / not playing. */
    protected fun expectCell(round: Int, name: String, points: Int) =
        waitFor(hasContentDescription(str(R.string.scoreboard_cell_points, round, name, pts(points)), substring = true))

    protected fun expectCellBust(round: Int, name: String) = waitFor(hasContentDescription(str(R.string.scoreboard_cell_bust, round, name)))

    protected fun expectCellAbsent(round: Int, name: String) = waitFor(hasContentDescription(str(R.string.scoreboard_cell_absent, round, name)))

    /** Scoreboard TOTAL row: "Anna, total 120". */
    protected fun expectScoreboardTotal(name: String, total: Int) =
        waitFor(hasContentDescription(str(R.string.scoreboard_total_description, name, total), substring = true))

    /** Scoreboard: tap round [round]'s cell of [name] (Edit → the manual entry of that round). */
    protected fun editCell(round: Int, name: String, points: Int? = null, bust: Boolean = false) {
        val desc = when {
            bust -> str(R.string.scoreboard_cell_bust, round, name)
            points != null -> str(R.string.scoreboard_cell_points, round, name, pts(points))
            else -> str(R.string.scoreboard_cell_points, round, name, "")
        }
        tap(hasContentDescription(desc, substring = true) and hasClickActionMatcher())
        val heading = manualHeading(name)
        val skyjoTotal = hasText(str(R.string.skyjo_total_only))
        waitForAny(heading, skyjoTotal)
    }

    // ---- State (cross-checks) -----------------------------------------------------------------

    protected fun state(): GameState = snapshot(gameId).state

    private fun activeGameOrThis(): net.moesli.scan7.data.GameSnapshot = snapshot(gameId)

    private fun net.moesli.scan7.data.GameSnapshot.seatedNames(): Set<String> = state.playerIds.mapNotNull { players[it]?.name }.toSet()

    /** The stored total of [name] (a cross-check next to the UI's). */
    protected fun storedTotal(name: String): Int = state().total(idOf(name))

    protected fun assertStoredTotals(vararg totals: Pair<String, Int>) {
        rule.waitForIdle()
        for ((n, t) in totals) assertEquals("stored total of $n", t, storedTotal(n))
    }

    // ---- Texts --------------------------------------------------------------------------------

    /** Points as the app shows them: typographic minus. */
    protected fun fmt(points: Int): String = if (points < 0) "−${-points}" else "$points"

    /** "+10" / "−50". */
    protected fun signed(delta: Int): String = if (delta > 0) "+$delta" else fmt(delta)

    /** "26 points" / "1 point" / "−7 points". */
    protected fun pts(points: Int): String = context.resources.getQuantityString(R.plurals.points, points, fmt(points))

    protected fun names(list: List<String>): String = if (list.size == 1) list[0] else str(R.string.names_and, list.dropLast(1).joinToString(", "), list.last())

    protected fun ordinal(n: Int): String = str(
        when {
            n % 100 in 11..13 -> R.string.ordinal_th
            n % 10 == 1 -> R.string.ordinal_st
            n % 10 == 2 -> R.string.ordinal_nd
            n % 10 == 3 -> R.string.ordinal_rd
            else -> R.string.ordinal_th
        },
        n,
    )

    /** The manual grid's spoken label of [card] ("7", "plus 4", "times 2", "Lucky 13", …). */
    protected fun spoken(card: Card): String = when (card.kind) {
        CardKind.NUMBER -> when (card) {
            Card.LUCKY_13 -> str(R.string.card_lucky_13)
            Card.UNLUCKY_7 -> str(R.string.card_unlucky_7)
            Card.THE_ZERO -> str(R.string.card_the_zero)
            else -> card.value.toString()
        }
        CardKind.MODIFIER_PLUS -> str(R.string.card_plus_spoken, card.value!!)
        CardKind.MODIFIER_TIMES2 -> str(R.string.card_times_two_spoken)
        CardKind.MODIFIER_MINUS -> str(R.string.card_minus_spoken, card.value!!)
        CardKind.MODIFIER_DIVIDE2 -> str(R.string.card_divide_two_spoken)
        else -> when (card) {
            Card.FREEZE -> str(R.string.card_freeze)
            Card.FLIP_THREE -> str(R.string.card_flip_three)
            Card.SECOND_CHANCE -> str(R.string.card_second_chance)
            else -> card.label
        }
    }

    // ---- Finders ------------------------------------------------------------------------------

    /** A card on the review (box or chip): "7", or "2nd chance, doesn't score" for an action card. */
    protected fun chipOf(card: Card): SemanticsMatcher {
        val label = spoken(card)
        return SemanticsMatcher("review card $label") { node ->
            node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.any { it == label || it.startsWith("$label, ") }
        }
    }

    /** A player card / row whose description starts with [prefix]. */
    protected fun cardStarting(prefix: String): SemanticsMatcher =
        SemanticsMatcher("card description starts with \"$prefix\"") { node ->
            node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.any { it.startsWith(prefix) } &&
                SemanticsActions.OnClick in node.config
        }

    /** A player card / row starting with [prefix] that also contains [part]. */
    protected fun cardContaining(prefix: String, part: String): SemanticsMatcher =
        SemanticsMatcher("card \"$prefix…$part…\"") { node ->
            node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.any { it.startsWith(prefix) && it.contains(part) } &&
                SemanticsActions.OnClick in node.config
        }

    protected fun exists(m: SemanticsMatcher): Boolean = rule.onAllNodes(m).fetchSemanticsNodes().isNotEmpty()

    /** Waits up to [timeoutMs] for [m]; false if it never appears. */
    protected fun appears(m: SemanticsMatcher, timeoutMs: Long): Boolean = try {
        rule.waitUntil(timeoutMs) { exists(m) }
        true
    } catch (_: ComposeTimeoutException) {
        false
    }

    /**
     * Stays absent for [ms] (a thing that must not happen, e.g. an automatic next round). The test
     * clock moves along with the wall time: an idle screen's `delay`s (the countdown's ticks) don't
     * run on their own, and the countdown itself reads the wall time.
     */
    protected fun staysAbsent(m: SemanticsMatcher, ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            rule.waitForIdle()
            assertTrue("Unexpected: ${m.description}", !exists(m))
            Thread.sleep(250)
            rule.mainClock.advanceTimeBy(250)
        }
    }

    protected fun waitForAny(vararg ms: SemanticsMatcher, timeoutMs: Long = TIMEOUT_MS) {
        try {
            rule.waitUntil(timeoutMs) { ms.any { exists(it) } }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("None of: ${ms.joinToString { it.description }}\n" + rule.onAllNodes(isRoot()).printToString(Int.MAX_VALUE), e)
        }
    }

    /** Waits for [m], scrolls it into view if it sits in a scroller, and clicks it. */
    protected fun tap(m: SemanticsMatcher) {
        waitFor(m)
        rule.onNode(m).performScrollToSafely().performClick()
        rule.waitForIdle()
    }

    /**
     * A row of a scrolling list (player pickers): its click action, not a touch. After scrolling a
     * row into view at the list end it sits under the floating Next / Done bar, and a touch there
     * hits the button instead (a person scrolls further).
     */
    protected fun tapRow(m: SemanticsMatcher) {
        waitFor(m)
        rule.onNode(m).performScrollToSafely().performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    /** [tap] on the first of several matches. */
    protected fun tapFirst(m: SemanticsMatcher) {
        waitFor(m)
        rule.onAllNodes(m).onFirst().performScrollToSafely().performClick()
        rule.waitForIdle()
    }

    private fun SemanticsNodeInteraction.performScrollToSafely(): SemanticsNodeInteraction {
        runCatching { performScrollTo() }
        return this
    }
}

/** Reports a failing [KnownBug] scenario as such, and logs when one passes (fixed?). */
class KnownBugRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement {
        val bug = description.getAnnotation(KnownBug::class.java) ?: return base
        return object : Statement() {
            override fun evaluate() {
                try {
                    base.evaluate()
                } catch (e: Throwable) {
                    throw AssertionError("KNOWN BUG ${bug.id} (docs/dev/TEST_FINDINGS.md): ${e.message}", e)
                }
                Log.w("Scan7Release", "KNOWN BUG ${bug.id} passed: fixed? Remove @KnownBug and close the finding.")
            }
        }
    }
}
