package com.bepinex.android

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Looper
import android.os.LocaleList
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.view.WindowCompat
import com.bepinex.android.fusion.*
import com.bepinex.android.log.GameLogcatCapture
import com.bepinex.android.modpack.RuntimeCoordinator
import com.bepinex.android.modpack.RuntimeLease
import com.bepinex.android.modpack.DirectoryTransaction
import com.bepinex.android.modpack.ModpackRuntimeStore
import com.bepinex.android.GameDiagnosticSession.measure
import com.bepinex.android.settings.AppSettings
import com.bepinex.android.ui.BootstrapView
import top.canyie.pine.Pine
import top.canyie.pine.callback.MethodHook
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern

/**
 * Injects BepInEx into the target game process.
 */
class BootstrapActivity : Activity() {

    companion object {
        const val EXTRA_TARGET_PACKAGE = "target_package"
        const val EXTRA_ACTIVE_MODPACK = "active_modpack" // null/empty = vanilla

        private const val BACKUP_UNITY_VERSION = "2017.0.0"
        private const val GLOBAL_METADATA_FILE = "global-metadata.dat"
        private const val SOURCE_VERSION_FILE = ".source-version"
        private const val REMEMBERED_UNITY_VERSION_FILE = "unity-version.txt"
        private const val METADATA_OVERRIDE_STAMP = "global-metadata.version"

        // Unity version pattern: X.Y.Z[abcfp]N... optionally with suffix
        private val UNITY_VERSION_PATTERN =
            Pattern.compile("^\\d+\\.\\d+\\.\\d+(?:[abcfp]\\d+.*|rc\\d+.*)?$")

        // Known offsets in Unity data files where version strings appear
        private val VERSION_LOOKUP_MAP = mapOf(
            "globalgamemanagers" to intArrayOf(0x14, 0x30),
            "data.unity3d" to intArrayOf(0x12),
            "mainData" to intArrayOf(0x14)
        )

        /** Per-process: guard against re-installing Pine hooks on 2nd launch */
        private val hookInstalled = AtomicBoolean(false)
        /** Per-process: guard against re-running initializeFusion on 2nd launch */
        private val fusionInitialized = AtomicBoolean(false)
        /** Per-process: guard against re-installing base hooks on 2nd launch */
        private val baseHooksInstalled = AtomicBoolean(false)
        private val bootstrapStarted = AtomicBoolean(false)
        @Volatile private var lease: RuntimeLease? = null
    }

    private var preparedConfig: FusionConfig? = null

    private lateinit var loading: BootstrapView
    private var gameIcon: Drawable? = null
    private var screenConfiguration = Configuration()
    private var progress = BootstrapProgress(R.string.bootstrap_status_preparing, 0)

    private fun updateProgress(@StringRes step: Int, percent: Int, detail: String = "") {
        val label = getString(step)
        BepInExLog.i("Bootstrap stage [$percent%]: $label $detail")
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            progress = BootstrapProgress(step, percent, detail)
            loading.showProgress(label, detail, percent)
        }
    }

    override fun attachBaseContext(newBase: Context?) {
        val ctx = newBase ?: return super.attachBaseContext(newBase)
        val lang = AppSettings.getLanguage(ctx)
        val theme = AppSettings.getThemeMode(ctx)
        if (lang == AppSettings.Language.SYSTEM && theme == AppSettings.ThemeMode.SYSTEM) {
            return super.attachBaseContext(ctx)
        }
        val config = Configuration()
        if (lang != AppSettings.Language.SYSTEM) config.setLocales(LocaleList(Locale.forLanguageTag(lang.key)))
        config.uiMode = when (theme) {
            AppSettings.ThemeMode.DARK -> Configuration.UI_MODE_NIGHT_YES
            AppSettings.ThemeMode.LIGHT -> Configuration.UI_MODE_NIGHT_NO
            AppSettings.ThemeMode.SYSTEM -> Configuration.UI_MODE_NIGHT_UNDEFINED
        }
        super.attachBaseContext(ctx.createConfigurationContext(config))
    }

    private fun showLoadingScreen() {
        screenConfiguration = Configuration(resources.configuration)
        val dark = screenConfiguration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_bootstrap)
        loading = findViewById(R.id.bootstrap)
        WindowCompat.getInsetsController(window, loading).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        loading.setGameIcon(gameIcon)
        loading.setModpack(intent.getStringExtra(EXTRA_ACTIVE_MODPACK))
        loading.showProgress(getString(progress.step), progress.detail, progress.percent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Only replace the themed views. The running game bootstrap must never be restarted.
        val changed = screenConfiguration.diff(resources.configuration)
        if (changed and (ActivityInfo.CONFIG_UI_MODE or ActivityInfo.CONFIG_FONT_SCALE) != 0) showLoadingScreen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showLoadingScreen()

        val targetPackage = intent.getStringExtra(EXTRA_TARGET_PACKAGE)
        if (targetPackage == null || targetPackage !in GameDetector.SUPPORTED_PACKAGES) {
            failAndFinish("No target package specified!")
            return
        }

        // Also reject duplicate intents/activity recreation before copying assets or
        // touching a runtime already mapped by the first bootstrap in this process.
        if (!bootstrapStarted.compareAndSet(false, true)) {
            Toast.makeText(this, "Game runtime already started. Launch again from the launcher.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        BepInExLog.i("=== Bootstrap: $targetPackage ===")
        Thread({
            try {
                GameDiagnosticSession.start(this, targetPackage, intent)
                GameLogcatCapture.start(targetPackage)
                runBootstrapFlow(targetPackage)
            } catch (e: Exception) {
                failAndFinish("Bootstrap failed: ${e.message}", e)
            }
        }, "bootstrap-flow").start()
    }

    // Bootstrap flow

    private fun runBootstrapFlow(packageName: String) {
        val targetPackage = packageName
        lease = RuntimeLease.acquire(BepInExPaths.getGameRootDir(packageName))

        // 1. Resolve game launcher
        updateProgress(R.string.bootstrap_status_preparing, 5)
        val launcher = ComponentName(targetPackage, GameDetector.PVZ_LAUNCHER_ACTIVITY)
        val launcherInfo = packageManager.getActivityInfo(launcher, 0)
        loadGameIcon(launcherInfo)

        BepInExLog.i("Game launcher: ${launcher.className}")
        val targetOrientation = resolveTargetOrientation(launcher)

        // 2. Create game context (with DEX access)
        updateProgress(R.string.bootstrap_status_preparing, 10)
        val gameContext: Context = try {
            createPackageContext(targetPackage,
                Context.CONTEXT_IGNORE_SECURITY or Context.CONTEXT_INCLUDE_CODE)
        } catch (e: Exception) {
            throw IllegalStateException("Failed to create game context", e)
        }

        BepInExLog.i("Game context: ${gameContext.packageCodePath}")

        // 3. Prepare Fusion state (paths, extract zips, copy data, detect version)
        val useUnstripped = intent.getBooleanExtra("launch.unstripped", true)
        val disableTieredCompilation = intent.getBooleanExtra("launch.noTiered", false)
        BepInExLog.i("Use unstripped libunity: $useUnstripped")
        BepInExLog.i("Disable tiered compilation: $disableTieredCompilation")
        preparedConfig = prepareFusionState(targetPackage, gameContext, useUnstripped, disableTieredCompilation)

        GameDiagnosticSession.checkpoint()
        measure("pine") { installBaseHooks(gameContext, targetPackage) }
        val launcherClassName = launcher.className
        updateProgress(R.string.bootstrap_status_installing_hooks, 85)
        installLauncherOnCreateHook(gameContext.classLoader, launcherClassName)

        // Start the registered stub via InstrumentationHooks
        updateProgress(R.string.bootstrap_status_launching, 95)
        try {
            ensureLaunchDisplay()
            val launcherClass = gameContext.classLoader.loadClass(launcherClassName)
            BepInExLog.i("Starting game launcher: ${launcherClass.name}")
            measure("fusionSetup") { initializeFusion() }

            runOnMainThread {
                try {
                    val intent = Intent(this, launcherClass).apply {
                        putExtra(InstrumentationHooks.EXTRA_TARGET_ORIENTATION, targetOrientation)
                    }
                    val wrapped = Intent(this, StubActivity::class.java).apply {
                        putExtra(InstrumentationHooks.EXTRA_IS_DYNAMIC_ACTIVITY, true)
                        putExtra(InstrumentationHooks.EXTRA_ORIGINAL_INTENT, intent)
                        putExtra(InstrumentationHooks.EXTRA_TARGET_ORIENTATION, targetOrientation)
                    }
                    startActivity(wrapped)
                    GameDiagnosticSession.handoff()
                    updateProgress(R.string.bootstrap_status_launching, 100)
                    finish()
                } catch (t: Throwable) {
                    failAndFinish("Failed to start game: ${t.message}")
                }
            }
        } catch (e: Exception) {
            throw IllegalStateException("Failed to load launcher class: $launcherClassName", e)
        }
    }

    /**
     * ActivityThread crashes deep inside ContextImpl when a task is launched
     * with an invalid display id (common in clones, secondary users and OEM
     * split-screen implementations). Fail before Unity is touched so the
     * launcher can report a useful error and the process stays recoverable.
     */
    private fun ensureLaunchDisplay() {
        val manager = getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager
            ?: throw IllegalStateException("Display service is unavailable")
        val display = manager.getDisplay(android.view.Display.DEFAULT_DISPLAY)
            ?: throw IllegalStateException(
                "No default display is available. Exit split-screen/clone mode and retry."
            )
        BepInExLog.i("Launch display: id=${display.displayId}, state=${display.state}")
    }

    private fun installBaseHooks(gameContext: Context, targetPackage: String) {
        // 5. Install base Pine hooks
        if (baseHooksInstalled.compareAndSet(false, true)) {
            updateProgress(R.string.bootstrap_status_installing_hooks, 70)
            BepInExLog.i("Installing Pine hooks...")

            val hooksFinished = AtomicBoolean(false)
            val watchdog = Thread({
                try {
                    Thread.sleep(30_000)
                } catch (_: InterruptedException) {
                    return@Thread
                }
                if (hooksFinished.get()) return@Thread
                BepInExLog.e("Pine hook installation timed out after 30s — device may be incompatible")
                failAndFinish("Hook installation timed out. Your device may not be compatible with the hook framework.")
            }, "HookWatchdog").also { it.isDaemon = true; it.start() }

            try {
                val t0 = android.os.SystemClock.elapsedRealtime()
                BepInExLog.i("  [1/5] ClassLoaderHooks...")
                ClassLoaderHooks.installHooks(gameContext.classLoader)
                BepInExLog.i("  [1/5] done (${android.os.SystemClock.elapsedRealtime() - t0}ms)")

                BepInExLog.i("  [2/5] PackageManagerHooks...")
                PackageManagerHooks.installHooks(packageManager)
                BepInExLog.i("  [2/5] done (${android.os.SystemClock.elapsedRealtime() - t0}ms)")

                BepInExLog.i("  [3/5] InstrumentationHooks...")
                InstrumentationHooks.install()
                BepInExLog.i("  [3/5] done (${android.os.SystemClock.elapsedRealtime() - t0}ms)")

                BepInExLog.i("  [4/5] UnityPlayerHooks...")
                val save = RuntimeCoordinator.exitSaver(targetPackage, intent.getStringExtra(EXTRA_ACTIVE_MODPACK),
                    requireNotNull(intent.getStringExtra("launch.id")))
                UnityPlayerHooks.installHooks(gameContext, applicationContext, intent) { terminating ->
                    save(terminating)
                    if (!terminating) {
                        lease?.close()
                        lease = null
                    }
                }
                BepInExLog.i("  [4/5] done (${android.os.SystemClock.elapsedRealtime() - t0}ms)")

                // Android 14 rejects Toasts attributed to the game package (this
                // process does not own it) — redirect them to our own context.
                BepInExLog.i("  [5/5] ToastHooks...")
                ToastHooks.installHooks(this)
                BepInExLog.i("  [5/5] done (${android.os.SystemClock.elapsedRealtime() - t0}ms)")

                BepInExLog.i("Base hooks installed (${android.os.SystemClock.elapsedRealtime() - t0}ms total)")
            } catch (e: Exception) {
                baseHooksInstalled.set(false)
                throw IllegalStateException("Failed to install base hooks", e)
            } finally {
                hooksFinished.set(true)
                watchdog.interrupt()
            }
        } else {
            BepInExLog.i("Base hooks already installed, skipping")
        }
    }

    // Launcher onCreate hook

    private fun installLauncherOnCreateHook(
        gameClassLoader: ClassLoader,
        launcherClassName: String
    ): Boolean {
        if (hookInstalled.get()) return true

        return try {
            val launcherClass = Class.forName(launcherClassName, false, gameClassLoader)
            val onCreateMethod = launcherClass.declaredMethods.firstOrNull { method ->
                method.name == "onCreate" &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0] == Bundle::class.java
            } ?: throw NoSuchMethodException("onCreate(Bundle) not found in $launcherClassName")

            onCreateMethod.isAccessible = true

            Pine.hook(onCreateMethod, object : MethodHook() {
                override fun beforeCall(callFrame: Pine.CallFrame) {
                    if (callFrame.thisObject !is Activity) return

                    val activity = callFrame.thisObject as Activity

                    // Set UnityPlayer.currentActivity early
                    try {
                        val upClass = gameClassLoader.loadClass(
                            "com.unity3d.player.UnityPlayer")
                        val f = upClass.getDeclaredField("currentActivity")
                        f.isAccessible = true
                        f.set(null, activity)
                    } catch (e: Exception) {
                        BepInExLog.w("Failed to set currentActivity: ${e.message}")
                    }
                }
            })

            hookInstalled.set(true)
            BepInExLog.i("Launcher onCreate hook installed for $launcherClassName")
            true
        } catch (e: Exception) {
            BepInExLog.e("Failed to hook launcher onCreate: ${e.message}", e)
            false
        }
    }

    // Initialize Fusion

    private fun initializeFusion() {
        if (!fusionInitialized.compareAndSet(false, true)) return

        val config = preparedConfig
            ?: throw IllegalStateException("Fusion config was not prepared!")

        try {
            NativeLibraryManager.addFusionLibrary("main")
            NativeLibraryManager.addFusionLibrary("fusion")
            NativeLibraryManager.addDataLibrary("il2cpp")
            NativeLibraryManager.addDataLibrary("unity")
            NativeLibraryManager.setupLibraryHooks(config)

            val stagedFile = FusionConfigStore.write(this, config)
            BepInExLog.i("Fusion config staged: ${stagedFile.absolutePath}")
        } catch (t: Throwable) {
            BepInExLog.e("Failed to initialize Fusion", t)
            throw IllegalStateException("Failed to initialize Fusion", t)
        }
    }

    // Prepare Fusion state

    private fun prepareFusionState(
        targetPackage: String,
        gameContext: Context,
        useUnstripped: Boolean = false,
        disableTieredCompilation: Boolean = false
    ): FusionConfig {
        var gameLibDir = gameContext.applicationInfo.nativeLibraryDir
        if (gameLibDir.isNullOrEmpty()) {
            // createPackageContext can yield empty nativeLibraryDir; fall back to PackageManager
            val info = packageManager.getApplicationInfo(targetPackage, 0)
            gameLibDir = info.nativeLibraryDir
            BepInExLog.i("gameLibDir was empty, resolved from PackageManager: $gameLibDir")
        }
        val appLibDir = applicationInfo.nativeLibraryDir

        // Per-game internal data dir
        val appDataDir = BepInExPaths.getAppDataDir(filesDir, targetPackage)

        // Per-game external storage (FusionCore pattern)
        val dataOnSdCard = BepInExPaths.getGameRootDir(targetPackage)

        BepInExLog.i("Paths:")
        BepInExLog.i("  gameLibDir:    $gameLibDir")
        BepInExLog.i("  appLibDir:     $appLibDir")
        BepInExLog.i("  appDataDir:    ${appDataDir.absolutePath}")
        BepInExLog.i("  dataOnSdCard:  ${dataOnSdCard.absolutePath}")

        appDataDir.mkdirs()
        dataOnSdCard.mkdirs()

        // Extract BepInEx to external storage
        updateProgress(R.string.bootstrap_status_extracting_runtime, 15, "BepInEx")
        val fileExtractor = FileExtractor(this)
        measure("framework") {
            fileExtractor.extractBepInExIfNeeded(targetPackage) { BepInExLog.i(it) }
            fileExtractor.stageLauncherUiPlugin(targetPackage)
            updateProgress(R.string.bootstrap_status_extracting_runtime, 25, ".NET")
            fileExtractor.extractDotnetIfNeeded(targetPackage) { BepInExLog.i(it) }
        }

        val bepInExDir = BepInExPaths.getBepInExDir(targetPackage)
        val dotnetDir = BepInExPaths.getDotnetDir(filesDir, targetPackage)

        // Copy Unity Data files from game APK to internal storage.
        // Recopy when the installed game's versionCode or lastUpdateTime changes,
        // so a new libil2cpp.so is not paired with the previous global-metadata.dat.
        val copiedData = BepInExPaths.getCopiedDataDir(filesDir, targetPackage)
        val gameStamp = readInstalledGameStamp(targetPackage)
        measure("gameData") {
            val copyReason = ensureGameDataCopied(gameContext, copiedData, gameStamp)
            GameDiagnosticSession.metric("gameData.cache", copyReason)
            applyMetadataOverride(dataOnSdCard, copiedData, gameStamp, copyReason)
        }

        // Detect Unity version from game data (FusionCore VersionLookup)
        updateProgress(R.string.bootstrap_status_detecting_version, 45)
        val unityVersion = resolveUnityVersion(appDataDir, copiedData)
        BepInExLog.i("Unity version: $unityVersion")

        // Prepare unstripped libunity.so only when explicitly enabled.
        // Offline extract from assets, or download then fall back to assets.
        val useOriginalLibUnity = if (useUnstripped) {
            updateProgress(R.string.bootstrap_status_downloading_libunity, 52)
            BepInExLog.i("Preparing unstripped libunity.so...")
            val unstrippedDir = File(File(appDataDir, "libunity"), "unstripped")
            val downloadedLibUnity = measure("libunity") {
                LibUnityDownloader.ensureLibUnity(this, unstrippedDir) { detail ->
                    updateProgress(R.string.bootstrap_status_downloading_libunity, 52, detail)
                }
            }
            if (downloadedLibUnity == null) {
                BepInExLog.w("Unstripped libunity unavailable; using the game's original libunity.so")
                true
            } else {
                false
            }
        } else {
            BepInExLog.i("Unstripped libunity disabled; using the game's original libunity.so")
            true
        }

        // Apply active modpack (or clear for vanilla mode) with per-modpack state persistence
        updateProgress(R.string.bootstrap_status_deploying, 55)
        val activeModpack = intent.getStringExtra(EXTRA_ACTIVE_MODPACK)
        measure("deployment") {
            RuntimeCoordinator.deployForLaunch(targetPackage, activeModpack,
                intent.getStringExtra("launch.previous"), intent.getStringExtra("launch.id"))
            GameDiagnosticSession.increment("deployments")
        }

        // The target's config is authoritative, including custom local ZIPs and explicit opt-out.
        val config = UnityLibraryConfig(File(bepInExDir, "config/BepInEx.cfg"))
        val metadata = measure("metadata") {
            UnityMetadata.ensure(copiedData, bepInExDir, config) { gameContext.assets.open(it) }
        }
        GameDiagnosticSession.metric("metadata.result", metadata.name)
        when (metadata) {
            UnityMetadata.Result.MISSING -> error(getString(R.string.bootstrap_missing_metadata))
            UnityMetadata.Result.CUSTOM_MISSING ->
                error(getString(R.string.bootstrap_missing_custom_metadata, config.metadataPath))
            UnityMetadata.Result.RESTORED -> BepInExLog.i("Restored missing IL2CPP metadata from the game APK")
            UnityMetadata.Result.FALLBACK -> BepInExLog.i("Using alternate Unity metadata layout for ${config.metadataPath}")
            else -> Unit
        }
        val source = config.source
        updateProgress(R.string.bootstrap_status_preparing_unity_libraries, 57)
        val ready = measure("unityLibraries") {
            UnityLibsDownloader.ensureLibraries(this, File(bepInExDir, "unity-libs"), unityVersion, source) { detail ->
                updateProgress(R.string.bootstrap_status_preparing_unity_libraries, 57, detail)
            }
        }
        if (!ready) {
            BepInExLog.w("Unity libraries unavailable, disabling managed download for this session")
            ModpackRuntimeStore(dataOnSdCard).locked {
                disableUnityDownload(requireNotNull(intent.getStringExtra("launch.id")))
            }
        }

        // Keep this APK's BepInEx assemblies, then add only the modpack's extra
        // core files (for example Newtonsoft.Json.dll).
        val modpackCore = if (activeModpack.isNullOrEmpty()) {
            null
        } else {
            File(BepInExPaths.getModpackDir(targetPackage, activeModpack), "core")
        }
        fileExtractor.mergeModpackCoreExtras(targetPackage, modpackCore)

        updateProgress(R.string.bootstrap_status_registering_libraries, 60)
        File(gameLibDir).listFiles()?.forEach { file ->
            val name = file.name
            if (name.startsWith("lib") && name.endsWith(".so") && name.length > 6) {
                val libName = name.substring(3, name.length - 3)
                NativeLibraryManager.addGameLibrary(libName)
            }
        }

        return FusionConfig(
            gameLibraryDirectory = gameLibDir,
            appLibraryDirectory = appLibDir,
            appDataDirectory = appDataDir.absolutePath,
            bepInExDirectory = bepInExDir.absolutePath,
            dotnetDirectory = dotnetDir.absolutePath,
            unityDataDirectory = copiedData.absolutePath,
            unityVersion = unityVersion,
            gameStamp = gameStamp,
            useOriginalLibUnity = useOriginalLibUnity,
            disableTieredCompilation = disableTieredCompilation
        )
    }

    private enum class DataCopyReason {
        UP_TO_DATE,
        FIRST_COPY,
        VERSION_CHANGED
    }

    /** versionCode + lastUpdateTime of the installed game. */
    private fun readInstalledGameStamp(packageName: String): String {
        return try {
            @Suppress("DEPRECATION")
            val info = packageManager.getPackageInfo(packageName, 0)
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            "$versionCode@${info.lastUpdateTime}"
        } catch (e: Exception) {
            BepInExLog.w("Failed to read installed game version: ${e.message}")
            "unknown"
        }
    }

    /**
     * Returns why [copiedData] was refreshed. A missing version stamp on an
     * existing copy counts as [DataCopyReason.VERSION_CHANGED] so upgrades of
     * this launcher still pick up the current game files.
     */
    private fun ensureGameDataCopied(
        gameContext: Context,
        copiedData: File,
        gameStamp: String
    ): DataCopyReason {
        val dataUnity3d = File(copiedData, "data.unity3d")
        val stampFile = File(copiedData, SOURCE_VERSION_FILE)
        val recorded = stampFile.takeIf { it.isFile }?.readText()?.trim().orEmpty()
        val hasData = dataUnity3d.isFile && dataUnity3d.length() > 0
        val reason = when {
            !hasData -> DataCopyReason.FIRST_COPY
            recorded != gameStamp || gameStamp == "unknown" -> DataCopyReason.VERSION_CHANGED
            else -> DataCopyReason.UP_TO_DATE
        }
        if (reason == DataCopyReason.UP_TO_DATE) {
            BepInExLog.i("Game data cache matches installed version $gameStamp")
            return reason
        }

        if (reason == DataCopyReason.VERSION_CHANGED) {
            BepInExLog.i("Installed game changed ($recorded -> $gameStamp), refreshing copied Data")
        }

        updateProgress(R.string.bootstrap_status_copy_assets, 30)
        DirectoryTransaction(copiedData.parentFile!!).replace(setOf(copiedData.name)) { staged ->
            val target = File(staged, copiedData.name)
            val total = countAssets(gameContext.assets, "bin/Data")
            val updates = ProgressThrottle()
            var count = 0
            var bytes = 0L
            copyAssetsRecursive(gameContext.assets, "bin/Data", target) { copied ->
                bytes += copied
                count++
                if (updates.shouldReport(count == total)) {
                    updateProgress(R.string.bootstrap_status_copy_assets, BootstrapProgress.copyPercent(count, total),
                        getString(R.string.bootstrap_files, count, total))
                }
            }
            check(count == total && File(target, "data.unity3d").length() > 0) { "Incomplete game data" }
            File(target, SOURCE_VERSION_FILE).writeText(gameStamp)
            GameDiagnosticSession.metric("gameData.filesCopied", count)
            GameDiagnosticSession.metric("gameData.bytesCopied", bytes)
        }
        return reason
    }

    /**
     * An external global-metadata.dat is bound to the game stamp it was accepted
     * for. After the game changes, the same file is left unused until it is replaced.
     */
    private fun applyMetadataOverride(
        dataOnSdCard: File,
        copiedData: File,
        gameStamp: String,
        copyReason: DataCopyReason
    ) {
        val overrideMetadata = File(dataOnSdCard, GLOBAL_METADATA_FILE)
        if (!overrideMetadata.isFile) return

        val stampFile = File(dataOnSdCard, METADATA_OVERRIDE_STAMP)
        val fileStamp = "${overrideMetadata.length()}@${overrideMetadata.lastModified()}"
        val recorded = stampFile.takeIf { it.isFile }?.readText()?.trim()
        if (!shouldApplyMetadataOverride(recorded, copyReason, gameStamp, fileStamp)) {
            BepInExLog.w(
                "Skipping global-metadata.dat override; it does not match installed game $gameStamp. " +
                    "Replace the file to apply it to this version."
            )
            stampFile.writeText("rejected|$gameStamp|$fileStamp")
            return
        }

        BepInExLog.i("Applying global-metadata.dat override")
        val targetMetadata = File(copiedData, UnityMetadata.MANAGED)
        try {
            check(overrideMetadata.inputStream().use { UnityMetadata.restore(it, targetMetadata) }) {
                "Ignoring empty global-metadata.dat override"
            }
            stampFile.writeText("ok|$gameStamp|$fileStamp")
        } catch (e: Exception) {
            BepInExLog.e("Failed to apply global-metadata override", e)
        }
    }

    private fun shouldApplyMetadataOverride(
        recorded: String?,
        copyReason: DataCopyReason,
        gameStamp: String,
        fileStamp: String
    ): Boolean {
        if (recorded.isNullOrEmpty()) {
            return copyReason != DataCopyReason.VERSION_CHANGED
        }
        val parts = recorded.split('|')
        if (parts.size != 3) {
            return copyReason != DataCopyReason.VERSION_CHANGED
        }
        val status = parts[0]
        val boundGame = parts[1]
        val boundFile = parts[2]
        if (boundFile != fileStamp) return true
        return status == "ok" && boundGame == gameStamp
    }

    private fun resolveUnityVersion(appDataDir: File, copiedData: File): String {
        val detected = tryLookupUnityVersion(copiedData)
        val remembered = File(appDataDir, REMEMBERED_UNITY_VERSION_FILE)
        if (detected != null) {
            try {
                remembered.writeText(detected)
            } catch (e: Exception) {
                BepInExLog.w("Failed to remember Unity version: ${e.message}")
            }
            return detected
        }
        val previous = remembered.takeIf { it.isFile }?.readText()?.trim()
            ?.takeIf { UNITY_VERSION_PATTERN.matcher(it).matches() }
        if (previous != null) {
            BepInExLog.w("Failed to detect Unity version, using last known: $previous")
            return previous
        }
        BepInExLog.w("Failed to detect Unity version, using fallback: $BACKUP_UNITY_VERSION")
        return BACKUP_UNITY_VERSION
    }

    // Unity version detection

    /**
     * Try to detect Unity version from game data files.
     * Ported from FusionCore's VersionLookup.java.
     */
    private fun tryLookupUnityVersion(dataFolder: File): String? {
        for ((fileName, offsets) in VERSION_LOOKUP_MAP) {
            val file = File(dataFolder, fileName)
            if (!file.isFile) continue

            try {
                RandomAccessFile(file, "r").use { reader ->
                    for (offset in offsets) {
                        if (offset < 0 || offset >= reader.length()) continue
                        reader.seek(offset.toLong())
                        val candidate = readAsciiString(reader, 32)
                        if (candidate != null && UNITY_VERSION_PATTERN.matcher(candidate).matches()) {
                            return candidate
                        }
                    }
                }
            } catch (e: Exception) {
                // Try next file
            }
        }
        return null
    }

    private fun readAsciiString(reader: RandomAccessFile, maxLength: Int): String? {
        val builder = StringBuilder(maxLength)
        for (i in 0 until maxLength) {
            val b = reader.read()
            if (b == -1 || b == 0) break
            if (b < 0x20 || b > 0x7E) break
            builder.append(b.toChar())
        }
        return builder.toString().trim().ifEmpty { null }
    }

    // Asset copying

    private fun countAssets(am: android.content.res.AssetManager, assetPath: String): Int {
        val entries = checkNotNull(am.list(assetPath)) { "Cannot list $assetPath" }
        var count = 0
        for (entry in entries) {
            val childPath = "$assetPath/$entry"
            try {
                am.open(childPath).use { count++ }
            } catch (e: java.io.FileNotFoundException) {
                count += countAssets(am, childPath)
            }
        }
        return count
    }

    private fun copyAssetsRecursive(
        am: android.content.res.AssetManager,
        assetPath: String,
        destDir: File,
        onFileCopied: (Long) -> Unit
    ) {
        DirectoryTransaction.directory(destDir)
        val entries = checkNotNull(am.list(assetPath)) { "Cannot list $assetPath" }
        for (entry in entries) {
            val child = "$assetPath/$entry"
            val target = File(destDir, entry)
            val stream = try {
                am.open(child)
            } catch (_: java.io.FileNotFoundException) {
                copyAssetsRecursive(am, child, target, onFileCopied)
                continue
            }
            val bytes = stream.use { input -> target.outputStream().use { input.copyTo(it, 128 * 1024) } }
            onFileCopied(bytes)
        }
    }

    // UI helpers

    private fun loadGameIcon(launcherInfo: ActivityInfo) {
        val icon = try {
            packageManager.getApplicationIcon(launcherInfo.applicationInfo)
        } catch (e: Exception) {
            BepInExLog.w("Failed to load game icon: ${e.message}")
            getDrawable(R.mipmap.ic_launcher)
        }
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            gameIcon = icon
            loading.setGameIcon(icon)
        }
    }

    private fun resolveTargetOrientation(launcher: ComponentName): Int {
        return try {
            val info = packageManager.getActivityInfo(launcher, 0)
            if (info.screenOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
                BepInExLog.i("Target orientation unspecified; defaulting to landscape")
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            } else {
                info.screenOrientation
            }
        } catch (e: PackageManager.NameNotFoundException) {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
    }

    private fun failAndFinish(message: String, error: Throwable? = null) {
        lease?.close()
        lease = null
        GameDiagnosticSession.metric("bootstrapFailed", true)
        GameDiagnosticSession.checkpoint()
        if (error != null) BepInExLog.e(message, error) else BepInExLog.e(message)
        runOnMainThread {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun runOnMainThread(runnable: Runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run()
        } else {
            runOnUiThread(runnable)
        }
    }
}
