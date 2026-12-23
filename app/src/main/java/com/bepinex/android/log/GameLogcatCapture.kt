package com.bepinex.android.log

import com.bepinex.android.BepInExPaths
import com.bepinex.android.GameDiagnosticSession
import com.bepinex.android.ProcessDiagnostics
import java.io.File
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
        try {
            prepareJavaCrashCapture(packageName)
        } catch (error: Exception) {
            captureFailed("javaCrash", error)
        }
        try {
            startLogcat(packageName)
        } catch (error: Exception) {
            captureFailed("logcat", error)
        }
    }

    private fun captureFailed(source: String, error: Exception) {
        android.util.Log.w("GameLogcatCapture", "Could not capture $source", error)
        GameDiagnosticSession.metric("$source.captureError", error.javaClass.simpleName)
        GameDiagnosticSession.checkpoint()
    }

    private fun startLogcat(packageName: String) {
        val outFile = BepInExPaths.getLogcatCaptureFile(packageName)
        outFile.parentFile?.mkdirs()
        preservePreviousRun(outFile, BepInExPaths.getPreviousLogcatCaptureFile(packageName))
        BepInExPaths.getLogcatCaptureArchiveFile(packageName).delete()
        outFile.writeText("=== game logcat session ${Date()} pid=${android.os.Process.myPid()} ===\n")

        val thread = Thread({
            val proc = try {
                ProcessBuilder(
                    "logcat", "-b", "main", "-b", "system", "-b", "crash",
                    "-v", "epoch", "-T", "1", "--pid=${android.os.Process.myPid()}", "*:V"
                ).redirectErrorStream(true).start()
            } catch (error: Exception) {
                captureFailed("logcat", error)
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
            } catch (error: Exception) {
                captureFailed("logcat", error)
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
        if (!current.isFile || current.length() == 0L) return
        previous.delete()
        if (!current.renameTo(previous)) {
            current.copyTo(previous, overwrite = true)
            current.delete()
        }
    }

    private fun prepareJavaCrashCapture(packageName: String) {
        val crashFile = BepInExPaths.getJavaCrashFile(packageName)
        preservePreviousRun(crashFile, BepInExPaths.getPreviousJavaCrashFile(packageName))
        ProcessDiagnostics.installCrashHandler(crashFile)
    }
}
