package com.bepinex.android.log

import com.bepinex.android.BepInExPaths
import com.bepinex.android.GameDiagnosticSession
import java.io.File
import java.io.FileOutputStream
import java.util.Date
import java.util.concurrent.atomic.AtomicReference

/**
 * Streams this process's logcat into a file under BepInEx/.
 *
 * MainActivity cannot reliably read the :game process logcat on modern Android,
 * so capture has to run inside :game and flush on every error line.
 */
object GameLogcatCapture {

    private val errorPriority = Regex("\\s[EF]\\s")

    private val processRef = AtomicReference<Process?>(null)
    private val threadRef = AtomicReference<Thread?>(null)

    fun start(packageName: String) {
        stop()
        val outFile = BepInExPaths.getLogcatCaptureFile(packageName)
        outFile.parentFile?.mkdirs()
        preservePreviousRun(outFile, BepInExPaths.getPreviousLogcatCaptureFile(packageName))
        BepInExPaths.getLogcatCaptureArchiveFile(packageName).delete()
        prepareJavaCrashCapture(packageName)
        outFile.writeText("=== game logcat session ${Date()} pid=${android.os.Process.myPid()} ===\n")

        val thread = Thread({
            val proc = try {
                Runtime.getRuntime().exec(
                    arrayOf(
                        "logcat",
                        "-b", "main", "-b", "system", "-b", "crash",
                        "-v", "epoch",
                        "-T", "1",
                        "--pid=${android.os.Process.myPid()}",
                        "*:V"
                    )
                )
            } catch (error: Exception) {
                outFile.appendText("logcat start failed: ${error.stackTraceToString()}\n")
                return@Thread
            }
            processRef.set(proc)
            try {
                RotatingCapture(outFile, BepInExPaths.getLogcatCaptureArchiveFile(packageName), "game").use { output ->
                    proc.inputStream.bufferedReader().forEachLine { line ->
                        val sync = isRelevant(line)
                        output.append(line, sync)
                        if (sync) GameDiagnosticSession.countLogcatSync()
                        GameDiagnosticSession.observeLog(line)
                    }
                }
                val errors = proc.errorStream.bufferedReader().use { it.readText() }
                if (errors.isNotBlank()) outFile.appendText("\n[logcat stderr]\n$errors")
            } catch (error: Exception) {
                try { outFile.appendText("\nlogcat capture failed: ${error.stackTraceToString()}\n") } catch (_: Exception) { }
            } finally {
                proc.destroy()
                processRef.compareAndSet(proc, null)
            }
        }, "GameLogcatCapture")
        thread.isDaemon = true
        threadRef.set(thread)
        thread.start()
    }

    fun stop() {
        processRef.getAndSet(null)?.destroy()
        threadRef.getAndSet(null)?.interrupt()
    }

    fun isRelevant(line: String): Boolean {
        val lower = line.lowercase()
        if (lower.contains("fatal exception")) return true
        if (errorPriority.containsMatchIn(line)) return true
        if (lower.contains("abort message:") || lower.contains("unhandled exception")) return true
        if (lower.contains("[error") || lower.contains("[fatal")) return true
        if (lower.contains("notsupportedexception")) return true
        if (lower.contains("il2cppinterop") &&
            (lower.contains("error") || lower.contains("exception"))
        ) {
            return true
        }
        if (lower.contains("signal") &&
            (lower.contains("sigsegv") || lower.contains("sigabrt") ||
                lower.contains("sigbus") || lower.contains("sigfpe"))
        ) {
            return true
        }
        return false
    }

    private fun preservePreviousRun(current: File, previous: File) {
        previous.delete()
        if (!current.isFile || current.length() == 0L) return
        if (!current.renameTo(previous)) {
            current.copyTo(previous, overwrite = true)
            current.delete()
        }
    }

    private fun prepareJavaCrashCapture(packageName: String) {
        val crashFile = BepInExPaths.getJavaCrashFile(packageName)
        preservePreviousRun(crashFile, BepInExPaths.getPreviousJavaCrashFile(packageName))
        val delegate = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                crashFile.parentFile?.mkdirs()
                FileOutputStream(crashFile, true).use { output ->
                    output.write(buildString {
                        appendLine("time=${Date()}")
                        appendLine("process=${android.os.Process.myPid()}")
                        appendLine("thread=${thread.name} (${thread.id})")
                        appendLine()
                        append(error.stackTraceToString())
                        appendLine()
                    }.toByteArray(Charsets.UTF_8))
                    output.flush()
                    try { output.fd.sync() } catch (_: Exception) { }
                }
            } catch (_: Throwable) { }
            delegate?.uncaughtException(thread, error)
        }
    }
}
