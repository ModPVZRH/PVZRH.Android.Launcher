package com.bepinex.android

import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipOutputStream

internal object LogExporter {
    fun export(
        context: Context, games: List<String>, records: List<ProcessExitDiagnostics.ExitRecord>, systemLog: String
    ): File {
        val directory = BepInExLog.logDirectory(context)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val output = File.createTempFile("pvzrh_logs_${stamp}_", ".zip", context.cacheDir)
        try {
            ZipOutputStream(output.outputStream().buffered()).use { zip ->
                val archive = DiagnosticArchive(zip)
                archive.entry("application_exit_info.txt") {
                    if (records.isEmpty()) zip.write("No process exit information available.".toByteArray())
                    records.forEach { record ->
                        zip.write(record.format().toByteArray())
                        zip.write("\n\n====================\n\n".toByteArray())
                    }
                }
                records.distinctBy { it.timestamp to it.pid }.forEach { record ->
                    record.nativeTrace?.let { bytes ->
                        archive.entry("native-${record.timestamp}-${record.pid}.pb") { zip.write(bytes) }
                    }
                }
                val crashLog = DiagnosticLogs.command("logcat", "-b", "crash", "-d", "-v", "threadtime", "-t", "2000")
                val opaque = "(HKS)" in systemLog || "(HKS)" in crashLog
                archive.entry("device.txt") {
                    ProcessDiagnostics.snapshot(context).apply {
                        setProperty("launcherPid", Process.myPid().toString())
                        setProperty("android", Build.VERSION.SDK_INT.toString())
                        setProperty("device", "${Build.MANUFACTURER} ${Build.MODEL}")
                        setProperty("logcat.opaque", opaque.toString())
                    }.store(zip, "Launcher process at export")
                }
                archive.text("game_logcat.txt", systemLog.ifBlank { "No accessible game logcat." })
                archive.text("crash_logcat.txt", crashLog.ifBlank { "No accessible crash logcat." })
                archive.tombstones(File("/data/tombstones"))
                for (name in listOf("bepinex_launcher.log", "logcat.txt", "logcat.1.txt",
                    "launcher_java_crash.txt", "launcher_java_crash_previous.txt")) {
                    val file = File(directory, name)
                    if (name == "logcat.txt" && !file.isFile) {
                        archive.text(name, DiagnosticLogs.command("logcat", "-d", "-v", "threadtime",
                            "-t", "2000", "--pid=${Process.myPid()}"))
                    } else archive.file(name, file)
                }
                archive.gameLogs(games.map(BepInExPaths::getGameRootDir), games.map(BepInExPaths::getLogFile))
                for (pkg in games) {
                    val prefix = "game-sidecar/$pkg"
                    // Export the last native event even if the process died before the observer ran.
                    val timing = File(BepInExPaths.getAppDataDir(context.filesDir, pkg), NativeStartupLog.NAME)
                    val session = GameDiagnosticSession.read(pkg)
                    val matched = runCatching { NativeStartupLog.replay(timing, session) }.getOrDefault(false)
                    val recovered = ManagedStartupLog.recover(BepInExPaths.getLogFile(pkg), session)
                    for (source in BepInExPaths.diagnosticFiles(pkg)) {
                        val path = "$prefix/${source.name}"
                        if ((matched || recovered) && source == BepInExPaths.getGameSessionFile(pkg)) {
                            archive.entry(path) { session.store(zip.writer(Charsets.UTF_8), "Game diagnostic session") }
                        } else archive.file(path, source)
                    }
                    if (matched) archive.file("$prefix/${timing.name}", timing, 16 * 1024)
                }
                archive.finish()
            }
            return output
        } catch (e: Exception) {
            output.delete()
            throw e
        }
    }
}
