package com.bepinex.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bepinex.android.BoundedTextFile
import com.bepinex.android.R
import com.bepinex.android.ui.theme.GlassAlertDialog
import com.bepinex.android.ui.theme.glassContainerColor
import com.bepinex.android.ui.theme.glassSurface
import com.bepinex.android.ui.theme.glassTopBarColors
import com.bepinex.android.ui.components.CodeEditor
import com.bepinex.android.ui.components.SyntaxLanguage
import com.bepinex.android.ui.components.syntaxLanguageFor
import com.bepinex.android.ui.components.syntaxLanguageLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val ViewerPreviewSource = """
--[[ Example ]]
local function greet(name)
  -- Lua highlighting
  print("Hello, " .. name)
  return { enabled = true, count = 3, label = nil }
end
""".trimIndent()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextViewerScreen(
    file: File,
    onNavigateBack: () -> Unit,
    resolveFile: (File) -> File? = { it },
    onSave: ((File, String) -> Unit)? = null,
    onSettingsClick: () -> Unit = {},
    wordWrap: Boolean = true,
    showLineNumbers: Boolean = true
) {
    val scope = rememberCoroutineScope()
    var saving by remember(file) { mutableStateOf(false) }
    var initialContent by remember(file) { mutableStateOf("") }
    var truncated by remember(file) { mutableStateOf(false) }
    var fileLength by remember(file) { mutableStateOf(0L) }
    var loaded by remember(file) { mutableStateOf(false) }
    var loadError by remember(file) { mutableStateOf<String?>(null) }
    var textFieldValue by remember(file) { mutableStateOf(TextFieldValue("")) }
    val canEdit = onSave != null && loaded && !truncated
    val hasChanges = canEdit && textFieldValue.text != initialContent
    var showDiscardDialog by remember(file) { mutableStateOf(false) }
    var saveFailed by remember(file) { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(file) {
        val result = withContext(Dispatchers.IO) {
            runCatching { BoundedTextFile.read(checkNotNull(resolveFile(file))) }
        }
        result.onSuccess { snapshot ->
            initialContent = snapshot.text
            truncated = snapshot.truncated
            fileLength = snapshot.fileLength
            textFieldValue = TextFieldValue(snapshot.text)
            loadError = null
            loaded = true
        }.onFailure { error ->
            loadError = error.message ?: error.javaClass.simpleName
            loaded = false
        }
    }
    val language = remember(file.extension) { syntaxLanguageFor(file.extension) }
    val languageLabel = remember(language, file.extension) {
        syntaxLanguageLabel(language, file.extension)
    }

    fun requestDismiss() {
        if (saving) return
        if (hasChanges) showDiscardDialog = true else onNavigateBack()
    }

    BackHandler(enabled = !showDiscardDialog, onBack = ::requestDismiss)

    Scaffold(
        containerColor = glassContainerColor(MaterialTheme.colorScheme.background),
        topBar = {
            TopAppBar(
                modifier = Modifier.glassSurface(RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)),
                title = {
                    Column {
                        Text(
                            file.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = buildString {
                                append(languageLabel)
                                if (hasChanges) {
                                    append(" · ")
                                    append(stringResource(R.string.config_editor_unsaved))
                                }
                            },
                            maxLines = 1,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (hasChanges) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (language != SyntaxLanguage.PLAIN_TEXT) FontWeight.Medium
                            else FontWeight.Normal
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = ::requestDismiss) {
                        Icon(Icons.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                actions = {
                    if (canEdit) {
                        IconButton(
                            onClick = {
                                if (saving || truncated) return@IconButton
                                val content = textFieldValue.text
                                saving = true
                                scope.launch {
                                    val saved = withContext(Dispatchers.IO + NonCancellable) {
                                        runCatching { onSave(checkNotNull(resolveFile(file)), content) }.isSuccess
                                    }
                                    saving = false
                                    saveFailed = !saved
                                    if (saved) {
                                        initialContent = content
                                        keyboardController?.hide()
                                        onNavigateBack()
                                    }
                                }
                            },
                            enabled = hasChanges && !saving
                        ) {
                            Icon(
                                Icons.Filled.Save,
                                stringResource(R.string.config_editor_save),
                                tint = if (hasChanges) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onSettingsClick, enabled = !saving) {
                        Icon(Icons.Filled.Settings, stringResource(R.string.viewer_settings))
                    }
                },
                colors = glassTopBarColors()
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (saveFailed) {
                Text(
                    stringResource(R.string.config_editor_save_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (truncated) {
                Text(
                    stringResource(R.string.viewer_truncated, BoundedTextFile.formatByteCount(fileLength)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            when {
                loadError != null -> {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "${stringResource(R.string.error)}: $loadError",
                            modifier = Modifier.padding(24.dp),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                !loaded -> {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Text(
                                stringResource(R.string.viewer_loading),
                                modifier = Modifier.padding(top = 12.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                else -> {
                    CodeEditor(
                        value = textFieldValue,
                        onValueChange = {
                            if (!canEdit) return@CodeEditor
                            textFieldValue = it
                            saveFailed = false
                        },
                        extension = file.extension,
                        wordWrap = wordWrap && !truncated,
                        showLineNumbers = showLineNumbers && !truncated,
                        readOnly = !canEdit || saving,
                        placeholder = stringResource(R.string.viewer_empty),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                }
            }
        }
    }

    if (showDiscardDialog) {
        GlassAlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.config_editor_discard_title)) },
            text = { Text(stringResource(R.string.config_editor_discard_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    showDiscardDialog = false
                    keyboardController?.hide()
                    onNavigateBack()
                }) {
                    Text(stringResource(R.string.confirm_yes), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.confirm_no))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerSettingsScreen(
    onNavigateBack: () -> Unit,
    wordWrap: Boolean,
    showLineNumbers: Boolean,
    onWordWrapChange: (Boolean) -> Unit,
    onLineNumbersChange: (Boolean) -> Unit
) {
    BackHandler { onNavigateBack() }
    val previewValue = remember { TextFieldValue(ViewerPreviewSource) }

    Scaffold(
        containerColor = glassContainerColor(MaterialTheme.colorScheme.background),
        topBar = {
            TopAppBar(
                modifier = Modifier.glassSurface(RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)),
                title = { Text(stringResource(R.string.viewer_settings)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                colors = glassTopBarColors()
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().glassSurface(MaterialTheme.shapes.medium),
                shape = MaterialTheme.shapes.medium,
                color = glassContainerColor(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.viewer_word_wrap))
                            Text(
                                stringResource(R.string.viewer_word_wrap_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        com.bepinex.android.ui.liquid.LiquidToggle(checked = wordWrap, onCheckedChange = onWordWrapChange)
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.viewer_line_numbers))
                            Text(
                                stringResource(R.string.viewer_line_numbers_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        com.bepinex.android.ui.liquid.LiquidToggle(checked = showLineNumbers, onCheckedChange = onLineNumbersChange)
                    }
                }
            }

            Text(
                stringResource(R.string.viewer_preview),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            CodeEditor(
                value = previewValue,
                onValueChange = {},
                extension = "lua",
                wordWrap = wordWrap,
                showLineNumbers = showLineNumbers,
                readOnly = true,
                showStatusBar = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
    }
}
