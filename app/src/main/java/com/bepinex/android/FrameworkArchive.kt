package com.bepinex.android

import com.bepinex.android.modpack.DirectoryTransaction
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

internal data class AssetEntry(val size: Long, val sha256: String)

internal class FrameworkArchive(
    manifest: Map<String, AssetEntry>,
    private val folder: String,
    private val marker: String,
    private val core: Boolean = false
) {
    private val version = manifest.getValue("-").sha256
    private val expected = manifest.filterKeys { it != "-" && (!core || it.startsWith("core/")) }
        .mapKeys { if (core) it.key.removePrefix("core/") else it.key }
    val protectedPaths: Set<String> get() = expected.keys

    init { require(expected.isNotEmpty()) }

    private fun verify(dir: File, hash: Boolean): Boolean {
        val buffer = ByteArray(64 * 1024)
        return expected.all { (name, entry) ->
            val file = File(dir, name)
            file.isFile && file.length() == entry.size && (!hash || file.sha256(buffer) == entry.sha256)
        }
    }

    fun ready(root: File, hash: Boolean = false): Boolean {
        val dir = File(root, folder)
        val stamp = File(dir, marker)
        return stamp.isFile && stamp.length() == version.length.toLong() && stamp.readText() == version &&
            verify(dir, hash)
    }

    /** Called with the game lease. Core uses the same runtime lock as modpack transactions. */
    fun ensure(root: File, open: () -> InputStream): Boolean {
        val transaction = DirectoryTransaction(root)
        transaction.recover()
        if (ready(root, hash = true)) return true

        val createConfig = core && !File(root, "config").exists() && !File(root, ".launcher-runtime.properties").exists()
        val names = if (createConfig) setOf(folder, "config") else setOf(folder)
        transaction.replace(names) { staged ->
            val dir = File(staged, folder)
            DirectoryTransaction.directory(dir)
            ZipInputStream(open().buffered(64 * 1024)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val relative = entry.name.replace('\\', '/')
                    require(relative.split('/').none { it == ".." || it == "." || it.isEmpty() }) {
                        "Unsafe framework path $relative"
                    }
                    val output = File(if (core) staged else dir, relative)
                    DirectoryTransaction.directory(output.parentFile!!)
                    check(output.createNewFile()) { "Duplicate framework file $relative" }
                    output.outputStream().use { zip.copyTo(it, 64 * 1024) }
                }
            }
            check(verify(dir, hash = true)) { "Incomplete or damaged $folder runtime. Reinstall the launcher." }
            if (createConfig) check(File(staged, "config/BepInEx.cfg").isFile)
            File(dir, marker).writeText(version)
        }
        return false
    }

    companion object {
        fun readManifest(input: InputStream): Map<String, Map<String, AssetEntry>> {
            val assets = mutableMapOf<String, MutableMap<String, AssetEntry>>()
            input.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val (name, size, digest, path) = line.split('\t')
                    val entries = assets.getOrPut(name) { mutableMapOf() }
                    require(entries.put(path, AssetEntry(size.toLong(), digest)) == null)
                }
            }
            return assets
        }
    }
}
