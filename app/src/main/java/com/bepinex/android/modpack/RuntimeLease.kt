package com.bepinex.android.modpack

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.OverlappingFileLockException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Held across gameplay. The OS releases the lock even on native abort or forced restart. */
internal class RuntimeLease private constructor(private val handle: RandomAccessFile) : Closeable {
    override fun close() = handle.close()

    companion object {
        fun acquire(root: File): RuntimeLease = checkNotNull(tryAcquire(root)) {
            "Game is running. Exit before changing the active runtime."
        }

        private fun tryAcquire(root: File): RuntimeLease? {
            DirectoryTransaction.directory(root)
            val handle = RandomAccessFile(File(root, ".game.lock"), "rw")
            try {
                val lock = try { handle.channel.tryLock() } catch (_: OverlappingFileLockException) { null }
                if (lock == null) {
                    handle.close()
                    return null
                }
                return RuntimeLease(handle)
            } catch (failure: Throwable) {
                handle.close()
                throw failure
            }
        }

        /** Never hold the launcher operations mutex while waiting for the game to release its lease. */
        suspend fun whenIdle(root: File, operations: Mutex, retries: Int, save: () -> Unit): Boolean {
            repeat(retries + 1) { attempt ->
                if (attempt > 0) delay(200L)
                operations.withLock {
                    val lease = tryAcquire(root) ?: return@withLock
                    lease.use { save() }
                    return true
                }
            }
            return false
        }
    }
}
