package net.moesli.scan7.ui.share

import net.moesli.scan7.ui.text.UiText
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import net.moesli.scan7.ui.components.centeredMaxWidth
import net.moesli.scan7.ui.components.headerInsets
import net.moesli.scan7.ui.components.ContentWithBottomBar
import net.moesli.scan7.ui.components.ScreenHeader
import androidx.compose.foundation.layout.fillMaxSize
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import net.moesli.scan7.ui.components.BetaTag
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import net.moesli.scan7.R
import net.moesli.scan7.game.Player
import net.moesli.scan7.multiplayer.DeviceInfo
import net.moesli.scan7.multiplayer.DeviceLabel
import net.moesli.scan7.multiplayer.nearby.TransportStatus
import net.moesli.scan7.share.GuestInfo
import net.moesli.scan7.share.HostInfo
import net.moesli.scan7.share.RefusalUi
import net.moesli.scan7.share.ShareText
import net.moesli.scan7.ui.components.PlayerAvatar
import net.moesli.scan7.ui.components.PrimaryButton
import net.moesli.scan7.ui.components.Scan7BottomSheet
import net.moesli.scan7.ui.components.Scan7ConfirmDialog
import net.moesli.scan7.ui.components.Scan7TextField
import net.moesli.scan7.ui.components.SecondaryButton
import net.moesli.scan7.ui.components.SectionLabel
import net.moesli.scan7.ui.components.WarningButton
import net.moesli.scan7.ui.text.resolve
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/** QR modules of [text] (no quiet zone; the caller draws the light frame). */
fun qrMatrix(text: String): BitMatrix =
    QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))

/** A QR code drawn with Canvas: dark modules on a light square (scannable on the dark theme). */
@Composable
fun QrCode(text: String, description: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { qrMatrix(text) }
    val colors = Scan7Theme.colors
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .background(colors.text, RoundedCornerShape(Scan7Radii.card))
            .padding(Scan7Spacing.m)
            .semantics { contentDescription = description },
    ) {
        Canvas(Modifier.aspectRatio(1f).fillMaxWidth()) {
            val cell = size.width / matrix.width
            for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
                if (matrix[x, y]) drawRect(colors.ground, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
            }
        }
    }
}

/** Faded look of a player the host can't pick in "You are". */
private const val DISABLED_ALPHA = 0.45f

/**
 * Share sheet "You are": the phone ("Dora's phone") of the other connected guest that already is
 * player [id], or `null` when the host may pick them (docs/dev/MULTI_DEVICE.md §2, Q-2).
 */
fun takenByPhone(host: HostInfo, id: Long, players: Map<Long, Player>): UiText? =
    host.guests.firstOrNull { it.connected && it.me == id }?.let { ShareText.phone(it.label(players)) }

/**
 * Host: "Share this game" (docs/dev/MULTI_DEVICE.md §2, P2): the QR + short code, the connected phones
 * (who they are, whom they scan, online / offline, Remove) and Stop sharing. Needs the design pass.
 */
@Composable
fun ShareSheet(
    host: HostInfo?,
    players: Map<Long, Player>,
    radioAvailable: Boolean,
    onRemove: (DeviceInfo) -> Unit,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
    /** The host says which player it is (names its phone "Philip's phone"); [seated] = the table, in order. */
    seated: List<Player> = emptyList(),
    onClaimSelf: (Long) -> Unit = {},
    /** The radio lacks permissions: ask again and restart sharing (only without [radioPanel]). */
    onAllow: () -> Unit = {},
    /** The radio's state, its fixes and the technical details ([RadioPanel]); `null` = the short built-in lines. */
    radioPanel: (@Composable () -> Unit)? = null,
) {
    val colors = Scan7Theme.colors
    var removing by remember { mutableStateOf<DeviceInfo?>(null) }
    var stopping by remember { mutableStateOf(false) }
    Scan7BottomSheet(onDismiss = onDismiss) { sheet ->
        Column(
            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Scan7Spacing.screenMargin, vertical = Scan7Spacing.s),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.share_action), color = colors.text, style = Scan7Type.headline16, modifier = Modifier.semantics { heading() })
                BetaTag()
            }
            if (host == null) {
                Text(stringResource(if (radioAvailable) R.string.share_starting else R.string.share_no_radio), color = colors.textMuted, style = Scan7Type.text15)
                return@Column
            }
            QrCode(host.link.toUri(), stringResource(R.string.share_qr_description), Modifier.widthIn(max = 260.dp).fillMaxWidth())
            Text(stringResource(R.string.share_hint), color = colors.textMuted, style = Scan7Type.text12)
            Text(stringResource(R.string.share_code, host.link.sessionId.take(6).uppercase()), color = colors.text, style = Scan7Type.text15)
            if (radioPanel != null) {
                radioPanel()
            } else {
                when (host.transport) {
                    is TransportStatus.MissingPermissions -> {
                        Text(stringResource(R.string.radio_permissions_missing), color = colors.warning, style = Scan7Type.text12)
                        PrimaryButton(stringResource(R.string.action_allow), onAllow, Modifier.fillMaxWidth())
                    }
                    is TransportStatus.Failed -> Text(stringResource(R.string.share_radio_failed), color = colors.warning, style = Scan7Type.text12)
                    else -> Unit
                }
            }
            if (seated.isNotEmpty()) {
                SectionLabel(stringResource(R.string.share_you_are), Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    seated.forEach { p ->
                        val selected = host.self.me == p.id
                        // Another connected phone is this player: not the host's to take (Q-2), "Dora's phone".
                        val takenBy = takenByPhone(host, p.id, players)?.resolve()
                        val description = if (takenBy != null) {
                            stringResource(R.string.share_you_are_taken, p.name, takenBy)
                        } else {
                            stringResource(R.string.share_you_are_player, p.name)
                        }
                        // Avatar + name: the avatars alone don't tell who is who.
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(Scan7Spacing.xxs),
                            modifier = Modifier
                                .width(72.dp)
                                .border(2.dp, if (selected) colors.accent else colors.line, RoundedCornerShape(Scan7Radii.iconButton))
                                .selectable(selected = selected, enabled = takenBy == null, role = Role.RadioButton) { onClaimSelf(p.id) }
                                .clearAndSetSemantics {
                                    contentDescription = description
                                    if (takenBy != null) disabled()
                                }
                                .alpha(if (takenBy != null) DISABLED_ALPHA else 1f)
                                .padding(vertical = Scan7Spacing.s, horizontal = Scan7Spacing.xxs),
                        ) {
                            PlayerAvatar(p.avatar, 36.dp)
                            Text(
                                p.name,
                                color = if (selected) colors.accent else colors.text,
                                style = Scan7Type.text12,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (takenBy != null) {
                                Text(takenBy, color = colors.textMuted, style = Scan7Type.text12, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            val connected = host.guests.count { it.connected }
            SectionLabel(
                if (host.guests.isEmpty()) stringResource(R.string.share_no_phones) else pluralStringResource(R.plurals.share_phones, connected, connected),
                Modifier.fillMaxWidth(),
            )
            host.guests.forEach { d -> PhoneRow(d, players, onRemove = { removing = d }) }
            WarningButton(stringResource(R.string.share_stop), { stopping = true }, Modifier.fillMaxWidth(), height = Scan7Spacing.minTouch + 8.dp)
        }
        removing?.let { d ->
            val name = ShareText.phone(d.label(players)).resolve()
            Scan7ConfirmDialog(
                title = stringResource(R.string.share_remove_title, name),
                confirmLabel = stringResource(R.string.action_remove),
                body = stringResource(R.string.share_remove_body),
                destructive = true,
                onConfirm = {
                    removing = null
                    onRemove(d)
                },
                onCancel = { removing = null },
            )
        }
        if (stopping) {
            Scan7ConfirmDialog(
                title = stringResource(R.string.share_stop_title),
                confirmLabel = stringResource(R.string.share_stop),
                body = stringResource(R.string.share_stop_body),
                destructive = true,
                onConfirm = {
                    stopping = false
                    sheet.hideThen(onStop)
                },
                onCancel = { stopping = false },
            )
        }
    }
}

@Composable
private fun PhoneRow(d: DeviceInfo, players: Map<Long, Player>, onRemove: () -> Unit) {
    val colors = Scan7Theme.colors
    val name = ShareText.phone(d.label(players)).resolve()
    val scans = d.scans.mapNotNull { players[it]?.name }
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        d.me?.let { players[it] }?.let { PlayerAvatar(it.avatar, 36.dp) } ?: Box(Modifier.size(36.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = colors.text, style = Scan7Type.text15, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (scans.isEmpty()) stringResource(R.string.share_scans_nobody) else stringResource(R.string.share_scans, scans.joinToString(", ")),
                color = colors.textMuted,
                style = Scan7Type.text12,
                maxLines = 2,
            )
        }
        Text(
            stringResource(if (d.connected) R.string.share_online else R.string.share_offline),
            color = if (d.connected) colors.accent else colors.textMuted,
            style = Scan7Type.tag10,
        )
        SecondaryButton(
            stringResource(R.string.action_remove),
            onRemove,
            height = Scan7Spacing.minTouch,
            cornerRadius = Scan7Radii.iconButton,
            textStyle = Scan7Type.text12,
            contentDescription = stringResource(R.string.share_remove_phone, name),
        )
    }
}

/**
 * Guest: "Who are you? · Who do you scan?" as a full screen (header + Back, scrolling lists, Done
 * at the bottom like the setup screens; as a sheet the two lists outgrew the screen and it kept
 * re-anchoring). "Me" is ticked as scanned; players another phone scans (or a "me" another phone
 * already is) show it, and taking them over asks first. "Just helping" needs a name. [onDone] gets
 * local ids.
 */
@Composable
fun ClaimScreen(
    guest: GuestInfo,
    onDone: (me: Long?, scans: List<Long>, helperName: String?, force: Boolean) -> Unit,
    onDismiss: () -> Unit,
    /** Leave the game (the caller confirms first); `null` hides it. */
    onLeave: (() -> Unit)? = null,
    /**
     * "Add me to the game" (+ extra players to scan, local ids): offered when this phone joined with a
     * profile and isn't a player yet (the host found no match); `null` hides it.
     */
    onAddMe: ((scans: List<Long>) -> Unit)? = null,
) {
    val colors = Scan7Theme.colors
    val players = guest.players.values.sortedBy { it.name.lowercase() }
    val othersMe: Map<Long, DeviceLabel?> = guest.othersMe.mapValues { (_, d) -> guest.labels[d.deviceId] }
    var me by rememberSaveable { mutableStateOf(guest.myPlayer ?: -1L) }
    var helping by rememberSaveable { mutableStateOf(guest.me?.helperName != null) }
    var helperName by rememberSaveable { mutableStateOf(guest.me?.helperName.orEmpty()) }
    var scans by rememberSaveable { mutableStateOf(guest.myScans.toList()) }
    var confirm by remember { mutableStateOf(false) }
    val profile = guest.profile?.takeIf { onAddMe != null && guest.myPlayer == null }
    var addMe by rememberSaveable { mutableStateOf(false) }
    val conflicts = if (addMe) emptyList() else scans.filter { it in guest.scannedBy } + listOfNotNull(me.takeIf { it in othersMe })
    val ready = addMe || (me >= 0 && !helping) || (helping && helperName.isNotBlank())
    val submit = { force: Boolean ->
        // Extra players another phone scans stay with it when adding (the host doesn't take them over).
        if (addMe && onAddMe != null) onAddMe(scans) else onDone(me.takeIf { !helping && it >= 0 }, scans, helperName.trim().takeIf { helping }, force)
        onDismiss()
    }
    BackHandler(onBack = onDismiss)
    Column(
        modifier = Modifier
            .fillMaxSize()
            // Drawn over the round screen: take every touch so none reaches the cards below.
            .pointerInput(Unit) {}
            .background(colors.ground)
            .centeredMaxWidth()
            .padding(horizontal = Scan7Spacing.screenMargin),
    ) {
        ScreenHeader(title = stringResource(R.string.claim_screen_title), onBack = onDismiss, modifier = Modifier.headerInsets())
        ContentWithBottomBar(
            bottomBar = {
                if (helping && helperName.isBlank()) {
                    Text(stringResource(R.string.claim_helper_name_missing), color = colors.textMuted, style = Scan7Type.text12, modifier = Modifier.padding(bottom = Scan7Spacing.s))
                }
                PrimaryButton(
                    stringResource(R.string.action_done),
                    { if (conflicts.isNotEmpty()) confirm = true else submit(false) },
                    Modifier.fillMaxWidth(),
                    enabled = ready,
                )
            },
        ) { bottomPadding ->
            Column(
                verticalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(top = Scan7Spacing.l, bottom = Scan7Spacing.l + bottomPadding),
            ) {
                // This phone's player isn't in the host's game any more (a new game without them): ask again.
                val formerMe = guest.formerMe.takeIf { guest.myPlayer == null }
                Text(
                    stringResource(if (formerMe != null) R.string.claim_title_again else R.string.claim_title),
                    color = colors.text,
                    style = Scan7Type.headline16,
                    modifier = Modifier.semantics { heading() },
                )
                if (formerMe != null) {
                    Text(stringResource(R.string.claim_not_in_game, formerMe), color = colors.textMuted, style = Scan7Type.text13)
                }
                // Joined with a profile the host didn't find at the table: join as a new player, or say who you are.
                if (profile != null) {
                    ChoiceRow(Player(-1, profile.name, profile.avatar), selected = addMe, note = stringResource(R.string.claim_add_me_note), label = stringResource(R.string.claim_add_me)) {
                        addMe = true
                        helping = false
                        me = -1L
                    }
                    Text(
                        stringResource(R.string.claim_one_of_these),
                        color = colors.textMuted,
                        style = Scan7Type.text13,
                        modifier = Modifier.padding(top = Scan7Spacing.s),
                    )
                }
                players.forEach { p ->
                    ChoiceRow(p, selected = !addMe && !helping && me == p.id, note = if (p.id in othersMe) stringResource(R.string.claim_is, p.name) else null) {
                        if (!helping && me != p.id && p.id !in scans) scans = scans + p.id
                        helping = false
                        addMe = false
                        me = p.id
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(selected = helping, role = Role.RadioButton) {
                            helping = true
                            addMe = false
                        },
                ) {
                    RadioButton(selected = helping, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = colors.accent))
                    Text(stringResource(R.string.claim_helping), color = colors.text, style = Scan7Type.text15, modifier = Modifier.padding(start = Scan7Spacing.s))
                }
                if (helping) {
                    Scan7TextField(helperName, { helperName = it.take(24) }, Modifier.fillMaxWidth(), placeholder = stringResource(R.string.claim_helper_name))
                }
                Text(
                    stringResource(R.string.claim_scans_title),
                    color = colors.text,
                    style = Scan7Type.headline16,
                    modifier = Modifier.padding(top = Scan7Spacing.m).semantics { heading() },
                )
                players.forEach { p ->
                    val by = guest.scannedBy[p.id]?.let { guest.labels[it.deviceId] }
                    CheckRow(p, checked = p.id in scans, note = by?.let { stringResource(R.string.claim_scanned_by, ShareText.phone(it).resolve()) }) {
                        scans = if (p.id in scans) scans - p.id else scans + p.id
                    }
                }
                // Like the host's "Stop sharing": the way out, at the end of the list.
                if (onLeave != null) {
                    WarningButton(
                        stringResource(R.string.menu_leave),
                        onLeave,
                        Modifier
                            .fillMaxWidth()
                            .padding(top = Scan7Spacing.l),
                        height = Scan7Spacing.minTouch + 8.dp,
                    )
                }
            }
        }
    }
    // The other phone let go (unticked, left, was removed) while the dialog asks: nothing to take over any more.
    val conflictsGone = confirm && conflicts.isEmpty()
    LaunchedEffect(conflictsGone) {
        if (conflictsGone) {
            confirm = false
            submit(false)
        }
    }
    if (confirm && !conflictsGone) {
        val first = conflicts.first()
        val who = guest.scannedBy[first]?.let { guest.labels[it.deviceId] } ?: othersMe[first]
        Scan7ConfirmDialog(
            title = stringResource(R.string.claim_take_over_title, conflicts.mapNotNull { guest.players[it]?.name }.distinct().joinToString(", ")),
            confirmLabel = stringResource(R.string.claim_take_over_action),
            body = stringResource(R.string.claim_take_over_body, ShareText.phone(who).resolve()),
            onConfirm = {
                confirm = false
                submit(true)
            },
            onCancel = { confirm = false },
        )
    }
}

@Composable
private fun ChoiceRow(p: Player, selected: Boolean, note: String?, label: String = p.name, onClick: () -> Unit) {
    val colors = Scan7Theme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = colors.accent))
        PlayerAvatar(p.avatar, 32.dp)
        Column(Modifier.weight(1f)) {
            Text(label, color = colors.text, style = Scan7Type.text15, maxLines = 1, overflow = TextOverflow.Ellipsis)
            note?.let { Text(it, color = colors.textMuted, style = Scan7Type.text12, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun CheckRow(p: Player, checked: Boolean, note: String?, onToggle: () -> Unit) {
    val colors = Scan7Theme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() }),
    ) {
        Checkbox(checked = checked, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = colors.accent, checkmarkColor = colors.onAccent))
        PlayerAvatar(p.avatar, 32.dp)
        Column(Modifier.weight(1f)) {
            Text(p.name, color = colors.text, style = Scan7Type.text15, maxLines = 1, overflow = TextOverflow.Ellipsis)
            note?.let { Text(it, color = colors.textMuted, style = Scan7Type.text12, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** A guest's refused action, explained ("Already scored by Anna's phone"). */
@Composable
fun RefusalDialog(refusal: RefusalUi, roundClosed: Boolean, onDismiss: () -> Unit) {
    Scan7ConfirmDialog(
        title = ShareText.refusal(refusal.reject.reason, refusal.by, roundClosed).resolve(),
        confirmLabel = stringResource(R.string.refusal_ok),
        onConfirm = onDismiss,
        onCancel = onDismiss,
    )
}
