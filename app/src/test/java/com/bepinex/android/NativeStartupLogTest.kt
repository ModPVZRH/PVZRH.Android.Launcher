package com.bepinex.android

import java.util.Properties
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativeStartupLogTest {
    @get:Rule val temp = TemporaryFolder()
    private val session = Properties().apply {
        setProperty("sessionId", "launch-1")
        setProperty("pid", "432")
        setProperty("launchElapsedNs", "100")
    }

    private fun replay(text: String, header: String = "session launch-1 432") =
        NativeStartupLog.replay(temp.newFile().apply { writeText(header + "\n" + text) }, session)

    @Test fun abruptTerminationRetainsEntryWithoutInventingAnOutcome() {
        assertTrue(replay("""
            il2cpp 110 0 started
            libraryCache miss
            il2cpp 110 5 ok
            il2cppInit 120 0 started
            il2cppInitResult 1
            il2cppInit 120 30 ok
            coreclr 155 0 started
            coreclrAttempt 1
            coreclrResult 0
            coreclr 155 50 ok
            managedEntry 210 0 started
            managedBind 215 2 ok
            managedInvoke 220 0 started
            managedInvoke 220 7
        """.trimIndent()))
        assertEquals("miss", session["il2cpp.cache"])
        assertEquals("1", session["il2cppInitResult"])
        assertEquals("ok", session["coreclr.status"])
        assertEquals("50", session["coreclr.durationNs"])
        assertEquals("managedInvoke", session["lastNativeStage"])
        assertEquals("120", session["managedInvoke.offsetNs"])
        assertEquals("started", session["managedInvoke.status"])
        assertNull(session["managedInvoke.durationNs"])
    }

    @Test fun retriesDoNotAttributeTheFirstErrorToAnInterruptedSecondAttempt() {
        val history = "coreclr 105 0 started\ncoreclrAttempt 1\ncoreclrResult -42\ncoreclrAttempt 2\n"
        assertTrue(replay(history))
        assertEquals("2", session["coreclrAttempt"])
        assertNull(session["coreclrResult"])
        assertTrue(replay(history + "coreclrResult 0\ncoreclr 105 22 ok\nmanagedBindResult -3\n" +
            "managedBind 130 3 failed\nruntimeError managedBind\nmanagedEntry 129 5 failed\n"))
        assertEquals("0", session["coreclrResult"])
        assertEquals("-3", session["managedBindResult"])
        assertEquals("failed", session["managedBind.status"])
        assertEquals("managedBind", session["runtimeError"])
        assertEquals("failed", session["managedEntry.status"])
    }

    @Test fun anotherSessionInvalidPidOrOversizedFileCannotReplaceDiagnostics() {
        val line = "coreclr 110 5 ok"
        assertFalse(replay(line, "session earlier 432"))
        assertFalse(replay(line, "session launch-1 433"))
        assertFalse(replay(line + "\n" + "x".repeat(16 * 1024)))
        session["pid"] = "0"
        assertFalse(replay(line, "session launch-1 0"))
        session["pid"] = "432"
        session["launchElapsedNs"] = "-1"
        assertFalse(replay(line))
        assertNull(session["lastNativeStage"])
    }

    @Test fun incompleteInvalidOrPreLaunchEventsAreIgnored() {
        assertTrue(replay("""
            libraryCache hit
            coreclr 99 50 ok
            coreclr 120 10 started
            managedEntry 120 9223372036854775807 failed
            managedBind 130 12 fai
            fake 135 3 ok
            coreclrResult -
            coreclrResult 999999999999
        """.trimIndent()))
        assertEquals("hit", session["il2cpp.cache"])
        assertNull(session["lastNativeStage"])
        assertNull(session["coreclrResult"])
    }
}
