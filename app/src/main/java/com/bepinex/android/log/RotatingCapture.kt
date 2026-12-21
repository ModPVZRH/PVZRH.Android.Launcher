package com.bepinex.android.log

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.util.Date

/** Single-writer stream. Count encoded bytes, including the continuation header. */
internal class RotatingCapture(
    private val current: File,
    private val archive: File,
    private val label: String,
    private val limit: Long = 4L * 1024 * 1024
) : Closeable {
    private var output = FileOutputStream(current, true)
    private var size = current.length()

    fun append(line: String, sync: Boolean = false) {
        val bytes = (line + "\n").toByteArray()
        if (size + bytes.size > limit) {
            output.close()
            archive.delete()
            if (!current.renameTo(archive)) current.copyTo(archive, overwrite = true)
            output = FileOutputStream(current)
            val header = "=== continued $label logcat ${Date()} ===\n".toByteArray()
            output.write(header)
            size = header.size.toLong()
        }
        output.write(bytes)
        size += bytes.size
        if (sync) {
            output.flush()
            try { output.fd.sync() } catch (_: Exception) { }
        }
    }

    override fun close() = output.close()
}
