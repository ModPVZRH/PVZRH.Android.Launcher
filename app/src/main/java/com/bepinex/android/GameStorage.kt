package com.bepinex.android

import android.os.Environment
import kotlinx.coroutines.delay
import java.io.File
import java.io.IOException

/** A newly unlocked user's external volume can be mounted before its directories are writable. */
internal object GameStorage {
    suspend fun awaitReady(packageName: String): Boolean = awaitWritable {
        if (Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED)
            BepInExPaths.getGameRootDir(packageName)
        else null
    }

    suspend fun awaitWritable(retryMillis: Long = 250, directory: () -> File?): Boolean {
        repeat(9) { attempt ->
            if (attempt > 0) delay(retryMillis)
            try {
                val root = directory() ?: return@repeat
                if (!root.isDirectory && !root.mkdirs() && !root.isDirectory) return@repeat
                val probe = File.createTempFile(".launcher-write-", ".tmp", root)
                try {
                    probe.outputStream().use { it.write(0) }
                    return true
                } finally {
                    probe.delete()
                }
            } catch (_: IOException) {
                // Mount transitions can briefly return ENOENT or EACCES.
            } catch (_: SecurityException) {
                return false
            }
        }
        return false
    }
}
