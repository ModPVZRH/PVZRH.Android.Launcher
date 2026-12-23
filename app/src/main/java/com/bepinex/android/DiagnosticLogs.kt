package com.bepinex.android

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Bound directory enumeration as well as file contents. File.walkTopDown materializes entire directories. */
internal object DiagnosticLogs {
    const val MIB = 1024 * 1024
    private val names = setOf("main.log", "il2cpp.log", "LogOutput.log", "bepinexlogoutput.log",
        "BepInExLogOutput.log", "output_log.txt", "player.log")

    fun scan(root: File, note: (String) -> Unit = {}): List<File> {
        val found = mutableListOf<File>()
        var visited = 0
        var errors = 0
        try {
            Files.walkFileTree(root.toPath(), emptySet(), 8, object : SimpleFileVisitor<Path>() {
                private fun visit(): FileVisitResult {
                    if (++visited < 8192 && found.size < 32) return FileVisitResult.CONTINUE
                    note("Scan limit reached in $root ($visited entries, ${found.size} logs)")
                    return FileVisitResult.TERMINATE
                }

                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes) = visit()
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isRegularFile && file.fileName.toString() in names) found.add(file.toFile())
                    return visit()
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                    if (++errors <= 4) note("Cannot read $file (${exc.javaClass.simpleName})")
                    return visit()
                }
            })
        } catch (e: Exception) {
            note("Cannot scan $root (${e.javaClass.simpleName})")
        }
        return found
    }

    /** Drain the pipe, keeping just the most recent bytes even when a single line exceeds the limit. */
    fun readTail(input: InputStream, limit: Int): String {
        require(limit in 1 until Int.MAX_VALUE)
        // Keep the byte immediately preceding the tail to tell a partial line from a full one.
        val ring = ByteArray(limit + 1)
        var pos = 0
        var wrapped = false
        while (true) {
            val n = input.read(ring, pos, ring.size - pos)
            if (n < 0) break
            pos += n
            if (pos == ring.size) {
                wrapped = true
                pos = 0
            }
        }
        if (!wrapped) return String(ring, 0, pos, Charsets.UTF_8)
        val tail = ByteArray(limit)
        ring.copyInto(tail, startIndex = pos + 1)
        ring.copyInto(tail, destinationOffset = limit - pos, endIndex = pos)
        return BoundedTextFile.decodeTail(tail, skipPartialLine = ring[pos] != '\n'.code.toByte())
    }

    fun command(vararg args: String): String {
        return try {
            val process = ProcessBuilder(*args).redirectErrorStream(true).start()
            try {
                process.inputStream.use { readTail(it, 256 * 1024) }
            } finally {
                process.destroy()
            }
        } catch (e: Exception) {
            "Could not run ${args.first()} (${e.javaClass.simpleName})"
        }
    }

    fun gameLogcat(): String = command("logcat", "-b", "main", "-b", "system", "-b", "crash",
        "-d", "-v", "epoch", "-t", "4000", "*:V") + "\n" +
        command("logcat", "-b", "crash", "-d", "-v", "epoch", "-t", "2000")

    /** Keep the diagnosis first. Compose and the clipboard only receive a bounded preview. */
    fun reportPreview(sections: List<String>): String {
        val limit = LogMemoryLimits.MAX_ENTRY_CHARACTERS
        val preview = buildString {
            for (section in sections) {
                if (length > limit) break
                append(section, 0, minOf(section.length, limit + 1 - length))
                appendLine()
            }
        }
        return LogMemoryLimits.preview(preview.trimEnd())
    }
}

/** A fixed set of ZIP entries. Never concatenate the contents of multiple game logs in memory. */
internal class DiagnosticArchive(private val zip: ZipOutputStream) {
    private val buffer = ByteArray(32 * 1024)
    private val notes = StringBuilder()

    fun entry(name: String, write: () -> Unit) {
        zip.putNextEntry(ZipEntry(name))
        write()
        zip.closeEntry()
    }

    fun text(name: String, content: String) = entry(name) { print(content) }

    private fun print(value: String) = zip.write(value.toByteArray(Charsets.UTF_8))

    private fun note(value: String) {
        if (notes.length < 64 * 1024) notes.appendLine(value)
    }

    fun finish() = text("export-info.txt", notes.toString())

    fun file(name: String, file: File, limit: Int = 4 * DiagnosticLogs.MIB) {
        if (file.isFile) entry(name) { copy(file, limit) }
        else note("Missing or inaccessible $file")
    }

    private fun copy(file: File, limit: Int): Int {
        val input = try {
            if (Files.isSymbolicLink(file.toPath())) throw IOException("Symbolic link")
            RandomAccessFile(file, "r")
        } catch (e: Exception) {
            note("Cannot open $file (${e.message})")
            return 0
        }
        var copied = 0
        try {
            val length = try {
                input.length().also { if (it > limit) input.seek(it - limit) }
            } catch (e: IOException) {
                note("Cannot seek $file (${e.message})")
                return 0
            }
            val start = (length - limit).coerceAtLeast(0)
            var remaining = (length - start).toInt()
            while (remaining > 0) {
                val n = try {
                    input.read(buffer, 0, minOf(remaining, buffer.size))
                } catch (e: IOException) {
                    note("Read failed for $file (${e.message})")
                    break
                }
                if (n <= 0) break
                var offset = 0
                if (start > 0 && copied == 0) {
                    while (offset < n && (buffer[offset].toInt() and 0xc0) == 0x80) offset++
                }
                zip.write(buffer, offset, n - offset)
                copied += n - offset
                remaining -= n
            }
            note("$file size=$length copied=$copied truncated=${length > copied}")
        } finally {
            try {
                input.close()
            } catch (e: IOException) {
                note("Cannot close $file (${e.message})")
            }
        }
        return copied
    }

    fun gameLogs(roots: List<File>, pluginLogs: List<File>) {
        entry("unity_logs.txt") {
            var remaining = 8 * DiagnosticLogs.MIB
            for (root in roots) {
                val logs = DiagnosticLogs.scan(root, ::note)
                if (logs.isEmpty()) {
                    note("No matching Unity logs under $root")
                    print("No matching Unity logs under $root. See export-info.txt.\n")
                }
                for (log in logs) {
                    if (remaining <= 0) {
                        note("Unity log byte limit reached in $root")
                        break
                    }
                    print("=== ${log.absolutePath} ===\n")
                    remaining -= copy(log, minOf(remaining, DiagnosticLogs.MIB))
                    print("\n\n")
                }
            }
        }
        entry("bepinex_plugin_logs.txt") {
            for (log in pluginLogs) {
                print("=== ${log.absolutePath} ===\n")
                if (log.isFile) copy(log, 2 * DiagnosticLogs.MIB)
                else {
                    note("Missing or inaccessible $log")
                    print("Missing or inaccessible $log")
                }
                print("\n\n")
            }
        }
    }

    fun tombstones(directory: File) = entry("tombstones.txt") {
        val files = directory.listFiles { file -> file.name.matches(Regex("tombstone_\\d+")) }
        if (files.isNullOrEmpty()) print("No readable system tombstones. Check application_exit_info.txt and native-*.pb.\n")
        files?.sortedByDescending { it.lastModified() }?.take(3)?.forEach {
            print("\n=== ${it.name} ===\n")
            copy(it, DiagnosticLogs.MIB)
        }
    }
}
