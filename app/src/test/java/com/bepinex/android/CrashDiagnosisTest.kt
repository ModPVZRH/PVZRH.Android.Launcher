package com.bepinex.android

import org.junit.Assert.*
import org.junit.Test
import java.util.Properties

class CrashDiagnosisTest {
    @Test fun javaCauseChainUsesDeepestCauseAndItsFrame() {
        val result = CrashDiagnosis.analyze("""
            time=now
            java.lang.RuntimeException: Unable to start activity
                at android.app.ActivityThread.performLaunchActivity(ActivityThread.java:100)
            Caused by: java.lang.IllegalStateException: load failed
                at game.Loader.load(Loader.java:20)
            Caused by: java.lang.UnsatisfiedLinkError: libexample.so not found
                at java.lang.Runtime.loadLibrary0(Runtime.java:1081)
        """.trimIndent(), "")
        assertEquals(CrashDiagnosis.Kind.JAVA, result.kind)
        assertEquals("java.lang.UnsatisfiedLinkError: libexample.so not found", result.exception)
        assertTrue(result.frame!!.contains("Runtime.java:1081"))
    }

    @Test fun nativeReportKeepsFaultAddressAbortMessageAndFrame() {
        val result = CrashDiagnosis.analyze("", """
            signal 6 (SIGABRT), code -1 (SI_QUEUE), fault addr --------
            Abort message: 'JNI DETECTED ERROR IN APPLICATION: use of deleted reference'
              #00 pc 000000000008b320 /apex/com.android.runtime/lib64/bionic/libc.so (abort+164)
              #01 pc 0000000000001234 /data/app/lib/arm64/libfusion.so (stage_fusion+12)
        """.trimIndent(), "CRASH_NATIVE", 6)
        assertEquals(CrashDiagnosis.Kind.NATIVE, result.kind)
        assertTrue(result.signal!!.contains("SI_QUEUE"))
        assertTrue(result.abortMessage!!.contains("deleted reference"))
        assertTrue(result.frame!!.contains("abort+164"))
    }

    @Test fun lowMemoryExitDoesNotBlameAnEarlierException() {
        val result = CrashDiagnosis.analyze("", """
            [Error :ExampleMod] Failed optional initialization
            System.OutOfMemoryException: allocation failed
            at ExampleMod.Start()
        """.trimIndent(), "LOW_MEMORY")
        assertEquals(CrashDiagnosis.Kind.LOW_MEMORY, result.kind)
        assertNull(result.exception)
        assertNull(result.frame)
    }

    @Test fun pluginErrorsAloneAreNotFatalEvidence() {
        val result = CrashDiagnosis.analyze("", "[Error :Plugin] System.NotSupportedException: optional feature", "EXIT_SELF")
        assertEquals(CrashDiagnosis.Kind.UNKNOWN, result.kind)
        assertNull(result.exception)
    }

    @Test fun managedUnhandledExceptionIsRecognized() {
        val result = CrashDiagnosis.analyze("", "Unhandled exception. System.InvalidOperationException: callback failed\n   at ExampleMod.OnClick()")
        assertEquals(CrashDiagnosis.Kind.MANAGED, result.kind)
        assertEquals("System.InvalidOperationException: callback failed", result.exception)
        assertEquals("at ExampleMod.OnClick()", result.frame)
    }

    @Test fun osNativeExitProvidesSignalWithoutLogcat() {
        val result = CrashDiagnosis.analyze("", "", "CRASH_NATIVE", 11)
        assertEquals(CrashDiagnosis.Kind.NATIVE, result.kind)
        assertEquals("SIGSEGV (11)", result.signal)
        assertNull(result.frame)
    }

    @Test fun signalKillDoesNotClaimMemoryExhaustion() {
        val result = CrashDiagnosis.analyze("", "", "SIGNALED", 9)
        assertEquals(CrashDiagnosis.Kind.SIGNAL, result.kind)
        assertEquals("SIGKILL (9)", result.signal)
    }

    @Test fun rejectingIl2cppBeforeInitializationExplainsTheSubsequentUnityExit() {
        val session = Properties().apply { setProperty("il2cpp.redirect", "NOT_READY") }
        val result = CrashDiagnosis.analyze("", "", "SIGNALED", 9, true, session)
        assertEquals(CrashDiagnosis.Kind.IL2CPP, result.kind)
        assertEquals("SIGKILL (9)", result.signal)
        assertEquals(CrashDiagnosis.Kind.IL2CPP, CrashDiagnosis.analyze("", "", "SIGNALED", 9, false, session).kind)
        session.setProperty("il2cpp.redirect", "MISSING")
        assertEquals(CrashDiagnosis.Kind.IL2CPP, CrashDiagnosis.analyze("", "", session = session).kind)
        assertEquals(CrashDiagnosis.Kind.IL2CPP, CrashDiagnosis.analyze("", "", "EXIT_SELF", session = session).kind)
    }

    @Test fun redirectEvidenceDoesNotOverrideFatalErrorsOrASuccessfulStartup() {
        val session = Properties().apply { setProperty("il2cpp.redirect", "PATH_MISMATCH") }
        assertEquals(CrashDiagnosis.Kind.LOW_MEMORY,
            CrashDiagnosis.analyze("", "", "LOW_MEMORY", 9, true, session).kind)
        assertEquals(CrashDiagnosis.Kind.NATIVE,
            CrashDiagnosis.analyze("", "Fatal signal 11 (SIGSEGV)", "SIGNALED", 9, true, session).kind)
        assertEquals(CrashDiagnosis.Kind.JAVA,
            CrashDiagnosis.analyze("java.lang.IllegalStateException", "", "SIGNALED", 9, true, session).kind)
        session.setProperty("il2cppInit.status", "ok")
        assertEquals(CrashDiagnosis.Kind.UNKNOWN, CrashDiagnosis.analyze("", "", "SIGNALED", 9, true, session).kind)
        session.remove("il2cppInit.status")
        session.setProperty("chainloaderCompleted", "true")
        assertEquals(CrashDiagnosis.Kind.UNKNOWN, CrashDiagnosis.analyze("", "", "EXIT_SELF", session = session).kind)
        session.remove("chainloaderCompleted")
        for (status in listOf("READY", "unrecognized")) {
            session.setProperty("il2cpp.redirect", status)
            assertEquals(CrashDiagnosis.Kind.SIGNAL, CrashDiagnosis.analyze("", "", "SIGNALED", 9, false, session).kind)
        }
    }

    @Test fun unityExitWithSigkillAndNoFatalEvidenceIsIgnored() {
        val result = CrashDiagnosis.analyze(
            "", "Sending signal. PID: 123 SIG: 9", "SIGNALED", 9, unityRequestedExit = true
        )
        assertEquals(CrashDiagnosis.Kind.UNKNOWN, result.kind)
        assertNull(result.signal)
    }

    @Test fun unityExitDoesNotHideFatalEvidence() {
        val java = CrashDiagnosis.analyze(
            "java.lang.IllegalStateException: shutdown failed", "", "SIGNALED", 9, unityRequestedExit = true
        )
        val managed = CrashDiagnosis.analyze(
            "", "Unhandled exception. System.InvalidOperationException: shutdown failed",
            "SIGNALED", 9, unityRequestedExit = true
        )
        val native = CrashDiagnosis.analyze(
            "", "Fatal signal 11 (SIGSEGV)", "SIGNALED", 9, unityRequestedExit = true
        )
        assertEquals(CrashDiagnosis.Kind.JAVA, java.kind)
        assertEquals(CrashDiagnosis.Kind.MANAGED, managed.kind)
        assertEquals(CrashDiagnosis.Kind.NATIVE, native.kind)
    }

    @Test fun unityExitOnlySuppressesSigkill() {
        val otherSignal = CrashDiagnosis.analyze("", "", "SIGNALED", 15, unityRequestedExit = true)
        val nativeCrash = CrashDiagnosis.analyze("", "", "CRASH_NATIVE", 11, unityRequestedExit = true)
        assertEquals(CrashDiagnosis.Kind.SIGNAL, otherSignal.kind)
        assertEquals(CrashDiagnosis.Kind.NATIVE, nativeCrash.kind)
    }

    @Test fun unityExitMarkerMustMatchTheSessionPidAndExitTime() {
        val session = Properties().apply {
            setProperty("pid", "123")
            setProperty("startedAt", "1000")
        }
        assertFalse(GameDiagnosticSession.matchesUnityExit(session, 123, 10_001L))
        session.setProperty("unityExitAt", "10000")
        assertTrue(GameDiagnosticSession.matchesUnityExit(session, 123, 10_001L))
        assertFalse(GameDiagnosticSession.matchesUnityExit(session, 456, 10_001L))
        assertFalse(GameDiagnosticSession.matchesUnityExit(session, 123, 9_999L))
        assertFalse(GameDiagnosticSession.matchesUnityExit(session, 123, 15_001L))
        session.setProperty("startedAt", "10001")
        assertFalse(GameDiagnosticSession.matchesUnityExit(session, 123, 10_002L))
    }

    private val exitSession = Properties().apply {
        setProperty("pid", "123")
        setProperty("startedAt", "1700000000000")
    }
    private val exitedAt = 1700000120238L
    private val allowed = "1700000120.060 123 123 I BepInEx : UnityPlayer.kill() allowed after 118437ms -- letting process exit"
    private val quitting = "1700000120.061 123 123 I Process : Quit itself,  Pid:123  " +
        "StackTrace:com.unity3d.player.UnityPlayer.kill:4 com.unity3d.player.UnityPlayer.destroy:94"
    private val sent = "1700000120.061 123 123 I Process : Sending signal. PID: 123 SIG: 9"

    @Test fun menuExitSurvivesMissingMarkerAndDroppedLogLines() {
        for (text in listOf("$allowed\n$quitting\n$sent", allowed, quitting)) {
            val log = CrashDiagnosis.selectSessionLogcat(text, 123, "launcher:game", 1700000000000L)
            val requested = GameDiagnosticSession.matchesUnityExit(exitSession, 123, exitedAt, log)
            assertTrue(requested)
            val result = CrashDiagnosis.analyze("", log, "SIGNALED", 9, requested)
            assertEquals(CrashDiagnosis.Kind.UNKNOWN, result.kind)
        }
    }

    @Test fun onlyFreshUnityExitEvidenceFromTheSameGamePidIsAccepted() {
        listOf(
            sent, "exit_self_123_10000",
            allowed.replace("123 123", "124 124"),
            quitting.replace("Pid:123", "Pid:1234"),
            quitting.replace("UnityPlayer.kill", "OtherPlayer.kill"),
            allowed.replace("BepInEx", "OtherTag"),
            allowed.replace("allowed", "intercepted"),
            allowed.replace("1700000120.060", "1700000115.237"),
            allowed.replace("1700000120.060", "1700000120.239"),
            allowed.substringAfter("BepInEx : ")
        ).forEach {
            assertFalse(it, GameDiagnosticSession.matchesUnityExit(exitSession, 123, exitedAt, it))
        }
        assertFalse(GameDiagnosticSession.matchesUnityExit(exitSession, 124, exitedAt, allowed))
        exitSession.setProperty("startedAt", "1700000120062")
        assertFalse(GameDiagnosticSession.matchesUnityExit(exitSession, 123, exitedAt, quitting))
    }

    @Test fun fallbackNeverHidesFatalEvidenceOrUnrelatedProcessExits() {
        val requested = GameDiagnosticSession.matchesUnityExit(exitSession, 123, exitedAt, allowed)
        assertTrue(requested)
        val cases = listOf(
            "FATAL EXCEPTION: main" to CrashDiagnosis.Kind.JAVA,
            "Unhandled exception. System.InvalidOperationException: exit" to CrashDiagnosis.Kind.MANAGED,
            "Fatal signal 11 (SIGSEGV)" to CrashDiagnosis.Kind.NATIVE
        )
        for ((line, kind) in cases) {
            assertEquals(kind, CrashDiagnosis.analyze("", "$allowed\n$line", "SIGNALED", 9, requested).kind)
        }
        assertEquals(CrashDiagnosis.Kind.SIGNAL, CrashDiagnosis.analyze("", allowed, "SIGNALED", 15, requested).kind)
        assertEquals(CrashDiagnosis.Kind.ANR, CrashDiagnosis.analyze("", allowed, "ANR", 9, requested).kind)
        assertEquals(CrashDiagnosis.Kind.LOW_MEMORY, CrashDiagnosis.analyze("", allowed, "LOW_MEMORY", 9, requested).kind)
    }

    @Test fun logcatFilteringRejectsOldSessionsOtherProcessesAndOtherTombstones() {
        val log = """
            1700000000.000 123 123 F libc: Fatal signal 6 (SIGABRT)
            1700000002.000 456 456 E AndroidRuntime: FATAL EXCEPTION: other game
            1700000002.001 123 123 E AndroidRuntime: FATAL EXCEPTION: main
            1700000002.002 123 123 E AndroidRuntime: java.lang.IllegalStateException: current
            1700000002.003 123 123 E AndroidRuntime:     at game.Current.run(Current.java:5)
            1700000002.004 789 789 F DEBUG: *** *** ***
            1700000002.005 789 789 F DEBUG: pid: 456, tid: 456, name: other  >>> other:game <<<
            1700000002.006 789 789 F DEBUG: Abort message: unrelated
            1700000002.007 789 789 F DEBUG: *** *** ***
            1700000002.008 789 789 F DEBUG: pid: 123, tid: 123, name: game  >>> launcher:game <<<
            1700000002.009 789 789 F DEBUG: signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0
            1700000002.010 789 789 F DEBUG: #00 pc 00000010 /data/libexample.so (foo+4)
        """.trimIndent()
        val selected = CrashDiagnosis.selectSessionLogcat(log, 123, "launcher:game", 1700000001000)
        assertFalse(selected.contains("SIGABRT"))
        assertFalse(selected.contains("other game"))
        assertFalse(selected.contains("unrelated"))
        assertTrue(selected.contains("libexample.so"))
        val result = CrashDiagnosis.analyze("", selected, "CRASH")
        assertEquals("java.lang.IllegalStateException: current", result.exception)
        assertEquals("at game.Current.run(Current.java:5)", result.frame)
        assertEquals("", CrashDiagnosis.selectSessionLogcat(log, 0, "launcher:game", 0))
    }

    @Test fun repeatedSourcesAndConcurrentReportersPreserveOnlyTheMatchingTombstone() {
        val log = """
            1700000002.001 123 123 E AndroidRuntime: crash
            1700000002.002 789 789 F DEBUG: *** *** ***
            1700000002.003 456 456 F DEBUG: *** *** ***
            1700000002.004 789 789 F DEBUG: pid: 123, tid: 123 >>> launcher:game <<<
            1700000002.005 456 456 F DEBUG: pid: 1234, tid: 1234 >>> launcher:game <<<
            1700000002.006 456 456 F DEBUG: Abort message: wrong thread
            1700000002.007 789 789 F DEBUG: Abort message: terminating
            1700000002.008 999999999999999999 123 E Unity: invalid pid
        """.trimIndent()
        val selected = CrashDiagnosis.selectSessionLogcat("$log\n$log", 123, "launcher:game", 0)
        assertEquals(listOf(0, 1, 3, 6).map(log.lines()::get), selected.lines())
    }
}
