package net.moesli.scan7.ui.home

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import net.moesli.scan7.R
import net.moesli.scan7.ui.components.DialogPanel
import net.moesli.scan7.ui.components.GlobeIcon
import net.moesli.scan7.ui.components.IconButton
import net.moesli.scan7.ui.components.InfoIcon
import net.moesli.scan7.ui.components.MenuIcon
import net.moesli.scan7.ui.components.PaletteIcon
import net.moesli.scan7.ui.components.PersonIcon
import net.moesli.scan7.ui.components.PressDim
import net.moesli.scan7.ui.components.Scan7Dialog
import net.moesli.scan7.ui.text.AppLanguage
import net.moesli.scan7.ui.text.AppLocales
import net.moesli.scan7.ui.theme.Scan7Radii
import net.moesli.scan7.ui.theme.Scan7Spacing
import net.moesli.scan7.ui.theme.Scan7Theme
import net.moesli.scan7.ui.theme.Scan7Type

/**
 * ⋮ in the Home header (same 48 dp button as the round screen's menu): the plain M3 [DropdownMenu]
 * with [DropdownMenuItem]s (icon + label, 48 dp rows, menu semantics), restyled with the tokens:
 * **My profile** ([onProfile], builds with multiplayer), **Theme** (opens [ThemeSheet]),
 * **Language**, a divider, **About & licenses** ([onAbout], which also shows the version).
 *
 * Language on API 33+ opens Android's own per-app language screen (the same setting [AppLocales]
 * writes through LocaleManager; the system recreates the activity in the new language). Below 33,
 * or if a device has no such screen, it opens [LanguageDialog].
 */
@Composable
fun HomeMenuButton(
    onAbout: () -> Unit,
    modifier: Modifier = Modifier,
    /** "My profile" (multiplayer: who uses this phone); `null` hides it (no multiplayer in this build). */
    onProfile: (() -> Unit)? = null,
) {
    val colors = Scan7Theme.colors
    val context = LocalContext.current
    val activity = LocalActivity.current
    var expanded by remember { mutableStateOf(false) }
    var showTheme by rememberSaveable { mutableStateOf(false) }
    var showLanguage by rememberSaveable { mutableStateOf(false) }
    if (showTheme) ThemeSheet(onDismiss = { showTheme = false })
    if (showLanguage) {
        LanguageDialog(
            current = remember { AppLocales.current(context) },
            onPick = { language ->
                showLanguage = false
                activity?.let { AppLocales.set(it, language) }
            },
            onDismiss = { showLanguage = false },
        )
    }
    Box(modifier) {
        IconButton(onClick = { expanded = true }, contentDescription = stringResource(R.string.home_more_options)) { MenuIcon(colors.text) }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            offset = DpOffset(0.dp, Scan7Spacing.xs),
            shape = RoundedCornerShape(Scan7Radii.iconButton),
            containerColor = colors.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(1.5.dp, colors.line),
            modifier = Modifier.widthIn(min = 220.dp),
        ) {
            if (onProfile != null) {
                MenuItem(stringResource(R.string.profile_title), { PersonIcon(colors.text) }) {
                    expanded = false
                    onProfile()
                }
            }
            MenuItem(stringResource(R.string.theme_title), { PaletteIcon(colors.text) }) {
                expanded = false
                showTheme = true
            }
            MenuItem(stringResource(R.string.language_title), { GlobeIcon(colors.text) }) {
                expanded = false
                if (!openSystemLanguageSettings(context)) showLanguage = true
            }
            HorizontalDivider(color = colors.lineSubtle, modifier = Modifier.padding(vertical = Scan7Spacing.xs))
            MenuItem(stringResource(R.string.about_title), { InfoIcon(colors.text) }) {
                expanded = false
                onAbout()
            }
        }
    }
}

/**
 * API 33+: Android's per-app language screen for this app (Settings > Apps > Scan7 > Language).
 * `false` below 33 or when the device has no such screen (then the app shows its own dialog).
 */
private fun openSystemLanguageSettings(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 33) return false
    val intent = Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null))
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

/** One [DropdownMenuItem]: [icon] + [label] in DM Mono 15, text colour. */
@Composable
private fun MenuItem(label: String, icon: @Composable () -> Unit, onClick: () -> Unit) {
    val colors = Scan7Theme.colors
    DropdownMenuItem(
        text = { Text(label, style = Scan7Type.text15, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        onClick = onClick,
        leadingIcon = icon,
        colors = MenuDefaults.itemColors(textColor = colors.text, leadingIconColor = colors.text),
        contentPadding = PaddingValues(horizontal = Scan7Spacing.l),
    )
}

/**
 * The app language below API 33 (no system per-app language screen there): an M3 simple dialog,
 * the title and one radio row per [AppLanguage] (System default / English / Deutsch). A tap picks
 * at once ([onPick]); Back and the scrim cancel ([onDismiss]).
 */
@Composable
internal fun LanguageDialog(
    current: AppLanguage,
    onPick: (AppLanguage) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(R.string.language_title)
    Scan7Dialog(onDismiss = onDismiss, modifier = modifier.semantics { paneTitle = title }) {
        LanguageContent(title, current, onPick, requestFocus = true)
    }
}

@Composable
private fun LanguageContent(title: String, current: AppLanguage, onPick: (AppLanguage) -> Unit, requestFocus: Boolean = false) {
    val colors = Scan7Theme.colors
    val focus = remember { FocusRequester() }
    if (requestFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Text(
        title,
        color = colors.text,
        style = Scan7Type.buttonName,
        modifier = Modifier
            .focusRequester(focus)
            .focusable()
            .semantics { heading() },
    )
    Column(Modifier.selectableGroup()) {
        for (language in AppLanguage.entries) {
            val chosen = language == current
            Row(
                horizontalArrangement = Arrangement.spacedBy(Scan7Spacing.m),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Scan7Spacing.minTouch + Scan7Spacing.s)
                    .clip(RoundedCornerShape(Scan7Radii.iconButton))
                    .selectable(
                        selected = chosen,
                        interactionSource = null,
                        indication = PressDim,
                        role = Role.RadioButton,
                        onClick = { onPick(language) },
                    ),
            ) {
                RadioButton(
                    selected = chosen,
                    // The row is the selectable and carries the semantics.
                    onClick = null,
                    colors = RadioButtonDefaults.colors(selectedColor = colors.accent, unselectedColor = colors.textMuted),
                )
                Text(
                    stringResource(language.label),
                    color = if (chosen) colors.accentText else colors.text,
                    style = Scan7Type.text15,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Preview(widthDp = 390)
@Composable
private fun LanguageDialogPreview() {
    Scan7Theme {
        Column(Modifier.background(Scan7Theme.colors.ground).padding(Scan7Spacing.xl)) {
            DialogPanel { LanguageContent(stringResource(R.string.language_title), AppLanguage.GERMAN, {}) }
        }
    }
}
