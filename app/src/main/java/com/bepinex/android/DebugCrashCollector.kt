package com.bepinex.android

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Saves the previous process crash state on the next launcher start.
 */
object DebugCrashCollector {
    private val TARGET_PACKAGES = listOf(
        "com.LanPiaoPiao.PlantsVsZombiesRH",
        "com.LanPiaoPiao.PlantsVsZombiesRHMod"
    )
    private const val MAX_FILE_BYTES = 32L * 1024L * 1024L
    private const val MAX_LOG_FILES = 64

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var previousGameLogs: Job? = null
    private var collection: Job? = null

    @Synchronized
    fun collect(context: Context) {
        if (collection?.isActive == true) return
        val app = context.applicationContext
        runCatching {
            val debugRoot = File(app.filesDir, "debug").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            val snapshot = File(debugRoot, stamp).apply { mkdirs() }
            // The logger rotates these files immediately after collect returns.
            preserveLauncherLogs(app.getExternalFilesDir(null) ?: app.filesDir, snapshot)
            val gameLogs = scope.launch { runCatching { archiveGameLogs(snapshot) } }
            previousGameLogs = gameLogs
            collection = scope.launch {
                runCatching { collectSystemInfo(app, snapshot) }
                gameLogs.join()
                runCatching {
                    debugRoot.listFiles { file -> file.isDirectory }
                        ?.sortedByDescending { it.name }
                        ?.drop(8)
                        ?.forEach { it.deleteRecursively() }
                }
            }
        }
    }

    /** Only the game files can be replaced by a new launch. Never wait for system commands. */
    suspend fun awaitPreviousGameLogs() {
        previousGameLogs?.join()
    }

    internal fun preserveLauncherLogs(directory: File, snapshot: File) {
        copyIfPresent(File(directory, "bepinex_launcher.log"), File(snapshot, "bepinex_launcher.log"))
        copyIfPresent(File(directory, "logcat.txt"), File(snapshot, "launcher_logcat_previous.txt"))
        copyIfPresent(File(directory, "logcat.1.txt"), File(snapshot, "launcher_logcat_previous.1.txt"))
        copyIfPresent(File(directory, "launcher_java_crash.txt"), File(snapshot, "launcher_java_crash.txt"))
        copyIfPresent(File(directory, "launcher_java_crash_previous.txt"), File(snapshot, "launcher_java_crash_previous.txt"))
    }

    private fun archiveGameLogs(snapshot: File) {
        val names = setOf(
            "main.log", "il2cpp.log", "LogOutput.log", "bepinexlogoutput.log",
            "BepInExLogOutput.log", "output_log.txt", "player.log"
        )
        TARGET_PACKAGES.forEach { packageName ->
            val gameRoot = BepInExPaths.getGameRootDir(packageName)
            gameRoot.walkTopDown().maxDepth(8)
                .filter { it.name in names && it.isFile && it.length() <= MAX_FILE_BYTES }
                .take(MAX_LOG_FILES)
                .forEach { source ->
                    val relative = source.relativeTo(gameRoot).path.replace(File.separatorChar, '_')
                    copyIfPresent(source, File(snapshot, "${packageName}_$relative"))
                }

            val sidecars = listOf(
                BepInExPaths.getCrashReportFile(packageName),
                BepInExPaths.getGameSessionFile(packageName),
                BepInExPaths.getLogcatCaptureFile(packageName),
                BepInExPaths.getLogcatCaptureArchiveFile(packageName),
                BepInExPaths.getPreviousLogcatCaptureFile(packageName),
                BepInExPaths.getJavaCrashFile(packageName),
                BepInExPaths.getPreviousJavaCrashFile(packageName)
            )
            sidecars.forEach { source ->
                copyIfPresent(source, File(snapshot, "${packageName}_${source.name}"))
            }
        }
    }

    private fun collectSystemInfo(context: Context, snapshot: File) {
        writeCommand(snapshot, "logcat.txt", arrayOf("logcat", "-d", "-v", "threadtime"))
        writeCommand(snapshot, "crash_logcat.txt", arrayOf("logcat", "-b", "crash", "-d", "-v", "threadtime"))
        writeCommand(snapshot, "exit_info.txt", arrayOf("dumpsys", "activity", "exit-info", context.packageName))
        writeCommand(snapshot, "activity.txt", arrayOf("dumpsys", "activity", "activities"))
        writeCommand(snapshot, "package.txt", arrayOf("dumpsys", "package", context.packageName))
        writeCommand(snapshot, "meminfo.txt", arrayOf("dumpsys", "meminfo", context.packageName))
        writeCommand(snapshot, "properties.txt", arrayOf("getprop"))
        val exitRecords = ProcessExitDiagnostics.read(context)
        ProcessExitDiagnostics.writeNativeTraces(snapshot, exitRecords)
        writeText(
            snapshot,
            "application_exit_info.txt",
            ProcessExitDiagnostics.format(exitRecords).ifBlank {
                "No process exit information available (requires Android 11 or newer)."
            }
        )

        writeText(snapshot, "device.txt", buildString {
            appendLine("package=${context.packageName}")
            appendLine("sdk=${Build.VERSION.SDK_INT}")
            appendLine("model=${Build.MODEL}")
            appendLine("manufacturer=${Build.MANUFACTURER}")
            appendLine("time=${Date()}")
        })
    }

    private fun writeCommand(directory: File, name: String, command: Array<String>) {
        try {
            val process = ProcessBuilder(*command)
                .redirectErrorStream(true)
                .redirectOutput(File(directory, name))
                .start()
            if (!process.waitFor(10, TimeUnit.SECONDS)) process.destroyForcibly()
        } catch (error: Throwable) {
            writeText(directory, name, "collector failed: ${error.stackTraceToString()}")
        }
    }

    private fun copyIfPresent(source: File, target: File) {
        runCatching {
            if (!source.isFile || source.length() > MAX_FILE_BYTES) return
            target.parentFile?.mkdirs()
            source.copyTo(target, overwrite = true)
        }
    }

    private fun writeText(directory: File, name: String, text: String) {
        File(directory, name).writeText(text)
    }
}
