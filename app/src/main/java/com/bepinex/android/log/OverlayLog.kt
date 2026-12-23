package com.bepinex.android.log

import com.bepinex.android.BoundedLogBuffer
import com.bepinex.android.BoundedTextFile
import com.bepinex.android.LogMemoryLimits
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

/** Both overlays read a bounded window off the UI thread, even for one very long log line. */
internal fun overlayLog(file: File, maxLines: Int): Flow<List<String>> = flow {
    val follower = BoundedTextFile.Follower()
    var previous: BoundedTextFile.Snapshot? = null
    while (currentCoroutineContext().isActive) {
        val snapshot = try {
            follower.read(file)
        } catch (_: Exception) {
            // The writer may have rotated the log between stat and read.
            null
        }
        if (snapshot != null && snapshot != previous) {
            val lines = BoundedLogBuffer<String>(maxEntries = maxLines) { it.length }
            for (line in snapshot.text.lineSequence()) {
                if (line.isNotBlank()) lines.add(LogMemoryLimits.preview(line))
            }
            emit(lines.snapshot())
            previous = snapshot
        }
        delay(500)
    }
}.flowOn(Dispatchers.IO).conflate()
