package net.moesli.scan7.ui.solo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.moesli.scan7.Brand
import net.moesli.scan7.R
import net.moesli.scan7.data.AppGraph
import net.moesli.scan7.data.GameRepository
import net.moesli.scan7.data.outlivingUi
import net.moesli.scan7.game.BrutalOptions
import net.moesli.scan7.game.GameKind
import net.moesli.scan7.game.Player
import net.moesli.scan7.game.bestSoloRounds
import net.moesli.scan7.game.lastSoloGame
import net.moesli.scan7.game.soloGames
import net.moesli.scan7.ui.components.Confirmations
import net.moesli.scan7.ui.components.ContentWithBottomBar
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.Scan7ConfirmDialog
import net.moesli.scan7.ui.components.ScreenHeader
import net.moesli.scan7.ui.components.SectionLabel
import net.moesli.scan7.ui.components.SegmentedChoice
import net.moesli.scan7.ui.components.centeredMaxWidth
import net.moesli.scan7.ui.components.headerInsets
import net.moesli.scan7.ui.newgame.BrutalModeOptions
import net.moesli.scan7.ui.newgame.TargetStepper
import net.moesli.scan7.ui.players.AddPlayerRow
import net.moesli.scan7.ui.players.EditorTarget
import net.moesli.scan7.ui.players.HiddenHeaderSpace
import net.moesli.scan7.ui.players.PickerRoom
import net.moesli.scan7.ui.players.PickerSearchRow
import net.moesli.scan7.ui.players.PlayerEditorHost
import net.moesli.scan7.ui.players.PlayerPickerList
import net.moesli.scan7.ui.players.SampleStoredPlayers
import net.moesli.scan7.ui.players.SetupPlayerRow
import net.moesli.scan7.ui.players.room
import net.moesli.scan7.ui.players.rememberPickerSections
import net.moesli.scan7.ui.players.rememberRecentPlayers
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.text.title
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/**
 * Home → Solo challenge: one short screen instead of New game's steps. The challenge line ("How many
 * rounds do you need to reach 200?") with the player's best so far, PLAYER (the chosen one with
 * "Change"; while picking [picking] or with nobody chosen: every stored player + New player), GAME
 * ([games], only with more than one), Brutal mode (With a Vengeance), TARGET; bottom: Start game.
 * No seats step and no "On a tie" (one player can't tie).
 */
@Composable
fun SoloSetupScreen(
    players: List<Player>,
    selected: Long?,
    picking: Boolean,
    games: List<GameKind>,
    kind: GameKind,
    brutal: BrutalOptions,
    target: Int,
    best: Int?,
    onSelect: (Long) -> Unit,
    onChangePlayer: () -> Unit,
    onNewPlayer: (name: String) -> Unit,
    onKind: (GameKind) -> Unit,
    onBrutal: (BrutalOptions) -> Unit,
    onTarget: (Int) -> Unit,
    onStart: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    starting: Boolean = false,
    error: String? = null,
    recent: List<Long> = emptyList(),
    query: String = "",
    onQueryChange: (String) -> Unit = {},
) {
    val colors = Scan7Theme.colors
    val chosen = players.firstOrNull { it.id == selected }
    val hint = error ?: soloStartHint(chosen?.id, players.isNotEmpty())?.resolve()
    val listing = chosen == null || picking
    val sections = rememberPickerSections(players, recent, query)
    // A long list gets the screen while picking (search fixed on top, the list scrolls on its own);
    // the game and target come back once someone is picked.
    val longList = listing && sections.searchable
    val room = if (longList) sections.room() else PickerRoom.FULL
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.ground)
            .imePadding()
            .centeredMaxWidth()
            .padding(horizontal = Scan7Spacing.screenMargin),
    ) {
        if (room.header) {
            ScreenHeader(title = stringResource(R.string.solo_title), onBack = onBack, modifier = Modifier.headerInsets())
        } else {
            HiddenHeaderSpace()
        }
        if (longList) {
            if (room.header) SectionLabel(stringResource(R.string.solo_player), Modifier.padding(top = Scan7Spacing.l))
            PickerSearchRow(query, onQueryChange, onNewPlayer = { onNewPlayer("") }, modifier = Modifier.padding(top = Scan7Spacing.s))
        }
        ContentWithBottomBar(
            bottomBar = {
                if (hint != null) {
                    Text(hint, color = colors.textMuted, style = Scan7Type.text12, modifier = Modifier.padding(bottom = Scan7Spacing.s))
                }
                if (room.button) {
                    PrimaryButton(
                        text = stringResource(R.string.seats_start),
                        onClick = onStart,
                        enabled = chosen != null && !starting,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
        ) { bottomPadding ->
            if (longList) {
                PlayerPickerList(sections = sections, query = query, onNewPlayer = onNewPlayer, bottomPadding = bottomPadding) { p, compact ->
                    SoloPlayerRow(p, isChosen = p.id == chosen?.id, onSelect = onSelect, compact = compact)
                }
                return@ContentWithBottomBar
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xl),
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(top = Scan7Spacing.l, bottom = Scan7Spacing.l + bottomPadding),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xs)) {
                    Text(stringResource(R.string.solo_challenge, target), color = colors.text, style = Scan7Type.text15)
                    soloBestLine(best)?.let { Text(it.resolve(), color = colors.textMuted, style = Scan7Type.text13) }
                }
                Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s)) {
                    SectionLabel(stringResource(R.string.solo_player))
                    if (chosen != null && !picking) {
                        SetupPlayerRow(
                            player = chosen,
                            onClick = onChangePlayer,
                            onClickLabel = stringResource(R.string.solo_change_player),
                        ) {
                            Text(stringResource(R.string.solo_change), color = colors.accent, style = Scan7Type.text13)
                        }
                    } else {
                        players.forEach { p -> SoloPlayerRow(p, isChosen = p.id == chosen?.id, onSelect = onSelect) }
                        AddPlayerRow(
                            onClick = { onNewPlayer("") },
                            text = stringResource(if (players.isEmpty()) R.string.players_add_first else R.string.players_new),
                        )
                    }
                }
                if (games.size > 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s)) {
                        SectionLabel(stringResource(R.string.newgame_game))
                        SegmentedChoice(games, kind, { it.title() }, onKind)
                    }
                }
                if (kind == GameKind.VENGEANCE) BrutalModeOptions(brutal, onBrutal, players = 1)
                TargetStepper(target = target, onChange = onTarget)
            }
        }
    }
}

/** A player to pick for the solo game (a radio row: the chosen one is on and pops). */
@Composable
private fun SoloPlayerRow(player: Player, isChosen: Boolean, onSelect: (Long) -> Unit, compact: Boolean = false) {
    val colors = Scan7Theme.colors
    SetupPlayerRow(
        player = player,
        active = isChosen,
        onClick = { onSelect(player.id) },
        role = Role.RadioButton,
        compact = compact,
        modifier = Modifier.semantics { this.selected = isChosen },
        leading = {
            // Decorative: the row is the control.
            RadioButton(
                selected = isChosen,
                onClick = null,
                colors = RadioButtonDefaults.colors(selectedColor = colors.accent, unselectedColor = colors.textMuted),
            )
        },
    )
}

/**
 * The Solo challenge setup wired to the real [GameRepository]: starts with [initialPlayer] /
 * [initialKind] / [initialTarget] / [initialBrutal] when given (a solo game played again), else
 * My profile's player or the last solo game's player and game ([defaultSoloPlayer],
 * [defaultSoloKind]) and the game's default target. Start (asks first while a game is unfinished)
 * → `repository.startGame` with that one player → [onGameStarted] (the round screen).
 */
@Composable
fun SoloSetupRoute(
    onBack: () -> Unit,
    onGameStarted: (gameId: Long) -> Unit,
    modifier: Modifier = Modifier,
    initialPlayer: Long? = null,
    initialKind: GameKind? = null,
    initialTarget: Int? = null,
    initialBrutal: BrutalOptions? = null,
    repository: GameRepository = AppGraph.repository(LocalContext.current),
) {
    val players by repository.players.collectAsStateWithLifecycle(initialValue = null)
    val pastGames by repository.pastGames.collectAsStateWithLifecycle(initialValue = null)
    val active by repository.activeGame.collectAsStateWithLifecycle(initialValue = null)
    val profile by repository.myProfile.collectAsStateWithLifecycle(initialValue = null)
    val aliases by produceState(emptySet<Long>(), profile?.id) {
        value = profile?.id?.let { runCatching { repository.aliases(it) }.getOrNull() }.orEmpty()
    }
    // The user's own choices (saved); `null` = still the default, which follows the loaded data.
    var chosenPlayer by rememberSaveable { mutableStateOf(initialPlayer) }
    var chosenKind by rememberSaveable { mutableStateOf(initialKind) }
    var chosenTarget by rememberSaveable { mutableStateOf(initialTarget) }
    var chosenBrutal by rememberSaveable(stateSaver = NullableBrutalSaver) { mutableStateOf(initialBrutal) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var newName by rememberSaveable { mutableStateOf("") }
    // Saved as a key, so an open editor survives rotation / process death.
    var editorKey by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val recent = rememberRecentPlayers(repository, players) ?: return Loading(modifier)
    val list = players ?: return Loading(modifier)
    val past = pastGames?.filter { !it.isJoined }?.map { it.state } ?: return Loading(modifier)
    val games = soloGames(Brand.games).ifEmpty { return Loading(modifier) }
    val last = lastSoloGame(past)
    val playerId = defaultSoloPlayer(list, chosenPlayer, profilePlayer(list, profile?.name, aliases), last?.everyoneIds?.single())
    val kind = defaultSoloKind(games, chosenKind, last)
    val brutal = defaultSoloBrutal(kind, chosenBrutal, last)
    val target = chosenTarget ?: kind.rules.defaultTarget
    val best = playerId?.let { bestSoloRounds(past, it, kind, target) }

    val startConfirm = Confirmations.startGame(active?.state?.currentRound?.number)
    val startError = stringResource(R.string.seats_error_start)
    fun start() {
        val id = playerId ?: return
        starting = true
        error = null
        scope.launch {
            // Outlives this screen: a started transaction isn't rolled back by Back.
            runCatching { outlivingUi { repository.startGame(listOf(id), target, kind = kind, brutal = brutal) } }
                .onSuccess(onGameStarted)
                .onFailure { error = startError }
            starting = false
        }
    }
    // Back while changing the player closes the list again (keeps the one chosen before).
    val closesList = picking && playerId != null
    fun closeList() {
        picking = false
        query = ""
    }
    BackHandler(enabled = closesList) { closeList() }
    if (confirming && startConfirm != null) {
        Scan7ConfirmDialog(
            startConfirm,
            onConfirm = {
                confirming = false
                start()
            },
            onCancel = { confirming = false },
        )
    }

    SoloSetupScreen(
        players = list,
        selected = playerId,
        picking = picking,
        games = games,
        kind = kind,
        brutal = brutal,
        target = target,
        best = best,
        onSelect = {
            chosenPlayer = it
            picking = false
            query = ""
        },
        onChangePlayer = { picking = true },
        onNewPlayer = { name ->
            newName = name
            editorKey = EditorTarget.New.key
        },
        recent = recent,
        query = query,
        onQueryChange = { query = it },
        // Each game starts on its own default target and Brutal mode.
        onKind = {
            if (it != kind) {
                chosenKind = it
                chosenTarget = null
                chosenBrutal = null
            }
        },
        onBrutal = { chosenBrutal = it },
        onTarget = { chosenTarget = it },
        onStart = { if (!starting) if (startConfirm == null) start() else confirming = true },
        onBack = { if (closesList) closeList() else onBack() },
        modifier = modifier,
        starting = starting,
        error = error,
    )
    EditorTarget.fromKey(editorKey, list)?.let { t ->
        PlayerEditorHost(
            target = t,
            players = listOfNotNull(list.firstOrNull { it.id == playerId }),
            repository = repository,
            initialName = newName,
            onClose = { editorKey = null },
            onSaved = { id ->
                if (t == EditorTarget.New) {
                    chosenPlayer = id
                    picking = false
                    query = ""
                }
            },
        )
    }
}

/** Until the players and past games are loaded (one frame). */
@Composable
private fun Loading(modifier: Modifier) {
    Box(modifier.fillMaxSize().background(Scan7Theme.colors.ground))
}

private val NullableBrutalSaver = Saver<BrutalOptions?, BooleanArray>(
    save = { it?.let { b -> booleanArrayOf(b.negativePoints, b.bustMinus, b.stealBonus) } },
    restore = { BrutalOptions(it[0], it[1], it[2]) },
)

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun SoloSetupPreview() {
    Scan7Theme {
        SoloSetupScreen(
            players = SampleStoredPlayers,
            selected = SampleStoredPlayers.first().id,
            picking = false,
            games = listOf(GameKind.FLIP7, GameKind.VENGEANCE),
            kind = GameKind.VENGEANCE,
            brutal = BrutalOptions.OFF,
            target = 200,
            best = 7,
            onSelect = {},
            onChangePlayer = {},
            onNewPlayer = {},
            onKind = {},
            onBrutal = {},
            onTarget = {},
            onStart = {},
            onBack = {},
        )
    }
}
