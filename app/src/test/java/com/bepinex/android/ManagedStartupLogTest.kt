package com.bepinex.android

import com.bepinex.android.modpack.ModpackRuntimeStore
import java.io.File
import java.util.Properties
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ManagedStartupLogTest {
    @get:Rule val temp = TemporaryFolder()
    private val session = Properties().apply {
        setProperty("sessionId", "test-run")
        setProperty("startedAt", "10000")
        setProperty("deployments", "1")
    }
    private val log get() = File(temp.root, "LogOutput.log")
    private val marker get() = File(temp.root, ModpackRuntimeStore.STATE_FILE)
    private val initialized = "[Message:   BepInEx] Chainloader initialized"
    private val completed = "[Message:   BepInEx] Chainloader startup complete"
    private val abi = "[Message:   BepInEx] Android ABI process=Arm64 monomod=Arm64 pointerBits=64 probe=Unknown utilsVersion=25.0.12.0"
    private val summary = "[Message:   BepInEx] Plugin results total=118 loaded=1 failed=116 skipped=1"

    @Test fun missingLogcatEventsAreRecoveredWithoutInventingTimings() {
        marker.writeText("session=test-run\n")
        log.writeText("""
            $initialized
            [Info   :   BepInEx] 1 plugin to load
            [Info   :   BepInEx] Loading [PVZRH Launcher UI 1.0.0]
            [Message:   BepInEx] Chainloader startup complete
        """.trimIndent())
        session.setProperty("pluginLoadingStarted", "true")
        assertTrue(ManagedStartupLog.recover(log, session))
        assertEquals("true", session["chainloaderInitialized"])
        assertEquals("1", session["pluginsToLoad"])
        assertEquals("true", session["chainloaderCompleted"])
        assertEquals("true", session["managedLogRecovered"])
        assertEquals(PluginLoadResult(1, 0, 0), PluginLoadResult.read(session))
        assertFalse(PluginLoadResult.read(session)!!.hasIssues)
        assertNull(session["chainloaderSignalOffsetNs"])
        assertFalse(ManagedStartupLog.recover(log, session))
    }

    @Test fun singleLineDoesNotEstablishCompletionOrPluginLoading() {
        marker.writeText("session=test-run\n")
        log.writeText("\uFEFF$initialized\r\n[Info   :SomeMod] Chainloader startup complete\n")
        assertTrue(ManagedStartupLog.recover(log, session))
        assertEquals("true", session["chainloaderInitialized"])
        assertNull(session["pluginsToLoad"])
        assertNull(session["pluginLoadingStarted"])
        assertNull(session["chainloaderCompleted"])
    }

    @Test fun ignoreDifferentDeploymentOrOldFileAndSkipOversizedMarker() {
        log.writeText(initialized)
        marker.writeText("session=another-run\n")
        assertFalse(ManagedStartupLog.recover(log, session))
        marker.writeText("session=test-run\n" + "x".repeat(65536))
        assertFalse(ManagedStartupLog.recover(log, session))
        marker.writeText("session=test-run\n")
        session.setProperty("deployments", "0")
        assertFalse(ManagedStartupLog.recover(log, session))
        session.setProperty("deployments", "1")
        assertTrue(log.setLastModified(1000L))
        assertFalse(ManagedStartupLog.recover(log, session))
        assertNull(session["chainloaderInitialized"])
    }

    @Test fun stopAtPrefixLimitAndKeepLiveObservations() {
        marker.writeText("session=test-run\n")
        session.setProperty("pluginsToLoad", "2")
        log.writeText("[Info   :   BepInEx] 3 plugins to load\n" + "x".repeat(65536) + "\n$initialized")
        assertFalse(ManagedStartupLog.recover(log, session))
        assertEquals("2", session["pluginsToLoad"])
        assertNull(session["chainloaderInitialized"])
        assertEquals("pluginsToLoad" to "0", ManagedStartupLog.event("[Info   :   BepInEx] 0 plugins to load"))
    }

    @Test fun recoverLargeLegacyLogOnceDespiteLogcatQuotaAndPartialLiveFacts() {
        marker.writeText("session=test-run\n")
        session["logcat.dropped"] = "true"
        session["pluginsToLoad"] = "118"
        log.bufferedWriter().use { out ->
            out.appendLine(initialized)
            out.appendLine("[Info   :   BepInEx] 118 plugins to load")
            repeat(116) {
                out.appendLine("[Info   :   BepInEx] Loading [模组$it 1.0]")
                out.appendLine("[Error  :   BepInEx] Error loading [模组$it 1.0]: System.NotImplementedException")
                out.appendLine("   at MonoMod.Core.Platforms.Systems.AndroidSystem..ctor()")
                out.appendLine("x".repeat(1800))
            }
            out.appendLine("[Warning:   BepInEx] Skipping [child] because it has a dependency that was not loaded.")
            out.appendLine("[Info   :   BepInEx] Loading [Launcher UI]")
            out.appendLine("[Error  :  SomeMod] Error loading [other]")
            out.appendLine(completed)
        }
        assertTrue(log.length() > 218967L)
        assertTrue(ManagedStartupLog.recover(log, session))
        assertEquals(PluginLoadResult(1, 116, 1), PluginLoadResult.read(session))
        assertTrue(PluginLoadResult.read(session)!!.hasIssues)
        assertFalse(ManagedStartupLog.recover(log, session))
        assertNull(session["chainloaderSignalOffsetNs"])
    }

    @Test fun frameworkSummarySurvivesFilteredMessagesAndRequiresCompletion() {
        marker.writeText("session=test-run\n")
        assertFalse(ManagedStartupLog.recordDetails(abi.replace("BepInEx", "SomeMod"), session))
        assertFalse(ManagedStartupLog.recordDetails(summary.replace("BepInEx", "SomeMod"), session))
        assertTrue(ManagedStartupLog.recordDetails(summary, session))
        assertNull(PluginLoadResult.read(session))
        log.writeText("$initialized\n$abi\n$summary\n$completed")
        assertTrue(ManagedStartupLog.recover(log, session))
        assertEquals("Arm64", session["dotnet.processArchitecture"])
        assertEquals("64", session["dotnet.pointerBits"])
        assertEquals("Arm64", session["monomod.architecture"])
        assertEquals("Unknown", session["monomod.architectureProbe"])
        assertEquals("25.0.12.0", session["monomod.utilsVersion"])
        assertEquals(PluginLoadResult(1, 116, 1), PluginLoadResult.read(session))
        assertFalse(ManagedStartupLog.recover(log, session))
        assertFalse(ManagedStartupLog.recordDetails(summary.replace("total=118", "total=117"), session))
        assertFalse(ManagedStartupLog.recordDetails(summary.replace("loaded=1", "loaded=2147483648"), session))
    }

    @Test fun incompleteAbortedConflictingAndOverLimitLogsHaveNoTotals() {
        marker.writeText("session=test-run\n")
        val start = "$initialized\n[Info   :   BepInEx] 1 plugin to load\n[Info   :   BepInEx] Loading [mod]\n"
        for (text in listOf(
            start,
            start + "[Error  :   BepInEx] Error occurred loading plugins: bad\n$completed",
            start + summary + "\n$completed",
            start + abi + "\n$completed",
            start + "x".repeat(4 * 1024 * 1024) + "\n$completed",
            start + "[Error  :   BepInEx] Error loading [x]\n[Error  :   BepInEx] Error loading [y]\n$completed"
        )) {
            val data = session.clone() as Properties
            log.writeText(text)
            ManagedStartupLog.recover(log, data)
            assertNull(PluginLoadResult.read(data))
        }
    }

    @Test fun countOneDependencySkipForTwoReasonsIncludingUtf8AcrossChunks() {
        marker.writeText("session=test-run\n")
        val prefix = "$initialized\n[Info   :   BepInEx] 1 plugin to load\n"
        val error = "[Error  :   BepInEx] Could not load ["
        val padding = "x".repeat(65536 - prefix.length - error.length - 2)
        log.writeText(prefix + padding + "\n" + error + "中文] because it has missing dependencies: A\n" +
            error + "中文] because the following dependencies are installed with an incompatible version: B\n$completed")
        assertTrue(ManagedStartupLog.recover(log, session))
        assertEquals(PluginLoadResult(0, 0, 1), PluginLoadResult.read(session))
    }
}
