package com.bepinex.android.modpack

import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExitSaveTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun teardownAndQuitShareOneBoundedTask() {
        val scheduled = mutableListOf<() -> Unit>()
        val save = ExitSave({ scheduled.add(it) }) { true }
        save.start()
        assertEquals(ExitSave.Result.TIMEOUT, save.await(1))
        assertFalse(ExitSave.Result.TIMEOUT.finished)
        scheduled.single().invoke()
        assertEquals(ExitSave.Result.SAVED, save.await(1))
        save.start()
        assertEquals(1, scheduled.size)
    }

    @Test fun exceptionAndSupersededSaveAreNotReportedAsSuccessful() {
        val failed = ExitSave({ runCatching { it() } }) { throw IOException("disk full") }
        assertEquals(ExitSave.Result.FAILED, failed.await())
        assertTrue(ExitSave.Result.FAILED.finished)
        assertEquals(ExitSave.Result.STALE, ExitSave({ it() }) { false }.await())
    }

    @Test fun foregroundRetryWaitsForLeaseAndReleasesOperationsBetweenChecks() = runBlocking {
        val root = temporary.newFolder()
        val mutex = Mutex()
        val lease = RuntimeLease.acquire(root)
        var saves = 0
        assertFalse(RuntimeLease.whenIdle(root, mutex, 0) { saves++ })
        val job = async(start = CoroutineStart.UNDISPATCHED) {
            RuntimeLease.whenIdle(root, mutex, 2) { saves++ }
        }
        assertFalse(mutex.isLocked)
        assertEquals(0, saves)
        lease.close()
        assertTrue(job.await())
        assertEquals(1, saves)
        RuntimeLease.acquire(root).close()
    }
}
