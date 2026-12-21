package com.bepinex.android

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.CRC32
import java.util.zip.ZipFile

/** Existing caches are untrusted, including seemingly complete files left by a previous process. */
internal object UnityLibraryCache {
    fun valid(file: File): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        return try {
            val stamp = File(file.parentFile, ".${file.name}.verified")
            val digest = file.sha256()
            if (stamp.isFile && stamp.length() == 64L && stamp.readText() == digest) return true
            if (!verifyArchive(file)) return false
            runCatching { stamp.writeText(digest) }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun verifyArchive(file: File): Boolean = try {
        ZipFile(file).use { zip ->
            val names = mutableSetOf<String>()
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            for (entry in zip.entries().asSequence()) {
                val name = entry.name.replace('\\', '/')
                if (name.startsWith('/') || ".." in name.split('/') || !names.add(name)) return false
                if (entry.isDirectory) continue
                val crc = CRC32()
                var read = 0L
                zip.getInputStream(entry).buffered().use { input ->
                    if (name.endsWith(".dll", true)) {
                        input.mark(2)
                        if (input.read() != 'M'.code || input.read() != 'Z'.code) return false
                        input.reset()
                    }
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > 512L * 1024 * 1024) return false
                        read += count
                        crc.update(buffer, 0, count)
                    }
                }
                if (crc.value != entry.crc || read != entry.size) return false
            }
            "UnityEngine.CoreModule.dll" in names || "UnityEngine.dll" in names
        }
    } catch (_: Exception) {
        false
    }

    /** ZIP downloads never become visible under the canonical name until fully verified. */
    fun ensure(file: File, fetch: ((File) -> Boolean)?): Boolean {
        if (valid(file)) return true
        if (file.exists()) {
            try {
                Files.move(file.toPath(), File(file.parentFile, "${file.name}.invalid").toPath(),
                    StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.io.IOException) {
                return false
            }
        }
        if (fetch == null) return false
        val pending = File(file.parentFile, "${file.name}.download")
        try {
            repeat(2) {
                pending.delete()
                if (fetch(pending) && verifyArchive(pending)) {
                    if (!pending.renameTo(file)) return false
                    runCatching { File(file.parentFile, ".${file.name}.verified").writeText(file.sha256()) }
                    return true
                }
            }
            return false
        } finally {
            pending.delete()
        }
    }
}
