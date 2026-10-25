package net.moesli.scan7.ui.players

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.first
import net.moesli.scan7.R
import net.moesli.scan7.game.Avatar
import net.moesli.scan7.game.AvatarCatalog
import net.moesli.scan7.game.AvatarColor
import net.moesli.scan7.game.MAX_NAME_LENGTH
import net.moesli.scan7.ui.components.IconButton
import net.moesli.scan7.ui.components.PencilIcon
import net.moesli.scan7.ui.components.PlayerAvatar
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.Scan7TextField
import net.moesli.scan7.ui.components.BackIcon
import net.moesli.scan7.ui.components.FitText
import net.moesli.scan7.ui.components.SecondaryButton
import net.moesli.scan7.ui.components.SegmentedChoice
import net.moesli.scan7.ui.components.cappedScale
import net.moesli.scan7.ui.components.centeredMaxWidth
import net.moesli.scan7.ui.components.headerInsets
import net.moesli.scan7.ui.text.UiText
import net.moesli.scan7.ui.text.avatarColorName
import net.moesli.scan7.ui.text.avatarDescription
import net.moesli.scan7.ui.text.avatarFaceName
import net.moesli.scan7.ui.text.avatarPatternLabel
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.text.uiText
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type
import kotlin.random.Random

/*
 * The avatar editor, "avatar first, no keyboard": a full-screen editor (M3 full-screen dialog
 * pattern: ← title … Save) with a big live preview + shuffle, the name below it (the keyboard only
 * opens on a tap into the field), and Face / Pattern / Color as tabs over one compact grid. Used by
 * Players → add / edit, New game → new player, the guest's "Change avatar" (name locked) and "My
 * profile" (see [AvatarEditorDialog]).
 */

/** How the editor shows the name: a text field, read-only text (guests never rename), or not at all. */
enum class NameMode { EDITABLE, LOCKED, HIDDEN }

/** The editor's option tabs. */
enum class AvatarTab(val label: Int) {
    FACE(R.string.editor_face),
    PATTERN(R.string.editor_pattern),
    COLOR(R.string.editor_color),
}

/** Big preview (no keyboard) and the smaller sizes for short screens / an open keyboard. */
private val PreviewRoomy = 136.dp
private val PreviewLarge = 112.dp
private val PreviewCompact = 72.dp
private val PreviewIme = 48.dp

/** Below this height the preview starts compact (720 × 1280, font scale 2.0, split screen). */
private val ShortScreen = 640.dp

/** From this height on (most phones) preview and grid buttons get bigger: the grid still fits. */
private val TallScreen = 780.dp

/** Selected grid item: 2.5 dp cyan border (kit). */
private val SelectedBorder = 2.5.dp

/** Grid layout per tab: columns, button height, avatar / swatch size. */
private data class GridSpec(val columns: Int, val height: Dp, val content: Dp)

private fun AvatarTab.spec(roomy: Boolean): GridSpec = when (this) {
    AvatarTab.FACE -> if (roomy) GridSpec(4, 80.dp, 64.dp) else GridSpec(4, 64.dp, 52.dp)
    AvatarTab.PATTERN -> if (roomy) GridSpec(3, 96.dp, 76.dp) else GridSpec(3, 76.dp, 60.dp)
    AvatarTab.COLOR -> if (roomy) GridSpec(5, 72.dp, 48.dp) else GridSpec(5, 56.dp, 40.dp)
}

/**
 * Closing animation of an [AvatarEditorDialog]: [hideThen] fades the editor out, then runs the
 * action and the dialog's `onDismiss` (like `Scan7SheetState.hideThen` for sheets).
 */
@Stable
class AvatarEditorState internal constructor() {
    internal val visible = MutableTransitionState(false).apply { targetState = true }
    internal var pending: (() -> Unit)? by mutableStateOf(null)
        private set

    /** Fades the editor out, then runs [action] and `onDismiss`. Ignored while already closing. */
    fun hideThen(action: () -> Unit = {}) {
        if (pending != null) return
        pending = action
        visible.targetState = false
    }
}

@Composable
fun rememberAvatarEditorState(): AvatarEditorState = remember { AvatarEditorState() }

/**
 * The avatar editor as a full-screen dialog over the current screen (own window, so the callers
 * keep their place and their sheet-like "editorKey" state; Back / ← close it). Content and
 * parameters: [AvatarEditorContent]. Close it from [onSave] with `state.hideThen(…)`.
 */
@Composable
fun AvatarEditorDialog(
    title: String,
    initialName: String,
    initialAvatar: Avatar,
    onSave: (name: String, avatar: Avatar) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    state: AvatarEditorState = rememberAvatarEditorState(),
    nameMode: NameMode = NameMode.EDITABLE,
    usedBy: Map<String, List<String>> = emptyMap(),
    takenColors: Collection<String> = emptyList(),
    saveNeedsChange: Boolean = false,
    error: String? = null,
    busy: Boolean = false,
    onDelete: (() -> Unit)? = null,
) {
    LaunchedEffect(state) {
        snapshotFlow { state.pending != null && state.visible.isIdle && !state.visible.currentState }.first { it }
        state.pending?.invoke()
        onDismiss()
    }
    Dialog(
        onDismissRequest = { state.hideThen() },
        // Full screen and edge to edge: the editor draws its own insets (and imePadding).
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val dark = Scan7Theme.isDark
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.let {
                // No dim (the editor covers the screen; a dim would flash while it fades) and bar icons after the theme.
                it.setDimAmount(0f)
                WindowCompat.getInsetsController(it, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
        AnimatedVisibility(
            visibleState = state.visible,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 12 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(150)) { it / 12 },
        ) {
            AvatarEditorContent(
                title = title,
                initialName = initialName,
                initialAvatar = initialAvatar,
                onSave = onSave,
                onBack = { state.hideThen() },
                modifier = modifier,
                nameMode = nameMode,
                usedBy = usedBy,
                takenColors = takenColors,
                saveNeedsChange = saveNeedsChange,
                error = error,
                busy = busy || state.pending != null,
                onDelete = onDelete,
            )
        }
    }
}

/**
 * The editor screen: header (← [title], Save), big avatar preview + shuffle, the name (per
 * [nameMode]; never focused on open, IME Done only closes the keyboard), Face / Pattern / Color
 * tabs over a grid (scrolls inside its area only when it does not fit), Delete at the bottom when
 * [onDelete] is set. Save needs a name (with [nameMode] EDITABLE) and, with [saveNeedsChange], a
 * change; [onSave] gets the trimmed name and the avatar. [usedBy] maps color ids to the other
 * players using them (dot on the swatch); shuffle picks a color outside [takenColors].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AvatarEditorContent(
    title: String,
    initialName: String,
    initialAvatar: Avatar,
    onSave: (name: String, avatar: Avatar) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    nameMode: NameMode = NameMode.EDITABLE,
    usedBy: Map<String, List<String>> = emptyMap(),
    takenColors: Collection<String> = emptyList(),
    saveNeedsChange: Boolean = false,
    error: String? = null,
    busy: Boolean = false,
    onDelete: (() -> Unit)? = null,
) {
    val colors = Scan7Theme.colors
    var name by rememberSaveable { mutableStateOf(initialName) }
    var avatar by rememberSaveable(stateSaver = AvatarSaver) { mutableStateOf(initialAvatar) }
    var tab by rememberSaveable { mutableStateOf(AvatarTab.FACE) }
    val nameOk = nameMode != NameMode.EDITABLE || name.isNotBlank()
    val changed = name.trim() != initialName || avatar != initialAvatar
    val canSave = nameOk && !busy && (!saveNeedsChange || changed)
    val ime = WindowInsets.isImeVisible
    val focusManager = LocalFocusManager.current
    val save = { if (canSave) onSave(name.trim(), avatar) }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(colors.ground),
    ) {
        // Big text takes the room the bigger buttons would need.
        val roomy = maxHeight >= TallScreen && LocalDensity.current.fontScale < 1.5f
        val previewTarget = when {
            ime -> PreviewIme
            maxHeight < ShortScreen -> PreviewCompact
            roomy -> PreviewRoomy
            else -> PreviewLarge
        }
        val previewSize by animateDpAsState(previewTarget)
        // Title on its own line when the header row would squeeze it (narrow screen / big font).
        val titleOwnLine = maxWidth < TitleRowWidth * LocalDensity.current.fontScale
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .navigationBarsPadding()
                .centeredMaxWidth()
                .padding(horizontal = Scan7Spacing.screenMargin),
        ) {
            // ScreenHeader's layout, with Save on the right and the title shrinking (FitText) or on its own line.
            Row(
                horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .headerInsets()
                    .fillMaxWidth()
                    .heightIn(min = Scan7Spacing.headerHeight),
            ) {
                IconButton(onClick = onBack, contentDescription = stringResource(R.string.action_back)) { BackIcon(colors.text) }
                Box(Modifier.weight(1f)) {
                    if (!titleOwnLine) EditorTitle(title)
                }
                PrimaryButton(
                    stringResource(R.string.action_save),
                    save,
                    Modifier.widthIn(min = 88.dp),
                    enabled = canSave,
                    height = Scan7Spacing.minTouch,
                    cornerRadius = Scan7Radii.iconButton,
                    // Capped so the label leaves the title room at large font scales.
                    textStyle = Scan7Type.text15.cappedScale(1.3f),
                )
            }
            // Everything between header and Delete: fits on a normal phone; on a small screen, at a
            // big font or with the keyboard open it scrolls as one (one scroll area, no nested grid scroll).
            Column(
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    // Scrolled content must not draw over the header (the preview while typing).
                    .clipToBounds()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = Scan7Spacing.m),
            ) {
                if (titleOwnLine) EditorTitle(title, maxLines = 2)
                // Preview centred, shuffle on its right (a Box keeps the avatar centred on the screen).
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PlayerAvatar(avatar, previewSize, contentDescription = avatarDescription(name.trim(), avatar).resolve())
                    IconButton(
                        onClick = { avatar = shuffledAvatar(avatar, takenColors) },
                        contentDescription = stringResource(R.string.editor_shuffle),
                        // Next to the preview, not at the screen edge.
                        modifier = Modifier.offset { IntOffset((previewSize / 2 + Scan7Spacing.l + Scan7Spacing.minTouch / 2).roundToPx(), 0) },
                    ) {
                        Icon(ShuffleVector, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                    }
                }
                when (nameMode) {
                    NameMode.EDITABLE -> NameField(
                        name = name,
                        onChange = { name = it.take(MAX_NAME_LENGTH) },
                        onDone = { focusManager.clearFocus() },
                    )
                    NameMode.LOCKED -> Text(
                        initialName,
                        color = colors.text,
                        style = Scan7Type.headline16,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    NameMode.HIDDEN -> Unit
                }
                SegmentedChoice(
                    options = AvatarTab.entries,
                    selected = tab,
                    label = { uiText(it.label) },
                    onSelect = { tab = it },
                    // One word per tab: shrinks to one line instead of breaking "Pattern" mid-word.
                    fitOneLine = true,
                    modifier = Modifier.testTag(TAB_ROW_TAG),
                )
                AvatarOptionGrid(tab = tab, avatar = avatar, onChange = { avatar = it }, usedBy = usedBy, roomy = roomy)
                if (error != null) {
                    Text(
                        error,
                        color = colors.text,
                        style = Scan7Type.text13,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            // Delete only while not typing (the keyboard needs the room; nobody deletes mid-name).
            if (onDelete != null && !ime) {
                SecondaryButton(
                    stringResource(R.string.action_delete),
                    onDelete,
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = Scan7Spacing.m),
                    height = 56.dp,
                    enabled = !busy,
                )
            }
        }
    }
}

/** Below this width (× font scale) the title gets its own line under the header row. */
private val TitleRowWidth = 300.dp

@Composable
private fun EditorTitle(title: String, maxLines: Int = 1) {
    FitText(
        title,
        style = Scan7Type.headline16,
        color = Scan7Theme.colors.text,
        maxLines = maxLines,
        modifier = Modifier.semantics { heading() },
    )
}

/** Test tag of the tab row. */
const val TAB_ROW_TAG = "avatarEditorTabs"

/** Test tag of the option grid. */
const val OPTION_GRID_TAG = "avatarEditorGrid"

/** The name field with ✎ (while not focused) and one line below: "Enter a name to save" or the counter near the limit. */
@Composable
private fun NameField(name: String, onChange: (String) -> Unit, onDone: () -> Unit) {
    val colors = Scan7Theme.colors
    val missing = name.isBlank()
    val missingText = stringResource(R.string.editor_name_missing)
    Column(verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xs)) {
        Scan7TextField(
            value = name,
            onValueChange = onChange,
            placeholder = stringResource(R.string.editor_name_placeholder),
            label = stringResource(R.string.editor_name),
            // Done closes the keyboard (Save is in the header); no auto focus on open.
            onDone = onDone,
            trailing = { focused -> if (!focused) PencilIcon(colors.textMuted) },
        )
        // One reserved line, so the grid does not jump while typing.
        Box(Modifier.fillMaxWidth()) {
            when {
                missing -> Text(
                    missingText,
                    color = colors.textMuted,
                    style = Scan7Type.text12,
                    maxLines = 3,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                name.length >= NAME_COUNTER_FROM -> NameCounter(name.length)
                else -> Text("", style = Scan7Type.text12, modifier = Modifier.clearAndSetSemantics { })
            }
        }
    }
}

/** The name counter ("17/20") shows from this many characters on. */
private const val NAME_COUNTER_FROM = MAX_NAME_LENGTH - 4

/** "17/20" under the name field, right-aligned; at the limit in the accent color with a TalkBack note. */
@Composable
private fun NameCounter(length: Int) {
    val colors = Scan7Theme.colors
    val atLimit = length >= MAX_NAME_LENGTH
    val description = stringResource(if (atLimit) R.string.editor_name_counter_full else R.string.editor_name_counter_description, length, MAX_NAME_LENGTH)
    Text(
        stringResource(R.string.editor_name_counter, length, MAX_NAME_LENGTH),
        color = if (atLimit) colors.accent else colors.textMuted,
        style = Scan7Type.text12,
        textAlign = TextAlign.End,
        maxLines = 1,
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = description
                liveRegion = LiveRegionMode.Polite
            },
    )
}

/**
 * The options of [tab] as a grid that fills the width: faces 4 × 3, patterns 3 × 2, colors 5 × 3.
 * Face and pattern buttons show the current avatar with that option; colors used by others
 * ([usedBy]) get a dot (still selectable). Not lazy and not scrolling itself: the editor scrolls
 * its middle part as one when the screen is too short.
 */
@Composable
fun AvatarOptionGrid(
    tab: AvatarTab,
    avatar: Avatar,
    onChange: (Avatar) -> Unit,
    usedBy: Map<String, List<String>>,
    modifier: Modifier = Modifier,
    roomy: Boolean = false,
) {
    val spec = tab.spec(roomy)
    val options: List<String> = when (tab) {
        AvatarTab.FACE -> AvatarCatalog.faces
        AvatarTab.PATTERN -> AvatarCatalog.patterns
        AvatarTab.COLOR -> AvatarCatalog.colors.map { it.id }
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup()
            .testTag(OPTION_GRID_TAG),
    ) {
        options.chunked(spec.columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s)) {
                row.forEach { option -> OptionButton(tab, option, avatar, onChange, usedBy, spec, Modifier.weight(1f)) }
                repeat(spec.columns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun OptionButton(
    tab: AvatarTab,
    option: String,
    avatar: Avatar,
    onChange: (Avatar) -> Unit,
    usedBy: Map<String, List<String>>,
    spec: GridSpec,
    modifier: Modifier = Modifier,
) {
    when (tab) {
        AvatarTab.FACE -> PickerButton(
            selected = option == avatar.face,
            label = stringResource(R.string.editor_face_option, avatarFaceName(option).resolve()),
            onClick = { onChange(avatar.copy(face = option)) },
            height = spec.height,
            modifier = modifier,
        ) { PlayerAvatar(avatar.copy(face = option), spec.content) }
        AvatarTab.PATTERN -> PickerButton(
            selected = option == avatar.pattern,
            label = avatarPatternLabel(option).resolve(),
            onClick = { onChange(avatar.copy(pattern = option)) },
            height = spec.height,
            modifier = modifier,
        ) { PlayerAvatar(avatar.copy(pattern = option), spec.content) }
        AvatarTab.COLOR -> {
            val c = AvatarCatalog.colors.first { it.id == option }
            val owners = usedBy[option].orEmpty()
            val colorName = avatarColorName(option).resolve()
            PickerButton(
                selected = option == avatar.color,
                label = if (owners.isEmpty()) colorName else stringResource(R.string.editor_color_used, colorName, UiText.Names(owners).resolve()),
                onClick = { onChange(avatar.copy(color = option)) },
                height = spec.height,
                modifier = modifier,
            ) { ColorSwatch(c, spec.content, used = owners.isNotEmpty()) }
        }
    }
}

/** One radio-style picker item (≥ 48 dp), selected = 2.5 dp cyan border. */
@Composable
private fun PickerButton(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    height: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = Scan7Theme.colors
    val shape = RoundedCornerShape(Scan7Radii.iconButton)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(if (selected) colors.surface else colors.surfaceDone)
            .border(if (selected) SelectedBorder else 1.dp, if (selected) colors.accent else colors.line, shape)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .clearAndSetSemantics {
                contentDescription = label
                this.selected = selected
                role = Role.RadioButton
            },
    ) {
        content()
    }
}

/** A tilted mini card in [color] (the avatar base layer), with a dot when another player uses it. */
@Composable
private fun ColorSwatch(color: AvatarColor, size: Dp, used: Boolean) {
    val colors = Scan7Theme.colors
    Box(Modifier.size(size)) {
        Image(
            painterResource(R.drawable.avatar_base),
            contentDescription = null,
            colorFilter = ColorFilter.tint(Color(color.argb)),
            modifier = Modifier.matchParentSize(),
        )
        if (used) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(10.dp)
                    .background(colors.ground, CircleShape)
                    .padding(2.dp)
                    .background(colors.text, CircleShape),
            )
        }
    }
}

/** Saves an [Avatar] (its three ids) for `rememberSaveable`. */
val AvatarSaver: Saver<Avatar, Any> = listSaver(
    save = { listOf(it.face, it.pattern, it.color) },
    restore = { Avatar(it[0], it[1], it[2]) },
)

/**
 * A shuffled avatar: random face and pattern, and a random color none of [usedColors] has (any
 * color once all are used). Never returns [current] itself.
 */
fun shuffledAvatar(current: Avatar, usedColors: Collection<String>, random: Random = Random.Default): Avatar {
    val free = AvatarCatalog.colors.map { it.id }.filter { it !in usedColors }.ifEmpty { AvatarCatalog.colors.map { it.id } }
    while (true) {
        val next = AvatarCatalog.random(free.random(random), random)
        if (next != current) return next
    }
}

/** Two crossing arrows (shuffle), 24 grid, stroked; drawn by M3 [Icon] like the other app icons. */
private val ShuffleVector: ImageVector by lazy {
    ImageVector.Builder("Shuffle", 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = PathParser().parsePathString("M4 7h3.5c4 0 5 10 9 10H20M4 17h3.5c1.6 0 2.7-1.6 3.6-3.5M13 10.5c.9-1.9 2-3.5 3.5-3.5H20M17.5 4.5L20 7l-2.5 2.5M17.5 14.5L20 17l-2.5 2.5").toNodes(),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun AvatarEditorPreview() {
    Scan7Theme {
        AvatarEditorContent(
            title = "Edit player",
            initialName = "Mia",
            initialAvatar = AvatarCatalog.examples[3].second,
            onSave = { _, _ -> },
            onBack = {},
            usedBy = mapOf("amber" to listOf("Philip"), "lime" to listOf("Ben")),
            onDelete = {},
        )
    }
}
