package com.bepinex.android

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.LocaleList
import android.provider.Settings
import android.widget.Toast
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.bepinex.android.fusion.Il2CppRedirect
import com.bepinex.android.modpack.RuntimeCoordinator
import com.bepinex.android.modpack.RuntimeLease
import com.bepinex.android.settings.AppSettings
import com.bepinex.android.ui.navigation.BepInExNavHost
import com.bepinex.android.ui.onboarding.OnboardingHost
import com.bepinex.android.ui.theme.BepInExTheme
import com.bepinex.android.ui.theme.GlassAlertDialog
import com.bepinex.android.ui.theme.LiquidGlassHost
import com.bepinex.android.update.UpdateChecker
import com.bepinex.android.update.AnnouncementDialog
import com.bepinex.android.update.IncompleteTranslationDialog
import com.bepinex.android.update.UpdateDialog
import com.bepinex.android.update.BlockedDialog
import com.bepinex.android.update.CrashDialog
import com.bepinex.android.update.openUpdateUrl
import kotlinx.coroutines.*
import java.io.File
import java.util.Properties
import java.util.UUID

private fun isCompleteTranslationLocale(locale: Locale?): Boolean {
    val language = locale?.language?.lowercase(Locale.ROOT) ?: return false
    if (language == "en") return true
    if (language != "zh") return false

    val script = locale.script.lowercase(Locale.ROOT)
    val country = locale.country.uppercase(Locale.ROOT)
    return script != "hant" && country !in setOf("TW", "HK", "MO")
}

private fun usesChineseAnnouncement(language: AppSettings.Language, locale: Locale?): Boolean =
    when (language) {
        AppSettings.Language.CHINESE, AppSettings.Language.CHINESE_TW -> true
        AppSettings.Language.SYSTEM -> locale?.language?.equals("zh", ignoreCase = true) == true
        else -> false
    }

/**
 * Main launcher Activity with Compose UI for BepInEx mod management.
 */
class MainActivity : ComponentActivity() {

    private lateinit var fileExtractor: FileExtractor
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    // Per-game state
    private var detectedGames by mutableStateOf(listOf<GameDetector.DetectedGame>())
    private var selectedGame by mutableStateOf<GameDetector.DetectedGame?>(null)
    private var isScanning by mutableStateOf(true)
    private var isExtracting by mutableStateOf(false)
    private var isFrameworkReady by mutableStateOf(false)
    private var extractionStatus by mutableStateOf("")
    private var extractionError by mutableStateOf<String?>(null)
    private var storagePermissionGranted by mutableStateOf(false)
    private var appListPermissionGranted by mutableStateOf(false)
    private var hasPaused = false

    // Settings state
    private var themeMode by mutableStateOf(AppSettings.ThemeMode.SYSTEM)
    private var language by mutableStateOf(AppSettings.Language.SYSTEM)
    private var dynamicColor by mutableStateOf(false)
    private var liquidGlass by mutableStateOf(false)
    private var animationDisabled by mutableStateOf(false)

    // Update check state
    private var updateInfo by mutableStateOf<UpdateChecker.UpdateInfo?>(null)
    private var showAnnouncement by mutableStateOf(false)
    private var showUpdate by mutableStateOf(false)
    private var showBlocked by mutableStateOf(false)
    private var isCheckingUpdate by mutableStateOf(true)
    private var pendingAnnouncementToShow by mutableStateOf(false)
    private var showIncompleteTranslation by mutableStateOf(false)
    private var showOnboarding by mutableStateOf(false)

    // Crash detection state
    private var crashMonitorJob: Job? = null
    private var exportJob: Job? = null
    private var gameProcessAlive by mutableStateOf(false)
    private var gameProcessStartedAtMillis = 0L
    private var monitoredLaunch: MonitoredLaunch? = null
    private var pluginIssues by mutableStateOf<PluginLoadResult?>(null)
    private var showCrashDialog by mutableStateOf(false)
    private var crashInfo by mutableStateOf<CrashInfo?>(null)

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { checkStoragePermission(requestIfMissing = false) }

    private var requestStorageAfterAppList = false

    private val installedAppsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        BepInExLog.i("GET_INSTALLED_APPS callback granted=$granted")
        onAppListPermissionFinished()
    }

    private val installedAppsSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { onAppListPermissionFinished() }

    companion object {
        /** Saved across activity recreations (e.g. language switch) */
        private var savedPackageName: String? = null
        private var savedPagerPage = 0
    }

    override fun attachBaseContext(newBase: Context?) {
        val ctx = newBase ?: return super.attachBaseContext(newBase)
        val lang = AppSettings.getLanguage(ctx)
        if (lang == AppSettings.Language.SYSTEM) return super.attachBaseContext(newBase)
        val locale = Locale.forLanguageTag(lang.key)
        // Override only the locale so rotations and window resizing still update the UI.
        val config = Configuration()
        config.setLocales(LocaleList(locale))
        super.attachBaseContext(ctx.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )

        // A native crash cannot execute a finally block; archive the previous
        // run before initializing and appending to the current launcher log.
        DebugCrashCollector.collect(this)

        // Initialize settings first (before any Compose rendering)
        AppSettings.initialize(this)
        themeMode = AppSettings.getThemeMode(this)
        language = AppSettings.getLanguage(this)
        dynamicColor = AppSettings.isDynamicColorEnabled(this)
        liquidGlass = AppSettings.isLiquidGlassEnabled(this)
        animationDisabled = AppSettings.isAnimationDisabled(this)

        showOnboarding = !AppSettings.isOnboardingCompleted(this)

        BepInExLog.init(this)
        BepInExLog.i("=== PVZRH Launcher ===")
        BepInExLog.i("Device: ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.SDK_INT}")

        fileExtractor = FileExtractor(this)
        
        val selectedLanguage = AppSettings.getLanguage(this)
        val systemLocale = resources.configuration.locales[0]
        val isCompleteLocale = when (selectedLanguage) {
            AppSettings.Language.SYSTEM -> isCompleteTranslationLocale(systemLocale)
            else -> AppSettings.Language.isCompleteTranslation(selectedLanguage)
        }
        val pendingIncompleteDialog = AppSettings.isPendingIncompleteDialog(this)
        val needsIncompleteDialog = !isCompleteLocale
                && !AppSettings.isLanguageIncompleteShown(this)
        if (isCompleteLocale) {
            if (pendingIncompleteDialog) AppSettings.setPendingIncompleteDialog(this, false)
        } else if (needsIncompleteDialog || pendingIncompleteDialog) {
            AppSettings.setPendingIncompleteDialog(this, false)
            AppSettings.setLanguageIncompleteShown(this, true)
            showIncompleteTranslation = true
        }

        // Compose is installed once; subsequent updates are driven by observable state.
        setupContent()
        appListPermissionGranted = !needsAppListPermission()
        checkStoragePermission(requestIfMissing = !showOnboarding)
        if (showOnboarding) startGameDetection(askAppListPermission = false)
        handleSharedText(intent)
        checkForUpdates()
    }


    private fun completeOnboarding() {
        AppSettings.setOnboardingCompleted(this, true)
        showOnboarding = false
        when (requestAppListPermission(
            thenRequestStorage = !storagePermissionGranted,
            allowSettings = true
        )) {
            InstalledAppsPermission.Request.RuntimeDialog -> return
            InstalledAppsPermission.Request.Settings -> {
                if (detectedGames.isEmpty() && !isScanning) {
                    startGameDetection(askAppListPermission = false)
                }
                return
            }
            InstalledAppsPermission.Request.NotNeeded -> {
                requestStorageAfterAppList = false
                if (!storagePermissionGranted) {
                    checkStoragePermission(requestIfMissing = true)
                } else if (detectedGames.isEmpty() && !isScanning) {
                    startGameDetection(askAppListPermission = false)
                }
            }
        }
    }

    // Storage permission

    private fun checkForUpdates() {
        scope.launch(Dispatchers.IO) {
            val info = UpdateChecker.fetchInfo(this@MainActivity)
            withContext(Dispatchers.Main) {
                updateInfo = info
                isCheckingUpdate = false
                if (info != null) {
                    val currentVersion = try {
                        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
                    } catch (_: Exception) { "" }

                    when {
                        !info.allowStart -> showBlocked = true
                        UpdateChecker.hasUpdate(currentVersion, info.version) -> {
                            showUpdate = true
                        }
                        pendingAnnouncementToShow
                            && info.announcementDate.isNotEmpty()
                            && info.announcementDate != AppSettings.getLastSeenAnnouncementDate(this@MainActivity)
                            && !showOnboarding -> {
                            pendingAnnouncementToShow = false
                            showAnnouncement = true
                        }
                        info.announcementDate.isNotEmpty()
                            && info.announcementDate != AppSettings.getLastSeenAnnouncementDate(this@MainActivity)
                            && !showOnboarding -> {
                            showAnnouncement = true
                        }
                    }
                }
            }
        }
    }

    private fun onDismissAnnouncement() {
        showAnnouncement = false
        updateInfo?.let { AppSettings.setLastSeenAnnouncementDate(this, it.announcementDate) }
    }

    private fun onIncompleteDialogDismissed() {
        // Show announcement next if available, otherwise flag it for when update info loads
        val info = updateInfo
        if (info != null && info.announcementDate.isNotEmpty()
            && info.announcementDate != AppSettings.getLastSeenAnnouncementDate(this)) {
            showAnnouncement = true
        } else {
            pendingAnnouncementToShow = true
        }
    }

    private fun onDismissUpdate() {
        showUpdate = false
        // Show announcement if available and not yet seen. Compose observes both
        // state changes, so dismissing the update always removes it immediately.
        updateInfo?.let {
            if (it.announcementDate.isNotEmpty()
                && it.announcementDate != AppSettings.getLastSeenAnnouncementDate(this)) {
                showAnnouncement = true
            }
        }
    }

    private fun onUpdateNow() {
        updateInfo?.let { openUpdateUrl(this, it.urlApk) }
    }

    private fun checkStoragePermission(requestIfMissing: Boolean) {
        storagePermissionGranted = GameProcessLauncher.hasStorageAccess(this)

        if (!storagePermissionGranted) {
            BepInExLog.w("MANAGE_EXTERNAL_STORAGE not granted  -- showing permission dialog")
            Toast.makeText(this, "Need storage permission to extract BepInEx files", Toast.LENGTH_LONG).show()
            if (requestIfMissing) requestStoragePermission()
        } else {
            BepInExLog.i("Storage permission granted")
            if (!showOnboarding) startGameDetection()
        }
    }

    private val legacyStoragePermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { checkStoragePermission(requestIfMissing = false) }

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            legacyStoragePermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        val manufacturer = Build.MANUFACTURER.lowercase()
        val isHuawei = manufacturer.contains("huawei") || manufacturer.contains("honor")
        if (isHuawei) {
            try {
                val intent = Intent().apply {
                    setClassName("com.huawei.permissionmanager",
                        "com.huawei.permissionmanager.filepermission.FilePermissionActivity")
                }
                storagePermissionLauncher.launch(intent)
                return
            } catch (_: Exception) { }
        }
        try {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:$packageName")
            }
            storagePermissionLauncher.launch(intent)
        } catch (e: Exception) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                storagePermissionLauncher.launch(intent)
            } catch (e2: Exception) {
                BepInExLog.e("Failed to open storage permission settings", e2)
                Toast.makeText(this, "Please grant 'All files access' in app settings", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun needsAppListPermission(): Boolean = InstalledAppsPermission.needsRequest(this)

    private fun requestAppListPermission(
        thenRequestStorage: Boolean = false,
        allowSettings: Boolean = true
    ): InstalledAppsPermission.Request {
        if (!needsAppListPermission()) {
            appListPermissionGranted = true
            return InstalledAppsPermission.Request.NotNeeded
        }
        requestStorageAfterAppList = thenRequestStorage
        return InstalledAppsPermission.request(
            activity = this,
            runtimeLauncher = installedAppsPermissionLauncher,
            settingsLauncher = installedAppsSettingsLauncher,
            allowSettings = allowSettings
        )
    }

    private fun onAppListPermissionFinished() {
        appListPermissionGranted = !needsAppListPermission()
        val alsoStorage = requestStorageAfterAppList
        requestStorageAfterAppList = false
        GameDetector.invalidateCache()
        startGameDetection(askAppListPermission = false)
        if (alsoStorage && !storagePermissionGranted) {
            requestStoragePermission()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleSharedText(intent)
    }

    override fun onPause() {
        hasPaused = true
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        val permissionNow = GameProcessLauncher.hasStorageAccess(this)
        val permissionChanged = permissionNow != storagePermissionGranted
        storagePermissionGranted = permissionNow
        val appListNow = !needsAppListPermission()
        val appListBecameGranted = appListNow && !appListPermissionGranted
        appListPermissionGranted = appListNow
        if (permissionChanged && permissionNow) {
            startGameDetection(askAppListPermission = !showOnboarding)
        }
        if (hasPaused) {
            hasPaused = false
            // Persist runtime logs/config to active modpack when returning from game
            selectedGame?.let { game ->
                val launch = monitoredLaunch
                if (launch == null) RuntimeCoordinator.saveAsync(this, game.packageName)
                else maybeReportGameExit(launch)
            }
        }
        if (appListBecameGranted && !permissionChanged && !isScanning) {
            GameDetector.invalidateCache()
            startGameDetection(askAppListPermission = false)
        }
        selectedGame?.let { ensureFramework(it.packageName) }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    // Share message handling

    /**
     * Handle incoming shared text (e.g. browser sharing the OAuth callback URL).
      * Stores to /PVZRH_Launcher/share_messages.txt for AuthFix to read.
     */
    private fun handleSharedText(intent: Intent) {
        BepInExLog.i("handleSharedText: action=${intent.action}, type=${intent.type}")

        if (intent.action != Intent.ACTION_SEND) {
            BepInExLog.w("Not ACTION_SEND, ignoring")
            return
        }

        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            ?: intent.getStringExtra(Intent.EXTRA_HTML_TEXT)
        if (sharedText.isNullOrEmpty()) {
            BepInExLog.w("No EXTRA_TEXT or EXTRA_HTML_TEXT in share")
            return
        }

        BepInExLog.i("Shared text: ${sharedText.take(200)}")

        if (!sharedText.contains("accounts.innersloth.com")
            && !sharedText.contains("token=")) {
            BepInExLog.w("Not an Innersloth/token URL, ignoring")
            return
        }

        try {
            val shareFile = File(
                Environment.getExternalStorageDirectory(),
                "PVZRH_Launcher/share_messages.txt"
            )
            shareFile.parentFile?.mkdirs()
            shareFile.writeText(sharedText)
            BepInExLog.i("Share message saved (${sharedText.length} chars)")
            Toast.makeText(this, getString(R.string.share_saved), Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            BepInExLog.e("Failed to save share message", e)
        }
    }

    // Game detection

    private fun startGameDetection(askAppListPermission: Boolean = true) {
        if (askAppListPermission) {
            when (requestAppListPermission(allowSettings = false)) {
                InstalledAppsPermission.Request.RuntimeDialog -> return
                InstalledAppsPermission.Request.Settings,
                InstalledAppsPermission.Request.NotNeeded -> Unit
            }
        }

        scope.launch {
            isScanning = true

            try {
                detectedGames = GameDetector.detectGames(this@MainActivity)
                BepInExLog.i("Detected ${detectedGames.size} Unity IL2CPP game(s)")

                // Keep the selection by package name across rescans. If the
                // previously selected game disappeared, clear it and select the
                // first currently detected game when one is available.
                val preferredPackage = savedPackageName ?: selectedGame?.packageName
                val refreshedSelection = preferredPackage?.let { packageName ->
                    detectedGames.firstOrNull { it.packageName == packageName }
                }

                savedPackageName = null
                when {
                    refreshedSelection != null -> {
                        selectedGame = refreshedSelection
                        ensureFramework(refreshedSelection.packageName)
                    }
                    detectedGames.isNotEmpty() -> selectGame(detectedGames.first())
                    else -> {
                        selectedGame = null
                        frameworkJob?.cancel()
                        frameworkPackage = null
                        isExtracting = false
                        isFrameworkReady = false
                        extractionError = null
                    }
                }
            } catch (e: Exception) {
                BepInExLog.e("Game detection failed", e)
            }

            isScanning = false
        }
    }

    private fun selectGame(game: GameDetector.DetectedGame) {
        if (selectedGame?.packageName != game.packageName) pluginIssues = null
        selectedGame = game
        BepInExLog.i("Selected: ${game.label} (${game.packageName})")
        ensureFramework(game.packageName)
    }

    private var frameworkJob: Job? = null
    private var frameworkPackage: String? = null

    private fun ensureFramework(packageName: String, requestPermissionIfMissing: Boolean = false) {
        if (frameworkPackage != packageName) {
            frameworkJob?.cancel()
            isFrameworkReady = false
            isExtracting = false
            frameworkPackage = packageName
        }
        if (!storagePermissionGranted) {
            frameworkJob?.cancel()
            isFrameworkReady = false
            isExtracting = false
            extractionError = getString(R.string.framework_setup_failed_permission)
            if (requestPermissionIfMissing) requestStoragePermission()
            return
        }
        if (frameworkJob?.isActive == true) return
        frameworkJob = scope.launch {
            try {
                val ready = withContext(Dispatchers.IO) {
                    if (GameStorage.awaitReady(packageName)) fileExtractor.isFrameworkReady(packageName) else null
                }
                if (selectedGame?.packageName != packageName) return@launch
                if (ready == null) {
                    isFrameworkReady = false
                    extractionError = getString(R.string.game_storage_unavailable)
                    return@launch
                }
                isFrameworkReady = ready
                extractionError = null
                if (ready) return@launch
                isExtracting = true
                extractionStatus = getString(R.string.extracting)
                val job = coroutineContext.job
                val progress: (String) -> Unit = { text ->
                    scope.launch(Dispatchers.Main.immediate) {
                        if (job.isActive && selectedGame?.packageName == packageName) extractionStatus = text
                    }
                }
                val installed = withContext(Dispatchers.IO) {
                    RuntimeLease.acquire(BepInExPaths.getGameRootDir(packageName)).use {
                        fileExtractor.extractBepInExIfNeeded(packageName, progress)
                        fileExtractor.extractDotnetIfNeeded(packageName, progress)
                        fileExtractor.stageLauncherUiPlugin(packageName)
                        fileExtractor.isFrameworkReady(packageName)
                    }
                }
                if (selectedGame?.packageName == packageName) {
                    isFrameworkReady = installed
                    if (!installed) extractionError = getString(R.string.framework_setup_failed)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (selectedGame?.packageName == packageName) {
                    BepInExLog.e("Framework setup failed", error)
                    isFrameworkReady = false
                    extractionError = getString(R.string.framework_setup_failed)
                }
            } finally {
                if (isActive && selectedGame?.packageName == packageName) {
                    isExtracting = false
                    extractionStatus = ""
                }
            }
        }
    }

    // Launch

    private fun launchGame(modpackName: String? = null) {
        val game = selectedGame ?: return

        if (!isFrameworkReady) {
            Toast.makeText(
                this,
                getString(
                    if (isExtracting) R.string.launch_wait_extraction
                    else R.string.framework_retry
                ),
                Toast.LENGTH_SHORT
            ).show()
            ensureFramework(game.packageName, requestPermissionIfMissing = true)
            return
        }

        BepInExLog.i("=== Launching ${game.label} (modpack: ${modpackName ?: "vanilla"}) via BootstrapActivity ===")

        scope.launch {
            try {
                crashMonitorJob?.cancel()
                gameProcessAlive = false
                monitoredLaunch = null
                pluginIssues = null
                gameProcessStartedAtMillis = System.currentTimeMillis()
                val launch = MonitoredLaunch(game.packageName, UUID.randomUUID().toString())
                if (GameProcessLauncher.launch(this@MainActivity, game.packageName, modpackName, sessionId = launch.id)) {
                    startCrashMonitor(launch)
                }
            } catch (e: Exception) {
                BepInExLog.e("Launch failed", e)
                Toast.makeText(this@MainActivity,
                    "${getString(R.string.launch_failed)} ${e.message.orEmpty()}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private data class MonitoredLaunch(val packageName: String, val id: String)

    private fun startCrashMonitor(launch: MonitoredLaunch) {
        crashMonitorJob?.cancel()
        monitoredLaunch = launch
        gameProcessAlive = true
        crashMonitorJob = scope.launch(Dispatchers.IO) {
            var sawGameProcess = false
            while (isActive && gameProcessAlive) {
                val running = isLauncherGameProcessRunning()
                if (running) sawGameProcess = true
                if (!running && (sawGameProcess || GameDiagnosticSession.read(launch.packageName)["sessionId"] == launch.id ||
                        System.currentTimeMillis() - gameProcessStartedAtMillis > 10_000L)) {
                    reportGameExit(launch)
                }
                delay(500L)
            }
        }
    }

    private fun maybeReportGameExit(launch: MonitoredLaunch) {
        if (!gameProcessAlive) return
        if (isLauncherGameProcessRunning()) return
        scope.launch(Dispatchers.IO) {
            reportGameExit(launch)
        }
    }

    private suspend fun reportGameExit(launch: MonitoredLaunch) {
        val packageName = launch.packageName
        val reportedStart = gameProcessStartedAtMillis
        // Android can briefly hide the process while switching activities.
        delay(1000L)
        if (isLauncherGameProcessRunning()) return
        val shouldReport = withContext(Dispatchers.Main) {
            if (GameProcessLauncher.isRestarting || !gameProcessAlive || monitoredLaunch != launch) false
            else {
                gameProcessAlive = false
                RuntimeCoordinator.saveAsync(this@MainActivity, packageName, launch.id)
                true
            }
        }
        if (!shouldReport) return
        val session = GameDiagnosticSession.read(packageName, filesDir)
        val info = captureCrashInfo(packageName, reportedStart, recordedSession = session)
        withContext(Dispatchers.Main) {
            if (monitoredLaunch != launch) return@withContext
            monitoredLaunch = null
            if (GameProcessLauncher.isRestarting || selectedGame?.packageName != packageName) return@withContext
            if (info != null) {
                crashInfo = info
                showCrashDialog = true
            } else if (session["sessionId"] == launch.id && session["game"] == packageName) {
                pluginIssues = PluginLoadResult.read(session)?.takeIf { it.hasIssues }
            }
        }
    }

    private fun isLauncherGameProcessRunning(): Boolean {
        val expected = "$packageName:game"
        try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            if (am.runningAppProcesses?.any { it.processName == expected } == true) return true
        } catch (_: Exception) { }

        return try {
            java.nio.file.Files.newDirectoryStream(File("/proc").toPath()).use { dirs ->
                val buffer = ByteArray(expected.length + 1)
                dirs.any { dir ->
                    if (!dir.fileName.toString().all { it.isDigit() }) return@any false
                    val cmdline = dir.resolve("cmdline").toFile()
                    if (!cmdline.canRead()) return@any false
                    val count = try {
                        cmdline.inputStream().use { it.read(buffer) }
                    } catch (_: java.io.IOException) {
                        // An unrelated process can disappear between enumeration and opening cmdline.
                        return@any false
                    }
                    count >= expected.length && String(buffer, 0, expected.length, Charsets.UTF_8) == expected &&
                        (count == expected.length || buffer.last() == 0.toByte() || buffer.last() == ' '.code.toByte())
                }
            }
        } catch (_: Exception) {
            true
        }
    }

    private fun captureCrashInfo(
        packageName: String,
        minimumStartedAt: Long = gameProcessStartedAtMillis,
        records: List<ProcessExitDiagnostics.ExitRecord>? = null,
        systemLog: String? = null,
        recordedSession: Properties = GameDiagnosticSession.read(packageName, filesDir)
    ): CrashInfo? {
        return try {
            val session = if ((recordedSession.getProperty("startedAt")?.toLongOrNull() ?: 0L) >= minimumStartedAt)
                recordedSession else java.util.Properties()
            val started = session.getProperty("startedAt")?.toLongOrNull() ?: minimumStartedAt
            if (started <= 0L) return null
            fun freshTail(file: File, limit: Int = 256 * 1024): String =
                if (file.lastModified() >= started - 1000L) readLogTail(file, limit) else ""
            val bepinexLog = freshTail(BepInExPaths.getLogFile(packageName))
            val capturedLogcat = listOf(
                BepInExPaths.getLogcatCaptureArchiveFile(packageName),
                BepInExPaths.getLogcatCaptureFile(packageName)
            ).joinToString("\n") { readLogTail(it) }
            val gameProcess = "${this.packageName}:game"
            val exitRecord = (records ?: ProcessExitDiagnostics.read(
                context = this, sinceMillis = started, processName = gameProcess
            )).firstOrNull { record ->
                record.timestamp >= started && record.processName == gameProcess &&
                    (session.getProperty("pid")?.toIntOrNull()?.let { it == record.pid } ?: true)
            }
            val pid = session.getProperty("pid")?.toIntOrNull() ?: exitRecord?.pid ?: 0
            val javaCrash = freshTail(BepInExPaths.getJavaCrashFile(packageName), 512 * 1024).trim()
                .takeIf { pid > 0 && it.lineSequence().any { line -> line == "process=$pid" } }.orEmpty()
            val logcatText = CrashDiagnosis.selectSessionLogcat(
                capturedLogcat + "\n" + (systemLog ?: DiagnosticLogs.gameLogcat()), pid, gameProcess, started
            )
            val unityRequestedExit = exitRecord?.let {
                GameDiagnosticSession.matchesUnityExit(session, it.pid, it.timestamp, logcatText)
            } == true
            val diagnosis = CrashDiagnosis.analyze(
                javaCrash, logcatText, exitRecord?.reasonLabel, exitRecord?.status ?: 0, unityRequestedExit, session
            )
            val reason = getString(when (diagnosis.kind) {
                CrashDiagnosis.Kind.JAVA -> R.string.crash_reason_java
                CrashDiagnosis.Kind.MANAGED -> R.string.crash_reason_managed
                CrashDiagnosis.Kind.NATIVE -> R.string.crash_reason_native
                CrashDiagnosis.Kind.SIGNAL -> R.string.crash_reason_signal
                CrashDiagnosis.Kind.LOW_MEMORY -> R.string.crash_reason_memory
                CrashDiagnosis.Kind.ANR -> R.string.crash_reason_anr
                CrashDiagnosis.Kind.RESOURCE -> R.string.crash_reason_resource
                CrashDiagnosis.Kind.INITIALIZATION -> R.string.crash_reason_initialization
                CrashDiagnosis.Kind.IL2CPP -> when (session.getProperty("il2cpp.redirect")) {
                    Il2CppRedirect.NOT_READY.name -> R.string.crash_reason_fusion_not_ready
                    else -> R.string.crash_reason_il2cpp_library
                }
                CrashDiagnosis.Kind.UNKNOWN -> return null
            })
            val sections = buildList {
                add("=== Crash diagnosis ===")
                add(reason)
                add(diagnosis.evidence())
                add(getString(R.string.crash_evidence_hint))
                add("\n--- Session ---")
                session.stringPropertyNames().sorted().forEach { add("$it=${session.getProperty(it)}") }
                if (exitRecord != null) {
                    add("\n--- Android process exit ---")
                    add(exitRecord.format())
                }
                if (javaCrash.isNotBlank()) {
                    add("\n--- Java uncaught exception ---")
                    add(javaCrash)
                }
                add("\n--- Game logcat (bounded tail; includes bootstrap/native context) ---")
                add(logcatText.ifBlank { "No logcat available for this session." })
                if (bepinexLog.isNotBlank()) {
                    add("\n--- BepInEx context (errors here alone do not establish the crash cause) ---")
                    add(bepinexLog)
                }
            }
            runCatching {
                BepInExPaths.getCrashReportFile(packageName).bufferedWriter().use { writer ->
                    sections.forEach { writer.appendLine(it) }
                }
            }.onFailure { BepInExLog.w("Could not save crash report: ${it.message}") }
            val detail = (diagnosis.exception ?: diagnosis.signal)?.let { LogMemoryLimits.preview(it, 256) }
            CrashInfo(signal = listOfNotNull(reason, detail).joinToString("\n"), log = DiagnosticLogs.reportPreview(sections))
        } catch (error: Exception) {
            BepInExLog.e("Crash diagnostics failed", error)
            null
        }
    }

    private fun readLogTail(file: File, maxBytes: Int = 256 * 1024): String =
        runCatching { BoundedTextFile.read(file, maxBytes.toLong()).text }.getOrDefault("")

    // Settings actions

    private fun onThemeChanged(mode: AppSettings.ThemeMode) {
        themeMode = mode
        AppSettings.setThemeMode(this, mode)
        // Compose observes themeMode and updates the theme without recreating navigation.
    }

    private fun onLanguageChanged(lang: AppSettings.Language) {
        language = lang
        AppSettings.setLanguage(this, lang)
        savedPackageName = selectedGame?.packageName
        recreate()
    }

    private fun onClearBepInEx(packageName: String) {
        val dir = BepInExPaths.getBepInExDir(packageName)
        if (dir.exists()) {
            dir.deleteRecursively()
            BepInExLog.i("Cleared BepInEx: ${dir.absolutePath}")
            Toast.makeText(this, getString(R.string.done), Toast.LENGTH_SHORT).show()
        }
        ensureFramework(packageName)
    }

    private fun onClearDotnet(packageName: String) {
        val dotnetDir = BepInExPaths.getDotnetDir(filesDir, packageName)
        val dataDir = BepInExPaths.getCopiedDataDir(filesDir, packageName)
        if (dotnetDir.exists()) dotnetDir.deleteRecursively()
        if (dataDir.exists()) dataDir.deleteRecursively()
        BepInExLog.i("Cleared .NET data for $packageName")
        Toast.makeText(this, getString(R.string.done), Toast.LENGTH_SHORT).show()
        ensureFramework(packageName)
    }

    private fun onClearLibUnity(packageName: String) {
        val appDataDir = BepInExPaths.getAppDataDir(filesDir, packageName)
        val libunityDir = java.io.File(appDataDir, "libunity")
        val resId = if (libunityDir.exists()) {
            libunityDir.deleteRecursively()
            BepInExLog.i("Cleared libunity cache: ${libunityDir.absolutePath}")
            R.string.clear_libunity_done
        } else {
            BepInExLog.i("Clear libunity: nothing to clear at ${libunityDir.absolutePath}")
            R.string.clear_libunity_none
        }
        Toast.makeText(this, getString(resId), Toast.LENGTH_SHORT).show()
    }

    private fun onCopyGameResources(packageName: String) {
        scope.launch(Dispatchers.IO) {
            try {
                val gameContext = createPackageContext(packageName,
                    android.content.Context.CONTEXT_IGNORE_SECURITY or android.content.Context.CONTEXT_INCLUDE_CODE)
                // This delegate to BootstrapActivity's logic via reflection or direct copy
                // For now, just trigger re-extraction by deleting Data_copy
                val dataDir = BepInExPaths.getCopiedDataDir(filesDir, packageName)
                if (dataDir.exists()) dataDir.deleteRecursively()
                dataDir.mkdirs()
                // Copy will happen on next launch via BootstrapActivity
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity,
                        "Resources will be copied on next launch", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                BepInExLog.e("Failed to copy resources", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Log export

    private fun onExportLogs() {
        if (exportJob?.isActive == true) return
        exportJob = scope.launch(Dispatchers.IO) {
            try {
                val gamePackages = (listOfNotNull(selectedGame?.packageName) +
                    GameDetector.SUPPORTED_PACKAGES).distinct()
                val exitRecords = ProcessExitDiagnostics.read(this@MainActivity)
                val systemLog = DiagnosticLogs.gameLogcat()
                if (!isLauncherGameProcessRunning()) {
                    gamePackages.forEach { captureCrashInfo(it, 0L, exitRecords, systemLog) }
                }
                val zipFile = LogExporter.export(this@MainActivity, gamePackages, exitRecords, systemLog)

                // Share via system intent
                withContext(Dispatchers.Main) {
                    val uri = androidx.core.content.FileProvider.getUriForFile(
                        this@MainActivity,
                        "${packageName}.provider",
                        zipFile
                    )
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/zip"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, "PVZRH Launcher Logs")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(shareIntent, "Share Logs"))
                }
            } catch (e: Exception) {
                BepInExLog.e("Failed to export logs", e)
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Export failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // UI render

    private data class CrashInfo(val signal: String? = null, val log: String = "")

    private fun dismissCrashDialog() {
        showCrashDialog = false
        crashInfo = null
    }

    @Composable
    private fun StoragePermissionContent(onGrant: () -> Unit) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = getString(R.string.storage_permission_title),
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = getString(R.string.storage_permission_message),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Button(onClick = onGrant) {
                        Text(text = getString(R.string.storage_permission_grant))
                    }
                }
            }
        }
    }

    private fun setupContent() {
        setContent {
            BepInExTheme(themeMode = themeMode, dynamicColor = dynamicColor) {
                LiquidGlassHost(enabled = liquidGlass) {
                if (showOnboarding) {
                    OnboardingHost(
                        detectedGames = detectedGames,
                        isScanning = isScanning,
                        permissionGranted = storagePermissionGranted,
                        appListPermissionGranted = appListPermissionGranted,
                        onRescan = {
                            GameDetector.invalidateCache()
                            startGameDetection(askAppListPermission = false)
                        },
                        onRequestPermission = { requestStoragePermission() },
                        onRequestAppListPermission = { requestAppListPermission() },
                        onFinished = { completeOnboarding() }
                    )
                } else if (storagePermissionGranted) {
                    BepInExNavHost(
                    detectedGames = detectedGames,
                    selectedGame = selectedGame,
                    isScanning = isScanning,
                    isFrameworkReady = isFrameworkReady,
                    isExtracting = isExtracting,
                    extractionStatus = extractionStatus,
                    extractionError = extractionError,
                    gameBannerUrl = updateInfo?.urlGameBanner,
                    themeMode = themeMode,
                    language = language,
                    dynamicColor = dynamicColor,
                    liquidGlass = liquidGlass,
                    animationDisabled = animationDisabled,
                    onSelectGame = { selectGame(it) },
                    onRescan = {
                        GameDetector.invalidateCache()
                        startGameDetection()
                    },
                    onLaunch = { modpackName -> launchGame(modpackName) },
                    onThemeChanged = { onThemeChanged(it) },
                    onLanguageChanged = { onLanguageChanged(it) },
                    onDynamicColorChanged = { enabled ->
                        dynamicColor = enabled
                    },
                    onLiquidGlassChanged = { enabled ->
                        liquidGlass = enabled
                        AppSettings.setLiquidGlassEnabled(this@MainActivity, enabled)
                    },
                    onAnimationDisabledChanged = { disabled ->
                        animationDisabled = disabled
                        AppSettings.setAnimationDisabled(this@MainActivity, disabled)
                    },
                    onClearBepInEx = { onClearBepInEx(it) },
                    onClearDotnet = { onClearDotnet(it) },
                    onClearLibUnity = { onClearLibUnity(it) },
                    onCopyGameResources = { onCopyGameResources(it) },
                    onExportLogs = { onExportLogs() },
                    onShowAnnouncement = {
                        if (updateInfo != null) showAnnouncement = true
                    },
                    showIncompleteBanner = run {
                        val isComplete = when (language) {
                            AppSettings.Language.SYSTEM -> isCompleteTranslationLocale(resources.configuration.locales[0])
                            else -> AppSettings.Language.isCompleteTranslation(language)
                        }
                        !isComplete
                    },
                    onReplayOnboarding = { showOnboarding = true }
                    )
                } else {
                    StoragePermissionContent(onGrant = { requestStoragePermission() })
                }

                // Update / Announcement dialogs
                if (showBlocked) {
                    val isZh = usesChineseAnnouncement(language, resources.configuration.locales[0])
                    val blockedMsg = updateInfo?.let {
                        if (isZh) it.announcementZh else it.announcementEn
                    } ?: ""
                    BlockedDialog(message = blockedMsg)
                }

                if (showUpdate && !showOnboarding) {
                    updateInfo?.let { info ->
                        val isZh = usesChineseAnnouncement(language, resources.configuration.locales[0])
                        val announcement = if (isZh) info.announcementZh else info.announcementEn
                        val currentVersion = try {
                            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
                        } catch (_: Exception) { "" }

                        UpdateDialog(
                            currentVersion = currentVersion,
                            remoteVersion = info.version,
                            updateMessage = announcement,
                            onUpdate = { onUpdateNow() },
                            onSkip = { onDismissUpdate() }
                        )
                    }
                }

                if (showAnnouncement && !showOnboarding) {
                    updateInfo?.let { info ->
                        val isZh = usesChineseAnnouncement(language, resources.configuration.locales[0])
                        val announcement = if (isZh) info.announcementZh else info.announcementEn
                        if (announcement.isNotEmpty()) {
                            AnnouncementDialog(
                                date = info.announcementDate,
                                message = announcement,
                                onDismiss = { onDismissAnnouncement() }
                            )
                        }
                    }
                }

                if (showCrashDialog) {
                    crashInfo?.let { info ->
                        val gameLabel = selectedGame?.label ?: getString(R.string.app_name)
                        CrashDialog(
                            gameName = gameLabel,
                            signal = info.signal,
                            crashLog = info.log,
                            onDismiss = { dismissCrashDialog() },
                            onExportLogs = {
                                dismissCrashDialog()
                                onExportLogs()
                            }
                        )
                    }
                }

                if (!showCrashDialog) pluginIssues?.let { result ->
                    GlassAlertDialog(
                        onDismissRequest = { pluginIssues = null },
                        title = { Text(getString(R.string.plugin_load_issues)) },
                        text = { Text(getString(R.string.plugin_load_summary, result.loaded, result.failed, result.skipped)) },
                        confirmButton = {
                            TextButton(onClick = { pluginIssues = null; onExportLogs() }) {
                                Text(getString(R.string.crash_export_logs))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { pluginIssues = null }) { Text(getString(R.string.close)) }
                        }
                    )
                }
                if (showIncompleteTranslation && !showOnboarding) {
                    IncompleteTranslationDialog(
                        onDismiss = {
                            showIncompleteTranslation = false
                            onIncompleteDialogDismissed()
                        }
                    )
                }
                }
            }
        }
    }
}
