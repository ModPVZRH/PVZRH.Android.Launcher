package com.bepinex.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bepinex.android.R
import com.bepinex.android.ui.theme.GlassAlertDialog
import com.bepinex.android.ui.theme.glassContainerColor
import com.bepinex.android.ui.theme.glassSurface
import com.bepinex.android.ui.theme.glassTopBarColors
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val EDITABLE_TEXT_EXTENSIONS = setOf(
    "cfg", "conf", "config", "ini", "json", "json5", "log", "lua", "txt",
    "xml", "yaml", "yml", "toml", "properties", "md", "csv", "cs", "js",
    "ts", "sh", "bat", "ps1"
)

internal fun isEditableTextFile(file: File): Boolean =
    file.extension.lowercase() in EDITABLE_TEXT_EXTENSIONS

internal data class BrowserEntry(
    val file: File,
    val isDirectory: Boolean,
    val size: Long,
    val protected: Boolean,
    val editable: Boolean
) {
    val name = file.name
    val typeLabel = if (isDirectory) "" else file.extension.uppercase().ifBlank { "FILE" }
}

internal fun listBrowserEntries(root: File, directory: File): List<BrowserEntry>? {
    val safeRoot = runCatching { root.canonicalFile }.getOrNull() ?: return null
    val current = runCatching { directory.canonicalFile }.getOrNull() ?: return null
    if (!current.toPath().startsWith(safeRoot.toPath()) || !current.isDirectory) return null
    val entries = directory.listFiles() ?: return null
    return entries.mapNotNull { file ->
        val target = runCatching { file.canonicalFile }.getOrNull() ?: return@mapNotNull null
        if (!target.toPath().startsWith(safeRoot.toPath())) return@mapNotNull null
        val folder = target.isDirectory
        if (!folder && !target.isFile) return@mapNotNull null
        val protected = !folder && target.parentFile == safeRoot && target.name.equals("modpack.json", true)
        BrowserEntry(file, folder, if (folder) 0 else target.length(), protected,
            !folder && !protected && isEditableTextFile(target))
    }.sortedWith(compareBy<BrowserEntry> { !it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}

/**
 * Browses all files and directories below a modpack's root directory.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModFileBrowserScreen(
    rootDirectory: File,
    onNavigateBack: () -> Unit,
    onDirectoryChanged: (File) -> Unit = {},
    onFileClick: (File) -> Unit = {},
    onDeleteFile: suspend (File) -> Boolean = { false }
) {
    val browserRootDirectory = remember(rootDirectory.absolutePath) {
        rootDirectory.absoluteFile
    }
    val rootPath = browserRootDirectory.path
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf(false) }
    var currentDirectoryPath by rememberSaveable(rootPath) { mutableStateOf(rootPath) }
    var browserRefreshKey by remember { mutableStateOf(0) }
    var filePendingDeletion by remember { mutableStateOf<File?>(null) }
    var deleteFailed by remember { mutableStateOf(false) }

    val currentDirectory = remember(currentDirectoryPath) { File(currentDirectoryPath) }
    var entries by remember(currentDirectory, browserRefreshKey) { mutableStateOf<List<BrowserEntry>?>(null) }
    var loading by remember(currentDirectory, browserRefreshKey) { mutableStateOf(true) }
    LaunchedEffect(browserRootDirectory, currentDirectory, browserRefreshKey) {
        entries = withContext(Dispatchers.IO) { listBrowserEntries(browserRootDirectory, currentDirectory) }
        loading = false
    }
    val rows = entries.orEmpty()
    val canNavigateUp = currentDirectoryPath != rootPath &&
        currentDirectory.toPath().normalize().startsWith(browserRootDirectory.toPath())

    fun navigateUp() {
        if (deleting) return
        val parent = currentDirectory.parentFile
        if (canNavigateUp && parent != null) {
            currentDirectoryPath = parent.path
            onDirectoryChanged(parent)
        } else {
            onNavigateBack()
        }
    }

    BackHandler { navigateUp() }

    Scaffold(
        containerColor = glassContainerColor(MaterialTheme.colorScheme.background),
        topBar = {
            TopAppBar(
                modifier = Modifier.glassSurface(RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)),
                title = {
                    Column {
                        Text(
                            if (canNavigateUp) currentDirectory.name
                            else stringResource(R.string.mod_file_browser_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (canNavigateUp) {
                            Text(
                                currentDirectory.relativeTo(browserRootDirectory).path,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = ::navigateUp) {
                        Icon(
                            Icons.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.mod_file_browser_title)
                        )
                    }
                },
                colors = glassTopBarColors()
            )
        }
    ) { padding ->
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(padding))
            entries == null -> BrowserEmptyState(
                modifier = Modifier.fillMaxSize().padding(padding),
                text = stringResource(R.string.mod_file_browser_missing)
            )
            rows.isEmpty() -> BrowserEmptyState(
                modifier = Modifier.fillMaxSize().padding(padding),
                text = stringResource(R.string.mod_file_browser_empty)
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)
            ) {
                items(rows, key = { it.file.path }, contentType = { it.isDirectory }) { entry ->
                    val isProtected = entry.protected
                    val canEdit = entry.editable
                    val typeLabel = entry.typeLabel
                    val accessibilityDescription = when {
                        entry.isDirectory -> entry.name
                        isProtected -> "${entry.name}, ${stringResource(R.string.mod_file_browser_protected)}"
                        else -> "${entry.name}, $typeLabel"
                    }
                    val clickEnabled = entry.isDirectory || canEdit

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription = accessibilityDescription
                            }
                            .glassSurface(RoundedCornerShape(16.dp)),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = glassContainerColor(
                                if (isProtected) {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                }
                            )
                        ),
                        enabled = clickEnabled,
                        onClick = {
                            when {
                                entry.isDirectory -> {
                                    currentDirectoryPath = entry.file.path
                                    onDirectoryChanged(entry.file)
                                }
                                canEdit -> onFileClick(entry.file)
                            }
                        }
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 14.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (entry.isDirectory) Icons.Filled.Folder else Icons.Filled.InsertDriveFile,
                                contentDescription = null,
                                modifier = Modifier.size(26.dp),
                                tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary
                                else if (isProtected) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.secondary
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(entry.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    when {
                                        entry.isDirectory -> stringResource(R.string.mod_file_browser_directory)
                                        isProtected -> stringResource(R.string.mod_file_browser_protected_file)
                                        canEdit -> stringResource(R.string.mod_file_browser_editable_file, "$typeLabel · ${formatFileSize(entry.size)}")
                                        else -> stringResource(R.string.mod_file_browser_unsupported_file, "$typeLabel · ${formatFileSize(entry.size)}")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            val canDelete = !entry.isDirectory && !isProtected
                            CompositionLocalProvider(
                                LocalMinimumInteractiveComponentSize provides Dp.Unspecified
                            ) {
                                if (canEdit) {
                                    Box(
                                        modifier = Modifier.size(28.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Filled.EditNote,
                                            contentDescription = stringResource(R.string.mod_file_browser_edit_file),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                if (entry.isDirectory || canDelete || isProtected) {
                                    Box(
                                        modifier = Modifier.size(40.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        when {
                                            entry.isDirectory -> Icon(
                                                Icons.Filled.ChevronRight,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            canDelete -> IconButton(
                                                onClick = {
                                                    deleteFailed = false
                                                    filePendingDeletion = entry.file
                                                },
                                                modifier = Modifier.size(40.dp)
                                            ) {
                                                Icon(
                                                    Icons.Filled.DeleteOutline,
                                                    stringResource(R.string.mod_file_browser_delete_file),
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                            }
                                            isProtected -> Icon(
                                                Icons.Filled.Lock,
                                                contentDescription = stringResource(R.string.mod_file_browser_protected),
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
        }
    }

    filePendingDeletion?.let { file ->
        GlassAlertDialog(
            onDismissRequest = {
                if (deleting) return@GlassAlertDialog
                filePendingDeletion = null
                deleteFailed = false
            },
            title = { Text(stringResource(R.string.mod_file_browser_delete_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.mod_file_browser_delete_message, file.name))
                    if (deleteFailed) {
                        Text(
                            stringResource(R.string.mod_file_browser_delete_failed),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !deleting,
                    onClick = {
                        deleting = true
                        scope.launch {
                            try {
                                deleteFailed = !onDeleteFile(file)
                                if (!deleteFailed) {
                                    filePendingDeletion = null
                                    browserRefreshKey++
                                }
                            } finally {
                                deleting = false
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.confirm_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(enabled = !deleting, onClick = {
                    filePendingDeletion = null
                    deleteFailed = false
                }) {
                    Text(stringResource(R.string.confirm_cancel))
                }
            }
        )
    }
}

@Composable
private fun BrowserEmptyState(modifier: Modifier, text: String) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
