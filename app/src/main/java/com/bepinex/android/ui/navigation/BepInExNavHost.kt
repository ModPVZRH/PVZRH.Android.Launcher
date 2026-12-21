package com.bepinex.android.ui.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.lifecycle.Lifecycle
import com.bepinex.android.shortcut.ModpackShortcutHelper
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.bepinex.android.BepInExPaths
import com.bepinex.android.GameDetector
import com.bepinex.android.R
import com.bepinex.android.modpack.ModpackExportProgress
import com.bepinex.android.modpack.ModpackManager
import com.bepinex.android.modpack.RuntimeCoordinator
import com.bepinex.android.modpack.RuntimePhase
import com.bepinex.android.modpack.SavedModChanges
import com.bepinex.android.modpack.ModpackMeta
import com.bepinex.android.modpack.ModpackDetails
import com.bepinex.android.settings.AppSettings
import com.bepinex.android.ui.screens.TextViewerScreen
import com.bepinex.android.ui.liquid.LiquidBottomTab
import com.bepinex.android.ui.liquid.LiquidBottomTabs
import com.bepinex.android.ui.liquid.LiquidSideTab
import com.bepinex.android.ui.liquid.LiquidSideTabs
import com.bepinex.android.ui.theme.GlassAlertDialog
import com.bepinex.android.ui.theme.LocalBackdrop
import com.bepinex.android.ui.theme.glassContainerColor
import com.bepinex.android.ui.theme.glassSurface
import com.bepinex.android.ui.onboarding.CoachMarkOverlay
import com.bepinex.android.ui.onboarding.CoachMarkStep
import com.bepinex.android.ui.onboarding.CoachMarkTargets
import com.bepinex.android.ui.onboarding.LocalCoachMarkTargets
import com.bepinex.android.ui.screens.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import java.io.File

private fun resolveModpackFile(modpackDirectory: File, target: File): File? = runCatching {
    val canonicalRoot = modpackDirectory.canonicalFile
    val canonicalTarget = target.canonicalFile
    val isInsideModpack = canonicalTarget != canonicalRoot &&
        canonicalTarget.toPath().startsWith(canonicalRoot.toPath())

    canonicalTarget.takeIf { isInsideModpack && it.isFile }
}.getOrNull()

private fun isProtectedModpackFile(modpackDirectory: File, target: File): Boolean {
    val canonicalRoot = runCatching { modpackDirectory.canonicalFile }.getOrNull() ?: return false
    val canonicalTarget = resolveModpackFile(canonicalRoot, target) ?: return false
    return canonicalTarget.name.equals("modpack.json", ignoreCase = true) &&
        canonicalTarget.parentFile?.canonicalFile == canonicalRoot
}

private fun editableModpackFile(root: File, target: File): File? =
    resolveModpackFile(root, target)?.takeIf { isEditableTextFile(it) && !isProtectedModpackFile(root, it) }

private fun isPluginsDll(modpackDirectory: File, target: File): Boolean {
    val canonicalRoot = runCatching { modpackDirectory.canonicalFile }.getOrNull() ?: return false
    val canonicalTarget = resolveModpackFile(canonicalRoot, target) ?: return false
    val relativeSegments = canonicalTarget.relativeTo(canonicalRoot)
        .invariantSeparatorsPath
        .split('/')

    return relativeSegments.firstOrNull()?.equals("plugins", ignoreCase = true) == true &&
        canonicalTarget.extension.equals("dll", ignoreCase = true)
}

private fun deleteModpackFile(modpackDirectory: File, target: File): Boolean {
    val safeTarget = resolveModpackFile(modpackDirectory, target) ?: return false
    if (isProtectedModpackFile(modpackDirectory, safeTarget)) return false
    return runCatching { safeTarget.delete() }.getOrDefault(false)
}

private fun String?.isDetailRoute() = this == NavRoutes.MODPACK_DETAIL || this == NavRoutes.MARKET_MOD_DETAIL

private fun NavHostController.safePopBackStack(): Boolean {
    val currentState = currentBackStackEntry?.lifecycle?.currentState
    return if (currentState == Lifecycle.State.RESUMED) popBackStack() else false
}

/** A tap during the enter transition belongs to this destination, never its parent. */
@Composable
private fun NavHostController.rememberDetailBack(entry: NavBackStackEntry): () -> Unit {
    val scope = rememberCoroutineScope()
    return remember(this, entry) {
        var pending: Job? = null
        val back: () -> Unit = {
            if (currentBackStackEntry === entry && pending?.isActive != true) {
                pending = scope.launch {
                    val state = entry.lifecycle.currentStateFlow.first {
                        it == Lifecycle.State.RESUMED || it == Lifecycle.State.DESTROYED
                    }
                    if (state == Lifecycle.State.RESUMED && currentBackStackEntry === entry) popBackStack()
                }
            }
        }
        back
    }
}

private data class VersionMismatchPrompt(
    val message: String,
    val onContinue: () -> Unit
)

private data class OverwritePrompt(
    val name: String,
    val onOverwrite: () -> Unit,
    val onCancel: () -> Unit
)

/**
 * Root navigation host with bottom navigation bar.
 */
@Composable
fun BepInExNavHost(
    // Game state
    detectedGames: List<GameDetector.DetectedGame>,
    selectedGame: GameDetector.DetectedGame?,
    isScanning: Boolean,
    isFrameworkReady: Boolean,
    isExtracting: Boolean,
    extractionStatus: String,
    extractionError: String? = null,
    // Settings state
    themeMode: AppSettings.ThemeMode,
    language: AppSettings.Language,
    dynamicColor: Boolean,
    liquidGlass: Boolean,
    animationDisabled: Boolean,
    // Callbacks
    onSelectGame: (GameDetector.DetectedGame) -> Unit,
    onRescan: () -> Unit,
    onLaunch: (modpackName: String?) -> Unit,
    onThemeChanged: (AppSettings.ThemeMode) -> Unit,
    onLanguageChanged: (AppSettings.Language) -> Unit,
    onDynamicColorChanged: (Boolean) -> Unit,
    onLiquidGlassChanged: (Boolean) -> Unit,
    onAnimationDisabledChanged: (Boolean) -> Unit,
    onClearBepInEx: (String) -> Unit,
    onClearDotnet: (String) -> Unit,
    onClearLibUnity: (String) -> Unit,
    onCopyGameResources: (String) -> Unit,
    onExportLogs: () -> Unit,
    onShowAnnouncement: () -> Unit = {},
    showIncompleteBanner: Boolean = false,
    onReplayOnboarding: () -> Unit = {}
) {
    val navController = rememberNavController()
    val modpackManager = remember { ModpackManager() }
    val context = LocalContext.current
    val composeScope = rememberCoroutineScope()

    // State for modpack list
    val modpackLock = remember { Mutex() }
    var modpacks by remember(selectedGame?.packageName) { mutableStateOf<List<ModpackMeta>>(emptyList()) }
    val runtimeFlow = remember(selectedGame?.packageName) {
        RuntimeCoordinator.state(selectedGame?.packageName.orEmpty())
    }
    val runtimeState by runtimeFlow.collectAsState()
    val activeModpackName = runtimeState.requestedModpack
    val isSwitchingModpack = runtimeState.isBusy
    var modpackRefreshKey by remember { mutableStateOf(0) }
    var modpackIconRefreshKey by remember { mutableStateOf(0) }
    var exportProgress by remember { mutableStateOf<ModpackExportProgress?>(null) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var importJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(runtimeState.error) {
        if (runtimeState.phase == RuntimePhase.Failed) {
            android.widget.Toast.makeText(context, context.getString(R.string.runtime_operation_failed),
                android.widget.Toast.LENGTH_LONG).show()
        }
    }

    fun startModpackExport(targetPackageName: String, targetModpackName: String) {
        if (exportJob?.isActive == true) return
        val outputFile = java.io.File(context.cacheDir, "$targetModpackName.${com.bepinex.android.modpack.ModpackManager.MODPACK_EXTENSION}")
        outputFile.parentFile?.mkdirs()
        exportProgress = ModpackExportProgress("preparing")
        exportJob = composeScope.launch(Dispatchers.IO) {
            try {
                val success = modpackManager.exportModpack(
                    targetPackageName,
                    targetModpackName,
                    outputFile
                ) { progress ->
                    withContext(Dispatchers.Main) {
                        exportProgress = progress
                    }
                }
                withContext(Dispatchers.Main) {
                    if (success) {
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.provider",
                            outputFile
                        )
                        val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = com.bepinex.android.modpack.ModpackManager.MODPACK_MIME_TYPE
                            putExtra(android.content.Intent.EXTRA_STREAM, uri)
                            putExtra(android.content.Intent.EXTRA_SUBJECT, targetModpackName)
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(android.content.Intent.createChooser(shareIntent, "Share Modpack"))
                    } else {
                        android.widget.Toast.makeText(context, "Export failed", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
            } catch (error: Exception) {
                com.bepinex.android.BepInExLog.e("Export failed", error)
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Export failed", android.widget.Toast.LENGTH_SHORT).show()
                }
            } finally {
                withContext(NonCancellable + Dispatchers.Main) {
                    exportProgress = null
                    exportJob = null
                }
            }
        }
    }

    // Refresh modpack list and validate the persisted active modpack.
    LaunchedEffect(selectedGame?.packageName, modpackRefreshKey) {
        selectedGame?.let { game ->
            modpackLock.withLock {
                modpacks = withContext(Dispatchers.IO) { modpackManager.listModpacks(game.packageName) }
            }
            RuntimeCoordinator.refresh(context, game.packageName)
        }
    }

    // File picker triggers (launcher must be at composable top level)
    var importModpackTrigger by remember { mutableStateOf(false) }
    var addModTrigger by remember { mutableStateOf<String?>(null) }
    var versionMismatchPrompt by remember { mutableStateOf<VersionMismatchPrompt?>(null) }
    var overwritePrompt by remember { mutableStateOf<OverwritePrompt?>(null) }
    suspend fun confirmOverwrite(name: String): Boolean = suspendCancellableCoroutine { continuation ->
        overwritePrompt = OverwritePrompt(
            name = name,
            onOverwrite = {
                overwritePrompt = null
                if (continuation.isActive) continuation.resume(true)
            },
            onCancel = {
                overwritePrompt = null
                if (continuation.isActive) continuation.resume(false)
            }
        )
        continuation.invokeOnCancellation { overwritePrompt = null }
    }

    // Import modpack file picker — inline import to avoid navigation reset
    val importModpackLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val game = selectedGame
        if (uri != null && game != null && importJob?.isActive != true) {
            val displayName = runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameColumn = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        nameColumn.takeIf { it >= 0 }?.let(cursor::getString)
                    } else {
                        null
                    }
                }
            }.getOrNull()
            if (!com.bepinex.android.modpack.ModpackManager.isModpackFileName(displayName)) {
                android.widget.Toast.makeText(
                    context,
                    context.getString(R.string.modpack_invalid_file),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
                return@rememberLauncherForActivityResult
            }
            fun runImport(overwrite: Boolean) {
                if (importJob?.isActive == true) return
                importJob = composeScope.launch(Dispatchers.IO) {
                    try {
                        val imported = modpackManager.importModpack(
                            game.packageName,
                            uri,
                            context,
                            displayName,
                            overwrite
                        )
                        withContext(Dispatchers.Main) {
                            if (imported != null) {
                                modpackRefreshKey++
                            } else {
                                android.widget.Toast.makeText(
                                    context,
                                    context.getString(R.string.modpack_invalid_archive),
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    } catch (_: kotlinx.coroutines.CancellationException) {
                    } catch (error: Exception) {
                        com.bepinex.android.BepInExLog.e("Import failed", error)
                        withContext(Dispatchers.Main) {
                            android.widget.Toast.makeText(context, "Import failed", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    } finally {
                        withContext(NonCancellable + Dispatchers.Main) {
                            importJob = null
                        }
                    }
                }
            }
            fun startImportAfterChecks() {
                val destination = modpackManager.importNameFromArchive(displayName)
                val exists = destination.isNotEmpty() &&
                    modpackManager.modpackDirectoryExists(game.packageName, destination)
                if (!exists) {
                    runImport(overwrite = false)
                    return
                }
                overwritePrompt = OverwritePrompt(
                    name = destination,
                    onOverwrite = { runImport(overwrite = true) },
                    onCancel = {}
                )
            }
            composeScope.launch(Dispatchers.IO) {
                val peeked = modpackManager.peekModpackInfo(context, uri, displayName)
                withContext(Dispatchers.Main) {
                    if (peeked != null &&
                        !ModpackManager.isGameVersionCompatible(peeked.gameVersion, game.versionName)
                    ) {
                        versionMismatchPrompt = VersionMismatchPrompt(
                            message = context.getString(
                                R.string.modpack_game_version_mismatch_message,
                                peeked.gameVersion,
                                game.versionName
                            ),
                            onContinue = { startImportAfterChecks() }
                        )
                    } else {
                        startImportAfterChecks()
                    }
                }
            }
        }
    }
    // Add mod to modpack file picker — inline import to avoid navigation reset
    val addModLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val targetModpack = addModTrigger
        if (uri != null && targetModpack != null) {
            val game = selectedGame
            if (game != null) {
                val displayName = runCatching {
                    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameColumn = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            nameColumn.takeIf { it >= 0 }?.let(cursor::getString)
                        } else {
                            null
                        }
                    }
                }.getOrNull()
                when {
                    ModpackManager.isModpackFileName(displayName) -> {
                        android.widget.Toast.makeText(
                            context,
                            context.getString(R.string.modpack_add_mod_archive_hint),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                    !ModpackManager.isModFileName(displayName) -> {
                        android.widget.Toast.makeText(
                            context,
                            context.getString(R.string.modpack_invalid_mod_file),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                    else -> {
                        composeScope.launch(Dispatchers.IO) {
                            // Must use Activity context — URI permission is on the Activity
                            val added = modpackManager.addModFromUri(
                                context,
                                game.packageName,
                                targetModpack,
                                uri
                            )
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                if (added != null) {
                                    modpackRefreshKey++
                                } else {
                                    android.widget.Toast.makeText(
                                        context,
                                        context.getString(R.string.import_failed),
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    }
                }
            }
        }
        addModTrigger = null
    }

    LaunchedEffect(importModpackTrigger) {
        if (importModpackTrigger) {
            importModpackLauncher.launch(arrayOf("application/zip", com.bepinex.android.modpack.ModpackManager.MODPACK_MIME_TYPE))
            importModpackTrigger = false
        }
    }

    LaunchedEffect(addModTrigger) {
        if (addModTrigger != null) {
            addModLauncher.launch(arrayOf("*/*"))
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val showBottomBar = currentRoute == NavRoutes.MAIN
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(showBottomBar) {
        if (!showBottomBar) focus.clearFocus(force = true)
    }

    val pagerState = androidx.compose.foundation.pager.rememberPagerState(pageCount = { 4 })

    // Switching between the side rail and bottom bar replaces the pager. Keep the
    // scroll positions and market filters outside both pager compositions.
    val gameList = rememberLazyListState()
    val modpackList = key(selectedGame?.packageName) { rememberLazyListState() }
    val marketState = rememberMarketBrowseState()
    val settingsList = rememberLazyListState()
    // Read only the offline index while a neighboring tab is idle. Do not start
    // a network refresh, request icons or compose the market on the game page.
    val nearMarket by remember(pagerState) {
        derivedStateOf { !pagerState.isScrollInProgress && abs(pagerState.settledPage - 2) == 1 }
    }
    if (nearMarket && showBottomBar && marketState.listing == null) {
        val unknownAuthor = stringResource(R.string.market_unknown_author)
        LaunchedEffect(marketState, language, unknownAuthor) {
            delay(200)
            marketState.prepareOffline(context, unknownAuthor)
        }
    }
    val configuration = LocalConfiguration.current
    val isTablet = configuration.screenWidthDp >= 600
    val density = LocalDensity.current
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    val showPhoneBottomBar = showBottomBar && !isTablet
    val bottomBarFraction by animateFloatAsState(
        targetValue = if (showPhoneBottomBar) 1f else 0f,
        animationSpec = if (animationDisabled) snap() else spring(),
        label = "phoneBottomBar"
    )
    // Only the bar moves. Its animation must not resize both destinations on every frame.
    var railWidthPx by remember { mutableIntStateOf(0) }
    // Keep visited tabs in the composition across detail routes. Only place them
    // while MAIN is visible, including the interactive phase of a back gesture.
    val mainVisibility = remember { mutableStateOf<State<Float>?>(null) }
    val placeMain by remember { derivedStateOf { (mainVisibility.value?.value ?: 0f) > 0f } }
    val mainPageModifier = Modifier.fillMaxSize().layout { measurable, constraints ->
        val pager = measurable.measure(constraints)
        layout(pager.width, pager.height) {
            if (placeMain) pager.placeWithLayer(0, 0) { alpha = mainVisibility.value?.value ?: 0f }
        }
    }.padding(
        start = if (isTablet) with(density) { railWidthPx.toDp() } else 0.dp,
        bottom = if (isTablet) 0.dp else with(density) { bottomBarHeightPx.toDp() }
    )
    var trackCoachMarks by remember {
        mutableStateOf(!AppSettings.isCoachMarksShown(context) || !AppSettings.isModpackCoachMarksShown(context))
    }
    val coachTargets = remember { CoachMarkTargets() }
    var showCoachMarks by remember { mutableStateOf(false) }
    var showModpackCoachMarks by remember { mutableStateOf(false) }

    if (trackCoachMarks) {
        LaunchedEffect(selectedGame?.packageName, currentRoute, pagerState.currentPage, coachTargets.launchRect) {
            if (showCoachMarks) return@LaunchedEffect
            showCoachMarks = AppSettings.isOnboardingCompleted(context) &&
                !AppSettings.isCoachMarksShown(context) &&
                selectedGame != null &&
                currentRoute == NavRoutes.MAIN &&
                pagerState.currentPage == 0 &&
                coachTargets.launchRect != null
        }

        LaunchedEffect(
            selectedGame?.packageName,
            currentRoute,
            pagerState.settledPage,
            coachTargets.actionsFabRect,
            showCoachMarks
        ) {
            if (showModpackCoachMarks) return@LaunchedEffect
            showModpackCoachMarks = AppSettings.isOnboardingCompleted(context) &&
                !AppSettings.isModpackCoachMarksShown(context) &&
                selectedGame != null &&
                currentRoute == NavRoutes.MAIN &&
                pagerState.settledPage == 1 &&
                !showCoachMarks &&
                coachTargets.actionsFabRect != null
        }
    }

    CompositionLocalProvider(LocalCoachMarkTargets provides coachTargets.takeIf { trackCoachMarks }) {
    Box(modifier = Modifier.fillMaxSize()) {
    var pageChange by remember { mutableStateOf<Job?>(null) }
    fun openMainPage(index: Int) {
        if ((index == 1 || index == 3) && selectedGame == null) return
        if (currentRoute != NavRoutes.MAIN) return
        if (pagerState.currentPage == index && !pagerState.isScrollInProgress && pageChange?.isActive != true) return
        pageChange?.cancel()
        pageChange = composeScope.launch {
            if (animationDisabled || abs(pagerState.currentPage - index) > 1) {
                pagerState.scrollToPage(index)
            } else {
                pagerState.animateScrollToPage(index)
            }
        }
    }
    fun openDetail(route: String) {
        if (navController.currentDestination?.route == NavRoutes.MAIN) {
            navController.navigate(route) { launchSingleTop = true }
        }
    }
    val glassBackdrop = LocalBackdrop.current
    val modpacksCoachModifier = if (trackCoachMarks) {
        Modifier.onGloballyPositioned(coachTargets::updateModpacks)
    } else Modifier
    Scaffold(
        containerColor = glassContainerColor(MaterialTheme.colorScheme.background),
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { _ ->
        // Main pager — Games, Modpacks, Market, Settings.
        // Landscape uses the side rail, so pages move vertically and
        // the pager does not steal the lists' own vertical scroll.
        @Composable
        fun MainPage(page: Int) {
            // Retain visited tabs. Warm just the adjacent local pack list once the
            // game page is idle. The market page starts only on selection or swipe.
            var visited by remember { mutableStateOf(false) }
            if (!visited) {
                if (page == 1 && !isScanning && selectedGame != null && showBottomBar) {
                    LaunchedEffect(pagerState) {
                        delay(400)
                        if (pagerState.settledPage == 0 && !pagerState.isScrollInProgress) visited = true
                    }
                }
                val visible by remember(pagerState, page) {
                    derivedStateOf {
                        val distance = page - pagerState.currentPage
                        distance == 0 || page == pagerState.targetPage ||
                            (abs(distance) == 1 && distance * pagerState.currentPageOffsetFraction > 0f)
                    }
                }
                if (!visible) {
                    Box(Modifier.fillMaxSize())
                    return
                }
                SideEffect { visited = true }
            }
            when (page) {
                0 -> GameScreen(
                    listState = gameList,
                    detectedGames = detectedGames,
                    selectedGame = selectedGame,
                    isScanning = isScanning,
                    isFrameworkReady = isFrameworkReady,
                    isExtracting = isExtracting,
                    extractionStatus = extractionStatus,
                    extractionError = extractionError,
                    activeModpackName = activeModpackName,
                    activeModpackEnabledCount = if (activeModpackName != null)
                        modpacks.find { it.name == activeModpackName }?.enabledModCount ?: 0 else 0,
                    activeModpackModCount = if (activeModpackName != null)
                        modpacks.find { it.name == activeModpackName }?.modCount ?: 0 else 0,
                    onSelectGame = onSelectGame,
                    onRescan = onRescan,
                    onLaunch = {
                        if (isSwitchingModpack) {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.launch_wait_modpack_switch),
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            onLaunch(activeModpackName)
                        }
                    },
                    isSwitchingModpack = isSwitchingModpack,
                    onManageSaves = {
                        selectedGame?.let { game ->
                            navController.navigate(NavRoutes.saveImport(game.packageName))
                        }
                    },
                    onExportLogs = onExportLogs,
                    onShowAnnouncement = onShowAnnouncement,
                    showIncompleteBanner = showIncompleteBanner
                )
                1 -> {
                    val packageName = selectedGame?.packageName ?: ""

                    ModpackListScreen(
                        listState = modpackList,
                        packageName = packageName,
                        targetGameLabel = selectedGame?.label ?: packageName,
                        gameVersion = selectedGame?.versionName.orEmpty(),
                        modpacks = modpacks,
                        activeModpackName = activeModpackName,
                        isSwitching = isSwitchingModpack,
                        iconRefreshKey = modpackIconRefreshKey,
                        onCreateModpack = { name, createShortcut, iconBitmap, gameVersion ->
                            composeScope.launch {
                                try {
                                    val created = withContext(Dispatchers.IO) {
                                        val pack = checkNotNull(modpackManager.createModpack(packageName, name, gameVersion))
                                        modpackManager.updateMeta(packageName, pack.name, createShortcut)
                                        if (iconBitmap != null) {
                                            modpackManager.saveModpackIcon(packageName, pack.name, iconBitmap, "png")
                                        }
                                        pack
                                    }
                                    if (createShortcut) {
                                        ModpackShortcutHelper.createShortcut(context, packageName, created.name, created.name)
                                    }
                                } catch (error: Exception) {
                                    if (error is CancellationException) throw error
                                    com.bepinex.android.BepInExLog.e("Cannot create modpack", error)
                                    android.widget.Toast.makeText(context, R.string.runtime_operation_failed,
                                        android.widget.Toast.LENGTH_LONG).show()
                                } finally {
                                    modpackRefreshKey++
                                }
                            }
                        },
                        onDeleteModpack = { name ->
                            composeScope.launch {
                                if (RuntimeCoordinator.delete(context, packageName, name)) {
                                    modpacks = modpacks.filterNot { it.name == name }
                                    modpackRefreshKey++
                                }
                            }
                        },
                        onEditModpack = { oldName, newName, createShortcut, iconBitmap, gameVersion ->
                            composeScope.launch {
                                try {
                                    val normalizedName = modpackManager.normalizeModpackName(newName)
                                    val existingShortcut = withContext(Dispatchers.IO) {
                                        modpackManager.listModpacks(packageName)
                                            .firstOrNull { it.name == oldName }?.createShortcut == true
                                    }
                                    val success = withContext(Dispatchers.IO) {
                                        modpackManager.renameModpack(packageName, oldName, newName)
                                    }
                                    if (success) {
                                        RuntimeCoordinator.onRenamed(context, packageName, oldName, normalizedName)
                                        val shortcutShouldExist = createShortcut || existingShortcut
                                        withContext(Dispatchers.IO) {
                                            modpackManager.updateMeta(packageName, normalizedName,
                                                shortcutShouldExist, gameVersion)
                                            if (iconBitmap != null) {
                                                val ext = if (iconBitmap.config == android.graphics.Bitmap.Config.RGB_565) "jpg" else "png"
                                                modpackManager.saveModpackIcon(packageName, normalizedName, iconBitmap, ext)
                                            }
                                        }
                                        if (createShortcut || (existingShortcut && oldName != normalizedName)) {
                                            if (oldName != normalizedName) {
                                                ModpackShortcutHelper.removeShortcut(context, packageName, oldName)
                                            }
                                            ModpackShortcutHelper.createShortcut(context, packageName, normalizedName, newName)
                                        }
                                        modpackRefreshKey++
                                        modpackIconRefreshKey++
                                    }
                                } catch (error: Exception) {
                                    if (error is CancellationException) throw error
                                    com.bepinex.android.BepInExLog.e("Cannot edit modpack", error)
                                    android.widget.Toast.makeText(context, context.getString(R.string.runtime_operation_failed),
                                        android.widget.Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        onSelectModpack = { name ->
                            RuntimeCoordinator.requestSwitch(context, packageName, name)
                        },
                        onOpenModpack = { name ->
                            openDetail(NavRoutes.modpackDetail(packageName, name))
                        },
                        onExportModpack = { name ->
                            startModpackExport(packageName, name)
                        },
                        onImportModpack = { importModpackTrigger = true },
                        onRefresh = {
                            modpackRefreshKey++
                            modpackIconRefreshKey++
                        },
                        onImportDownloadFiles = { files ->
                            val game = selectedGame ?: return@ModpackListScreen
                            if (importJob?.isActive == true) return@ModpackListScreen
                            fun runDownloadImport() {
                                if (importJob?.isActive == true) return
                                importJob = composeScope.launch(Dispatchers.IO) {
                                var importedCount = 0
                                try {
                                    files.forEach { file ->
                                        val destination = modpackManager.importNameFromArchive(file.name)
                                        val exists = destination.isNotEmpty() &&
                                            modpackManager.modpackDirectoryExists(
                                                game.packageName,
                                                destination
                                            )
                                        val overwrite = if (exists) {
                                            withContext(Dispatchers.Main) {
                                                confirmOverwrite(destination)
                                            }
                                        } else {
                                            false
                                        }
                                        if (exists && !overwrite) return@forEach
                                        val imported = modpackManager.importModpack(
                                            game.packageName,
                                            file,
                                            overwrite = overwrite
                                        )
                                        if (imported != null) importedCount++
                                    }
                                    withContext(Dispatchers.Main) {
                                        modpackRefreshKey++
                                        android.widget.Toast.makeText(
                                            context,
                                            context.getString(
                                                R.string.modpack_scan_downloads_imported,
                                                importedCount,
                                                files.size
                                            ),
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                } catch (_: kotlinx.coroutines.CancellationException) {
                                } catch (error: Exception) {
                                    com.bepinex.android.BepInExLog.e("Download import failed", error)
                                    withContext(Dispatchers.Main) {
                                        android.widget.Toast.makeText(
                                            context,
                                            context.getString(R.string.import_failed),
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                } finally {
                                    withContext(NonCancellable + Dispatchers.Main) {
                                        importJob = null
                                    }
                                }
                                }
                            }
                            composeScope.launch(Dispatchers.IO) {
                                val mismatched = files.mapNotNull { file ->
                                    val peeked = modpackManager.peekModpackInfo(file)
                                        ?: return@mapNotNull null
                                    peeked.takeUnless {
                                        ModpackManager.isGameVersionCompatible(
                                            it.gameVersion,
                                            game.versionName
                                        )
                                    }
                                }
                                withContext(Dispatchers.Main) {
                                    if (mismatched.isEmpty()) {
                                        runDownloadImport()
                                    } else {
                                        versionMismatchPrompt = VersionMismatchPrompt(
                                            message = context.getString(
                                                R.string.modpack_game_version_mismatch_batch,
                                                mismatched.size,
                                                game.versionName
                                            ),
                                            onContinue = { runDownloadImport() }
                                        )
                                    }
                                }
                            }
                        }
                    )
                }
                2 -> {
                    val active by remember(pagerState) {
                        derivedStateOf { pagerState.currentPage == 2 || pagerState.targetPage == 2 }
                    }
                    MarketScreen(
                        active = active,
                        state = marketState,
                        onModClick = { modId ->
                            openDetail(NavRoutes.marketModDetail(modId))
                        },
                        gameVersion = selectedGame?.versionName.orEmpty()
                    )
                }
                3 -> {
                    val packageName = selectedGame?.packageName ?: ""
                    val settingsContext = LocalContext.current
                    var floatingLogInGame by remember {
                        mutableStateOf(AppSettings.isFloatingLogInGameEnabled(settingsContext))
                    }
                    var floatingModMenu by remember {
                        mutableStateOf(AppSettings.isFloatingModMenuEnabled(settingsContext))
                    }
                    var useUnstrippedLibUnity by remember {
                        mutableStateOf(AppSettings.isUseUnstrippedLibUnity(settingsContext))
                    }
                    var disableTieredCompilation by remember {
                        mutableStateOf(AppSettings.isTieredCompilationDisabled(settingsContext))
                    }
                    var dynamicColor by remember {
                        mutableStateOf(AppSettings.isDynamicColorEnabled(settingsContext))
                    }
                    SettingsScreen(
                        listState = settingsList,
                        themeMode = themeMode,
                        language = language,
                        dynamicColor = dynamicColor,
                        liquidGlass = liquidGlass,
                        animationDisabled = animationDisabled,
                        floatingLogInGame = floatingLogInGame,
                        floatingModMenu = floatingModMenu,
                        useUnstrippedLibUnity = useUnstrippedLibUnity,
                        disableTieredCompilation = disableTieredCompilation,
                        onNavigateToAbout = { navController.navigate(NavRoutes.ABOUT) },
                        onThemeChanged = onThemeChanged,
                        onLanguageChanged = onLanguageChanged,
                        onDynamicColorChanged = { enabled ->
                            AppSettings.setDynamicColorEnabled(settingsContext, enabled)
                            dynamicColor = enabled
                            onDynamicColorChanged(enabled)
                        },
                        onLiquidGlassChanged = onLiquidGlassChanged,
                        onAnimationDisabledChanged = onAnimationDisabledChanged,
                        onFloatingLogInGameChanged = { enabled ->
                            AppSettings.setFloatingLogInGameEnabled(settingsContext, enabled)
                            floatingLogInGame = enabled
                        },
                        onFloatingModMenuChanged = { enabled ->
                            AppSettings.setFloatingModMenuEnabled(settingsContext, enabled)
                            floatingModMenu = enabled
                        },
                        onUseUnstrippedLibUnityChanged = { enabled ->
                            AppSettings.setUseUnstrippedLibUnity(settingsContext, enabled)
                            useUnstrippedLibUnity = enabled
                        },
                        onDisableTieredCompilationChanged = { disabled ->
                            AppSettings.setTieredCompilationDisabled(settingsContext, disabled)
                            disableTieredCompilation = disabled
                        },
                        onClearBepInEx = { onClearBepInEx(packageName) },
                        onClearDotnet = { onClearDotnet(packageName) },
                        onClearLibUnity = { onClearLibUnity(packageName) },
                        onCopyGameResources = { onCopyGameResources(packageName) },
                        isLanguageIncompleteShown = AppSettings.isLanguageIncompleteShown(settingsContext),
                        onLanguageIncompleteShown = { AppSettings.setLanguageIncompleteShown(settingsContext, true) },
                        onReplayOnboarding = onReplayOnboarding
                    )
                }
            }
        }

        if (isTablet) {
            androidx.compose.foundation.pager.VerticalPager(
                state = pagerState,
                modifier = mainPageModifier,
                beyondViewportPageCount = pagerState.pageCount - 1,
                userScrollEnabled = false
            ) { page -> MainPage(page) }
        } else {
            androidx.compose.foundation.pager.HorizontalPager(
                state = pagerState,
                modifier = mainPageModifier,
                beyondViewportPageCount = pagerState.pageCount - 1
            ) { page -> MainPage(page) }
        }
        if (!showBottomBar) {
            // Shield the pager during a push, including transparent areas of the detail screen.
            Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope {
                while (true) awaitPointerEvent()
            } })
        }

        val navContent: @Composable () -> Unit = {
        NavHost(
            navController = navController,
            startDestination = NavRoutes.MAIN,
            modifier = Modifier.fillMaxSize(),
            enterTransition = {
                when {
                    animationDisabled -> EnterTransition.None
                    targetState.destination.route.isDetailRoute() ->
                        slideInHorizontally(tween(240)) { it / 16 } + fadeIn(tween(160))
                    else -> slideInHorizontally(tween(300)) { it } + fadeIn(tween(200))
                }
            },
            exitTransition = {
                when {
                    animationDisabled -> ExitTransition.None
                    targetState.destination.route.isDetailRoute() -> fadeOut(tween(150))
                    else -> slideOutHorizontally(tween(300)) { -it } + fadeOut(tween(200))
                }
            },
            popEnterTransition = {
                when {
                    animationDisabled -> EnterTransition.None
                    initialState.destination.route.isDetailRoute() -> fadeIn(tween(150))
                    else -> slideInHorizontally(tween(300)) { -it } + fadeIn(tween(200))
                }
            },
            popExitTransition = {
                when {
                    animationDisabled -> ExitTransition.None
                    initialState.destination.route.isDetailRoute() ->
                        slideOutHorizontally(tween(240)) { it / 16 } + fadeOut(tween(160))
                    else -> slideOutHorizontally(tween(300)) { it } + fadeOut(tween(200))
                }
            }
        ) {
                composable(route = NavRoutes.MAIN) {
                    val visibility = transition.animateFloat(
                        transitionSpec = { if (animationDisabled) snap() else tween(150) },
                        label = "mainVisibility"
                    ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
                    DisposableEffect(visibility) {
                        mainVisibility.value = visibility
                        onDispose { if (mainVisibility.value === visibility) mainVisibility.value = null }
                    }
                    Box(Modifier.fillMaxSize())
                }

                // Modpack detail
                composable(
                    route = NavRoutes.MODPACK_DETAIL,
                    arguments = listOf(
                        navArgument("packageName") { type = NavType.StringType },
                        navArgument("modpackName") { type = NavType.StringType }
                    )
                ) { backStackEntry ->
                    val packageName = backStackEntry.arguments?.getString("packageName") ?: return@composable
                    val modpackName = backStackEntry.arguments?.getString("modpackName") ?: return@composable

                    var details by remember(packageName, modpackName) {
                        mutableStateOf(ModpackRows(ModpackDetails(emptyList(), emptyList())))
                    }
                    var loading by remember(packageName, modpackName) { mutableStateOf(true) }
                    var loadFailed by remember(packageName, modpackName) { mutableStateOf(false) }
                    var updating by remember(packageName, modpackName) { mutableStateOf(false) }

                    LaunchedEffect(packageName, modpackName, modpackRefreshKey) {
                        loading = true
                        loadFailed = false
                        try {
                            // Overlap disk work with the animation. Do not compose a large list mid-slide.
                            val loaded = modpackLock.withLock {
                                withContext(Dispatchers.IO) {
                                    ModpackRows(modpackManager.loadDetails(packageName, modpackName))
                                }
                            }
                            backStackEntry.lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
                            if (navController.currentBackStackEntry === backStackEntry) details = loaded
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            loadFailed = true
                            com.bepinex.android.BepInExLog.e("Cannot load modpack details", error)
                        } finally {
                            loading = false
                        }
                    }

                    // A committed write must reach the main list even if this entry has just been popped.
                    fun saveChanges(operation: () -> SavedModChanges?) {
                        if (loading || updating) return
                        composeScope.launch {
                            modpackLock.withLock {
                                try {
                                    val previous = details
                                    val (meta, next) = withContext(NonCancellable + Dispatchers.IO) {
                                        val saved = checkNotNull(operation()) { "Modpack metadata update failed" }
                                        saved.meta to saved.applyTo(previous.details)?.let(::ModpackRows)
                                    }
                                    modpacks = modpacks.map {
                                        if (it.name == modpackName && it.packageName == packageName) meta else it
                                    }
                                    if (next == null) modpackRefreshKey++ else details = next
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    modpackRefreshKey++
                                    com.bepinex.android.BepInExLog.e("Cannot save mod settings", error)
                                    android.widget.Toast.makeText(context, R.string.runtime_operation_failed,
                                        android.widget.Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }

                    fun updateDetails(successMessage: (() -> String)? = null, operation: () -> Boolean) {
                        if (updating || loading) return
                        updating = true
                        composeScope.launch {
                            try {
                                withContext(NonCancellable + Dispatchers.IO) {
                                    modpackLock.withLock { check(operation()) { "Modpack update failed" } }
                                }
                                successMessage?.let {
                                    android.widget.Toast.makeText(context, it(), android.widget.Toast.LENGTH_SHORT).show()
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                com.bepinex.android.BepInExLog.e("Cannot update modpack details", error)
                                android.widget.Toast.makeText(context, context.getString(R.string.runtime_operation_failed),
                                    android.widget.Toast.LENGTH_LONG).show()
                            } finally {
                                updating = false
                                modpackRefreshKey++
                            }
                        }
                    }

                    ModpackDetailScreen(
                        packageName = packageName,
                        modpackName = modpackName,
                        rows = details,
                        isLoading = loading || updating,
                        loadFailed = loadFailed,
                        onRetry = { modpackRefreshKey++ },
                        onNavigateBack = navController.rememberDetailBack(backStackEntry),
                        onAddMod = { addModTrigger = modpackName },
                        onDeleteMod = { mod ->
                            updateDetails { modpackManager.removeMod(mod.file) }
                        },
                        onRenameMod = { mod, displayName ->
                            saveChanges {
                                modpackManager.saveDllName(packageName, modpackName, mod.relativePath, displayName)
                            }
                        },
                        onSetModCategory = { mod, category ->
                            saveChanges {
                                modpackManager.saveDllCategory(packageName, modpackName, mod.relativePath, category)
                            }
                        },
                        onToggleMod = { mod, enabled ->
                            saveChanges {
                                modpackManager.saveDllsEnabled(packageName, modpackName, listOf(mod.relativePath), enabled)
                            }
                        },
                        onSetModsEnabled = { targets, enabled ->
                            saveChanges {
                                modpackManager.saveDllsEnabled(packageName, modpackName, targets.map { it.relativePath }, enabled)
                            }
                        },
                        onOpenConfig = { configFile ->
                            navController.navigate(NavRoutes.configEditor(packageName, modpackName, configFile.absolutePath))
                        },
                        onViewLog = {
                            navController.navigate(NavRoutes.logViewer(packageName, modpackName))
                        },
                        onBrowseModFiles = {
                            navController.navigate(NavRoutes.modFileBrowser(packageName, modpackName))
                        },
                        onExportModpack = {
                            startModpackExport(packageName, modpackName)
                        },
                        onImportDownloadDlls = { files ->
                            var importedCount = 0
                            updateDetails(successMessage = {
                                context.getString(R.string.modpack_scan_dlls_imported, importedCount, files.size)
                            }) {
                                files.forEach { file ->
                                    if (modpackManager.addMod(packageName, modpackName, file) != null) importedCount++
                                }
                                true
                            }
                        },
                        onImportModsFromModpack = { sourceModpack, relativePaths ->
                            var result = com.bepinex.android.modpack.ModImportResult(0, 0)
                            updateDetails(successMessage = {
                                context.getString(R.string.modpack_import_from_other_imported,
                                    result.importedMods, relativePaths.size, result.importedConfigs)
                            }) {
                                result = modpackManager.importModsFromModpack(packageName, sourceModpack, modpackName, relativePaths)
                                true
                            }
                        }
                    )

                }

                // Modpack file browser
                composable(
                    route = NavRoutes.MOD_FILE_BROWSER,
                    arguments = listOf(
                        navArgument("packageName") { type = NavType.StringType },
                        navArgument("modpackName") { type = NavType.StringType }
                    )
                ) { backStackEntry ->
                    val packageName = backStackEntry.arguments?.getString("packageName")
                        ?: return@composable
                    val modpackName = backStackEntry.arguments?.getString("modpackName")
                        ?: return@composable
                    val modpackDirectory = BepInExPaths.getModpackDir(packageName, modpackName)

                    ModFileBrowserScreen(
                        rootDirectory = modpackDirectory,
                        onNavigateBack = navController.rememberDetailBack(backStackEntry),
                        onFileClick = { file ->
                            navController.navigate(NavRoutes.configEditor(packageName, modpackName, file.absolutePath)) {
                                launchSingleTop = true
                            }
                        },
                        onDeleteFile = { file ->
                            val (deleted, plugin) = withContext(NonCancellable + Dispatchers.IO) {
                                modpackLock.withLock {
                                    val dll = isPluginsDll(modpackDirectory, file)
                                    deleteModpackFile(modpackDirectory, file) to dll
                                }
                            }
                            if (deleted && plugin) modpackRefreshKey++
                            deleted
                        }
                    )
                }

                // Log Viewer
                composable(
                    route = NavRoutes.LOG_VIEWER,
                    arguments = listOf(
                        navArgument("packageName") { type = NavType.StringType },
                        navArgument("modpackName") { type = NavType.StringType }
                    )
                ) { backStackEntry ->
                    val pkg = backStackEntry.arguments?.getString("packageName") ?: return@composable
                    val mpName = backStackEntry.arguments?.getString("modpackName") ?: return@composable
                    val logFile = com.bepinex.android.BepInExPaths.getModpackLogFile(pkg, mpName)

                    val autoScroll = AppSettings.isLogAutoScrollEnabled(context)
                    val logWordWrap = AppSettings.isLogWordWrapEnabled(context)
                    val logLineNumbers = AppSettings.isLogLineNumbersEnabled(context)

                    LogViewerScreen(
                        logFilePath = logFile.absolutePath,
                        onNavigateBack = { navController.safePopBackStack() },
                        onSettingsClick = { navController.navigate(NavRoutes.LOG_VIEWER_SETTINGS) },
                        autoScroll = autoScroll,
                        wordWrap = logWordWrap,
                        showLineNumbers = logLineNumbers,
                        onAutoScrollChange = { AppSettings.setLogAutoScrollEnabled(context, it) },
                        onWordWrapChange = { AppSettings.setLogWordWrapEnabled(context, it) },
                        onLineNumbersChange = { AppSettings.setLogLineNumbersEnabled(context, it) }
                    )
                }

                // Log Viewer Settings
                composable(route = NavRoutes.LOG_VIEWER_SETTINGS) {
                    var autoScroll by remember { mutableStateOf(AppSettings.isLogAutoScrollEnabled(context)) }
                    var logWordWrap by remember { mutableStateOf(AppSettings.isLogWordWrapEnabled(context)) }
                    var logLineNumbers by remember { mutableStateOf(AppSettings.isLogLineNumbersEnabled(context)) }

                    LogViewerSettingsScreen(
                        onNavigateBack = { navController.safePopBackStack() },
                        autoScroll = autoScroll,
                        wordWrap = logWordWrap,
                        showLineNumbers = logLineNumbers,
                        onAutoScrollChange = {
                            autoScroll = it
                            AppSettings.setLogAutoScrollEnabled(context, it)
                        },
                        onWordWrapChange = {
                            logWordWrap = it
                            AppSettings.setLogWordWrapEnabled(context, it)
                        },
                        onLineNumbersChange = {
                            logLineNumbers = it
                            AppSettings.setLogLineNumbersEnabled(context, it)
                        }
                    )
                }

                // Config Editor
                composable(
                    route = NavRoutes.CONFIG_EDITOR,
                    arguments = listOf(
                        navArgument("packageName") { type = NavType.StringType },
                        navArgument("modpackName") { type = NavType.StringType },
                        navArgument("filePath") { type = NavType.StringType }
                    )
                ) { backStackEntry ->
                    val packageName = backStackEntry.arguments?.getString("packageName") ?: return@composable
                    val modpackName = backStackEntry.arguments?.getString("modpackName") ?: return@composable
                    val file = File(backStackEntry.arguments?.getString("filePath") ?: return@composable)
                    val root = BepInExPaths.getModpackDir(packageName, modpackName)

                    val wordWrap = AppSettings.isViewerWordWrapEnabled(context)
                    val showLineNumbers = AppSettings.isViewerLineNumbersEnabled(context)

                    TextViewerScreen(
                        file = file,
                        resolveFile = { editableModpackFile(root, it) },
                        onNavigateBack = navController.rememberDetailBack(backStackEntry),
                        onSave = { target, content -> target.writeText(content) },
                        onSettingsClick = { navController.navigate(NavRoutes.VIEWER_SETTINGS) },
                        wordWrap = wordWrap,
                        showLineNumbers = showLineNumbers
                    )
                }

                // Viewer Settings
                composable(route = NavRoutes.VIEWER_SETTINGS) {
                    var wordWrap by remember { mutableStateOf(AppSettings.isViewerWordWrapEnabled(context)) }
                    var showLineNumbers by remember { mutableStateOf(AppSettings.isViewerLineNumbersEnabled(context)) }

                    ViewerSettingsScreen(
                        onNavigateBack = { navController.safePopBackStack() },
                        wordWrap = wordWrap,
                        showLineNumbers = showLineNumbers,
                        onWordWrapChange = {
                            wordWrap = it
                            AppSettings.setViewerWordWrapEnabled(context, it)
                        },
                        onLineNumbersChange = {
                            showLineNumbers = it
                            AppSettings.setViewerLineNumbersEnabled(context, it)
                        }
                    )
                }

                // Save Import
                composable(
                    route = NavRoutes.SAVE_IMPORT,
                    arguments = listOf(
                        navArgument("packageName") { type = NavType.StringType }
                    )
                ) { backStackEntry ->
                    val packageName = backStackEntry.arguments?.getString("packageName") ?: return@composable
                    SaveImportScreen(
                        packageName = packageName,
                        onBack = { navController.safePopBackStack() }
                    )
                }

                // Market mod detail
                composable(
                    route = NavRoutes.MARKET_MOD_DETAIL,
                    arguments = listOf(
                        navArgument("modId") { type = NavType.StringType }
                    )
                ) { backStackEntry ->
                    val modId = backStackEntry.arguments?.getString("modId") ?: return@composable
                    MarketModDetailScreen(
                        modId = modId,
                        onBack = navController.rememberDetailBack(backStackEntry),
                        gameVersion = selectedGame?.versionName.orEmpty(),
                        packageName = selectedGame?.packageName.orEmpty(),
                        gameLabel = selectedGame?.label.orEmpty(),
                        onModpacksChanged = { modpackRefreshKey++ }
                    )
                }

                // About
                composable(
                    route = NavRoutes.ABOUT
                ) {
                    val context = LocalContext.current
                    val versionName = runCatching {
                        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.170"
                    }.getOrDefault("0.170")
                    AboutScreen(
                        versionName = versionName,
                        onNavigateBack = { navController.safePopBackStack() },
                        onNavigateToCredits = { navController.navigate(NavRoutes.CREDITS) }
                    )
                }

                // Credits
                composable(
                    route = NavRoutes.CREDITS
                ) {
                    CreditsScreen(onNavigateBack = { navController.safePopBackStack() })
                }
            }
                exportProgress?.let { progress ->
                    GlassAlertDialog(
                        onDismissRequest = {},
                        title = { Text(stringResource(R.string.modpack_export)) },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (progress.phase == "preparing") {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                    Text(stringResource(R.string.modpack_export_preparing))
                                } else {
                                    LinearProgressIndicator(
                                        progress = { progress.fraction },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        stringResource(
                                            R.string.modpack_export_progress,
                                            progress.completedFiles,
                                            progress.totalFiles
                                        )
                                    )
                                    progress.currentFile?.let {
                                        Text(it, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { exportJob?.cancel() }) {
                                Text(stringResource(R.string.modpack_export_cancel))
                            }
                        }
                    )
                }
                if (importJob?.isActive == true) {
                    GlassAlertDialog(
                        onDismissRequest = {},
                        title = { Text(stringResource(R.string.modpack_import)) },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                Text(stringResource(R.string.modpack_importing))
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { importJob?.cancel() }) {
                                Text(stringResource(R.string.modpack_import_cancel))
                            }
                        }
                    )
                }
                overwritePrompt?.let { prompt ->
                    GlassAlertDialog(
                        onDismissRequest = {
                            prompt.onCancel()
                        },
                        title = { Text(stringResource(R.string.modpack_already_exists)) },
                        text = {
                            Text(stringResource(R.string.modpack_overwrite_message, prompt.name))
                        },
                        confirmButton = {
                            TextButton(onClick = { prompt.onOverwrite() }) {
                                Text(stringResource(R.string.modpack_overwrite_confirm))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { prompt.onCancel() }) {
                                Text(stringResource(R.string.modpack_import_cancel))
                            }
                        }
                    )
                }
                versionMismatchPrompt?.let { prompt ->
                    GlassAlertDialog(
                        onDismissRequest = { versionMismatchPrompt = null },
                        title = { Text(stringResource(R.string.modpack_game_version_mismatch_title)) },
                        text = { Text(prompt.message) },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    versionMismatchPrompt = null
                                    prompt.onContinue()
                                }
                            ) {
                                Text(stringResource(R.string.modpack_game_version_mismatch_continue))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { versionMismatchPrompt = null }) {
                                Text(stringResource(R.string.modpack_import_cancel))
                            }
                        }
                    )
                }
        } // navContent

        navContent()
        if (isTablet && showBottomBar) {
            Box(Modifier.fillMaxHeight().onSizeChanged { railWidthPx = it.width }) {
                if (glassBackdrop != null) {
                    LiquidSideTabs(
                        selectedTabIndex = { pagerState.currentPage },
                        onTabSelected = ::openMainPage,
                        backdrop = glassBackdrop,
                        tabsCount = 4,
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(88.dp)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(start = 8.dp, top = 12.dp, bottom = 12.dp)
                    ) {
                        LiquidSideTab(onClick = { openMainPage(0) }) {
                            Icon(Icons.Filled.SportsEsports, stringResource(R.string.nav_games))
                            Text(stringResource(R.string.nav_games), style = MaterialTheme.typography.labelSmall)
                        }
                        LiquidSideTab(
                            onClick = { openMainPage(1) },
                            modifier = modpacksCoachModifier
                        ) {
                            Icon(Icons.Filled.FolderZip, stringResource(R.string.nav_modpacks))
                            Text(stringResource(R.string.nav_modpacks), style = MaterialTheme.typography.labelSmall)
                        }
                        LiquidSideTab(onClick = { openMainPage(2) }) {
                            Icon(Icons.Filled.Storefront, stringResource(R.string.nav_market))
                            Text(stringResource(R.string.nav_market), style = MaterialTheme.typography.labelSmall)
                        }
                        LiquidSideTab(onClick = { openMainPage(3) }) {
                            Icon(Icons.Filled.Settings, stringResource(R.string.nav_settings))
                            Text(stringResource(R.string.nav_settings), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                } else NavigationRail(
                    modifier = Modifier.glassSurface(
                        RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
                    ),
                    containerColor = glassContainerColor(MaterialTheme.colorScheme.surface),
                    contentColor = MaterialTheme.colorScheme.onSurface
                ) {
                    NavigationRailItem(
                        selected = pagerState.currentPage == 0,
                        onClick = { openMainPage(0) },
                        icon = { Icon(Icons.Filled.SportsEsports, stringResource(R.string.nav_games)) },
                        label = { Text(stringResource(R.string.nav_games)) }
                    )
                    NavigationRailItem(
                        selected = pagerState.currentPage == 1,
                        onClick = { openMainPage(1) },
                        enabled = selectedGame != null,
                        icon = { Icon(Icons.Filled.FolderZip, stringResource(R.string.nav_modpacks)) },
                        label = { Text(stringResource(R.string.nav_modpacks)) },
                        modifier = modpacksCoachModifier
                    )
                    NavigationRailItem(
                        selected = pagerState.currentPage == 2,
                        onClick = { openMainPage(2) },
                        icon = { Icon(Icons.Filled.Storefront, stringResource(R.string.nav_market)) },
                        label = { Text(stringResource(R.string.nav_market)) }
                    )
                    NavigationRailItem(
                        selected = pagerState.currentPage == 3,
                        onClick = { openMainPage(3) },
                        enabled = selectedGame != null,
                        icon = { Icon(Icons.Filled.Settings, stringResource(R.string.nav_settings)) },
                        label = { Text(stringResource(R.string.nav_settings)) }
                    )
                }
            }
        }
    }
    if (!isTablet && glassBackdrop != null) {
        LiquidBottomTabs(
            selectedTabIndex = { pagerState.currentPage },
            onTabSelected = ::openMainPage,
            backdrop = glassBackdrop,
            tabsCount = 4,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .onSizeChanged { bottomBarHeightPx = it.height }
                .offset {
                    IntOffset(
                        x = 0,
                        y = ((1f - bottomBarFraction) * bottomBarHeightPx).roundToInt()
                    )
                }
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            LiquidBottomTab(onClick = { openMainPage(0) }) {
                Icon(Icons.Filled.SportsEsports, stringResource(R.string.nav_games))
                Text(stringResource(R.string.nav_games), style = MaterialTheme.typography.labelSmall)
            }
            LiquidBottomTab(
                onClick = { openMainPage(1) },
                modifier = modpacksCoachModifier
            ) {
                Icon(Icons.Filled.FolderZip, stringResource(R.string.nav_modpacks))
                Text(stringResource(R.string.nav_modpacks), style = MaterialTheme.typography.labelSmall)
            }
            LiquidBottomTab(onClick = { openMainPage(2) }) {
                Icon(Icons.Filled.Storefront, stringResource(R.string.nav_market))
                Text(stringResource(R.string.nav_market), style = MaterialTheme.typography.labelSmall)
            }
            LiquidBottomTab(onClick = { openMainPage(3) }) {
                Icon(Icons.Filled.Settings, stringResource(R.string.nav_settings))
                Text(stringResource(R.string.nav_settings), style = MaterialTheme.typography.labelSmall)
            }
        }
    } else if (!isTablet) {
        NavigationBar(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .onSizeChanged { bottomBarHeightPx = it.height }
                .offset {
                    IntOffset(
                        x = 0,
                        y = ((1f - bottomBarFraction) * bottomBarHeightPx).roundToInt()
                    )
                }
                .glassSurface(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)),
            containerColor = glassContainerColor(MaterialTheme.colorScheme.surface),
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            NavigationBarItem(
                selected = pagerState.currentPage == 0,
                onClick = { openMainPage(0) },
                icon = { Icon(Icons.Filled.SportsEsports, stringResource(R.string.nav_games)) },
                label = { Text(stringResource(R.string.nav_games)) }
            )
            NavigationBarItem(
                selected = pagerState.currentPage == 1,
                onClick = { openMainPage(1) },
                enabled = selectedGame != null,
                icon = { Icon(Icons.Filled.FolderZip, stringResource(R.string.nav_modpacks)) },
                label = { Text(stringResource(R.string.nav_modpacks)) },
                modifier = modpacksCoachModifier
            )
            NavigationBarItem(
                selected = pagerState.currentPage == 2,
                onClick = { openMainPage(2) },
                icon = { Icon(Icons.Filled.Storefront, stringResource(R.string.nav_market)) },
                label = { Text(stringResource(R.string.nav_market)) }
            )
            NavigationBarItem(
                selected = pagerState.currentPage == 3,
                onClick = { openMainPage(3) },
                enabled = selectedGame != null,
                icon = { Icon(Icons.Filled.Settings, stringResource(R.string.nav_settings)) },
                label = { Text(stringResource(R.string.nav_settings)) }
            )
        }
    }
    if (showCoachMarks && currentRoute == NavRoutes.MAIN) {
        CoachMarkOverlay(
            steps = listOf(
                CoachMarkStep(
                    coachTargets.launchRect,
                    stringResource(R.string.coach_launch_title),
                    stringResource(R.string.coach_launch_body)
                ),
                CoachMarkStep(
                    coachTargets.exportLogsRect,
                    stringResource(R.string.coach_export_logs_title),
                    stringResource(R.string.coach_export_logs_body)
                ),
                CoachMarkStep(
                    coachTargets.savesRect,
                    stringResource(R.string.coach_saves_title),
                    stringResource(R.string.coach_saves_body)
                ),
                CoachMarkStep(
                    coachTargets.modpacksRect,
                    stringResource(R.string.coach_modpacks_title),
                    stringResource(R.string.coach_modpacks_body)
                )
            ),
            lastStepContinues = !AppSettings.isModpackCoachMarksShown(context),
            onSkip = {
                AppSettings.setCoachMarksShown(context, true)
                AppSettings.setModpackCoachMarksShown(context, true)
                trackCoachMarks = false
                showCoachMarks = false
                showModpackCoachMarks = false
            },
            onFinished = {
                AppSettings.setCoachMarksShown(context, true)
                showCoachMarks = false
                trackCoachMarks = !AppSettings.isModpackCoachMarksShown(context)
                if (trackCoachMarks) {
                    composeScope.launch {
                        if (animationDisabled) pagerState.scrollToPage(1)
                        else pagerState.animateScrollToPage(1)
                        showModpackCoachMarks = true
                    }
                }
            }
        )
    }
    if (showModpackCoachMarks && currentRoute == NavRoutes.MAIN) {
        CoachMarkOverlay(
            steps = listOf(
                CoachMarkStep(
                    coachTargets.actionsFabRect,
                    stringResource(R.string.coach_modpack_actions_title),
                    stringResource(R.string.coach_modpack_actions_body)
                ),
                CoachMarkStep(
                    coachTargets.vanillaRect,
                    stringResource(R.string.coach_modpack_vanilla_title),
                    stringResource(R.string.coach_modpack_vanilla_body)
                ),
                CoachMarkStep(
                    coachTargets.firstModpackRect,
                    stringResource(R.string.coach_modpack_card_title),
                    stringResource(R.string.coach_modpack_card_body)
                )
            ),
            onFinished = {
                AppSettings.setModpackCoachMarksShown(context, true)
                trackCoachMarks = false
                showModpackCoachMarks = false
            }
        )
    }
    }
    }
}
