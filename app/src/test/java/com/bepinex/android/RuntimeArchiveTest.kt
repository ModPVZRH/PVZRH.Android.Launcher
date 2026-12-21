package com.bepinex.android

import com.bepinex.android.modpack.DirectoryTransaction
import com.bepinex.android.modpack.ModpackRuntimeStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RuntimeArchiveTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun zip(name: String, contents: String): ByteArray {
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(contents.toByteArray())
            zip.closeEntry()
        }
        return buffer.toByteArray()
    }

    private fun runtime(version: String, payload: String) = FrameworkArchive(
        mapOf("-" to AssetEntry(0, version),
            "System.Private.CoreLib.dll" to AssetEntry(payload.length.toLong(), payload.byteInputStream().sha256())),
        "dotnet", ".launcher-dotnet-ready"
    )

    @Test fun upgradeRepairsTamperingAndRollsBackIncompleteArchive() {
        val root = temporary.newFolder()
        val one = runtime("first", "MZ1")
        val two = runtime("next", "MZ2")
        val dll = File(root, "dotnet/System.Private.CoreLib.dll")
        val v1 = zip(dll.name, "MZ1")
        assertFalse(one.ensure(root) { v1.inputStream() })
        assertTrue(one.ensure(root) { error("Should not read archive") })
        dll.writeText("BAD")
        assertFalse(one.ensure(root) { v1.inputStream() })
        assertEquals("MZ1", dll.readText())
        assertThrows(IllegalStateException::class.java) { two.ensure(root) { v1.inputStream() } }
        assertTrue(one.ready(root, hash = true))
        assertFalse(two.ensure(root) { zip(dll.name, "MZ2").inputStream() })
        assertTrue(two.ready(root, hash = true))
        assertThrows(IllegalArgumentException::class.java) {
            one.ensure(root) { zip("../outside", "MZ1").inputStream() }
        }
        assertTrue(two.ready(root))
    }

    @Test fun interruptedUpgradeRecoversBeforeReadingCompletionMarker() {
        val root = temporary.newFolder()
        val one = runtime("first", "MZ1")
        one.ensure(root) { zip("System.Private.CoreLib.dll", "MZ1").inputStream() }
        assertThrows(AssertionError::class.java) {
            DirectoryTransaction(root) { throw AssertionError("process killed") }.replace(setOf("dotnet")) {
                File(it, "dotnet").mkdir()
            }
        }
        assertTrue(one.ensure(root) { error("Previous generation should be recovered") })
    }

    @Test fun truncatedAndUnexpectedUnityArchivesAreRejectedAndRetriedOnce() {
        val root = temporary.newFolder()
        val live = File(root, "2022.zip")
        val good = zip("UnityEngine.CoreModule.dll", "MZcomplete")
        val truncated = good.copyOf(good.size - 12)
        live.writeBytes(truncated)
        assertFalse(UnityLibraryCache.valid(live))
        var attempts = 0
        assertTrue(UnityLibraryCache.ensure(live) {
            it.writeBytes(if (++attempts == 1) zip("unrelated.dll", "MZ") else good)
            true
        })
        assertEquals(2, attempts)
        assertArrayEquals(truncated, File(root, "2022.zip.invalid").readBytes())
        assertTrue(UnityLibraryCache.ensure(live) { error("Unexpected download") })
        val time = live.lastModified()
        live.writeBytes(ByteArray(good.size))
        live.setLastModified(time)
        attempts = 0
        assertFalse(UnityLibraryCache.ensure(live) { attempts++; false })
        assertEquals(2, attempts)
        assertFalse(live.exists())
        assertFalse(File(root, "2022.zip.download").exists())
    }

    @Test fun fallbackCanRecoverAcrossProcessDeathWithoutClobberingOtherSettings() {
        val root = temporary.newFolder()
        val config = File(root, "modpacks/A/config/BepInEx.cfg")
        config.parentFile!!.mkdirs()
        File(root, "modpacks/A/modpack.json").writeText("{}")
        config.writeText("[Other]\nUnityBaseLibrariesSource = unrelated\n[IL2CPP]\nUnityBaseLibrariesSource = custom.zip\n")
        val ui = File(root, "missing")
        val live = File(root, "BepInEx/config/BepInEx.cfg")
        ModpackRuntimeStore(root).locked {
            apply("A", null, emptySet(), ui, "s1")
            disableUnityDownload("s1")
            assertEquals("", UnityLibraryConfig(live).source)
            live.appendText("OtherSetting = true\n")
        }
        ModpackRuntimeStore(root).locked {
            apply(null, "A", emptySet(), ui, "s2")
            assertEquals("custom.zip", UnityLibraryConfig(config).source)
            assertTrue(config.readText().contains("OtherSetting = true"))
            assertTrue(config.readText().contains("= unrelated"))
            assertThrows(IllegalStateException::class.java) { disableUnityDownload("s1") }
            disableUnityDownload("s2")
            assertEquals("", UnityLibraryConfig(live).source)
            save(null, "s2")
            assertEquals(UnityLibraryConfig.DEFAULT_SOURCE, UnityLibraryConfig(live).source)
        }
    }

    @Test fun fallbackRespectsExplicitChangesAndUserOptOut() {
        val file = temporary.newFile()
        file.writeText("[IL2CPP]\r\nUnityBaseLibrariesSource =\r\n[Other]\r\nx = 1\r\n")
        val config = UnityLibraryConfig(file)
        assertEquals("", config.source)
        config.disable()
        file.writeText("[IL2CPP]\nUnityBaseLibrariesSource = user.zip")
        UnityLibraryConfig(file).restore("UnityBaseLibrariesSource = old.zip")
        assertEquals("user.zip", UnityLibraryConfig(file).source)
    }
}
