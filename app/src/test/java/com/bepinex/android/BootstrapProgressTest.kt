package com.bepinex.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BootstrapProgressTest {
    @Test
    fun copyProgressAdvancesWithinItsStage() {
        val values = (0..700).map { BootstrapProgress.copyPercent(it, 700) }
        assertEquals(30, values.first())
        assertEquals(37, values[350])
        assertEquals(44, values.last())
        assertTrue(values.zipWithNext().all { (a, b) -> a <= b })
    }

    @Test
    fun invalidOrLargeFileCountsCantOverflowTheStage() {
        assertEquals(30, BootstrapProgress.copyPercent(0, 0))
        assertEquals(30, BootstrapProgress.copyPercent(-1, 10))
        assertEquals(44, BootstrapProgress.copyPercent(11, 10))
        assertEquals(44, BootstrapProgress.copyPercent(Int.MAX_VALUE, Int.MAX_VALUE))
    }

    @Test
    fun fileAndNetworkBurstsPreserveFirstAndLastUpdates() {
        var time = 0L
        val throttle = ProgressThrottle { time }
        assertTrue(throttle.shouldReport(false))
        repeat(1000) { assertFalse(throttle.shouldReport(false)) }
        time += 150
        assertTrue(throttle.shouldReport(false))
        assertTrue(throttle.shouldReport(true))
    }
}
