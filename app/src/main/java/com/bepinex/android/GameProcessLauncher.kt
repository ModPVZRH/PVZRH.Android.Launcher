package com.bepinex.android

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.SystemClock
import com.bepinex.android.modpack.ModpackManager
import com.bepinex.android.settings.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Unity, CoreCLR and native detours have process lifetime. Never reuse :game. */
object GameProcessLauncher {
    private val launching = AtomicBoolean(false)
    val isRestarting: Boolean get() = launching.get()

    internal fun hasStorageAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    suspend fun launch(
        activity: Activity,
        packageName: String,
        modpackName: String?,
        shortcut: Boolean = false,
        sessionId: String = UUID.randomUUID().toString()
    ): Boolean = withContext(Dispatchers.Main.immediate) {
        // MainActivity and shortcut launches share this gate in the launcher process.
        if (!launching.compareAndSet(false, true)) return@withContext false
        try {
            val start = SystemClock.elapsedRealtimeNanos()
            val stopNanos = withContext(Dispatchers.IO) {
                val context = activity.applicationContext
                require(packageName in GameDetector.SUPPORTED_PACKAGES) { "Unsupported game" }
                check(hasStorageAccess(context)) { context.getString(R.string.framework_setup_failed_permission) }
                val info = context.packageManager.getActivityInfo(
                    ComponentName(packageName, GameDetector.PVZ_LAUNCHER_ACTIVITY), 0)
                check(info.enabled && info.applicationInfo.enabled) { "Game is disabled" }
                check(GameStorage.awaitReady(packageName)) { context.getString(R.string.game_storage_unavailable) }
                ModpackManager().validateTarget(packageName, modpackName, resolveDisabled = false)
                DebugCrashCollector.awaitPreviousGameLogs()
                val beforeStop = SystemClock.elapsedRealtimeNanos()
                stopPreviousGame(context)
                SystemClock.elapsedRealtimeNanos() - beforeStop
            }
            if (activity.isFinishing || activity.isDestroyed) return@withContext false
            activity.startActivity(Intent(activity, BootstrapActivity::class.java).apply {
                // Discard Android's saved activities for the previous native runtime.
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra("launch.id", sessionId)
                putExtra("launch.source", if (shortcut) "shortcut" else "main")
                putExtra("launch.start", start)
                putExtra("launch.stop", stopNanos)
                putExtra("launch.unstripped", AppSettings.isUseUnstrippedLibUnity(activity))
                putExtra("launch.noTiered", AppSettings.isTieredCompilationDisabled(activity))
                putExtra("launch.logOverlay", AppSettings.isFloatingLogInGameEnabled(activity))
                putExtra("launch.modMenu", AppSettings.isFloatingModMenuEnabled(activity))
                putExtra("launch.previous", AppSettings.getActiveModpack(activity, packageName))
                putExtra(BootstrapActivity.EXTRA_TARGET_PACKAGE, packageName)
                modpackName?.let { putExtra(BootstrapActivity.EXTRA_ACTIVE_MODPACK, it) }
            })
            true
        } finally {
            launching.set(false)
        }
    }

    private suspend fun stopPreviousGame(context: Context) {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val gameProcessName = "${context.packageName}:game"
        fun gameProcesses() = checkNotNull(manager.runningAppProcesses) {
            "Cannot inspect the previous game process"
        }.filter { it.uid == Process.myUid() && it.processName == gameProcessName }

        // Kill only our own named child, never the launcher or the installed game.
        gameProcesses().forEach { Process.killProcess(it.pid) }
        repeat(100) {
            if (gameProcesses().isEmpty()) return
            delay(50)
        }
        error("Previous game process did not exit; refusing to reuse its runtime")
    }
}
