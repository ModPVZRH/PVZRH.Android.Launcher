package com.bepinex.android.modpack

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.OverlappingFileLockException

/** Held across gameplay. The OS releases the lock even on native abort or forced restart. */
internal class RuntimeLease private constructor(private val handle: RandomAccessFile) : Closeable {
    override fun close() = handle.close()

    companion object {
        fun acquire(root: File): RuntimeLease {
            DirectoryTransaction.directory(root)
            val handle = RandomAccessFile(File(root, ".game.lock"), "rw")
            try {
                val lock = try { handle.channel.tryLock() } catch (_: OverlappingFileLockException) { null }
                check(lock != null) { "Game is running. Exit before changing the active runtime." }
                return RuntimeLease(handle)
            } catch (failure: Throwable) {
                handle.close()
                throw failure
            }
        }
    }
}
