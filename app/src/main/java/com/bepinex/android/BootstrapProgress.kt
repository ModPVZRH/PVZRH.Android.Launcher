package com.bepinex.android

import android.content.Context
import android.os.SystemClock
import android.text.format.Formatter
import androidx.annotation.StringRes

internal data class BootstrapProgress(@param:StringRes val step: Int, val percent: Int, val detail: String = "") {
    companion object {
        // Copying starts at 30. Reserve 45 for version detection after the copy has been verified.
        fun copyPercent(copied: Int, total: Int): Int =
            if (total <= 0) 30 else 30 + (14L * copied.coerceIn(0, total) / total).toInt()

        fun downloadDetail(context: Context, bytes: Long, total: Long): String {
            val downloaded = Formatter.formatShortFileSize(context, bytes)
            return if (total > 0) {
                context.getString(R.string.bootstrap_bytes, downloaded, Formatter.formatShortFileSize(context, total))
            } else {
                context.getString(R.string.bootstrap_downloaded, downloaded)
            }
        }
    }
}

/** Limit formatting, logging and main-thread callbacks from the file and network loops. */
internal class ProgressThrottle(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private var nextUpdate = 0L

    fun shouldReport(complete: Boolean): Boolean {
        val time = now()
        if (!complete && time < nextUpdate) return false
        nextUpdate = time + 150
        return true
    }
}
