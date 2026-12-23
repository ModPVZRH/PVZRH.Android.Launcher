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
}
