package com.bepinex.android

import com.bepinex.android.log.GameLogcatCapture
import com.bepinex.android.log.RotatingCapture
import com.bepinex.android.modpack.ModpackManager
import com.bepinex.android.modpack.RuntimeLease
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LaunchValidationTest {
    @get:Rule val temporary = TemporaryFolder()
    private val pkg = "com.LanPiaoPiao.PlantsVsZombiesRH"

    @Test fun shortcutValidationIsReadOnlyAndUnderstandsLegacyDisabledDlls() {
        val root = temporary.newFolder()
        val manager = ModpackManager { root }
        val pack = File(root, "modpacks/A")
        File(pack, "plugins").mkdirs()
        File(pack, "plugins/a.dll").writeText("test")
        val json = File(pack, "modpack.json")
        val contents = """{"disabledDlls":["a.dll"]}"""
        json.writeText(contents)
        assertEquals(setOf("a.dll"), manager.validateTarget(pkg, "A"))
        assertEquals(contents, json.readText())
        assertFalse(File(root, ".runtime.lock").exists())
    }

    @Test fun invalidOrDisappearingTargetsCannotReplaceRuntime() {
        val root = temporary.newFolder()
        val manager = ModpackManager { root }
        listOf(".", "..", "../escape", "  ", "A\\x", "missing").forEach {
            assertThrows(IllegalArgumentException::class.java) { manager.validateTarget(pkg, it) }
        }
        assertThrows(IllegalArgumentException::class.java) { manager.validateTarget("bad", null) }
        val json = File(root, "modpacks/A/modpack.json")
        json.parentFile!!.mkdirs()
        listOf("{", """{"mods":[]}""", """{"packageName":"wrong"}""",
            """{"mods":{"a.dll":{"enabled":[]}}}""").forEach {
            json.writeText(it)
            assertThrows(IllegalArgumentException::class.java) { manager.validateTarget(pkg, "A") }
        }
        json.writeText("{}")
        manager.validateTarget(pkg, "A")
        json.delete()
        assertThrows(IllegalArgumentException::class.java) { manager.switchRuntimeBlocking(pkg, null, "A") }
        assertFalse(File(root, "BepInEx/plugins").exists())
    }

    @Test fun leaseRejectsExplicitSwitchUntilExit() {
        val root = temporary.newFolder()
        val manager = ModpackManager { root }
        RuntimeLease.acquire(root).use {
            assertThrows(IllegalStateException::class.java) { manager.switchRuntimeBlocking(pkg, null, null) }
        }
        manager.switchRuntimeBlocking(pkg, null, null)
    }

    @Test fun normalProgressNeverRequestsSyncAndCrashesStillDo() {
        listOf("load: libunity OK", "CoreCLR started!", "NextCoreEntrypoint.Start returned").forEach {
            assertFalse(GameLogcatCapture.isRelevant("123 42 33 I FusionB : $it"))
        }
        listOf("E Unity : fatal", "F libc : abort", "I Unity : Unhandled Exception",
            "I AndroidRuntime: FATAL EXCEPTION", "I test: signal 11 (SIGSEGV)").forEach {
            assertTrue(GameLogcatCapture.isRelevant("123 42 33 $it"))
        }
    }

    @Test fun rotationCountsUtf8AndResetsAfterMovingArchive() {
        val root = temporary.newFolder()
        val current = File(root, "now")
        val archive = File(root, "old")
        RotatingCapture(current, archive, "test", 128).use { out ->
            out.append("游".repeat(40))
            out.append("戏".repeat(4), sync = true)
            assertEquals(121L, archive.length())
            out.append("last")
            assertTrue(current.readText().endsWith("戏戏戏戏\nlast\n"))
        }
    }
}
