package com.bepinex.android

import java.util.Properties
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameDiagnosticSessionTest {
    private val session = Properties().apply {
        setProperty("pid", "761")
        setProperty("process", "com.pvzrh.android.launcher:game")
    }
    private val dropped = "1798021248.005   761   780 E LOGLIMIT: process com.pvzrh.android.launcher:game " +
        "drop 66 lines, from time:1798021243 to time:1798021248, threshold:13050"

    @Test fun recognizesLogLimitAndExistingQuotaWarnings() {
        assertTrue(GameDiagnosticSession.droppedLogs(dropped, session))
        assertTrue(GameDiagnosticSession.droppedLogs("LOGS OVER PROC QUOTA", session))
    }

    @Test fun ignoresOtherProcessesAndMessagesThatDoNotReportDroppedLines() {
        for (line in listOf(
            dropped.replace("761", "762"), dropped.replace(":game", ":other"),
            dropped.replace("66 lines", "0 lines"), dropped.replace("66 lines", "66 bytes"),
            dropped.replace("LOGLIMIT:", "Unity: LOGLIMIT:")
        )) assertFalse(line, GameDiagnosticSession.droppedLogs(line, session))
    }
}
