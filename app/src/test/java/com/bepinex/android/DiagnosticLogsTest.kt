package com.bepinex.android

import com.bepinex.android.DiagnosticLogs.MIB
import com.bepinex.android.log.overlayLog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticLogsTest {
    @get:Rule val temp = TemporaryFolder()

    private fun archive(write: DiagnosticArchive.() -> Unit): ZipFile {
        val file = temp.newFile()
        ZipOutputStream(file.outputStream().buffered()).use {
            DiagnosticArchive(it).apply(write).finish()
        }
        return ZipFile(file)
    }

    private fun ZipFile.text(name: String) = getInputStream(getEntry(name)).bufferedReader().use { it.readText() }

    @Test fun ringKeepsCompleteLinesOnExactAndWrappedBoundaries() {
        fun tail(text: String, bytes: Int) = DiagnosticLogs.readTail(text.byteInputStream(), bytes)
        assertEquals("", tail("", 1))
        assertEquals("last", tail("last", 4))
        assertEquals("y\nz", tail("abc\ny\nz", 3))
        assertEquals("y\nz", tail("1234\ny\nz", 3))
        assertEquals("z", tail("abcdxy\nz", 4))
        assertEquals("z", tail("abcdefgh\nz", 4))
        assertEquals("界", tail("边界", 4))
        assertEquals("tail", tail("x".repeat(MIB) + "tail", 4))
    }

    @Test fun diagnosticReadsLargerThanThePreviewBudgetIncludeTheActualEnd() {
        val log = temp.newFile()
        log.writeText("x".repeat(2 * MIB) + "\n最终记录\n")
        for (limit in listOf(512L * 1024, 2L * MIB)) {
            val tail = BoundedTextFile.read(log, limit)
            assertTrue(tail.truncated)
            assertTrue(tail.text.endsWith("最终记录\n"))
        }
        assertEquals(BoundedTextFile.LIMIT_BYTES, BoundedTextFile.readRange(log, 0, log.length()).size.toLong())
    }

    @Test fun followerReadsLargeInitialAndAppendedWindowsWithoutDroppingTheEnd() {
        val file = temp.newFile()
        val follower = BoundedTextFile.Follower(512L * 1024)
        file.writeText("a".repeat(400 * 1024) + "\nfirst\n")
        assertTrue(follower.read(file).text.endsWith("first\n"))
        file.appendText("b".repeat(400 * 1024) + "\nlast\n")
        val result = follower.read(file)
        assertTrue(result.truncated)
        assertTrue(result.text.endsWith("last\n"))
    }

    @Test fun crashPreviewKeepsCauseAndBoundsLayoutAndClipboardText() {
        assertEquals("cause\nframe", DiagnosticLogs.reportPreview(listOf("cause", "frame")))
        val preview = DiagnosticLogs.reportPreview(listOf("cause", "frame", "x".repeat(MIB), "other"))
        assertTrue(preview.startsWith("cause\nframe\n"))
        assertTrue(preview.endsWith("[truncated]"))
        assertTrue(preview.length <= LogMemoryLimits.MAX_ENTRY_CHARACTERS)
    }

    @Test fun floatingConsoleBoundsBothLinesAndCharacters() = runBlocking {
        val file = temp.newFile()
        file.bufferedWriter().use { writer ->
            repeat(5000) { writer.appendLine("message-$it") }
        }
        val short = overlayLog(file, 300).first()
        assertEquals(300, short.size)
        assertEquals("message-4999", short.last())
        file.writeText("x".repeat(2 * MIB))
        val long = overlayLog(file, 400).first()
        assertEquals(LogMemoryLimits.MAX_ENTRY_CHARACTERS, long.single().length)
    }

    @Test fun oversizedLogsKeepTheirTailsAndAreReported() {
        val directory = temp.newFolder()
        val log = File(directory, "LogOutput.log")
        RandomAccessFile(log, "rw").use {
            it.writeBytes("OLD TEXT")
            it.seek(32L * MIB)
            it.write("\n最后一条记录\n".toByteArray())
        }
        archive { gameLogs(listOf(directory), listOf(log)) }.use { zip ->
            for ((name, limit) in mapOf("unity_logs.txt" to MIB, "bepinex_plugin_logs.txt" to 2 * MIB)) {
                val text = zip.text(name)
                assertFalse(text.contains("OLD TEXT"))
                assertTrue(text.trimEnd().endsWith("最后一条记录"))
                assertTrue(zip.getEntry(name).size in limit.toLong()..limit + 1024L)
            }
            val info = zip.text("export-info.txt")
            assertTrue(info.contains("copied=1048576 truncated=true"))
            assertTrue(info.contains("copied=2097152 truncated=true"))
        }
    }

    @Test fun utf8BoundaryAndMissingLogDoNotPreventOtherEntries() {
        val file = temp.newFile().apply { writeText("旧消息🙂新") }
        val missing = File(temp.root, "missing.log")
        archive {
            file("missing", missing)
            file("utf8", file, 5)
            gameLogs(listOf(temp.newFolder()), listOf(missing))
            text("next", "done")
        }.use { zip ->
            assertNull(zip.getEntry("missing"))
            assertEquals("新", zip.text("utf8"))
            assertEquals("done", zip.text("next"))
            val info = zip.text("export-info.txt")
            assertTrue(info.contains("Missing or inaccessible $missing"))
            assertTrue(info.contains("No matching Unity logs"))
        }
    }

    @Test fun directoryScanBoundsDepthAndNumberOfMatches() {
        val root = temp.newFolder()
        val deep = File(root, "a/b/c/d/e/f/g/h").apply { mkdirs() }
        File(deep, "player.log").writeText("too deep")
        File(root, "unrelated.log").writeText("unrelated")
        assertTrue(DiagnosticLogs.scan(root).isEmpty())
        repeat(36) { index ->
            val folder = File(root, "$index").apply { mkdirs() }
            File(folder, "player.log").writeText("log")
        }
        val notes = mutableListOf<String>()
        assertEquals(32, DiagnosticLogs.scan(root) { notes.add(it) }.size)
        assertTrue(notes.any { "Scan limit" in it })
    }

    @Test fun unityByteBudgetIsSharedAcrossGameDirectories() {
        val roots = List(2) { temp.newFolder() }
        for (root in roots) repeat(5) { index ->
            val dir = File(root, "$index").apply { mkdirs() }
            RandomAccessFile(File(dir, "main.log"), "rw").use { it.setLength(2L * MIB) }
        }
        archive { gameLogs(roots, emptyList()) }.use { zip ->
            assertTrue(zip.getEntry("unity_logs.txt").size in 8L * MIB..8L * MIB + 8192)
            assertTrue("byte limit reached" in zip.text("export-info.txt"))
        }
    }
}
