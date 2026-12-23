package com.bepinex.android.modpack

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModpackRuntimeStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun write(root: File, path: String, text: String = path): File = File(root, path).apply {
        parentFile!!.mkdirs()
        writeText(text)
    }

    private fun pack(root: File, name: String) {
        write(root, "modpacks/$name/modpack.json", "{}")
        write(root, "modpacks/$name/plugins/$name.dll")
        write(root, "modpacks/$name/config/$name.cfg")
    }

    @Test fun switchingRemovesOwnedExtrasButPreservesFrameworkAndUserFiles() {
        val root = temporary.newFolder()
        pack(root, "A")
        pack(root, "B")
        write(root, "modpacks/A/patchers/A.dll")
        write(root, "modpacks/B/patchers/B.dll")
        write(root, "modpacks/A/interop/forbidden.dll")
        write(root, "BepInEx/core/framework.dll")
        write(root, "BepInEx/patchers/user.txt")
        val plugin = write(root, "launcher/PVZRH.LauncherUi.dll")
        val store = ModpackRuntimeStore(root)
        store.locked { apply("A", null, emptySet(), plugin) }
        assertTrue(File(root, "BepInEx/patchers/A.dll").isFile)
        store.locked { apply("B", "A", emptySet(), plugin) }
        assertFalse(File(root, "BepInEx/patchers/A.dll").exists())
        assertTrue(File(root, "BepInEx/patchers/B.dll").isFile)
        store.locked { apply(null, "B", emptySet(), plugin) }
        assertFalse(File(root, "BepInEx/patchers/B.dll").exists())
        assertTrue(File(root, "BepInEx/patchers/user.txt").isFile)
        assertTrue(File(root, "BepInEx/core/framework.dll").isFile)
        assertFalse(File(root, "BepInEx/interop/forbidden.dll").exists())
        assertEquals(listOf(plugin.name), File(root, "BepInEx/plugins").list()!!.toList())
        assertNull(store.locked { owner("stale preference") })
    }

    @Test fun legacyOwnerExtrasAreMigratedAndDisabledDllsStayDisabled() {
        val root = temporary.newFolder()
        pack(root, "A")
        pack(root, "B")
        write(root, "modpacks/A/patchers/old.dll")
        write(root, "BepInEx/patchers/old.dll")
        write(root, "BepInEx/config/live.cfg", "latest")
        val store = ModpackRuntimeStore(root)
        store.locked { apply("B", "A", setOf("B.dll"), File(root, "absent.dll")) }
        assertFalse(File(root, "BepInEx/patchers/old.dll").exists())
        assertFalse(File(root, "BepInEx/plugins/B.dll").exists())
        assertEquals("latest", File(root, "modpacks/A/config/live.cfg").readText())
    }

    @Test fun stagingFailureLeavesOwnerAndRuntimeIntact() {
        val root = temporary.newFolder()
        pack(root, "A")
        pack(root, "B")
        val store = ModpackRuntimeStore(root)
        val plugin = File(root, "absent.dll")
        store.locked { apply("A", null, emptySet(), plugin) }
        write(root, "BepInEx/config/custom.cfg", "user configuration")
        assertThrows(IllegalArgumentException::class.java) {
            store.locked { apply("B", "A", setOf("../../outside"), plugin) }
        }
        assertEquals("A", store.locked { owner(null) })
        assertEquals("user configuration", File(root, "BepInEx/config/custom.cfg").readText())
        assertTrue(File(root, "BepInEx/plugins/A.dll").isFile)
        assertFalse(File(root, "BepInEx/plugins/B.dll").exists())
    }

    @Test fun lateSaveFromOldGameCannotOverwriteAnotherPacksConfiguration() {
        val root = temporary.newFolder()
        pack(root, "A")
        pack(root, "B")
        val store = ModpackRuntimeStore(root)
        val plugin = File(root, "absent.dll")
        store.locked { apply("A", null, emptySet(), plugin) }
        write(root, "BepInEx/config/A.cfg", "latest A")
        store.locked { apply("B", "A", emptySet(), plugin) }
        store.locked { save("A") }
        assertEquals("latest A", File(root, "modpacks/A/config/A.cfg").readText())
        assertFalse(File(root, "modpacks/A/config/B.cfg").exists())
    }

    @Test fun deletedConfigurationDoesNotReappearAfterSavingAndSwitchingBack() {
        val root = temporary.newFolder()
        pack(root, "A")
        val store = ModpackRuntimeStore(root)
        val plugin = File(root, "absent.dll")
        store.locked { apply("A", null, emptySet(), plugin) }
        assertTrue(File(root, "BepInEx/config/A.cfg").delete())
        store.locked { apply(null, "A", emptySet(), plugin) }
        store.locked { apply("A", null, emptySet(), plugin) }
        assertFalse(File(root, "BepInEx/config/A.cfg").exists())
    }

    @Test fun missingRuntimeDoesNotEraseSavedConfigurationDuringMigration() {
        val root = temporary.newFolder()
        pack(root, "A")
        val store = ModpackRuntimeStore(root)
        store.locked { apply("A", "A", emptySet(), File(root, "absent.dll")) }
        assertEquals("modpacks/A/config/A.cfg", File(root, "BepInEx/config/A.cfg").readText())
    }

    @Test fun renamedOwnerSurvivesStalePreferences() {
        val root = temporary.newFolder()
        pack(root, "A")
        val store = ModpackRuntimeStore(root)
        store.locked { apply("A", null, emptySet(), File(root, "absent.dll")) }
        store.locked {
            assertTrue(File(root, "modpacks/A").renameTo(File(root, "modpacks/Renamed")))
            renameOwner("A", "Renamed")
        }
        assertEquals("Renamed", store.locked { owner("A") })
        store.locked { save("A") }
        assertFalse(File(root, "modpacks/A").exists())
    }

    @Test fun separateStoreInstancesSerializeOperations() {
        val root = temporary.newFolder()
        val pool = Executors.newFixedThreadPool(2)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            val first = pool.submit {
                ModpackRuntimeStore(root).locked {
                    entered.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    write(root, "order", "first")
                }
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val second = pool.submit {
                ModpackRuntimeStore(root).locked {
                    assertEquals("first", File(root, "order").readText())
                    write(root, "order", "second")
                }
            }
            release.countDown()
            first.get(5, TimeUnit.SECONDS)
            second.get(5, TimeUnit.SECONDS)
            assertEquals("second", File(root, "order").readText())
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    @Test fun unchangedPackReusesLivePluginsButStillArchivesAndRestoresConfig() {
        val root = temporary.newFolder()
        pack(root, "A")
        val ui = write(root, "launcher/ui.dll", "ui")
        write(root, "modpacks/A/plugins/x/helper.dll", "abc")
        val store = ModpackRuntimeStore(root)
        store.locked {
            val first = apply("A", null, emptySet(), ui, "s1")
            assertFalse(first.reused)
            assertEquals(2, first.userFiles)
            assertTrue(first.userBytes > 0)
            write(root, "BepInEx/config/A.cfg", "modified")
            write(root, "BepInEx/LogOutput.log", "session one")
            val second = apply("A", null, emptySet(), ui, "s2")
            assertTrue(second.reused)
            assertEquals(0L, second.userBytes)
            assertEquals(0, second.userFiles)
            assertEquals("modified", File(root, "BepInEx/config/A.cfg").readText())
            assertEquals("session one", File(root, "modpacks/A/logs/LogOutput.log").readText())
            assertFalse(File(root, "BepInEx/LogOutput.log").exists())
            write(root, "BepInEx/config/A.cfg", "new session")
            save("A", "s1")
            assertEquals("modified", File(root, "modpacks/A/config/A.cfg").readText())
            save("A", "s2")
            assertEquals("new session", File(root, "modpacks/A/config/A.cfg").readText())
            write(root, "modpacks/A/config/A.cfg", "external")
            save("A", "s2")
            assertEquals("external", File(root, "modpacks/A/config/A.cfg").readText())
            write(root, "BepInEx/config/A.cfg", "late change")
            save("A", "s2")
            assertEquals("late change", File(root, "modpacks/A/config/A.cfg").readText())
        }
    }

    @Test fun sourceLiveUiAndDisabledChangesInvalidateEvenWithIdenticalTimestampAndLength() {
        val root = temporary.newFolder()
        pack(root, "A")
        val ui = write(root, "launcher/ui.dll", "v1")
        val source = write(root, "modpacks/A/plugins/x/a.dll", "abc")
        val live = File(root, "BepInEx/plugins/x/a.dll")
        fun replace(file: File, text: String) {
            val time = file.lastModified()
            file.writeText(text)
            assertTrue(file.setLastModified(time))
        }
        ModpackRuntimeStore(root).locked {
            apply("A", null, emptySet(), ui)
            replace(source, "def")
            assertFalse(apply("A", null, emptySet(), ui).reused)
            assertEquals("def", live.readText())
            replace(live, "BAD")
            assertFalse(apply("A", null, emptySet(), ui).reused)
            assertEquals("def", live.readText())
            replace(ui, "v2")
            assertFalse(apply("A", null, emptySet(), ui).reused)
            assertEquals("v2", File(root, "BepInEx/plugins/ui.dll").readText())
            write(root, "BepInEx/plugins/extra.dll")
            assertFalse(apply("A", null, emptySet(), ui).reused)
            val disabled = setOf("x/a.dll")
            assertFalse(apply("A", null, disabled, ui).reused)
            assertFalse(live.exists())
            assertTrue(apply("A", null, disabled, ui).reused)
            assertFalse(apply("A", null, emptySet(), ui).reused)
            assertTrue(live.exists())
            assertFalse(apply(null, null, emptySet(), ui).reused)
            assertTrue(apply(null, null, emptySet(), ui).reused)
            assertFalse(live.exists())
        }
    }

    @Test fun streamedCheckRejectsRenamedOrMissingEmptyFoldersAndSameCountSubstitutions() {
        val root = temporary.newFolder()
        val source = File(root, "source")
        val live = File(root, "live")
        write(source, "nested/first.DLL", "MZ")
        File(source, "nested/empty").mkdirs()
        val deployment = PluginDeployment(source, emptySet(), File(root, "missing-ui"))
        deployment.install(live)
        val recorded = deployment.fingerprint
        assertTrue(deployment.matches(live, recorded))
        val empty = File(live, "nested/empty")
        assertTrue(empty.delete())
        assertFalse(deployment.matches(live, recorded))
        assertTrue(File(live, "nested/renamed").mkdir())
        assertFalse(deployment.matches(live, recorded))
        assertTrue(File(live, "nested/renamed").renameTo(empty))
        assertTrue(File(live, "nested/first.DLL").renameTo(File(live, "nested/second.DLL")))
        assertFalse(deployment.matches(live, recorded))
    }

    @Test fun incompleteSessionSaveDoesNotSuppressRetryOrOverwriteReplacementOwner() {
        val root = temporary.newFolder()
        pack(root, "A")
        val ui = write(root, "launcher/ui.dll")
        ModpackRuntimeStore(root).locked {
            apply("A", null, emptySet(), ui, "launch-1")
            write(root, "BepInEx/config/A.cfg", "A at exit")
            write(root, "BepInEx/LogOutput.log", "first log")
            assertThrows(AssertionError::class.java) {
                DirectoryTransaction(File(root, "modpacks/A")) { throw AssertionError("killed") }
                    .replace(setOf("config", "logs")) { write(it, "config/A.cfg", "partial") }
            }
            save("A", "launch-1")
            assertEquals("A at exit", File(root, "modpacks/A/config/A.cfg").readText())
            assertEquals("first log", File(root, "modpacks/A/logs/LogOutput.log").readText())
            apply("A", null, emptySet(), ui, "launch-2")
            write(root, "BepInEx/LogOutput.log", "second log")
            save("A", "launch-1")
            assertEquals("first log", File(root, "modpacks/A/logs/LogOutput.log").readText())
            save("A", "launch-2")
            assertEquals("second log", File(root, "modpacks/A/logs/LogOutput.log").readText())
        }
    }

    @Test fun recoveryReplacesOnlyLiveLogsAndChecksOwnerAndSession() {
        val root = temporary.newFolder()
        pack(root, "A")
        val ui = write(root, "launcher/ui.dll")
        val archived = File(root, "modpacks/A")
        ModpackRuntimeStore(root).locked {
            apply("A", null, emptySet(), ui, "s1")
            write(archived, "logs/older/history.log", "keep")
            write(archived, "logs/LogOutput.log", "old")
            write(archived, ".launcher-transaction/staged/logs/LogOutput.log", "partial")
            write(root, "BepInEx/logs/latest/sub.log", "nested")
            write(root, "BepInEx/LogOutput.log", "new")
            write(root, "BepInEx/config/options/user.cfg", "user")
            assertFalse(save("A", "s0"))
            assertFalse(save("B", "s1"))
            assertEquals("old", File(archived, "logs/LogOutput.log").readText())
            assertTrue(save("A", "s1"))
            assertFalse(File(archived, ".launcher-transaction").exists())
            assertEquals("keep", File(archived, "logs/older/history.log").readText())
            assertEquals("nested", File(archived, "logs/latest/sub.log").readText())
            assertEquals("new", File(archived, "logs/LogOutput.log").readText())
            assertEquals("user", File(archived, "config/options/user.cfg").readText())
            write(archived, "config/options/user.cfg", "external")
            assertTrue(save("A", "s1"))
            assertEquals("external", File(archived, "config/options/user.cfg").readText())
        }
    }
}
