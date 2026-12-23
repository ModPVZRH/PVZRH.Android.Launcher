package com.bepinex.android.modpack

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Activity teardown and Unity's quit callback may arrive in either order. */
internal class ExitSave(
    private val schedule: (() -> Unit) -> Unit,
    private val save: () -> Boolean
) {
    enum class Result(val finished: Boolean) {
        SAVED(true), STALE(true), FAILED(true), TIMEOUT(false), INTERRUPTED(false)
    }

    private var result = Result.FAILED
    private val task by lazy {
        val done = CountDownLatch(1)
        schedule {
            try {
                result = if (save()) Result.SAVED else Result.STALE
            } finally {
                done.countDown()
            }
        }
        done
    }

    fun start() { task }

    fun await(timeoutMs: Long = 2500L): Result = try {
        if (task.await(timeoutMs, TimeUnit.MILLISECONDS)) result else Result.TIMEOUT
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        Result.INTERRUPTED
    }
}
