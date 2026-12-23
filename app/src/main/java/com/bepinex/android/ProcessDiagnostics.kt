package com.bepinex.android

import android.content.Context
import android.os.Environment
import android.os.Process
import android.os.UserManager
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.util.Date
import java.util.Properties

internal object ProcessDiagnostics {
    fun snapshot(context: Context): Properties = Properties().apply {
        setProperty("process64Bit", Process.is64Bit().toString())
        setProperty("uid", Process.myUid().toString())
        setProperty("storageRoot", Environment.getExternalStorageDirectory().absolutePath)
        setProperty("systemUser", runCatching {
            context.getSystemService(UserManager::class.java)?.isSystemUser?.toString()
        }.getOrNull() ?: "unknown")
        val runtime = Runtime.getRuntime()
        setProperty("javaHeapLimitBytes", runtime.maxMemory().toString())
        setProperty("javaHeapUsedBytes", (runtime.totalMemory() - runtime.freeMemory()).toString())
    }

    /** Stream the exception to the app's own file even when logcat is unavailable. */
    fun installCrashHandler(file: File) {
        val pid = Process.myPid()
        val is64Bit = Process.is64Bit()
        val runtime = Runtime.getRuntime()
        val delegate = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                FileOutputStream(file, true).use { output ->
                    val writer = PrintWriter(output.bufferedWriter())
                    writer.println("time=${Date()}")
                    writer.println("process=$pid")
                    writer.println("thread=${thread.name} (${thread.id})")
                    writer.println("process64Bit=$is64Bit")
                    writer.println("javaHeapLimitBytes=${runtime.maxMemory()}")
                    writer.println("javaHeapUsedBytes=${runtime.totalMemory() - runtime.freeMemory()}")
                    error.printStackTrace(writer)
                    writer.flush()
                    output.fd.sync()
                }
            } catch (_: Throwable) {
                // Fatal reporting is best effort, especially after an OutOfMemoryError.
            } finally {
                delegate?.uncaughtException(thread, error)
            }
        }
    }
}
