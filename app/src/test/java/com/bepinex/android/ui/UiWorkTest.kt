package com.bepinex.android.ui

import com.bepinex.android.DebugCrashCollector
import com.bepinex.android.imageSampleSize
import com.bepinex.android.ui.components.lineAt
import com.bepinex.android.ui.components.sourceLineStarts
import com.bepinex.android.ui.screens.listBrowserEntries
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UiWorkTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun cursorPositionsIncludeEmptyLinesAndTheFinalNewline() {
        val text = "one\n\n第三行\n"
        val starts = sourceLineStarts(text)
        assertArrayEquals(intArrayOf(0, 4, 5, 9), starts)
        for (offset in 0..text.length) {
            assertEquals(text.take(offset).count { it == '\n' }, starts.lineAt(offset))
        }
        assertEquals(0, sourceLineStarts("").lineAt(0))
    }

    @Test fun browserRestrictsTraversalAndOnlyProtectsRootMetadata() {
        val root = temporary.newFolder("pack")
        val dir = File(root, "nested").apply { mkdirs() }
        File(root, "Modpack.json").writeText("{}")
        File(root, "Data.DLL").writeText("test")
        File(dir, "modpack.json").writeText("nested")
        val rows = listBrowserEntries(root, root)!!
        assertTrue(rows.first().isDirectory)
        assertTrue(rows.last().protected)
        assertFalse(rows.last().editable)
        assertFalse(rows[1].editable)
        assertEquals(4L, rows[1].size)
        val nested = listBrowserEntries(root, dir)!!.single()
        assertTrue(nested.editable)
        assertFalse(nested.protected)
        val outside = temporary.newFolder("pack-extra")
        assertNull(listBrowserEntries(root, outside))
        assertNull(listBrowserEntries(root, File(dir, "../..")))
        assertNull(listBrowserEntries(root, File(dir, "missing")))
    }

    @Test fun imageSamplingBoundsLargeAndPanoramicBitmaps() {
        assertEquals(1, imageSampleSize(128, 128, 256))
        assertEquals(16, imageSampleSize(4096, 4096, 256))
        assertEquals(8, imageSampleSize(2400, 100, 256))
        val sample = imageSampleSize(2400, 2400, 1280)
        assertTrue((2400 / sample) * (2400 / sample) <= 3_000_000)
    }

    @Test fun previousCrashAndLogcatSurviveLauncherRotation() {
        val logs = temporary.newFolder("external")
        val snapshot = temporary.newFolder("snapshot")
        val names = mapOf(
            "logcat.txt" to "launcher_logcat_previous.txt",
            "logcat.1.txt" to "launcher_logcat_previous.1.txt",
            "launcher_java_crash.txt" to "launcher_java_crash.txt",
            "launcher_java_crash_previous.txt" to "launcher_java_crash_previous.txt",
            "bepinex_launcher.log" to "bepinex_launcher.log"
        )
        names.keys.forEach { File(logs, it).writeText("old $it") }
        DebugCrashCollector.preserveLauncherLogs(logs, snapshot)
        names.forEach { (file, target) ->
            File(logs, file).writeText("new")
            assertEquals("old $file", File(snapshot, target).readText())
        }
    }
}
