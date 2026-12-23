package com.bepinex.android

import android.os.Environment
import java.io.File

/**
 * Resolves BepInEx file paths for each game package.
 */
object BepInExPaths {

    /** Root directory on external storage */
    private const val ROOT_DIR = "PVZRH_Launcher"

    fun getGameRootDir(packageName: String): File =
        File(Environment.getExternalStorageDirectory(), "$ROOT_DIR/$packageName")

    fun getBepInExDir(packageName: String): File =
        File(getGameRootDir(packageName), "BepInEx")

    fun getPluginsDir(packageName: String): File =
        File(getBepInExDir(packageName), "plugins")

    fun getCoreDir(packageName: String): File =
        File(getBepInExDir(packageName), "core")

    fun getConfigDir(packageName: String): File =
        File(getBepInExDir(packageName), "config")

    fun getInteropDir(packageName: String): File =
        File(getBepInExDir(packageName), "interop")

    fun getLogFile(packageName: String): File =
        File(getBepInExDir(packageName), "LogOutput.log")

    /** TCP UI bridge discovery file written by the in-game server for C# plugins. */
    fun getBridgeDiscoveryFile(packageName: String): File =
        File(getBepInExDir(packageName), "launcher-bridge.json")

    /** Sidecar written by the :game process so MainActivity can read logcat after a crash. */
    fun getLogcatCaptureFile(packageName: String): File =
        File(getBepInExDir(packageName), "logcat-capture.txt")

    /** Older chunks and the previous run are retained so a new launch cannot erase evidence. */
    fun getLogcatCaptureArchiveFile(packageName: String): File =
        File(getBepInExDir(packageName), "logcat-capture.1.txt")

    fun getPreviousLogcatCaptureFile(packageName: String): File =
        File(getBepInExDir(packageName), "logcat-capture-previous.txt")

    /** Full Java/Kotlin exception written synchronously by the :game process. */
    fun getJavaCrashFile(packageName: String): File =
        File(getBepInExDir(packageName), "java-crash.txt")

    fun getGameSessionFile(packageName: String): File =
        File(getBepInExDir(packageName), "launcher-session.txt")

    fun getCrashReportFile(packageName: String): File =
        File(getBepInExDir(packageName), "crash-report.txt")

    fun getPreviousJavaCrashFile(packageName: String): File =
        File(getBepInExDir(packageName), "java-crash-previous.txt")

    internal fun diagnosticFiles(packageName: String): List<File> = listOf(
        getCrashReportFile(packageName), getGameSessionFile(packageName),
        getLogcatCaptureFile(packageName), getLogcatCaptureArchiveFile(packageName),
        getPreviousLogcatCaptureFile(packageName), getJavaCrashFile(packageName),
        getPreviousJavaCrashFile(packageName)
    )

    fun getLogsDir(packageName: String): File =
        File(getBepInExDir(packageName), "logs")

    fun getUnityLibsDir(packageName: String): File =
        File(getBepInExDir(packageName), "unity-libs")

    fun getVanillaStateDir(packageName: String): File =
        File(getGameRootDir(packageName), "vanilla")

    fun getModpackDir(packageName: String, modpackName: String): File =
        File(getGameRootDir(packageName), "modpacks/$modpackName")

    fun getModpackConfigDir(packageName: String, modpackName: String): File =
        File(getModpackDir(packageName, modpackName), "config")

    fun getModpackLogsDir(packageName: String, modpackName: String): File =
        File(getModpackDir(packageName, modpackName), "logs")

    fun getModpackLogFile(packageName: String, modpackName: String?): File =
        if (modpackName.isNullOrEmpty()) {
            File(getVanillaStateDir(packageName), "logs/LogOutput.log")
        } else {
            File(getModpackLogsDir(packageName, modpackName), "LogOutput.log")
        }

    /** Internal app-private data directory for a game */
    fun getAppDataDir(filesDir: File, packageName: String): File =
        File(filesDir, packageName)

    fun getDotnetDir(filesDir: File, packageName: String): File =
        File(getAppDataDir(filesDir, packageName), "dotnet")

    fun getCopiedDataDir(filesDir: File, packageName: String): File =
        File(getAppDataDir(filesDir, packageName), "Data_copy")

    /** Check if BepInEx has been extracted for a game */
    fun isBepInExExtracted(packageName: String): Boolean =
        File(getCoreDir(packageName), "BepInEx.Core.dll").exists()

    /**
     * Check if the managed .NET runtime has been extracted for a game.
     * Native CoreCLR (`libcoreclr.so` and siblings) ships in jniLibs and is
     * loaded next to libmain.so, so it is not part of this directory.
     */
    fun isDotnetExtracted(filesDir: File, packageName: String): Boolean =
        File(getDotnetDir(filesDir, packageName), ".launcher-dotnet-ready").isFile &&
            File(getDotnetDir(filesDir, packageName), "System.Private.CoreLib.dll").isFile
}
