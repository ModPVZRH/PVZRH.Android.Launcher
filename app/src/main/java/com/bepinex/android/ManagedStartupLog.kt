package com.bepinex.android

import com.bepinex.android.modpack.ModpackRuntimeStore
import java.io.File
import java.nio.file.Files
import java.util.Properties

internal data class PluginLoadResult(val loaded: Int, val failed: Int, val skipped: Int) {
    val hasIssues get() = failed > 0 || skipped > 0

    fun record(total: Int, session: Properties): Boolean {
        if (minOf(loaded, failed, skipped) < 0 || loaded.toLong() + failed + skipped != total.toLong()) return false
        val values = mapOf("pluginsToLoad" to total, "pluginsLoaded" to loaded,
            "pluginsFailed" to failed, "pluginsSkipped" to skipped)
        if (values.any { (key, value) -> session.getProperty(key)?.let { it != value.toString() } == true }) return false
        values.forEach { (key, value) -> session.setProperty(key, value.toString()) }
        return true
    }

    companion object {
        fun read(session: Properties): PluginLoadResult? {
            if (session.getProperty("chainloaderCompleted") != "true") return null
            fun number(key: String) = session.getProperty(key)?.toIntOrNull()?.takeIf { it >= 0 }
            val result = PluginLoadResult(
                number("pluginsLoaded") ?: return null,
                number("pluginsFailed") ?: return null,
                number("pluginsSkipped") ?: return null
            )
            val total = number("pluginsToLoad") ?: return null
            return result.takeIf { it.loaded.toLong() + it.failed + it.skipped == total.toLong() }
        }
    }
}

/** Logcat can drop a burst of startup messages. The live BepInEx log is replaced on deployment. */
internal object ManagedStartupLog {
    private const val PREFIX_BYTES = 64 * 1024
    private const val MAX_STARTUP_BYTES = 4 * 1024 * 1024
    private val message = Regex("""\[(?:Message|Info)\s*:\s*BepInEx]\s+(.+)""")
    private val count = Regex("""(\d+) plugins? to load""")
    private val architecture = Regex(
        """Android ABI process=(\w+) monomod=(\w+) pointerBits=(32|64)(?: probe=(\w+) utilsVersion=([\d.]+))?"""
    )
    private val results = Regex("""Plugin results total=(\d+) loaded=(\d+) failed=(\d+) skipped=(\d+)""")
    private val problem = Regex("""\[(Error|Warning)\s*:\s*BepInEx]\s+(.+)""")

    fun event(line: String): Pair<String, String>? {
        val text = message.matchEntire(line)?.groupValues?.get(1) ?: return null
        return when {
            text == "Chainloader initialized" -> "chainloaderInitialized" to "true"
            text == "Chainloader startup complete" -> "chainloaderCompleted" to "true"
            text.startsWith("Loading [") -> "pluginLoadingStarted" to "true"
            else -> count.matchEntire(text)?.let { "pluginsToLoad" to it.groupValues[1] }
        }
    }

    /** Shared by the live logcat reader and the bounded disk replay. Never add the two counts. */
    fun recordDetails(line: String, session: Properties): Boolean {
        if ("Android ABI " !in line && "Plugin results " !in line) return false
        val text = message.matchEntire(line)?.groupValues?.get(1) ?: return false
        architecture.matchEntire(text)?.let {
            val (process, monoMod, bits, probe, version) = it.destructured
            session.putIfAbsent("monomod.architecture", monoMod)
            session.putIfAbsent("dotnet.processArchitecture", process)
            session.putIfAbsent("dotnet.pointerBits", bits)
            if (probe.isNotEmpty()) session.putIfAbsent("monomod.architectureProbe", probe)
            if (version.isNotEmpty()) session.putIfAbsent("monomod.utilsVersion", version)
            return true
        }
        val (total, loaded, failed, skipped) = results.matchEntire(text)?.destructured ?: return false
        return PluginLoadResult(loaded.toIntOrNull() ?: return false, failed.toIntOrNull() ?: return false,
            skipped.toIntOrNull() ?: return false).record(total.toIntOrNull() ?: return false, session)
    }

    private class Startup {
        val facts = Properties()
        private var attempts = 0
        private var failed = 0
        private var skipped = 0
        private var lastMissing: String? = null
        private var invalid = false

        fun accept(line: String): Boolean {
            if (!line.startsWith('[') || "BepInEx]" !in line) return false
            if (recordDetails(line, facts)) return false
            val event = event(line)
            if (event != null) {
                val (key, value) = event
                if (key == "pluginsToLoad" && facts.containsKey(key)) invalid = true
                facts[key] = value
                when (key) {
                    "pluginLoadingStarted" -> attempts++
                    "chainloaderCompleted" -> {
                        // Older distributions had no summary. Infer only from a complete, balanced log.
                        val total = facts.getProperty("pluginsToLoad")?.toIntOrNull()
                        if (!invalid && !facts.containsKey("monomod.architecture") && !facts.containsKey("pluginsLoaded") &&
                            total != null && attempts + skipped == total) {
                            PluginLoadResult(attempts - failed, failed, skipped).record(total, facts)
                        }
                        return true
                    }
                }
            } else if (facts.containsKey("pluginsToLoad")) {
                if ("Plugin results " in line && message.matches(line)) invalid = true
                val (level, text) = problem.matchEntire(line)?.destructured ?: return false
                when {
                    level == "Error" && text.startsWith("Error loading [") -> failed++
                    level == "Warning" && text.startsWith("Skipping [") -> skipped++
                    level == "Error" && text.startsWith("Could not load [") -> {
                        // Missing and incompatible dependency messages can describe the same skip.
                        val name = text.substringBefore("] because")
                        if (lastMissing != name || "incompatible version" !in text) skipped++
                        lastMissing = name.takeIf { "missing dependencies" in text }
                    }
                    text.startsWith("Error occurred loading plugins:") -> invalid = true
                }
            }
            return false
        }
    }

    // Keep UTF-8 bytes together across reads. Bound both the entire scan and any single log line.
    private fun scan(file: File): Properties {
        val startup = Startup()
        file.inputStream().use { input ->
            val block = ByteArray(PREFIX_BYTES)
            val line = ByteArray(4096)
            var used = 0
            var offset = 0
            fun accept(): Boolean {
                val text = String(line, 0, used, Charsets.UTF_8).removePrefix("\uFEFF").removeSuffix("\r")
                used = 0
                return startup.accept(text)
            }
            while (offset < MAX_STARTUP_BYTES) {
                val limit = if (startup.facts.containsKey("pluginsToLoad")) MAX_STARTUP_BYTES else PREFIX_BYTES
                if (offset >= limit) break
                val n = input.read(block, 0, minOf(block.size, limit - offset))
                if (n <= 0) break
                offset += n
                for (i in 0 until n) {
                    if (block[i] == '\n'.code.toByte()) {
                        if (accept()) return startup.facts
                    } else if (used < line.size) line[used++] = block[i]
                }
            }
            if (offset >= file.length() && used > 0) accept()
        }
        return startup.facts
    }

    /** Only fill missing facts. A file without timestamps cannot establish durations or crash causes. */
    fun recover(file: File, session: Properties): Boolean {
        if (PluginLoadResult.read(session) != null && session.containsKey("monomod.architecture")) return false
        val id = session.getProperty("sessionId")?.takeIf { it.isNotBlank() } ?: return false
        val started = session.getProperty("startedAt")?.toLongOrNull() ?: return false
        if (started <= 0 || session.getProperty("deployments") != "1") return false
        return try {
            val marker = File(file.parentFile, ModpackRuntimeStore.STATE_FILE)
            fun sameDeployment(): Boolean {
                val size = marker.length()
                if (!marker.isFile || Files.isSymbolicLink(marker.toPath()) || size !in 1L..PREFIX_BYTES.toLong()) return false
                val owner = Properties().apply { load(BoundedTextFile.readRange(marker, 0, size).inputStream()) }
                return owner.getProperty("session") == id
            }
            if (!file.isFile || Files.isSymbolicLink(file.toPath()) || file.lastModified() < started - 1000 ||
                !sameDeployment()) return false
            val facts = scan(file)
            if (!sameDeployment() || facts.any { (key, value) -> session.containsKey(key) && session[key] != value }) return false
            var recovered = false
            facts.forEach { key, value -> if (session.putIfAbsent(key, value) == null) recovered = true }
            if (recovered) session.setProperty("managedLogRecovered", "true")
            recovered
        } catch (_: Exception) {
            false
        }
    }
}
