package com.bepinex.android

import com.bepinex.android.modpack.ModpackRuntimeStore
import java.io.File
import java.nio.file.Files
import java.util.Properties

/** Logcat may drop a burst of startup messages. The live BepInEx log is replaced on deployment. */
internal object ManagedStartupLog {
    private const val PREFIX_BYTES = 64L * 1024
    private val message = Regex("""\[(?:Message|Info)\s*:\s*BepInEx]\s+(.+)""")
    private val count = Regex("""(\d+) plugins? to load""")

    fun event(line: String): Pair<String, String>? {
        val text = message.matchEntire(line)?.groupValues?.get(1) ?: return null
        return when {
            text == "Chainloader initialized" -> "chainloaderInitialized" to "true"
            text == "Chainloader startup complete" -> "chainloaderCompleted" to "true"
            text.startsWith("Loading [") -> "pluginLoadingStarted" to "true"
            else -> count.matchEntire(text)?.let { "pluginsToLoad" to it.groupValues[1] }
        }
    }

    /** Only fill missing facts. A file without timestamps cannot establish durations or crash causes. */
    fun recover(file: File, session: Properties): Boolean {
        if (session.getProperty("chainloaderInitialized") == "true" &&
            session.getProperty("chainloaderCompleted") == "true" && "pluginsToLoad" in session &&
            (session.getProperty("pluginsToLoad") == "0" || "pluginLoadingStarted" in session)) return false
        val id = session.getProperty("sessionId")?.takeIf { it.isNotBlank() } ?: return false
        val started = session.getProperty("startedAt")?.toLongOrNull() ?: return false
        if (started <= 0 || session.getProperty("deployments") != "1") return false
        return try {
            val marker = File(file.parentFile, ModpackRuntimeStore.STATE_FILE)
            val size = marker.length()
            if (!file.isFile || Files.isSymbolicLink(file.toPath()) || file.lastModified() < started - 1000 ||
                !marker.isFile || Files.isSymbolicLink(marker.toPath()) || size !in 1..PREFIX_BYTES) return false
            val prefix = BoundedTextFile.readRange(file, 0, minOf(file.length(), PREFIX_BYTES))
            val owner = Properties().apply { load(BoundedTextFile.readRange(marker, 0, size).inputStream()) }
            if (owner.getProperty("session") != id) return false
            var recovered = false
            for (line in String(prefix, Charsets.UTF_8).removePrefix("\uFEFF").lineSequence()) {
                val (key, value) = event(line) ?: continue
                if (session.putIfAbsent(key, value) == null) recovered = true
                if (key == "chainloaderCompleted") break
            }
            if (recovered) session.setProperty("managedLogRecovered", "true")
            recovered
        } catch (_: Exception) {
            false
        }
    }
}
