package com.bepinex.android.modpack

import com.bepinex.android.UnityLibraryConfig
import com.bepinex.android.hex
import com.bepinex.android.sha256
import java.security.MessageDigest
import java.io.File
import java.io.RandomAccessFile
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import com.bepinex.android.modpack.DirectoryTransaction.Companion.copy
import com.bepinex.android.modpack.DirectoryTransaction.Companion.directory
import com.bepinex.android.modpack.DirectoryTransaction.Companion.readProperties
import com.bepinex.android.modpack.DirectoryTransaction.Companion.remove
import com.bepinex.android.modpack.DirectoryTransaction.Companion.writeProperties

/** Disk state is shared by the launcher and :game; callers must use [locked]. */
internal class ModpackRuntimeStore(private val gameRoot: File) {
    private val runtime = File(gameRoot, "BepInEx")
    private val marker get() = File(runtime, STATE_FILE)

    fun <T> locked(block: ModpackRuntimeStore.() -> T): T {
        return locks.getOrPut(gameRoot.canonicalPath) { ReentrantLock() }.withLock {
            directory(gameRoot)
            RandomAccessFile(File(gameRoot, ".runtime.lock"), "rw").use { file ->
                file.channel.lock().use {
                    DirectoryTransaction(runtime).recover()
                    block()
                }
            }
        }
    }

    fun owner(fallback: String?): String? =
        if (marker.isFile) readProperties(marker).getProperty("owner").orEmpty().ifEmpty { null }
        else fallback

    fun disableUnityDownload(session: String) {
        val state = readProperties(marker)
        check(state.getProperty("session") == session) { "Stale Unity library request" }
        val config = UnityLibraryConfig(File(runtime, "config/BepInEx.cfg"))
        if (config.source.isEmpty()) return
        // Persist the undo record first. The next deployment also calls save() after a crash.
        state.setProperty("unity.original", config.originalLine)
        writeProperties(marker, state)
        config.disable()
    }

    fun save(expectedOwner: String?, expectedSession: String? = null) {
        val state = if (marker.isFile) readProperties(marker) else null
        if (expectedSession != null && state?.getProperty("session") != expectedSession) return
        val actual = owner(expectedOwner)
        if (actual != expectedOwner) return
        if (!marker.isFile && !File(runtime, "config").isDirectory) return
        state?.getProperty("unity.original")?.let {
            UnityLibraryConfig(File(runtime, "config/BepInEx.cfg")).restore(it)
            state.remove("unity.original")
            writeProperties(marker, state)
        }
        val destination = stateRoot(actual)
        DirectoryTransaction(destination).recover()
        val signature = state?.getProperty("session")?.let { saveSignature() }
        if (signature != null && signature == state.getProperty("savedContent") &&
            File(destination, "config").isDirectory) return
        DirectoryTransaction(destination).replace(setOf("config", "logs")) { staged ->
            copy(File(runtime, "config"), File(staged, "config"))
            directory(File(staged, "config"))
            copy(File(destination, "logs"), File(staged, "logs"))
            copy(File(runtime, "logs"), File(staged, "logs"))
            copy(File(runtime, "LogOutput.log"), File(staged, "logs/LogOutput.log"))
        }
        if (signature != null) {
            state.setProperty("savedContent", signature)
            writeProperties(marker, state)
        }
    }

    private fun saveSignature(): String {
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        for (name in listOf("config", "logs", "LogOutput.log")) {
            File(runtime, name).walkTopDown().onFail { _, error -> throw error }
                .filter { it.isFile }.sortedBy { it.path }.forEach { file ->
                    hash.update(file.relativeTo(runtime).invariantSeparatorsPath.toByteArray())
                    hash.update(0)
                    hash.update(file.sha256(buffer).toByteArray())
                }
        }
        return hash.digest().hex()
    }

    @JvmOverloads
    fun apply(target: String?, fallbackOwner: String?, disabled: Set<String>, plugin: File,
              sessionId: String? = null): DeploymentStats {
        val previous = owner(fallbackOwner)
        val source = stateRoot(target)
        require(target == null || File(source, "modpack.json").isFile) { "Modpack is missing: $target" }
        DirectoryTransaction(source).recover()
        val beforeSave = System.nanoTime()
        save(previous)
        val beforeVerification = System.nanoTime()
        val state = if (marker.isFile) readProperties(marker) else null
        val plugins = PluginDeployment(if (target == null) null else File(source, "plugins"), disabled, plugin)
        val reuse = previous == target && plugins.matches(File(runtime, "plugins"), state?.getProperty("plugins.sha256"))
        val fingerprint = plugins.fingerprint
        val verified = System.nanoTime()
        val oldExtras = if (state != null) readExtras(state)
            else if (previous != null) extras(stateRoot(previous)) else emptySet()
        val newExtras = if (target == null) emptySet() else extras(source)
        val extraRoots = (oldExtras + newExtras).map { it.substringBefore('/') }.toSet()
        val entries = linkedSetOf("config", "logs", "LogOutput.log", STATE_FILE).apply {
            if (!reuse) add("plugins")
            addAll(extraRoots)
        }
        DirectoryTransaction(runtime).replace(entries) { staged ->
            copy(File(source, "config"), File(staged, "config"))
            directory(File(staged, "config"))
            directory(File(staged, "logs"))
            if (!reuse) plugins.install(File(staged, "plugins"))
            extraRoots.forEach { copy(File(runtime, it), File(staged, it)) }
            oldExtras.forEach { remove(safeChild(staged, it)) }
            newExtras.forEach { relative ->
                val destination = safeChild(staged, relative)
                if (destination.isDirectory) remove(destination)
                copy(safeChild(source, relative), destination)
            }
            extraRoots.forEach { root ->
                File(staged, root).walkBottomUp().filter { it.isDirectory && it.list()?.isEmpty() == true }
                    .forEach { remove(it) }
            }
            writeProperties(File(staged, STATE_FILE), Properties().apply {
                setProperty("owner", target.orEmpty())
                setProperty("plugins.sha256", fingerprint)
                if (sessionId != null) setProperty("session", sessionId)
                setProperty("extra.count", newExtras.size.toString())
                newExtras.forEachIndexed { index, path -> setProperty("extra.$index", path) }
            })
        }
        return DeploymentStats(reuse, plugins.copiedFiles, plugins.copiedBytes,
            beforeVerification - beforeSave, verified - beforeVerification)
    }

    fun renameOwner(old: String, new: String) {
        if (!marker.isFile || owner(null) != old) return
        val state = readProperties(marker).apply { setProperty("owner", new) }
        writeProperties(marker, state)
    }

    private fun stateRoot(name: String?): File =
        if (name == null) File(gameRoot, "vanilla") else {
            require(name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name)
            safeChild(File(gameRoot, "modpacks"), name)
        }

    private fun extras(source: File): Set<String> {
        if (!source.isDirectory) return emptySet()
        return source.listFiles().orEmpty().filter { !protected(it.name) }
            .flatMap { child -> child.walkTopDown().filter { it.isFile }.toList() }
            .map { it.relativeTo(source).invariantSeparatorsPath }.toSet()
    }

    private fun readExtras(state: Properties): Set<String> =
        (0 until state.getProperty("extra.count", "0").toInt()).map { state.getProperty("extra.$it") }
            .onEach { require(!protected(it.substringBefore('/'))) }.toSet()

    private fun protected(name: String): Boolean = name.startsWith(".") || name.lowercase() in setOf(
        "modpack.json", "plugins", "config", "logs", "core", "interop", "unity-libs",
        "launcher-session.txt", "crash-report.txt",
        "logoutput.log", "launcher-bridge.json", "logcat-capture.txt", "logcat-capture.1.txt",
        "logcat-capture-previous.txt", "java-crash.txt", "java-crash-previous.txt"
    )

    private fun safeChild(root: File, relative: String): File {
        val path = File(root, relative).canonicalFile
        require(path != root.canonicalFile && path.toPath().startsWith(root.canonicalFile.toPath())) {
            "Path outside runtime directory: $relative"
        }
        return path
    }

    companion object {
        private const val STATE_FILE = ".launcher-runtime.properties"
        private val locks = ConcurrentHashMap<String, ReentrantLock>()
    }
}
