package com.bepinex.android

import com.bepinex.android.fusion.Il2CppRedirect
import java.util.Properties

/** Classifies fatal evidence; ordinary plugin errors never establish a crash cause. */
object CrashDiagnosis {
    private const val SIGKILL = 9

    enum class Kind { UNKNOWN, JAVA, MANAGED, NATIVE, SIGNAL, LOW_MEMORY, ANR, RESOURCE, INITIALIZATION, IL2CPP }

    data class Result(
        val kind: Kind,
        val exception: String? = null,
        val signal: String? = null,
        val abortMessage: String? = null,
        val frame: String? = null
    ) {
        fun evidence(): String = buildString {
            exception?.let { appendLine("Exception: $it") }
            signal?.let { appendLine("Signal: $it") }
            abortMessage?.let { appendLine("Abort message: $it") }
            frame?.let { appendLine("Crash frame (not proof of the responsible mod): $it") }
        }.trimEnd()
    }

    private val epochLine = Regex("^\\s*(\\d{9,}\\.\\d+)\\s+(\\d+)\\s+\\d+\\s+[VDIWEF]\\s+([^:]+): ?(.*)$")
    private val exceptionLine = Regex("^(?:Caused by: |---> |Unhandled exception[.:]?\\s*)?([\\w.$`]+(?:Exception|Error)(?::.*)?)$")
    private val nativeSignal = Regex("(?:Fatal )?signal\\s+\\d+\\s+\\(SIG\\w+\\)[^\\n]*", RegexOption.IGNORE_CASE)
    private val nativeFrame = Regex("#\\d+\\s+pc\\s+[0-9a-fA-F]+\\s+.*")

    // Some Android builds report Unity's deliberate self-kill as SIGNALED/9.
    // Older releases logged an allow decision. Current builds rely on the lifecycle marker or Process stack.
    private val allowedKill = Regex("""UnityPlayer\.kill\(\) allowed after \d+ms -- letting process exit""")
    private val unitySelfKill = Regex(
        """^Quit itself,\s+Pid:\s*(\d+)\s+StackTrace:\s*com\.unity3d\.player\.UnityPlayer\.kill(?=[:(\s])"""
    )

    internal fun hasUnityExitLog(logcat: String, pid: Int, window: LongRange): Boolean =
        logcat.lineSequence().any { line ->
            if ("UnityPlayer.kill" !in line) return@any false
            val (time, sourcePid, tag, text) = epochLine.matchEntire(line)?.destructured ?: return@any false
            val timestamp = time.toDoubleOrNull()?.times(1000)?.toLong() ?: return@any false
            if (sourcePid.toIntOrNull() != pid || timestamp !in window) return@any false
            when (tag.trim()) {
                "BepInEx" -> allowedKill.matches(text.trim())
                "Process" -> unitySelfKill.find(text.trim())?.groupValues?.get(1)?.toIntOrNull() == pid
                else -> false
            }
        }

    fun analyze(
        javaCrash: String,
        logcat: String,
        exitReason: String? = null,
        status: Int = 0,
        unityRequestedExit: Boolean = false,
        session: Properties? = null
    ): Result {
        val lines = logcat.lineSequence().map { epochLine.matchEntire(it)?.groupValues?.get(4) ?: it }.toList()
        val fatalJava = lines.indexOfLast { it.contains("FATAL EXCEPTION:") }
        val managed = lines.indexOfLast { it.trimStart().startsWith("Unhandled exception", ignoreCase = true) }
        val exceptionLines = when {
            javaCrash.isNotBlank() -> javaCrash.lines()
            fatalJava >= 0 -> lines.drop(fatalJava + 1)
            managed >= 0 -> lines.drop(managed)
            else -> emptyList()
        }
        val exceptions = exceptionLines.map { it.trim() }
            .mapNotNull { exceptionLine.matchEntire(it)?.groupValues?.get(1) }
        val cause = exceptionLines.lastOrNull { it.trimStart().startsWith("Caused by: ") }
            ?.trim()?.removePrefix("Caused by: ") ?: exceptions.firstOrNull()
        val signal = lines.asReversed().firstNotNullOfOrNull { nativeSignal.find(it)?.value }
        val loggedKind = when {
            javaCrash.isNotBlank() || fatalJava >= 0 -> Kind.JAVA
            managed >= 0 -> Kind.MANAGED
            signal != null -> Kind.NATIVE
            else -> Kind.UNKNOWN
        }
        // Dismissing Unity's load error can look like a normal Unity quit or a bare SIGKILL.
        // Only an explicit rejection in this launch, before a successful init, identifies it.
        val killed = exitReason == "SIGNALED" && status == SIGKILL
        if (loggedKind == Kind.UNKNOWN && session != null && blockedIl2cpp(session) &&
            (killed || exitReason == null || exitReason == "EXIT_SELF" || exitReason == "UNKNOWN")) {
            return Result(Kind.IL2CPP, signal = if (killed) signalName(status) else null)
        }
        val kind = when (exitReason) {
            "LOW_MEMORY" -> Kind.LOW_MEMORY
            "ANR" -> Kind.ANR
            "EXCESSIVE_RESOURCE_USAGE" -> Kind.RESOURCE
            "INITIALIZATION_FAILURE" -> Kind.INITIALIZATION
            "CRASH_NATIVE" -> Kind.NATIVE
            "CRASH" -> Kind.JAVA
            "SIGNALED" -> when {
                signal != null -> Kind.NATIVE
                status == SIGKILL && unityRequestedExit -> loggedKind
                else -> Kind.SIGNAL
            }
            else -> loggedKind
        }
        return Result(
            kind = kind,
            exception = if (kind in setOf(Kind.JAVA, Kind.MANAGED, Kind.NATIVE)) cause else null,
            signal = if (kind in setOf(Kind.NATIVE, Kind.SIGNAL)) signal ?: signalName(status) else null,
            abortMessage = if (kind == Kind.NATIVE) lines.lastOrNull { it.contains("Abort message:") }
                ?.substringAfter("Abort message:")?.trim() else null,
            frame = when (kind) {
                Kind.NATIVE -> lines.firstNotNullOfOrNull { nativeFrame.find(it)?.value }
                Kind.JAVA, Kind.MANAGED -> exceptionLines.drop(
                    exceptionLines.indexOfLast { it.trimStart().startsWith("Caused by: ") }.coerceAtLeast(0)
                ).firstOrNull { it.trimStart().startsWith("at ") }?.trim()
                else -> null
            }
        )
    }

    private fun blockedIl2cpp(session: Properties): Boolean {
        if (session.getProperty("il2cppInit.status") == "ok" || session.getProperty("chainloaderCompleted") == "true") {
            return false
        }
        val redirect = session.getProperty("il2cpp.redirect") ?: return false
        return Il2CppRedirect.entries.any { it != Il2CppRedirect.READY && it.name == redirect }
    }

    fun signalName(status: Int): String? = when (status) {
        4 -> "SIGILL (4)"
        6 -> "SIGABRT (6)"
        7 -> "SIGBUS (7)"
        8 -> "SIGFPE (8)"
        SIGKILL -> "SIGKILL (9)"
        11 -> "SIGSEGV (11)"
        15 -> "SIGTERM (15)"
        31 -> "SIGSYS (31)"
        0 -> null
        else -> "signal $status"
    }

    /** Include debuggerd output only when its block identifies this exact process and PID. */
    fun selectSessionLogcat(text: String, pid: Int, processName: String, sinceMillis: Long): String {
        if (pid <= 0) return ""
        // Preserve the original order of interleaved debuggerd blocks without retaining unrelated logs.
        class Block(var matches: Boolean = false)
        val reporters = mutableMapOf<Int, Block>()
        val own = Block(true)
        val target = Regex("\\bpid: $pid,")
        val candidates = mutableListOf<Pair<String, Block>>()
        for (raw in text.lineSequence()) {
            val match = epochLine.matchEntire(raw) ?: continue
            val timestamp = match.groupValues[1].toDoubleOrNull()?.times(1000)?.toLong() ?: continue
            if (timestamp < sinceMillis) continue
            val source = match.groupValues[2].toIntOrNull() ?: continue
            if (source == pid) {
                candidates.add(raw to own)
            } else if (match.groupValues[3].trim() == "DEBUG") {
                val message = match.groupValues[4]
                if (message.startsWith("*** ***")) reporters.remove(source)
                val block = reporters.getOrPut(source) { Block() }
                if (message.contains(">>> $processName <<<") && target.containsMatchIn(message)) block.matches = true
                candidates.add(raw to block)
            }
        }
        return candidates.asSequence().filter { it.second.matches }.map { it.first }.distinct().joinToString("\n")
    }
}
