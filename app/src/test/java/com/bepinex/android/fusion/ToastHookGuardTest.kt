package com.bepinex.android.fusion

import android.app.ApplicationExitInfo
import com.bepinex.android.ProcessExitDiagnostics.ExitRecord
import com.bepinex.android.fusion.ToastHookGuard.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ToastHookGuardTest {
    @get:Rule val temp = TemporaryFolder()

    private fun guard(sdk: Int = 36, fingerprint: String = "build", pine: String = "0.3.0") =
        ToastHookGuard(temp.root, sdk, fingerprint, pine)

    private val crash = ExitRecord(
        "host:game", 1234, ApplicationExitInfo.REASON_CRASH_NATIVE, 11, "", 0, 0L, 0L, "", 123,
        "\u0000art::Mutex::ExclusiveLock\u0000art::ClassLinker::MakeInitializedClassesVisiblyInitialized".toByteArray()
    )
    private fun noQuery(time: Long): List<ExitRecord> = error("Unexpected exit query since $time")

    @Test fun onlyApi31SkipsWithoutCrashEvidence() {
        for (api in listOf(28, 30, 31, 32, 33, 34, 35, 36)) {
            assertEquals(if (api == 31) Mode.ANDROID_12 else Mode.NORMAL, guard(api).mode(::noQuery))
        }
        ToastHookGuard.reset(temp.root)
        assertEquals(Mode.ANDROID_12, guard(31).mode(::noQuery))
    }

    @Test fun aCompletedInstallNeverReadsExitHistory() {
        guard().begin(123, 1000)
        guard().finish()
        assertEquals(Mode.NORMAL, guard().mode(::noQuery))
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    @Test fun onlyMatchingNativeFaultDuringInstallTriggersStickyFallback() {
        guard().begin(123, 1000)
        assertEquals(Mode.PREVIOUS_ART_CRASH, guard().mode { since ->
            assertEquals(1000L, since)
            listOf(crash)
        })
        assertEquals(Mode.PREVIOUS_ART_CRASH, guard().mode(::noQuery))
        assertEquals(Mode.NORMAL, guard(sdk = 35).mode(::noQuery))
        assertEquals(Mode.NORMAL, guard(fingerprint = "new build").mode(::noQuery))
        assertEquals(Mode.NORMAL, guard(pine = "0.4").mode(::noQuery))
        ToastHookGuard.reset(temp.root)
        assertEquals(Mode.NORMAL, guard().mode(::noQuery))
    }

    @Test fun wrongPidTimeExitReasonOrStackCannotDisableHooks() {
        guard().begin(123, 1000)
        val other = listOf(
            crash.copy(pid = 124), crash.copy(timestamp = 999), crash.copy(timestamp = 31_001),
            crash.copy(reason = ApplicationExitInfo.REASON_EXIT_SELF),
            crash.copy(reason = ApplicationExitInfo.REASON_LOW_MEMORY),
            crash.copy(reason = ApplicationExitInfo.REASON_USER_REQUESTED),
            crash.copy(reason = ApplicationExitInfo.REASON_SIGNALED),
            crash.copy(nativeTrace = null),
            crash.copy(nativeTrace = "art::Mutex::ExclusiveLock".toByteArray()),
            crash.copy(nativeTrace = "libunity.so".toByteArray())
        )
        assertEquals(Mode.NORMAL, guard().mode { other })
        assertEquals(Mode.NORMAL, guard().mode { emptyList() })
        assertEquals(Mode.NORMAL, guard(fingerprint = "other").mode(::noQuery))
    }

    @Test fun corruptStateIsReplacedOnNextSuccessfulInstall() {
        File(temp.root, "toast-hooks.state").writeText("36|build|0.3.0\ninstalling\nnot-a-pid\n1000")
        assertEquals(Mode.NORMAL, guard().mode(::noQuery))
        guard().begin(123, 1000)
        guard().finish()
        assertEquals(Mode.NORMAL, guard().mode(::noQuery))
    }
}
