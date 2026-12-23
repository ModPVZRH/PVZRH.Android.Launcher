package com.bepinex.android

import android.content.Context
import com.bepinex.android.log.RotatingCapture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.ArrayBlockingQueue

object BepInExLog {

    private val cache = BatchedLogBuffer<LogEntry>(
        CoroutineScope(SupervisorJob() + Dispatchers.Default)
    ) { it.timestamp.length + it.message.length }
    val entries: StateFlow<List<LogEntry>> = cache.entries

    private val writeLock = Any()
    private val diskQueue = ArrayBlockingQueue<String>(256)
    private var diskStarted = false
    private val dateFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private var crashHandlerInstalled = false
    @Volatile private var directory: File? = null

    internal fun logDirectory(context: Context): File = directory
        ?: runCatching { context.getExternalFilesDir(null)?.takeIf { it.isDirectory && it.canWrite() } }.getOrNull()
        ?: context.filesDir

    data class LogEntry(
        val timestamp: String,
        val level: Level,
        val message: String
    )

    enum class Level { DEBUG, INFO, WARN, ERROR }

    fun init(context: Context) {
        val dir = logDirectory(context)
        synchronized(writeLock) {
            if (!diskStarted) {
                directory = dir
                val file = File(dir, "bepinex_launcher.log")
                Thread({ writeLog(file) }, "launcher-log-writer").apply { isDaemon = true }.start()
                diskStarted = true
            }
        }
        // Log rotation can fail independently of framework storage, e.g. during a user switch.
        try {
            installCrashHandler(dir)
        } catch (error: Exception) {
            android.util.Log.w("BepInEx", "Cannot prepare launcher crash log", error)
        }
        try {
            startLogcatCapture(dir)
        } catch (error: Exception) {
            android.util.Log.w("BepInEx", "Cannot prepare launcher logcat", error)
        }
    }

    // Logcat capture

    private var logcatThread: Thread? = null
    private val logcatProcess = AtomicReference<Process?>(null)

    @Synchronized
    private fun startLogcatCapture(directory: File) {
        if (logcatThread?.isAlive == true) return
        val logcatFile = File(directory, "logcat.txt")
        val archiveFile = File(directory, "logcat.1.txt")
        logcatFile.writeText("=== launcher logcat session ${Date()} pid=${android.os.Process.myPid()} ===\n")
        archiveFile.delete()
        logcatThread = Thread({
            try {
                val pid = android.os.Process.myPid()
                val process = Runtime.getRuntime().exec(
                    arrayOf("logcat", "-v", "threadtime", "-T", "1", "--pid=$pid")
                )
                logcatProcess.set(process)
                try {
                    RotatingCapture(logcatFile, archiveFile, "launcher").use { output ->
                        process.inputStream.bufferedReader().forEachLine { line -> output.append(line) }
                    }
                } finally {
                    process.destroy()
                    logcatProcess.compareAndSet(process, null)
                }
            } catch (error: Exception) {
                try { logcatFile.appendText("\nlogcat capture failed: ${error.stackTraceToString()}\n") } catch (_: Exception) { }
            }
        }, "logcat-capture").apply {
            isDaemon = true
            start()
        }
    }

    @Synchronized
    private fun installCrashHandler(directory: File) {
        if (crashHandlerInstalled) return
        val crashFile = File(directory, "launcher_java_crash.txt")
        val previousCrashFile = File(directory, "launcher_java_crash_previous.txt")
        if (crashFile.isFile && crashFile.length() > 0L) {
            previousCrashFile.delete()
            if (!crashFile.renameTo(previousCrashFile)) {
                crashFile.copyTo(previousCrashFile, overwrite = true)
                crashFile.delete()
            }
        }
        ProcessDiagnostics.installCrashHandler(crashFile)
        crashHandlerInstalled = true
    }

    /** Set per-game log file path (for BepInEx LogOutput.log viewer) */
    fun getBepInExLogFile(packageName: String): File =
        BepInExPaths.getLogFile(packageName)

    fun getEntries(): List<LogEntry> = cache.snapshot()

    fun i(message: String) = log(Level.INFO, message)
    fun w(message: String) = log(Level.WARN, message)
    fun e(message: String, throwable: Throwable? = null) {
        log(Level.ERROR, message)
        throwable?.let { log(Level.ERROR, it.stackTraceToString()) }
    }
    fun d(message: String) = log(Level.DEBUG, message)

    /** Clear in-memory log entries */
    fun clear() = cache.clear()

    /** Back pressure keeps memory bounded. Crash handlers always use their own synchronous files. */
    private fun writeLog(file: File) {
        val batch = ArrayList<String>(64)
        while (true) {
            try {
                batch.add(diskQueue.take())
                FileOutputStream(file, true).bufferedWriter().use { writer ->
                    while (true) {
                        diskQueue.drainTo(batch, 63)
                        batch.forEach { writer.write(it) }
                        writer.flush()
                        batch.clear()
                        batch.add(diskQueue.take())
                    }
                }
            } catch (_: InterruptedException) {
                continue
            } catch (error: Exception) {
                android.util.Log.w("BepInEx", "Cannot append launcher log", error)
            } finally {
                batch.clear()
            }
        }
    }

    private fun log(level: Level, message: String) {
        synchronized(writeLock) {
            val timestamp = dateFormat.format(Date())
            cache.add(LogEntry(timestamp, level, LogMemoryLimits.preview(message)))
            // The disk log keeps the complete message, independent of the preview budget.
            if (diskStarted) {
                try {
                    diskQueue.put("[$timestamp] [${level.name}] $message\n")
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }

        // Output to logcat
        val prio = when (level) {
            Level.ERROR -> android.util.Log.ERROR
            Level.WARN -> android.util.Log.WARN
            Level.INFO -> android.util.Log.INFO
            Level.DEBUG -> android.util.Log.DEBUG
        }
        android.util.Log.println(prio, "BepInEx", message)
    }
}
