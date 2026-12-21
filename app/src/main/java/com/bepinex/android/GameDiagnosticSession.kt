package com.bepinex.android

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.os.Trace
import java.util.concurrent.atomic.AtomicLong
import android.os.Process
import java.io.File
import java.util.Properties

object GameDiagnosticSession {
    private const val UNITY_EXIT_AT = "unityExitAt"
    private const val UNITY_EXIT_WINDOW_MS = 5_000L

    // One :game process owns one session. Wall time stays separate for exit diagnostics.
    private var session: Properties? = null
    private var launchStart = 0L
    private val forcedSyncs = AtomicLong()
    private val nativeStage = Regex("""LauncherTiming\s*:\s*(il2cpp|coreclr|managedEntry) (\d+) (\d+) (ok|failed)""")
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
                setProperty("memoryAvailableAtStartBytes", memory.availMem.toString())
                setProperty("memoryTotalBytes", memory.totalMem.toString())
            }
            val file = BepInExPaths.getGameSessionFile(packageName)
            file.parentFile?.mkdirs()
            session = data
            write(file, data)
        }.onFailure { BepInExLog.w("Could not record game session: ${it.message}") }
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

    /** Native durations are measured directly. Managed log arrival times are only estimates. */
    fun observeLog(line: String) {
        if (!observing) return
        when {
            "LauncherTiming" in line && "libraryCache " in line ->
                metric("il2cpp.cache", line.substringAfter("libraryCache ").trim())
            "LauncherTiming" in line -> {
                val (stage, start, duration, status) = nativeStage.find(line)?.destructured ?: return
                metric("$stage.offsetNs", (start.toLongOrNull() ?: return) - launchStart)
                metric("$stage.durationNs", duration)
                metric("$stage.status", status)
                checkpoint()
            }
            "Generating interop assemblies" in line -> interopStart = SystemClock.elapsedRealtimeNanos()
            "Failed to generate Il2Cpp interop assemblies" in line -> {
                metric("interopFailed", true)
                checkpoint()
            }
            "BepInEx] Loading [" in line && firstPlugin == null -> {
                firstPlugin = SystemClock.elapsedRealtimeNanos()
                interopStart?.let { metric("interopEstimateNs", firstPlugin!! - it) }
            }
            "Chainloader startup complete" in line -> {
                val now = SystemClock.elapsedRealtimeNanos()
                firstPlugin?.let { metric("pluginLoadEstimateNs", now - it) }
                metric("chainloaderSignalOffsetNs", now - launchStart)
                // This signal alone does not establish plugin success or an interactive menu.
                observing = false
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

    fun matchesUnityExit(session: Properties, pid: Int, exitedAt: Long): Boolean {
        val startedAt = session.getProperty("startedAt")?.toLongOrNull() ?: return false
        val unityExitAt = session.getProperty(UNITY_EXIT_AT)?.toLongOrNull() ?: return false
        return pid > 0 && session.getProperty("pid")?.toIntOrNull() == pid &&
            unityExitAt >= startedAt && exitedAt - unityExitAt in 0L..UNITY_EXIT_WINDOW_MS
    }

    fun read(packageName: String): Properties = Properties().apply {
        runCatching {
            BepInExPaths.getGameSessionFile(packageName).reader(Charsets.UTF_8).use { load(it) }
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
