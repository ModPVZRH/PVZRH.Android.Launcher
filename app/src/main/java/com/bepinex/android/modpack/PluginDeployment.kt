package com.bepinex.android.modpack

import com.bepinex.android.hex
import com.bepinex.android.sha256
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

internal data class DeploymentStats(
    val reused: Boolean,
    val userFiles: Int,
    val userBytes: Long,
    val saveNs: Long,
    val verificationNs: Long
)

/** Build the effective tree, including empty directories. Launcher UI wins over a pack copy. */
internal class PluginDeployment(
    source: File?,
    private val disabled: Set<String>,
    private val ui: File
) {
    private val buffer = ByteArray(128 * 1024)
    private val entries = sortedMapOf<String, File>()

    init {
        disabled.forEach { path ->
            require(path.isNotBlank() && '\\' !in path &&
                path.split('/').none { it == ".." || it == "." || it.isEmpty() }) { "Invalid disabled path" }
        }
        val includeUi = ui.isFile
        if (source != null && source.exists()) {
            visit(source) { path, file ->
                if (path !in disabled && !(includeUi && path.equals(ui.name, ignoreCase = true))) {
                    entries[path] = file
                }
            }
        }
        if (includeUi) entries[ui.name] = ui
    }

    private fun visit(root: File, add: (String, File) -> Unit) {
        check(root.isDirectory) { "Invalid plugin directory: $root" }
        val base = root.toPath()
        check(!Files.isSymbolicLink(base)) { "Unexpected plugin link: $root" }
        Files.walk(base).use { paths ->
            paths.skip(1).forEach { path ->
                check(!Files.isSymbolicLink(path)) { "Unexpected plugin link: $path" }
                add(base.relativize(path).toString().replace(File.separatorChar, '/'), path.toFile())
            }
        }
    }

    // The manifest covers paths, kinds, lengths, file contents and disabled selection.
    // Recompute both sides even with identical size and mtime. External editors can preserve both.
    private fun digest(live: File? = null): String {
        val hash = MessageDigest.getInstance("SHA-256")
        fun field(value: String) {
            hash.update(value.toByteArray())
            hash.update(0)
        }
        disabled.sorted().forEach { field("disabled/$it") }
        entries.forEach { (path, source) ->
            val file = if (live == null) source else File(live, path)
            field(path)
            if (file.isDirectory) field("dir")
            else {
                field(file.length().toString())
                field(file.sha256(buffer))
            }
        }
        return hash.digest().hex()
    }

    val fingerprint by lazy { digest() }

    fun matches(live: File, recorded: String?): Boolean {
        if (recorded == null || !live.isDirectory || recorded != fingerprint) return false
        return try {
            // Check membership while streaming. Reuse the sorted source keys for the live digest.
            var count = 0
            var samePaths = true
            visit(live) { path, _ ->
                if (path !in entries) samePaths = false
                count++
            }
            samePaths && count == entries.size && digest(live) == recorded
        } catch (_: Exception) {
            false
        }
    }

    var copiedFiles = 0
        private set
    var copiedBytes = 0L
        private set

    fun install(staged: File) {
        DirectoryTransaction.directory(staged)
        entries.forEach { (path, source) ->
            val target = File(staged, path)
            if (source.isDirectory) {
                DirectoryTransaction.directory(target)
            } else {
                DirectoryTransaction.directory(target.parentFile!!)
                source.copyTo(target, bufferSize = buffer.size)
                if (source != ui) {
                    copiedFiles++
                    copiedBytes += target.length()
                }
            }
        }
    }
}
