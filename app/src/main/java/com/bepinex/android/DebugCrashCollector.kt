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
    private const val MAX_FILE_BYTES = 32L * 1024L * 1024L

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
            preserveLauncherLogs(BepInExLog.logDirectory(app), snapshot)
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
        for (packageName in GameDetector.SUPPORTED_PACKAGES) {
            val root = BepInExPaths.getGameRootDir(packageName)
            for (source in BepInExPaths.diagnosticFiles(packageName)) {
                copyIfPresent(source, File(snapshot, "${packageName}_${source.name}"))
            }
            var remaining = 8L * DiagnosticLogs.MIB
            val primary = BepInExPaths.getLogFile(packageName)
            for (source in (listOf(primary) + DiagnosticLogs.scan(root)).distinct()) {
                if (remaining <= 0) break
                val relative = source.relativeTo(root).path.replace(File.separatorChar, '_')
                runCatching {
                    val tail = BoundedTextFile.read(source, minOf(remaining, 2L * DiagnosticLogs.MIB))
                    if (tail.exists) {
                        File(snapshot, "${packageName}_$relative").writeText(tail.text)
                        remaining -= minOf(tail.fileLength, 2L * DiagnosticLogs.MIB)
                    }
                }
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
        File(snapshot, "application_exit_info.txt").bufferedWriter().use { writer ->
            if (exitRecords.isEmpty()) writer.appendLine("No process exit information available.")
            exitRecords.forEach { writer.appendLine(it.format()).appendLine("====================") }
        }

        writeText(snapshot, "device.txt", buildString {
            appendLine("package=${context.packageName}")
            ProcessDiagnostics.snapshot(context).forEach { key, value -> appendLine("$key=$value") }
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
