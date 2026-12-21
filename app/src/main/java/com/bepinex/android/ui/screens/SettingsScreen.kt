package com.bepinex.android.ui.screens

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bepinex.android.R
import com.bepinex.android.fusion.ToastHookGuard
import com.bepinex.android.settings.AppSettings
import com.bepinex.android.ui.theme.GlassAlertDialog
import com.bepinex.android.ui.theme.LiquidGlassBarShape
import com.bepinex.android.ui.theme.glassContainerColor
import com.bepinex.android.ui.theme.glassSurface
import com.bepinex.android.ui.theme.glassTopBarColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class MaintenanceAction {
    CLEAR_BEPINEX,
    CLEAR_DOTNET,
    CLEAR_LIBUNITY,
    COPY_RESOURCES
}

/** Settings screen with appearance, in-game options, and maintenance actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    listState: LazyListState,
    themeMode: AppSettings.ThemeMode,
    language: AppSettings.Language,
    dynamicColor: Boolean,
    liquidGlass: Boolean,
    animationDisabled: Boolean,
    floatingLogInGame: Boolean,
    floatingModMenu: Boolean,
    useUnstrippedLibUnity: Boolean,
    disableTieredCompilation: Boolean,
    onNavigateToAbout: () -> Unit,
    onThemeChanged: (AppSettings.ThemeMode) -> Unit,
    onLanguageChanged: (AppSettings.Language) -> Unit,
    onDynamicColorChanged: (Boolean) -> Unit,
    onLiquidGlassChanged: (Boolean) -> Unit,
    onAnimationDisabledChanged: (Boolean) -> Unit,
    onFloatingLogInGameChanged: (Boolean) -> Unit,
    onFloatingModMenuChanged: (Boolean) -> Unit,
    onUseUnstrippedLibUnityChanged: (Boolean) -> Unit,
    onDisableTieredCompilationChanged: (Boolean) -> Unit,
    onClearBepInEx: () -> Unit,
    onClearDotnet: () -> Unit,
    onClearLibUnity: () -> Unit,
    onCopyGameResources: () -> Unit,
    isLanguageIncompleteShown: Boolean,
    onLanguageIncompleteShown: () -> Unit,
    onReplayOnboarding: () -> Unit = {}
) {
    var showThemeDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var maintenanceAction by remember { mutableStateOf<MaintenanceAction?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    val completedMessage = stringResource(R.string.done)

    fun reportMaintenanceAction(action: MaintenanceAction) {
        when (action) {
            MaintenanceAction.CLEAR_BEPINEX -> onClearBepInEx()
            MaintenanceAction.CLEAR_DOTNET -> onClearDotnet()
            MaintenanceAction.CLEAR_LIBUNITY -> onClearLibUnity()
            MaintenanceAction.COPY_RESOURCES -> onCopyGameResources()
        }
        maintenanceAction = null
        scope.launch { snackbarHostState.showSnackbar(completedMessage) }
    }

    Scaffold(
        containerColor = glassContainerColor(MaterialTheme.colorScheme.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                modifier = Modifier.glassSurface(LiquidGlassBarShape),
                title = {
                    Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold)
                },
                windowInsets = WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Top
                ),
                colors = glassTopBarColors()
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                state = listState,
                modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)
            ) {
                item { SettingsSectionHeader(stringResource(R.string.settings_section_appearance)) }
                item {
                    SettingListItem(
                        first = true,
                        title = stringResource(R.string.settings_theme),
                        summary = themeLabel(themeMode),
                        icon = { Icon(Icons.Outlined.Palette, contentDescription = null) },
                        onClick = { showThemeDialog = true }
                    )
                }
                item {
                    SettingListItem(
                        title = stringResource(R.string.settings_language),
                        summary = languageLabel(language),
                        icon = { Icon(Icons.Outlined.Language, contentDescription = null) },
                        onClick = { showLanguageDialog = true }
                    )
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    item {
                        SettingListItem(
                            title = stringResource(R.string.settings_dynamic_color),
                            summary = stringResource(R.string.settings_dynamic_color_desc),
                            icon = { Icon(Icons.Outlined.ColorLens, contentDescription = null) },
                            checked = dynamicColor,
                            onClick = { onDynamicColorChanged(!dynamicColor) }
                        )
                    }
                }
                if (AppSettings.supportsLiquidGlass()) {
                    item {
                        SettingListItem(
                            title = stringResource(R.string.settings_liquid_glass),
                            summary = stringResource(R.string.settings_liquid_glass_desc),
                            icon = { Icon(Icons.Outlined.BlurOn, contentDescription = null) },
                            checked = liquidGlass,
                            onClick = { onLiquidGlassChanged(!liquidGlass) }
                        )
                    }
                }
                item {
                    SettingListItem(
                        last = true,
                        title = stringResource(R.string.settings_animation_disabled),
                        summary = stringResource(R.string.settings_animation_disabled_desc),
                        icon = { Icon(Icons.Outlined.Animation, contentDescription = null) },
                        checked = animationDisabled,
                        onClick = { onAnimationDisabledChanged(!animationDisabled) }
                    )
                }

                item { SettingsSectionHeader(stringResource(R.string.settings_section_ingame)) }
                item {
                    SettingListItem(
                        first = true,
                        title = stringResource(R.string.settings_floating_log),
                        summary = stringResource(R.string.settings_floating_log_desc),
                        icon = { Icon(Icons.Outlined.Terminal, contentDescription = null) },
                        checked = floatingLogInGame,
                        onClick = { onFloatingLogInGameChanged(!floatingLogInGame) }
                    )
                }
                item {
                    SettingListItem(
                        title = stringResource(R.string.settings_floating_mod_menu),
                        summary = stringResource(R.string.settings_floating_mod_menu_desc),
                        icon = { Icon(Icons.Outlined.Widgets, contentDescription = null) },
                        checked = floatingModMenu,
                        onClick = { onFloatingModMenuChanged(!floatingModMenu) }
                    )
                }
                item {
                    SettingListItem(
                        title = stringResource(R.string.settings_unstripped_libunity),
                        summary = stringResource(R.string.settings_unstripped_libunity_desc),
                        icon = { Icon(Icons.Outlined.Code, contentDescription = null) },
                        checked = useUnstrippedLibUnity,
                        onClick = { onUseUnstrippedLibUnityChanged(!useUnstrippedLibUnity) }
                    )
                }
                item {
                    SettingListItem(
                        last = true,
                        title = stringResource(R.string.settings_disable_tiered_jit),
                        summary = stringResource(R.string.settings_disable_tiered_jit_desc),
                        icon = { Icon(Icons.Outlined.Memory, contentDescription = null) },
                        checked = disableTieredCompilation,
                        onClick = { onDisableTieredCompilationChanged(!disableTieredCompilation) }
                    )
                }

                item { SettingsSectionHeader(stringResource(R.string.settings_section_maintenance)) }
                if (Build.VERSION.SDK_INT > Build.VERSION_CODES.S) {
                    item {
                        SettingListItem(
                            first = true,
                            title = stringResource(R.string.settings_reset_toast_hooks),
                            summary = stringResource(R.string.settings_reset_toast_hooks_desc),
                            icon = { Icon(Icons.Outlined.Restore, contentDescription = null) },
                            onClick = {
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        runCatching { ToastHookGuard.reset(context.noBackupFilesDir) }
                                    }
                                    snackbarHostState.showSnackbar(
                                        if (result.isSuccess) completedMessage
                                        else context.getString(R.string.settings_reset_toast_hooks_failed)
                                    )
                                }
                            }
                        )
                    }
                }
                item {
                    MaintenanceItem(
                        first = Build.VERSION.SDK_INT <= Build.VERSION_CODES.S,
                        title = stringResource(R.string.settings_clear_bepinex),
                        summary = stringResource(R.string.settings_clear_bepinex_desc),
                        icon = Icons.Outlined.DeleteForever,
                        onClick = { maintenanceAction = MaintenanceAction.CLEAR_BEPINEX }
                    )
                }
                item {
                    MaintenanceItem(
                        title = stringResource(R.string.settings_clear_dotnet),
                        summary = stringResource(R.string.settings_clear_dotnet_desc),
                        icon = Icons.Outlined.Delete,
                        onClick = { maintenanceAction = MaintenanceAction.CLEAR_DOTNET }
                    )
                }
                item {
                    MaintenanceItem(
                        title = stringResource(R.string.settings_clear_libunity),
                        summary = stringResource(R.string.settings_clear_libunity_desc),
                        icon = Icons.Outlined.Delete,
                        onClick = { maintenanceAction = MaintenanceAction.CLEAR_LIBUNITY }
                    )
                }
                item {
                    SettingListItem(
                        last = true,
                        title = stringResource(R.string.settings_copy_resources),
                        summary = stringResource(R.string.settings_copy_resources_desc),
                        icon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                        onClick = { maintenanceAction = MaintenanceAction.COPY_RESOURCES }
                    )
                }

                item { SettingsSectionHeader(stringResource(R.string.settings_about)) }
                item {
                    SettingListItem(
                        first = true,
                        title = stringResource(R.string.settings_onboarding),
                        summary = stringResource(R.string.settings_onboarding_desc),
                        icon = { Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = null) },
                        onClick = onReplayOnboarding
                    )
                }
                item {
                    SettingListItem(
                        last = true,
                        title = stringResource(R.string.settings_about),
                        icon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                        onClick = onNavigateToAbout
                    )
                }
            }
        }
    }

    if (showThemeDialog) {
        SelectionDialog(
            title = stringResource(R.string.settings_theme),
            selected = themeMode,
            options = listOf(
                AppSettings.ThemeMode.DARK to stringResource(R.string.theme_dark),
                AppSettings.ThemeMode.LIGHT to stringResource(R.string.theme_light),
                AppSettings.ThemeMode.SYSTEM to stringResource(R.string.theme_system)
            ),
            onDismiss = { showThemeDialog = false },
            onSelected = { onThemeChanged(it); showThemeDialog = false }
        )
    }

    if (showLanguageDialog) {
        SelectionDialog(
            title = stringResource(R.string.settings_language),
            selected = language,
            options = listOf(
                AppSettings.Language.SYSTEM to stringResource(R.string.lang_system),
                AppSettings.Language.ENGLISH to stringResource(R.string.lang_english),
                AppSettings.Language.CHINESE to stringResource(R.string.lang_chinese),
                AppSettings.Language.CHINESE_TW to stringResource(R.string.lang_chinese_tw),
                AppSettings.Language.JAPANESE to stringResource(R.string.lang_japanese),
                AppSettings.Language.KOREAN to stringResource(R.string.lang_korean),
                AppSettings.Language.RUSSIAN to stringResource(R.string.lang_russian),
                AppSettings.Language.PORTUGUESE to stringResource(R.string.lang_portuguese),
                AppSettings.Language.PORTUGUESE_BR to stringResource(R.string.lang_portuguese_br),
                AppSettings.Language.SPANISH to stringResource(R.string.lang_spanish),
                AppSettings.Language.GERMAN to stringResource(R.string.lang_german),
                AppSettings.Language.FRENCH to stringResource(R.string.lang_french),
                AppSettings.Language.ITALIAN to stringResource(R.string.lang_italian),
                AppSettings.Language.DUTCH to stringResource(R.string.lang_dutch),
                AppSettings.Language.ARABIC to stringResource(R.string.lang_arabic),
                AppSettings.Language.ARABIC_EG to stringResource(R.string.lang_arabic_eg),
                AppSettings.Language.ARABIC_SA to stringResource(R.string.lang_arabic_sa),
                AppSettings.Language.INDONESIAN to stringResource(R.string.lang_indonesian),
                AppSettings.Language.MALAY to stringResource(R.string.lang_malay),
                AppSettings.Language.MALAYALAM to stringResource(R.string.lang_malayalam),
                AppSettings.Language.THAI to stringResource(R.string.lang_thai),
                AppSettings.Language.TURKISH to stringResource(R.string.lang_turkish),
                AppSettings.Language.UKRAINIAN to stringResource(R.string.lang_ukrainian),
                AppSettings.Language.VENETIAN to stringResource(R.string.lang_venetian)
            ),
            onDismiss = { showLanguageDialog = false },
            onSelected = {
                onLanguageChanged(it)
                showLanguageDialog = false
            }
        )
    }

    maintenanceAction?.let { action ->
        val dialog = maintenanceDialog(action)
        GlassAlertDialog(
            onDismissRequest = { maintenanceAction = null },
            title = { Text(stringResource(dialog.title)) },
            text = { Text(stringResource(dialog.message)) },
            confirmButton = {
                TextButton(onClick = { reportMaintenanceAction(action) }) {
                    Text(
                        stringResource(R.string.confirm_yes),
                        color = if (dialog.destructive) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { maintenanceAction = null }) {
                    Text(stringResource(R.string.confirm_no))
                }
            }
        )
    }
}

private data class MaintenanceDialog(
    val title: Int,
    val message: Int,
    val destructive: Boolean
)

private fun maintenanceDialog(action: MaintenanceAction) = when (action) {
    MaintenanceAction.CLEAR_BEPINEX -> MaintenanceDialog(R.string.confirm_clear_bepinex_title, R.string.confirm_clear_bepinex_msg, true)
    MaintenanceAction.CLEAR_DOTNET -> MaintenanceDialog(R.string.confirm_clear_dotnet_title, R.string.confirm_clear_dotnet_msg, true)
    MaintenanceAction.CLEAR_LIBUNITY -> MaintenanceDialog(R.string.confirm_clear_libunity_title, R.string.confirm_clear_libunity_msg, true)
    MaintenanceAction.COPY_RESOURCES -> MaintenanceDialog(R.string.confirm_copy_resources_title, R.string.confirm_copy_resources_msg, false)
}

@Composable
private fun themeLabel(mode: AppSettings.ThemeMode) = when (mode) {
    AppSettings.ThemeMode.DARK -> stringResource(R.string.theme_dark)
    AppSettings.ThemeMode.LIGHT -> stringResource(R.string.theme_light)
    AppSettings.ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
}

@Composable
private fun languageLabel(language: AppSettings.Language) = when (language) {
    AppSettings.Language.SYSTEM -> stringResource(R.string.lang_system)
    AppSettings.Language.ENGLISH -> stringResource(R.string.lang_english)
    AppSettings.Language.CHINESE -> stringResource(R.string.lang_chinese)
    AppSettings.Language.CHINESE_TW -> stringResource(R.string.lang_chinese_tw)
    AppSettings.Language.JAPANESE -> stringResource(R.string.lang_japanese)
    AppSettings.Language.KOREAN -> stringResource(R.string.lang_korean)
    AppSettings.Language.RUSSIAN -> stringResource(R.string.lang_russian)
    AppSettings.Language.PORTUGUESE -> stringResource(R.string.lang_portuguese)
    AppSettings.Language.PORTUGUESE_BR -> stringResource(R.string.lang_portuguese_br)
    AppSettings.Language.SPANISH -> stringResource(R.string.lang_spanish)
    AppSettings.Language.GERMAN -> stringResource(R.string.lang_german)
    AppSettings.Language.FRENCH -> stringResource(R.string.lang_french)
    AppSettings.Language.ITALIAN -> stringResource(R.string.lang_italian)
    AppSettings.Language.DUTCH -> stringResource(R.string.lang_dutch)
    AppSettings.Language.ARABIC -> stringResource(R.string.lang_arabic)
    AppSettings.Language.ARABIC_EG -> stringResource(R.string.lang_arabic_eg)
    AppSettings.Language.ARABIC_SA -> stringResource(R.string.lang_arabic_sa)
    AppSettings.Language.INDONESIAN -> stringResource(R.string.lang_indonesian)
    AppSettings.Language.MALAY -> stringResource(R.string.lang_malay)
    AppSettings.Language.MALAYALAM -> stringResource(R.string.lang_malayalam)
    AppSettings.Language.THAI -> stringResource(R.string.lang_thai)
    AppSettings.Language.TURKISH -> stringResource(R.string.lang_turkish)
    AppSettings.Language.UKRAINIAN -> stringResource(R.string.lang_ukrainian)
    AppSettings.Language.VENETIAN -> stringResource(R.string.lang_venetian)
}

@Composable
private fun SettingsSectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 12.dp, top = 20.dp, bottom = 8.dp).semantics { heading() }
    )
}

@Composable
private fun SettingListItem(
    title: String,
    summary: String? = null,
    icon: @Composable () -> Unit,
    first: Boolean = false,
    last: Boolean = false,
    checked: Boolean? = null,
    onClick: () -> Unit
) {
    val top = if (first) 20.dp else 0.dp
    val bottom = if (last) 20.dp else 0.dp
    val interaction = if (checked != null) {
        Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = { onClick() })
    } else {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    }
    Surface(
        shape = RoundedCornerShape(top, top, bottom, bottom),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column {
            ListItem(
                headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
                supportingContent = summary?.let { { Text(it) } },
                leadingContent = icon,
                trailingContent = {
                    if (checked != null) {
                        // The row owns both the click target and the switch semantics.
                        Switch(checked = checked, onCheckedChange = null)
                    } else {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    }
                },
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                    leadingIconColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.fillMaxWidth().then(interaction)
            )
            if (!last) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = 56.dp, end = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f)
                )
            }
        }
    }
}

@Composable
private fun MaintenanceItem(
    title: String,
    summary: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    first: Boolean = false,
    onClick: () -> Unit
) {
    SettingListItem(
        title = title,
        first = first,
        summary = summary,
        icon = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        onClick = onClick
    )
}

@Composable
private fun <T> SelectionDialog(
    title: String,
    selected: T,
    options: List<Pair<T, String>>,
    onDismiss: () -> Unit,
    onSelected: (T) -> Unit
) {
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .selectable(selected = value == selected, role = Role.RadioButton) { onSelected(value) }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = value == selected, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.confirm_cancel)) }
        }
    )
}
