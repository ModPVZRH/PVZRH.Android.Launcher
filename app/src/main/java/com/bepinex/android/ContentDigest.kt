package com.bepinex.android

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

internal fun ByteArray.hex(): String = buildString(size * 2) {
    val digits = "0123456789abcdef"
    for (byte in this@hex) {
        append(digits[(byte.toInt() ushr 4) and 15])
        append(digits[byte.toInt() and 15])
    }
}

internal fun InputStream.sha256(buffer: ByteArray = ByteArray(64 * 1024)): String {
    val digest = MessageDigest.getInstance("SHA-256")
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        digest.update(buffer, 0, count)
    }
    return digest.digest().hex()
}

internal fun File.sha256(buffer: ByteArray = ByteArray(64 * 1024)): String =
    inputStream().use { it.sha256(buffer) }
