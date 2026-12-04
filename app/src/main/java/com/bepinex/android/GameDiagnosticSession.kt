package com.bepinex.android

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.util.Properties

object GameDiagnosticSession {
    private const val UNITY_EXIT_AT = "unityExitAt"
    private const val UNITY_EXIT_WINDOW_MS = 5_000L

    fun start(context: Context, packageName: String, modpack: String?) {
        runCatching {
            val memory = ActivityManager.MemoryInfo()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
            val game = context.packageManager.getPackageInfo(packageName, 0)
            val data = Properties().apply {
                setProperty("startedAt", System.currentTimeMillis().toString())
                setProperty("pid", Process.myPid().toString())
                setProperty("process", "${context.packageName}:game")
                setProperty("game", packageName)
                setProperty("modpack", modpack ?: "vanilla")
                setProperty("gameVersion", "${game.versionName} (${game.longVersionCode})")
                setProperty("gameUpdatedAt", game.lastUpdateTime.toString())
                setProperty("launcherVersion", context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty())
                setProperty("device", "${Build.MANUFACTURER} ${Build.MODEL}")
                setProperty("android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                setProperty("abi", Build.SUPPORTED_ABIS.joinToString())
                setProperty("memoryAvailableAtStartBytes", memory.availMem.toString())
                setProperty("memoryTotalBytes", memory.totalMem.toString())
            }
            val file = BepInExPaths.getGameSessionFile(packageName)
            file.parentFile?.mkdirs()
            write(file, data)
        }.onFailure { BepInExLog.w("Could not record game session: ${it.message}") }
    }

    fun recordUnityExit(packageName: String) {
        runCatching {
            val session = read(packageName)
            if (session.getProperty("pid")?.toIntOrNull() != Process.myPid()) return@runCatching
            session.setProperty(UNITY_EXIT_AT, System.currentTimeMillis().toString())
            write(BepInExPaths.getGameSessionFile(packageName), session)
        }.onFailure { BepInExLog.w("Could not record Unity exit: ${it.message}") }
    }

    fun matchesUnityExit(session: Properties, pid: Int, exitedAt: Long): Boolean {
        val startedAt = session.getProperty("startedAt")?.toLongOrNull() ?: return false
        val unityExitAt = session.getProperty(UNITY_EXIT_AT)?.toLongOrNull() ?: return false
        return pid > 0 && session.getProperty("pid")?.toIntOrNull() == pid &&
            unityExitAt >= startedAt && exitedAt - unityExitAt in 0L..UNITY_EXIT_WINDOW_MS
    }

    fun read(packageName: String): Properties = Properties().apply {
        runCatching {
            BepInExPaths.getGameSessionFile(packageName).reader(Charsets.UTF_8).use { load(it) }
        }
    }

    private fun write(file: File, session: Properties) {
        val staged = File.createTempFile(".launcher-session-", ".tmp", file.parentFile)
        try {
            staged.writer(Charsets.UTF_8).use { session.store(it, "Game diagnostic session") }
            check(staged.renameTo(file)) { "Could not replace ${file.name}" }
        } finally {
            staged.delete()
        }
    }
}
