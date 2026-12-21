package com.bepinex.android.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.bepinex.android.R
import com.bepinex.android.modpack.ModpackManager
import com.bepinex.android.modpack.ModpackDetails
import com.bepinex.android.modpack.ModpackMeta
import com.bepinex.android.modpack.ModpackMod
import com.bepinex.android.ui.theme.GlassAlertDialog
import com.bepinex.android.ui.theme.GlassScrollToTopButton
import com.bepinex.android.ui.theme.LocalBackdrop
import com.bepinex.android.ui.theme.LocalLiquidGlass
import com.bepinex.android.ui.theme.GlassDialog
import com.bepinex.android.ui.theme.glassContainerColor
import com.bepinex.android.ui.theme.glassSurface
import com.bepinex.android.ui.theme.glassTopBarColors
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.io.File

/** Built alongside the directory snapshot, before it is published to Compose. */
internal class ModpackRows(val details: ModpackDetails) {
    val byName = details.mods.sortedWith(ModSortMode.DISPLAY_NAME.comparator)
    val categories = details.mods.mapNotNull { it.category?.takeIf(String::isNotBlank) }
        .distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
    val hasUncategorized = details.mods.any { it.category.isNullOrBlank() }
}

/**
 * Manage mods within a specific modpack and edit config files.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModpackDetailScreen(
    packageName: String,
    modpackName: String,
    rows: ModpackRows,
    onNavigateBack: () -> Unit,
    onAddMod: () -> Unit,
    onDeleteMod: (ModpackMod) -> Unit,
    onRenameMod: (ModpackMod, String) -> Unit,
    onSetModCategory: (ModpackMod, String?) -> Unit,
    onToggleMod: (ModpackMod, Boolean) -> Unit,
    onSetModsEnabled: (List<ModpackMod>, Boolean) -> Unit = { _, _ -> },
    onOpenConfig: (File) -> Unit,
    onViewLog: () -> Unit,
    onExportModpack: () -> Unit,
    onBrowseModFiles: () -> Unit = {},
    onImportDownloadDlls: (List<File>) -> Unit = {},
    onImportModsFromModpack: (sourceModpack: String, relativePaths: List<String>) -> Unit = { _, _ -> },
    isLoading: Boolean = false,
    loadFailed: Boolean = false,
    onRetry: () -> Unit = {}
) {
    val mods = rows.details.mods
    val configFiles = rows.details.configFiles
    val context = LocalContext.current
    val manager = remember { ModpackManager() }
    val scanScope = rememberCoroutineScope()
    var modPendingDelete by remember { mutableStateOf<ModpackMod?>(null) }
    var modPendingRename by remember { mutableStateOf<ModpackMod?>(null) }
    var modPendingCategory by remember { mutableStateOf<ModpackMod?>(null) }
    var sortMode by remember { mutableStateOf(ModSortMode.DISPLAY_NAME) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var categoryFilter by remember { mutableStateOf<ModCategoryFilter>(ModCategoryFilter.All) }
    var downloadCandidates by remember { mutableStateOf<List<File>>(emptyList()) }
    var selectedDownloadPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var scanningDownloads by remember { mutableStateOf(false) }
    var addMenuOpen by remember { mutableStateOf(false) }
    var otherModpacks by remember { mutableStateOf<List<ModpackMeta>>(emptyList()) }
    var importSourceName by remember { mutableStateOf<String?>(null) }
    var importSourceMods by remember { mutableStateOf<List<ModpackMod>>(emptyList()) }
    var selectedImportPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    val sortedMods = remember(rows, sortMode) {
        if (sortMode == ModSortMode.DISPLAY_NAME) rows.byName else mods.sortedWith(sortMode.comparator)
    }
    val categoryNames = rows.categories
    val hasUncategorized = rows.hasUncategorized
    val activeCategoryFilter = when (val filter = categoryFilter) {
        is ModCategoryFilter.Named ->
            if (filter.name in categoryNames) filter else ModCategoryFilter.All
        ModCategoryFilter.Uncategorized ->
            if (hasUncategorized) filter else ModCategoryFilter.All
        ModCategoryFilter.All -> filter
    }
    val categoryMods = remember(sortedMods, activeCategoryFilter) {
        if (activeCategoryFilter == ModCategoryFilter.All) sortedMods
        else sortedMods.filter { it.matchesCategory(activeCategoryFilter) }
    }
    val filteredMods = remember(categoryMods, searchQuery) {
        if (searchQuery.isBlank()) categoryMods else categoryMods.filter { it.matchesSearch(searchQuery) }
    }
    val filteredConfigs = remember(configFiles, searchQuery, activeCategoryFilter) {
        if (activeCategoryFilter != ModCategoryFilter.All) {
            emptyList()
        } else {
            if (searchQuery.isBlank()) configFiles else configFiles.filter { it.matchesSearch(searchQuery) }
        }
    }
    // Let the search field and filter controls finish their first layout before
    // constructing the visible cards. Subsequent edits must never hide the list.
    var rowsReady by remember { mutableStateOf(false) }
    if (!rowsReady && mods.isNotEmpty()) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            rowsReady = true
        }
    }
    val listState = rememberLazyListState()
    val showScrollToTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 120
        }
    }

    fun scanDownloads() {
        if (scanningDownloads) return
        scanningDownloads = true
        scanScope.launch {
            try {
                val existingNames = mods.map { it.file.name.lowercase() }.toSet()
                val found = withContext(Dispatchers.IO) {
                    manager.scanDownloadDlls(context)
                        .filter { it.name.lowercase() !in existingNames }
                }
                if (found.isEmpty()) {
                    android.widget.Toast.makeText(
                        context,
                        context.getString(R.string.modpack_scan_dlls_empty),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                } else {
                    downloadCandidates = found
                    selectedDownloadPaths = found.map { it.absolutePath }.toSet()
                }
            } finally {
                scanningDownloads = false
            }
        }
    }

    fun openImportFromModpack() {
        scanScope.launch {
            val packs = withContext(Dispatchers.IO) {
                manager.listModpacks(packageName).filter { it.name != modpackName }
            }
            if (packs.isEmpty()) {
                android.widget.Toast.makeText(
                    context,
                    context.getString(R.string.modpack_import_from_other_empty),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
                return@launch
            }
            otherModpacks = packs
            importSourceName = null
            importSourceMods = emptyList()
            selectedImportPaths = emptySet()
        }
    }

    fun selectImportSource(sourceName: String) {
        scanScope.launch {
            val entries = withContext(Dispatchers.IO) {
                manager.listModEntries(packageName, sourceName)
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, ModpackMod::displayName))
            }
            otherModpacks = emptyList()
            if (entries.isEmpty()) {
                android.widget.Toast.makeText(
                    context,
                    context.getString(R.string.modpack_import_from_other_no_mods),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
                return@launch
            }
            importSourceName = sourceName
            importSourceMods = entries
            selectedImportPaths = entries.map { it.relativePath }.toSet()
        }
    }

    val liquidGlass = LocalLiquidGlass.current
    val contentBackdrop = if (liquidGlass) rememberLayerBackdrop() else null
    val refractBackdrop = contentBackdrop?.let { rememberCombinedBackdrop(LocalBackdrop.current ?: it, it) }

    Scaffold(
        containerColor = glassContainerColor(MaterialTheme.colorScheme.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = modpackName,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onViewLog) {
                        Icon(
                            imageVector = Icons.Filled.Terminal,
                            contentDescription = stringResource(R.string.log_title)
                        )
                    }
                    IconButton(onClick = onExportModpack) {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = stringResource(R.string.modpack_export)
                        )
                    }
                    AddModActionsButton(
                        expanded = addMenuOpen,
                        onExpandedChange = { addMenuOpen = it },
                        scanning = scanningDownloads,
                        onManualImport = onAddMod,
                        onAutoScan = { scanDownloads() },
                        onImportFromModpack = { openImportFromModpack() }
                    )
                },
                windowInsets = WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Top
                ),
                modifier = Modifier.glassSurface(
                    RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
                ),
                colors = glassTopBarColors()
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
        ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 20.dp)
                .then(if (contentBackdrop != null) Modifier.layerBackdrop(contentBackdrop) else Modifier),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp)
        ) {
            item {
                BrowseModFilesCard(onClick = onBrowseModFiles)
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.installed_mods),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .semantics { heading() },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (mods.isNotEmpty()) {
                                Text(
                                    text = "${categoryMods.count { it.enabled }} / ${categoryMods.size}",
                                    modifier = Modifier
                                        .padding(start = 8.dp)
                                        .width(64.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (mods.isNotEmpty()) {
                            if (filteredMods.isNotEmpty()) {
                                val allEnabled = filteredMods.all { it.enabled }
                                TextButton(
                                    enabled = !isLoading,
                                    onClick = {
                                        if (allEnabled) {
                                            onSetModsEnabled(filteredMods, false)
                                        } else {
                                            onSetModsEnabled(
                                                filteredMods.filter { !it.enabled },
                                                true
                                            )
                                        }
                                    },
                                    modifier = Modifier.height(40.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text(
                                        stringResource(
                                            if (allEnabled) {
                                                R.string.modpack_mod_deselect_all
                                            } else {
                                                R.string.modpack_mod_select_all
                                            }
                                        )
                                    )
                                }
                            }
                            Box {
                                IconButton(onClick = { sortMenuOpen = true }) {
                                    Icon(
                                        imageVector = Icons.Filled.Sort,
                                        contentDescription = stringResource(R.string.modpack_mod_sort)
                                    )
                                }
                                DropdownMenu(
                                    expanded = sortMenuOpen,
                                    onDismissRequest = { sortMenuOpen = false }
                                ) {
                                    ModSortMode.entries.forEach { mode ->
                                        DropdownMenuItem(
                                            text = { Text(stringResource(mode.labelRes)) },
                                            onClick = {
                                                sortMode = mode
                                                sortMenuOpen = false
                                            },
                                            trailingIcon = if (sortMode == mode) {
                                                {
                                                    Icon(
                                                        imageVector = Icons.Filled.Check,
                                                        contentDescription = null
                                                    )
                                                }
                                            } else {
                                                null
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (mods.isNotEmpty()) {
                        ModSearchBar(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it }
                        )
                        if (categoryNames.isNotEmpty()) {
                            ModCategoryFilterRow(
                                selected = activeCategoryFilter,
                                categoryNames = categoryNames,
                                showUncategorized = hasUncategorized,
                                onSelect = { categoryFilter = it }
                            )
                        }
                    }
                }
            }

            if (loadFailed) {
                item {
                    Column(Modifier.fillMaxWidth().padding(24.dp)) {
                        Text(stringResource(R.string.runtime_operation_failed))
                        TextButton(onClick = onRetry) { Text(stringResource(R.string.market_retry)) }
                    }
                }
            } else if ((isLoading && mods.isEmpty()) || (!rowsReady && mods.isNotEmpty())) {
                item {
                    Text(stringResource(R.string.loading), modifier = Modifier.padding(24.dp))
                }
            } else if (mods.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .glassSurface(RoundedCornerShape(16.dp)),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = glassContainerColor(MaterialTheme.colorScheme.surfaceVariant)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Extension,
                                contentDescription = null,
                                modifier = Modifier.size(40.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.modpack_no_mods),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(16.dp))
                            com.bepinex.android.ui.liquid.LiquidButton(onClick = onAddMod) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = null
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.modpack_add_mod))
                            }
                        }
                    }
                }
            } else if (filteredMods.isEmpty() && filteredConfigs.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .glassSurface(RoundedCornerShape(16.dp)),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = glassContainerColor(MaterialTheme.colorScheme.surfaceVariant)
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.modpack_search_no_results),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 28.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(
                    items = filteredMods,
                    key = { it.file.absolutePath },
                    contentType = { "mod" }
                ) { mod ->
                    ModItemCard(
                        mod = mod,
                        enabled = !isLoading,
                        onToggle = { enabled -> onToggleMod(mod, enabled) },
                        onRename = { modPendingRename = mod },
                        onSetCategory = { modPendingCategory = mod },
                        onDelete = { modPendingDelete = mod }
                    )
                }
            }

            if (filteredConfigs.isNotEmpty() && (mods.isEmpty() || rowsReady)) {
                item {
                    Text(
                        text = stringResource(R.string.settings_section_config),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .semantics { heading() }
                    )
                }
                items(
                    items = filteredConfigs,
                    key = { it.absolutePath },
                    contentType = { "config" }
                ) { cfg ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .glassSurface(RoundedCornerShape(16.dp)),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = glassContainerColor(MaterialTheme.colorScheme.surfaceVariant)
                        ),
                        onClick = { onOpenConfig(cfg) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = cfg.name,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Filled.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
            if (scanningDownloads || isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
            ListScrollbar(
                listState = listState,
                itemLabels = remember(filteredMods, filteredConfigs, mods, searchQuery, activeCategoryFilter) {
                    buildList {
                        add("")
                        add("")
                        if (mods.isEmpty() || filteredMods.isEmpty()) {
                            add("")
                        } else {
                            addAll(filteredMods.map { it.displayName })
                        }
                        if (filteredConfigs.isNotEmpty()) {
                            add("")
                            addAll(filteredConfigs.map { it.name })
                        }
                    }
                },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(top = 12.dp, bottom = 12.dp, end = 2.dp)
            )
            GlassScrollToTopButton(
                visible = showScrollToTop,
                onClick = { scanScope.launch { listState.animateScrollToItem(0) } },
                backdrop = refractBackdrop,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 16.dp)
            )
        }
        }
    }

    modPendingDelete?.let { mod ->
        GlassAlertDialog(
            onDismissRequest = { modPendingDelete = null },
            title = { Text(stringResource(R.string.mod_file_browser_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.mod_file_browser_delete_message,
                        mod.displayName
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteMod(mod)
                        modPendingDelete = null
                    }
                ) {
                    Text(
                        text = stringResource(R.string.confirm_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { modPendingDelete = null }) {
                    Text(stringResource(R.string.confirm_cancel))
                }
            }
        )
    }

    modPendingRename?.let { mod ->
        RenameDllDialog(
            mod = mod,
            onDismiss = { modPendingRename = null },
            onConfirm = { newName ->
                onRenameMod(mod, newName)
                modPendingRename = null
            }
        )
    }

    modPendingCategory?.let { mod ->
        SetModCategoryDialog(
            mod = mod,
            existingCategories = categoryNames,
            onDismiss = { modPendingCategory = null },
            onConfirm = { category ->
                onSetModCategory(mod, category)
                modPendingCategory = null
            }
        )
    }

    if (downloadCandidates.isNotEmpty()) {
        DownloadDllScanDialog(
            files = downloadCandidates,
            selectedPaths = selectedDownloadPaths,
            onToggle = { file, checked ->
                selectedDownloadPaths = if (checked) {
                    selectedDownloadPaths + file.absolutePath
                } else {
                    selectedDownloadPaths - file.absolutePath
                }
            },
            onImport = {
                val selected = downloadCandidates.filter { it.absolutePath in selectedDownloadPaths }
                downloadCandidates = emptyList()
                if (selected.isNotEmpty()) onImportDownloadDlls(selected)
            },
            onSkip = {
                downloadCandidates = emptyList()
            }
        )
    }

    if (otherModpacks.isNotEmpty()) {
        ImportFromModpackPickerDialog(
            modpacks = otherModpacks,
            onSelect = { selectImportSource(it.name) },
            onDismiss = { otherModpacks = emptyList() }
        )
    }

    importSourceName?.let { sourceName ->
        ImportModsFromModpackDialog(
            sourceName = sourceName,
            mods = importSourceMods,
            selectedPaths = selectedImportPaths,
            onToggle = { mod, checked ->
                selectedImportPaths = if (checked) {
                    selectedImportPaths + mod.relativePath
                } else {
                    selectedImportPaths - mod.relativePath
                }
            },
            onSelectVisible = { paths, select ->
                selectedImportPaths = if (select) {
                    selectedImportPaths + paths
                } else {
                    selectedImportPaths - paths
                }
            },
            onImport = {
                val selected = importSourceMods
                    .map { it.relativePath }
                    .filter { it in selectedImportPaths }
                importSourceName = null
                importSourceMods = emptyList()
                if (selected.isNotEmpty()) {
                    onImportModsFromModpack(sourceName, selected)
                }
            },
            onSkip = {
                importSourceName = null
                importSourceMods = emptyList()
            }
        )
    }
}

@Composable
private fun ListScrollbar(
    listState: LazyListState,
    itemLabels: List<String>,
    modifier: Modifier = Modifier
) {
    val scrollbarLabel = stringResource(R.string.modpack_scrollbar)
    val density = LocalDensity.current
    val total by remember(listState) { derivedStateOf { listState.layoutInfo.totalItemsCount } }
    if (total <= 1 || (!listState.canScrollForward && !listState.canScrollBackward)) return

    var dragging by remember(total) { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var lastTargetIndex by remember { mutableIntStateOf(-1) }
    val maxIndex = total - 1
    val hint = if (dragging) hintLabel(itemLabels, lastTargetIndex) else ""

    var trackHeightPx by remember { mutableFloatStateOf(0f) }
    val thumbHeight = 48.dp
    val thumbHeightPx = with(density) { thumbHeight.toPx() }
    val travelPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
    val hintSize = 72.dp
    val hintSizePx = with(density) { hintSize.toPx() }

    fun jumpTo(rawFraction: Float) {
        val clamped = rawFraction.coerceIn(0f, 1f)
        dragFraction = clamped
        val index = (clamped * maxIndex).roundToInt().coerceIn(0, total - 1)
        if (index == lastTargetIndex) return
        lastTargetIndex = index
        listState.requestScrollToItem(index)
    }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(96.dp)
            .onSizeChanged { trackHeightPx = it.height.toFloat() }
            .semantics { contentDescription = scrollbarLabel }
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(28.dp)
                .pointerInput(total, travelPx) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            lastTargetIndex = -1
                            jumpTo((offset.y - thumbHeightPx / 2f) / travelPx)
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            jumpTo(dragFraction + dragAmount / travelPx)
                        }
                    )
                }
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 6.dp)
                .fillMaxHeight()
                .width(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 4.dp)
                .offset {
                    val fraction = if (dragging) dragFraction else listState.scrollFraction()
                    IntOffset(0, (travelPx * fraction).roundToInt())
                }
                .width(8.dp)
                .height(thumbHeight)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.primary)
        )
        if (dragging && hint.isNotEmpty()) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 22.dp)
                    .offset {
                        val y = (travelPx * dragFraction - (hintSizePx - thumbHeightPx) / 2f)
                            .coerceIn(0f, (trackHeightPx - hintSizePx).coerceAtLeast(0f))
                        IntOffset(0, y.roundToInt())
                    }
                    .size(hintSize),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 6.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = hint,
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private fun hintLabel(itemLabels: List<String>, index: Int): String {
    fun labelAt(i: Int): String = itemLabels.getOrNull(i)?.trim().orEmpty()
    fun letterOf(label: String): String =
        label.firstOrNull()?.uppercaseChar()?.toString().orEmpty()
    letterOf(labelAt(index)).takeIf { it.isNotEmpty() }?.let { return it }
    for (i in index + 1 until itemLabels.size) {
        letterOf(labelAt(i)).takeIf { it.isNotEmpty() }?.let { return it }
    }
    for (i in index - 1 downTo 0) {
        letterOf(labelAt(i)).takeIf { it.isNotEmpty() }?.let { return it }
    }
    return ""
}

private fun LazyListState.scrollFraction(): Float {
    val info = layoutInfo
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return 0f
    if (!canScrollForward) return 1f
    if (!canScrollBackward) return 0f
    val maxIndex = (info.totalItemsCount - 1).coerceAtLeast(1)
    return (firstVisibleItemIndex.toFloat() / maxIndex).coerceIn(0f, 0.999f)
}

private fun ModpackMod.matchesSearch(query: String): Boolean {
    val needle = query.trim()
    if (needle.isEmpty()) return true
    return displayName.contains(needle, ignoreCase = true) ||
        file.name.contains(needle, ignoreCase = true) ||
        relativePath.contains(needle, ignoreCase = true) ||
        category.orEmpty().contains(needle, ignoreCase = true)
}

private fun ModpackMod.matchesCategory(filter: ModCategoryFilter): Boolean = when (filter) {
    ModCategoryFilter.All -> true
    ModCategoryFilter.Uncategorized -> category.isNullOrBlank()
    is ModCategoryFilter.Named -> category.equals(filter.name, ignoreCase = true)
}

private sealed class ModCategoryFilter {
    data object All : ModCategoryFilter()
    data object Uncategorized : ModCategoryFilter()
    data class Named(val name: String) : ModCategoryFilter()
}

private fun File.matchesSearch(query: String): Boolean {
    val needle = query.trim()
    if (needle.isEmpty()) return true
    return name.contains(needle, ignoreCase = true)
}

private enum class ModSortMode(val labelRes: Int) {
    DISPLAY_NAME(R.string.modpack_mod_sort_name),
    FILE_NAME(R.string.modpack_mod_sort_file),
    ENABLED_FIRST(R.string.modpack_mod_sort_enabled_first),
    DISABLED_FIRST(R.string.modpack_mod_sort_disabled_first);

    val comparator: Comparator<ModpackMod>
        get() = when (this) {
            DISPLAY_NAME -> compareBy(String.CASE_INSENSITIVE_ORDER, ModpackMod::displayName)
                .thenBy(String.CASE_INSENSITIVE_ORDER, ModpackMod::relativePath)
            FILE_NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { mod: ModpackMod -> mod.file.name }
                .thenBy(String.CASE_INSENSITIVE_ORDER, ModpackMod::relativePath)
            ENABLED_FIRST -> compareByDescending(ModpackMod::enabled)
                .thenBy(String.CASE_INSENSITIVE_ORDER, ModpackMod::displayName)
            DISABLED_FIRST -> compareBy(ModpackMod::enabled)
                .thenBy(String.CASE_INSENSITIVE_ORDER, ModpackMod::displayName)
        }
}

@Composable
private fun RenameDllDialog(
    mod: ModpackMod,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(mod.relativePath) { mutableStateOf(mod.displayName) }
    val trimmed = name.trim()

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.modpack_mod_rename)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.modpack_mod_file_name, mod.relativePath),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.modpack_mod_display_name)) },
                    supportingText = {
                        Text(
                            if (trimmed.isEmpty()) {
                                stringResource(R.string.modpack_mod_rename_failed)
                            } else {
                                stringResource(R.string.modpack_mod_display_name_hint)
                            }
                        )
                    },
                    singleLine = true,
                    isError = trimmed.isEmpty(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty()
            ) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.confirm_cancel))
            }
        }
    )
}

@Composable
private fun SetModCategoryDialog(
    mod: ModpackMod,
    existingCategories: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit
) {
    var name by remember(mod.relativePath) { mutableStateOf(mod.category.orEmpty()) }
    val trimmed = name.trim()
    val suggestions = remember(existingCategories, mod.category) {
        existingCategories.filter { it != mod.category }
    }

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.modpack_mod_category_set)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.modpack_mod_file_name, mod.relativePath),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.modpack_mod_category)) },
                    supportingText = {
                        Text(stringResource(R.string.modpack_mod_category_hint))
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (suggestions.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.modpack_mod_category_existing),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(suggestions, key = { it }) { category ->
                            FilterChip(
                                selected = false,
                                onClick = { name = category },
                                label = { Text(category) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                if (mod.category != null) {
                    TextButton(onClick = { onConfirm(null) }) {
                        Text(stringResource(R.string.modpack_mod_category_clear))
                    }
                }
                TextButton(onClick = { onConfirm(trimmed.ifEmpty { null }) }) {
                    Text(stringResource(R.string.ok))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.confirm_cancel))
            }
        }
    )
}

@Composable
private fun ModCategoryFilterRow(
    selected: ModCategoryFilter,
    categoryNames: List<String>,
    showUncategorized: Boolean,
    onSelect: (ModCategoryFilter) -> Unit
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "all") {
            FilterChip(
                selected = selected is ModCategoryFilter.All,
                onClick = { onSelect(ModCategoryFilter.All) },
                label = { Text(stringResource(R.string.modpack_mod_category_all)) }
            )
        }
        if (showUncategorized) {
            item(key = "uncategorized") {
                FilterChip(
                    selected = selected is ModCategoryFilter.Uncategorized,
                    onClick = { onSelect(ModCategoryFilter.Uncategorized) },
                    label = { Text(stringResource(R.string.modpack_mod_category_uncategorized)) }
                )
            }
        }
        items(categoryNames, key = { it }) { category ->
            FilterChip(
                selected = selected is ModCategoryFilter.Named && selected.name == category,
                onClick = { onSelect(ModCategoryFilter.Named(category)) },
                label = { Text(category) }
            )
        }
    }
}

@Composable
private fun ModItemCard(
    mod: ModpackMod,
    enabled: Boolean = true,
    onToggle: (Boolean) -> Unit,
    onRename: () -> Unit,
    onSetCategory: () -> Unit,
    onDelete: () -> Unit
) {
    val showsMappedName = mod.displayName != mod.file.name
    val enableLabel = stringResource(R.string.modpack_mod_enable)
    val subtitle = buildString {
        val category = mod.category?.takeIf { it.isNotBlank() }
        if (category != null) {
            append(category)
            append(" · ")
        }
        if (showsMappedName || mod.relativePath.contains('/')) {
            append(mod.relativePath)
            append(" · ")
        }
        append(formatFileSize(mod.sizeBytes))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .glassSurface(RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = glassContainerColor(MaterialTheme.colorScheme.surfaceVariant)
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = if (mod.enabled) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    }
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Extension,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = if (mod.enabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = mod.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (mod.enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (enabled) {
                    com.bepinex.android.ui.liquid.LiquidToggle(
                        checked = mod.enabled,
                        onCheckedChange = onToggle,
                        modifier = Modifier.semantics {
                            contentDescription = enableLabel + ": " + mod.displayName
                        }
                    )
                } else {
                    Switch(checked = mod.enabled, onCheckedChange = null, enabled = false)
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onSetCategory, enabled = enabled) {
                    Icon(
                        imageVector = Icons.Outlined.Category,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.modpack_mod_category))
                }
                TextButton(onClick = onRename, enabled = enabled) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.modpack_rename))
                }
                TextButton(
                    onClick = onDelete,
                    enabled = enabled,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.delete))
                }
            }
        }
    }
}

@Composable
private fun ModSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = stringResource(R.string.modpack_search_mods)
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }

    val searchShape = RoundedCornerShape(24.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .glassSurface(searchShape),
        shape = searchShape,
        color = glassContainerColor(MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(
            width = 1.dp,
            color = if (focused) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.16f)
            }
        ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { focused = it.isFocused },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { keyboardController?.hide() }
                ),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = placeholder,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                            )
                        }
                        innerTextField()
                    }
                }
            )
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.modpack_search_clear),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowseModFilesCard(onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .glassSurface(RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = glassContainerColor(MaterialTheme.colorScheme.primaryContainer)
        ),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.FolderOpen,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.modpack_browse_mod_files),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.modpack_browse_mod_files_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

@Composable
private fun AddModActionsButton(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    scanning: Boolean,
    onManualImport: () -> Unit,
    onAutoScan: () -> Unit,
    onImportFromModpack: () -> Unit
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 45f else 0f,
        label = "addModMenuRotation"
    )

    Box {
        IconButton(onClick = { onExpandedChange(!expanded) }) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = stringResource(
                    if (expanded) R.string.modpack_actions_close else R.string.modpack_add_mod
                ),
                modifier = Modifier.rotate(rotation)
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            offset = DpOffset(0.dp, 0.dp),
            shape = RoundedCornerShape(16.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            shadowElevation = 6.dp,
            tonalElevation = 2.dp
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.modpack_import_manual)) },
                onClick = {
                    onExpandedChange(false)
                    onManualImport()
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.FileOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.modpack_import_auto_scan)) },
                onClick = {
                    onExpandedChange(false)
                    onAutoScan()
                },
                enabled = !scanning,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.modpack_import_from_other)) },
                onClick = {
                    onExpandedChange(false)
                    onImportFromModpack()
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.DriveFileMove,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            )
        }
    }
}

@Composable
private fun DownloadDllScanDialog(
    files: List<File>,
    selectedPaths: Set<String>,
    onToggle: (File, Boolean) -> Unit,
    onImport: () -> Unit,
    onSkip: () -> Unit
) {
    GlassAlertDialog(
        onDismissRequest = onSkip,
        title = { Text(stringResource(R.string.modpack_scan_dlls_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.modpack_scan_dlls_message, files.size))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(files, key = { it.absolutePath }) { file ->
                        val checked = file.absolutePath in selectedPaths
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggle(file, !checked) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { onToggle(file, it) }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = formatFileSize(file.length()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onImport,
                enabled = selectedPaths.isNotEmpty()
            ) {
                Text(stringResource(R.string.modpack_scan_downloads_import))
            }
        },
        dismissButton = {
            TextButton(onClick = onSkip) {
                Text(stringResource(R.string.modpack_scan_downloads_skip))
            }
        }
    )
}

@Composable
private fun ImportChooserFrame(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    footer: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    GlassDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .fillMaxHeight(0.88f)
                .navigationBarsPadding()
                .glassSurface(RoundedCornerShape(28.dp)),
            shape = RoundedCornerShape(28.dp),
            color = glassContainerColor(MaterialTheme.colorScheme.surface),
            tonalElevation = 3.dp
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 4.dp, top = 18.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(android.R.string.cancel)
                        )
                    }
                }
                content()
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.12f))
                footer()
            }
        }
    }
}

@Composable
private fun ImportFromModpackPickerDialog(
    modpacks: List<ModpackMeta>,
    onSelect: (ModpackMeta) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val visible = remember(modpacks, query) {
        val needle = query.trim()
        if (needle.isEmpty()) {
            modpacks
        } else {
            modpacks.filter {
                it.name.contains(needle, ignoreCase = true) ||
                    it.gameVersion.contains(needle, ignoreCase = true)
            }
        }
    }
    ImportChooserFrame(
        title = stringResource(R.string.modpack_import_from_other_title),
        subtitle = if (query.isBlank()) {
            stringResource(R.string.modpack_import_pack_count, modpacks.size)
        } else {
            stringResource(R.string.modpack_import_result_count, visible.size)
        },
        onDismiss = onDismiss,
        footer = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.modpack_scan_downloads_skip))
                }
            }
        }
    ) {
        Column(modifier = Modifier.weight(1f)) {
            ModSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = stringResource(R.string.modpack_import_search_modpacks),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            if (visible.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.modpack_import_search_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(visible, key = { it.name }) { pack ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onSelect(pack) },
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pack.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.modpack_mod_count_ratio,
                                            pack.enabledModCount,
                                            pack.modCount
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (pack.gameVersion.isNotBlank()) {
                                        Text(
                                            text = stringResource(
                                                R.string.modpack_target_game,
                                                pack.gameVersion
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Filled.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportModsFromModpackDialog(
    sourceName: String,
    mods: List<ModpackMod>,
    selectedPaths: Set<String>,
    onToggle: (ModpackMod, Boolean) -> Unit,
    onSelectVisible: (Set<String>, Boolean) -> Unit,
    onImport: () -> Unit,
    onSkip: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val visible = remember(mods, query) { mods.filter { it.matchesSearch(query) } }
    val visiblePaths = remember(visible) { visible.map { it.relativePath }.toSet() }
    val visibleSelected = visible.count { it.relativePath in selectedPaths }
    val totalSelected = mods.count { it.relativePath in selectedPaths }
    val selectAllState = when {
        visible.isEmpty() || visibleSelected == 0 -> ToggleableState.Off
        visibleSelected == visible.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    ImportChooserFrame(
        title = stringResource(R.string.modpack_import_from_other_mods_title, sourceName),
        subtitle = stringResource(R.string.modpack_import_from_other_mods_message),
        onDismiss = onSkip,
        footer = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(
                        R.string.modpack_import_selected_count,
                        totalSelected,
                        mods.size
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = onSkip,
                    modifier = Modifier
                        .width(64.dp)
                        .height(36.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text(
                        text = stringResource(R.string.modpack_scan_downloads_skip),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(4.dp))
                com.bepinex.android.ui.liquid.LiquidButton(
                    onClick = onImport,
                    enabled = totalSelected > 0,
                    modifier = Modifier
                        .width(96.dp)
                        .height(36.dp)
                ) {
                    Text(
                        text = stringResource(R.string.modpack_import_confirm_count, totalSelected),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    ) {
        Column(modifier = Modifier.weight(1f)) {
            ModSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = stringResource(R.string.modpack_import_search_mods),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TriStateCheckbox(
                    state = selectAllState,
                    onClick = {
                        if (visiblePaths.isEmpty()) return@TriStateCheckbox
                        onSelectVisible(visiblePaths, selectAllState != ToggleableState.On)
                    },
                    enabled = visible.isNotEmpty()
                )
                Text(
                    text = stringResource(
                        if (selectAllState == ToggleableState.On) {
                            R.string.modpack_import_from_other_deselect_all
                        } else {
                            R.string.modpack_import_from_other_select_all
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.clickable(enabled = visible.isNotEmpty()) {
                        onSelectVisible(visiblePaths, selectAllState != ToggleableState.On)
                    }
                )
                Spacer(Modifier.weight(1f))
                if (query.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.modpack_import_result_count, visible.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (visible.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.modpack_import_search_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(visible, key = { it.relativePath }) { mod ->
                        val checked = mod.relativePath in selectedPaths
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onToggle(mod, !checked) },
                            shape = RoundedCornerShape(16.dp),
                            color = if (checked) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 4.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { onToggle(mod, it) }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = mod.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = mod.relativePath,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
