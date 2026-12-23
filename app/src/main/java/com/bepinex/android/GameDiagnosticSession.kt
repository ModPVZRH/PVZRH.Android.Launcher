package com.bepinex.android

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.FileObserver
import android.os.SystemClock
import android.os.Trace
import android.os.Process
import java.io.File
import java.util.Properties
import java.util.concurrent.atomic.AtomicLong

object GameDiagnosticSession {
    private const val UNITY_EXIT_AT = "unityExitAt"
    private const val UNITY_EXIT_WINDOW_MS = 5_000L
    private val logLimit = Regex(
        """^\s*\d+\.\d+\s+(\d+)\s+\d+\s+[VDIWEF]\s+LOGLIMIT\s*:\s+process\s+(\S+)\s+drop\s+[1-9]\d*\s+lines?\b"""
    )

    // One :game process owns one session. Wall time stays separate for exit diagnostics.
    private var session: Properties? = null
    private var launchStart = 0L
    private val forcedSyncs = AtomicLong()
    private var nativeObserver: FileObserver? = null
    private var firstPlugin: Long? = null
    private var interopStart: Long? = null
    @Volatile private var observing = true

    fun start(context: Context, packageName: String, launch: Intent) {
        runCatching {
            val memory = ActivityManager.MemoryInfo()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
            val game = context.packageManager.getPackageInfo(packageName, 0)
            launchStart = launch.getLongExtra("launch.start", SystemClock.elapsedRealtimeNanos())
            val data = Properties().apply {
                val modpack = launch.getStringExtra(BootstrapActivity.EXTRA_ACTIVE_MODPACK)
                setProperty("sessionId", launch.getStringExtra("launch.id").orEmpty())
                setProperty("source", launch.getStringExtra("launch.source") ?: "unknown")
                setProperty("launchElapsedNs", launchStart.toString())
                setProperty("stopPreviousNs", launch.getLongExtra("launch.stop", 0).toString())
                setProperty("bootstrapOffsetNs", (SystemClock.elapsedRealtimeNanos() - launchStart).toString())
                setProperty("deployments", "0")
                setProperty("gameData.filesCopied", "0")
                setProperty("gameData.bytesCopied", "0")
                setProperty("frameworkArchiveReads", "0")
                setProperty("lastCompleted", "bootstrap")
                setProperty("pluginLoadEstimateNs", "unknown")
                setProperty("interopEstimateNs", "unknown")
                setProperty("startedAt", System.currentTimeMillis().toString())
                setProperty("pid", Process.myPid().toString())
                setProperty("process", "${context.packageName}:game")
                setProperty("game", packageName)
                setProperty("modpack", modpack ?: "vanilla")
                setProperty("gameVersion", "${game.versionName} (${game.longVersionCode})")
                setProperty("gameUpdatedAt", game.lastUpdateTime.toString())
                setProperty("launcherVersion", context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty())
                setProperty("device", "${Build.MANUFACTURER} ${Build.MODEL}")
                setProperty("android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                setProperty("abi", Build.SUPPORTED_ABIS.joinToString())
                putAll(ProcessDiagnostics.snapshot(context))
                setProperty("memoryAvailableAtStartBytes", memory.availMem.toString())
                setProperty("memoryTotalBytes", memory.totalMem.toString())
            }
            val file = BepInExPaths.getGameSessionFile(packageName)
            file.parentFile?.mkdirs()
            session = data
            checkpoint()
            observeNative(BepInExPaths.getAppDataDir(context.filesDir, packageName), data)
        }.onFailure { BepInExLog.w("Could not record game session: ${it.message}") }
    }

    @Suppress("DEPRECATION") // FileObserver(File, mask) requires API 29.
    private fun observeNative(dir: File, data: Properties) {
        dir.mkdirs()
        val timing = File(dir, NativeStartupLog.NAME)
        timing.writeText(NativeStartupLog.header(data) + "\n")
        nativeObserver = object : FileObserver(timing.absolutePath, CLOSE_WRITE) {
            override fun onEvent(event: Int, path: String?) {
                runCatching {
                    synchronized(GameDiagnosticSession) {
                        if (NativeStartupLog.replay(timing, data)) checkpoint()
                    }
                    if (data.getProperty("managedEntry.status") in setOf("ok", "failed")) stopWatching()
                }.onFailure { android.util.Log.w("LauncherSession", "Could not read native timings", it) }
            }
        }.apply { startWatching() }
    }

    fun <T> measure(stage: String, action: () -> T): T {
        val start = SystemClock.elapsedRealtimeNanos()
        Trace.beginSection("Launcher.$stage")
        try {
            val result = action()
            val end = SystemClock.elapsedRealtimeNanos()
            metric("$stage.offsetNs", start - launchStart)
            metric("$stage.durationNs", end - start)
            metric("lastCompleted", stage)
            return result
        } catch (error: Throwable) {
            metric("failedStage", stage)
            throw error
        } finally {
            Trace.endSection()
        }
    }

    fun metric(key: String, value: Any) {
        session?.setProperty(key, value.toString())
    }

    @Synchronized fun recordDisplay(context: String, source: String, id: Int?, issue: String?) {
        val current = session ?: return
        val value = id?.toString() ?: "none"
        if (current.getProperty("display.id") == value && current.getProperty("display.source") == source &&
            current.getProperty("display.context") == context &&
            (issue == null || current.getProperty("display.lastError") == issue)) return
        metric("display.context", context)
        metric("display.source", source)
        metric("display.id", value)
        if (issue != null) metric("display.lastError", issue)
        if (id == null || issue != null) checkpoint()
    }

    @Synchronized fun increment(key: String) {
        val current = session ?: return
        metric(key, (current.getProperty(key)?.toLongOrNull() ?: 0) + 1)
    }

    fun handoff() {
        metric("handoffNs", SystemClock.elapsedRealtimeNanos() - launchStart)
        checkpoint()
    }

    @Synchronized fun checkpoint() {
        val current = session ?: return
        val pkg = current.getProperty("game") ?: return
        metric("logcatSyncs", forcedSyncs.get())
        runCatching { write(BepInExPaths.getGameSessionFile(pkg), current) }
            .onFailure { android.util.Log.w("LauncherSession", "Session update failed", it) }
    }

    fun countLogcatSync() { forcedSyncs.incrementAndGet() }

    internal fun droppedLogs(line: String, data: Properties): Boolean {
        if ("LOGS OVER PROC QUOTA" in line) return true
        if ("LOGLIMIT" !in line) return false
        val (pid, process) = logLimit.find(line)?.destructured ?: return false
        return pid == data.getProperty("pid") && process == data.getProperty("process")
    }

    /** Native durations are measured directly. Managed log arrival times are only estimates. */
    fun observeLog(line: String) {
        if ("(HKS)" in line && session?.getProperty("logcat.opaque") != "true") {
            metric("logcat.opaque", true)
            checkpoint()
        }
        if (session?.let { it.getProperty("logcat.dropped") != "true" && droppedLogs(line, it) } == true) {
            metric("logcat.dropped", true)
            checkpoint()
        }
        if (!observing) return
        when {
            "Interop assemblies up to date" in line -> {
                metric("interopCacheHit", true)
                checkpoint()
            }
            "Generating interop assemblies" in line -> {
                interopStart = SystemClock.elapsedRealtimeNanos()
                metric("interopStarted", true)
                checkpoint()
            }
            "Failed to generate Il2Cpp interop assemblies" in line -> {
                metric("interopFailed", true)
                checkpoint()
            }
            "BepInEx]" in line -> {
                val start = line.indexOf('[').takeIf { it >= 0 } ?: return
                val entry = line.substring(start)
                if (ManagedStartupLog.recordDetails(entry, session ?: return)) {
                    checkpoint()
                    return
                }
                val (key, value) = ManagedStartupLog.event(entry) ?: return
                if (session?.getProperty(key) == value) return
                metric(key, value)
                when (key) {
                    "pluginLoadingStarted" -> {
                        val now = SystemClock.elapsedRealtimeNanos()
                        firstPlugin = now
                        interopStart?.let { metric("interopEstimateNs", now - it) }
                    }
                    "chainloaderCompleted" -> {
                        val now = SystemClock.elapsedRealtimeNanos()
                        firstPlugin?.let { metric("pluginLoadEstimateNs", now - it) }
                        metric("chainloaderSignalOffsetNs", now - launchStart)
                        observing = false
                        session?.let { ManagedStartupLog.recover(BepInExPaths.getLogFile(it.getProperty("game")), it) }
                    }
                }
                checkpoint()
            }
        }
    }

    @Synchronized fun recordUnityExit(packageName: String) {
        runCatching {
            val session = session ?: read(packageName)
            session.setProperty("logcatSyncs", forcedSyncs.get().toString())
            if (session.getProperty("pid")?.toIntOrNull() != Process.myPid()) return@runCatching
            session.setProperty(UNITY_EXIT_AT, System.currentTimeMillis().toString())
            write(BepInExPaths.getGameSessionFile(packageName), session)
        }.onFailure { BepInExLog.w("Could not record Unity exit: ${it.message}") }
    }

    fun matchesUnityExit(session: Properties, pid: Int, exitedAt: Long, logcat: String = ""): Boolean {
        val startedAt = session.getProperty("startedAt")?.toLongOrNull() ?: return false
        if (pid <= 0 || session.getProperty("pid")?.toIntOrNull() != pid || exitedAt < startedAt) return false
        val window = maxOf(startedAt, exitedAt - UNITY_EXIT_WINDOW_MS)..exitedAt
        val marker = session.getProperty(UNITY_EXIT_AT)?.toLongOrNull()
        if (marker != null && marker in window) return true
        // The game can terminate before the sidecar reaches external storage.
        return CrashDiagnosis.hasUnityExitLog(logcat, pid, window)
    }

    fun read(packageName: String, filesDir: File? = null): Properties = Properties().apply {
        runCatching {
            val file = BepInExPaths.getGameSessionFile(packageName)
            if (!file.isFile || file.length() > 128 * 1024) return@runCatching
            file.reader(Charsets.UTF_8).use { load(it) }
            if (filesDir != null) {
                ManagedStartupLog.recover(BepInExPaths.getLogFile(packageName), this)
                val timing = File(BepInExPaths.getAppDataDir(filesDir, packageName), NativeStartupLog.NAME)
                NativeStartupLog.replay(timing, this)
            }
        }
    }

    private fun write(file: File, session: Properties) {
        val staged = File.createTempFile(".launcher-session-", ".tmp", file.parentFile)
        try {
            staged.writer(Charsets.UTF_8).use { session.store(it, "Game diagnostic session") }
            check(staged.renameTo(file)) { "Could not replace ${file.name}" }
        } finally {
            staged.delete()
        }
    }
}
