package com.bepinex.android

import java.io.File
import java.util.Properties

/** Native stages are written before and after calls. Replay after a crash can recover missed FileObserver events. */
internal object NativeStartupLog {
    const val NAME = "launcher-timing.txt"
    private val stageLine = Regex(
        """(il2cpp|unityHooks|il2cppInit|coreclr|managedEntry|managedBind|managedInvoke) (\d+) (\d+) (started|ok|failed)"""
    )
    private val detailLine = Regex("""(coreclrAttempt|coreclrResult|il2cppInitResult|managedBindResult) (-?\d+)""")
    private val errorLine = Regex("""runtimeError ([a-zA-Z]+)""")

    fun header(session: Properties) = "session ${session.getProperty("sessionId")} ${session.getProperty("pid")}"

    fun replay(file: File, session: Properties): Boolean {
        if (!file.isFile || file.length() > 16 * 1024 || session.getProperty("sessionId").isNullOrBlank()) return false
        if ((session.getProperty("pid")?.toIntOrNull() ?: 0) <= 0) return false
        val launch = session.getProperty("launchElapsedNs")?.toLongOrNull() ?: return false
        if (launch < 0) return false
        file.bufferedReader().use { reader ->
            if (reader.readLine() != header(session)) return false
            reader.forEachLine { line ->
                if (line == "libraryCache hit" || line == "libraryCache miss") {
                    session.setProperty("il2cpp.cache", line.substringAfter(' '))
                }
                errorLine.matchEntire(line)?.let { session.setProperty("runtimeError", it.groupValues[1]) }
                detailLine.matchEntire(line)?.let {
                    val (key, value) = it.destructured
                    if (value.toIntOrNull() == null) return@forEachLine
                    if (key == "coreclrAttempt") session.remove("coreclrResult")
                    session.setProperty(key, value)
                }
                val (stage, start, duration, status) = stageLine.matchEntire(line)?.destructured
                    ?: return@forEachLine
                val startNs = start.toLongOrNull() ?: return@forEachLine
                val durationNs = duration.toLongOrNull() ?: return@forEachLine
                if (startNs < launch || durationNs > Long.MAX_VALUE - startNs ||
                    (status == "started" && durationNs != 0L)) return@forEachLine
                val offset = startNs - launch
                session.setProperty("$stage.offsetNs", offset.toString())
                session.setProperty("$stage.status", status)
                if (status == "started") session.remove("$stage.durationNs")
                else session.setProperty("$stage.durationNs", duration)
                session.setProperty("lastNativeStage", stage)
            }
        }
        return true
    }
}
