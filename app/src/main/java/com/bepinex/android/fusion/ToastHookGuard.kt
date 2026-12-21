package com.bepinex.android.fusion

import android.app.ApplicationExitInfo
import com.bepinex.android.ProcessExitDiagnostics.ExitRecord
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** One :game process installs Toast hooks. A native crash bypasses the finally block. */
internal class ToastHookGuard(
    private val directory: File,
    private val sdk: Int,
    fingerprint: String,
    pineVersion: String
) {
    enum class Mode { NORMAL, ANDROID_12, PREVIOUS_ART_CRASH }

    private val environment = "$sdk|$fingerprint|$pineVersion"
    private val state = stateFile(directory)

    fun mode(readExits: (Long) -> List<ExitRecord>): Mode {
        // Android 12 (API 31) can fault while Pine initializes the first static Toast method.
        if (sdk == 31) return Mode.ANDROID_12
        if (sdk < 31 || !state.isFile) return Mode.NORMAL
        val lines = state.readLines()
        if (lines.firstOrNull() != environment) return Mode.NORMAL
        if (lines.size == 2 && lines[1] == "disabled") return Mode.PREVIOUS_ART_CRASH
        if (lines.size != 4 || lines[1] != "installing") return Mode.NORMAL
        val pid = lines[2].toIntOrNull()?.takeIf { it > 0 } ?: return Mode.NORMAL
        val started = lines[3].toLongOrNull()?.takeIf { it > 0 } ?: return Mode.NORMAL
        val crashed = readExits(started).any { exit ->
            if (exit.pid != pid || exit.timestamp - started !in 0L..30_000L ||
                exit.reason != ApplicationExitInfo.REASON_CRASH_NATIVE) return@any false
            // Tombstone protobuf stores native symbol names as UTF-8. Do not infer a crash
            // from a leftover marker, SIGKILL, or an unrelated native exit alone.
            val trace = exit.nativeTrace?.toString(Charsets.ISO_8859_1) ?: return@any false
            "MakeInitializedClassesVisiblyInitialized" in trace && "ExclusiveLock" in trace
        }
        if (!crashed) return Mode.NORMAL
        try {
            write("disabled")
        } catch (_: IOException) {
            // Keep this launch safe even if persisting the decision failed.
        }
        return Mode.PREVIOUS_ART_CRASH
    }

    fun begin(pid: Int, time: Long) {
        // Native tombstones in ApplicationExitInfo are available starting on API 31.
        if (sdk > 31) write("installing\n$pid\n$time")
    }

    fun finish() {
        if (sdk > 31) Files.deleteIfExists(state.toPath())
    }

    private fun write(value: String) {
        val tmp = File.createTempFile("toast-hooks-", ".tmp", directory)
        try {
            tmp.writeText("$environment\n$value")
            Files.move(tmp.toPath(), state.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }

    companion object {
        private fun stateFile(directory: File) = File(directory, "toast-hooks.state")

        fun reset(directory: File) {
            Files.deleteIfExists(stateFile(directory).toPath())
        }
    }
}
