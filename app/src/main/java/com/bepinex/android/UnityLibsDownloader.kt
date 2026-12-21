package com.bepinex.android

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.regex.Pattern

/**
 * Downloads Unity base libraries from unity.bepinex.dev using Android's HTTP stack.
 */
object UnityLibsDownloader {

    private const val TAG = "UnityLibsDownloader"
    // Same pattern as FusionCore LibUnityDownloader.java line 25
    // Extracts "2022.3.62" from "2022.3.62f3"
    private val UNITY_BASE_VERSION_PATTERN = Pattern.compile("^(\\d+\\.\\d+\\.\\d+)")

    /**
     * Ensure the unity base libraries ZIP is cached in [outputDir].
     * BepInEx skips its broken .NET download path when the file already exists.
     *
     * @return true if the ZIP is ready (cached or freshly downloaded)
     */
    internal fun ensureLibraries(
        outputDir: File, version: String, source: String, onProgress: (String) -> Unit = {}
    ): Boolean {
        if (source.isBlank()) {
            GameDiagnosticSession.metric("unityLibraries.cache", "disabled")
            return true
        }
        if (!outputDir.isDirectory && !outputDir.mkdirs()) return false
        val resolved = source.replace("{VERSION}", normalizeVersionForDownload(version))
        val url = runCatching { URL(resolved) }.getOrNull()?.takeIf { it.protocol in setOf("http", "https") }
        val name = (url?.path ?: resolved).substringAfterLast('/')
        if (!name.endsWith(".zip", true) || '\\' in name || name.any { it.isISOControl() }) return false
        val zip = File(outputDir, name)
        var attempts = 0
        val ready = UnityLibraryCache.ensure(zip, url?.let {
            { temp ->
                attempts++
                downloadZip(temp, it, onProgress)
            }
        })
        GameDiagnosticSession.metric("unityLibraries.attempts", attempts)
        GameDiagnosticSession.metric("unityLibraries.cache", when {
            !ready -> "unavailable"
            attempts == 0 -> "hit"
            else -> "download"
        })
        if (ready && attempts == 0) onProgress("Unity libraries cached")
        return ready
    }

    /**
     * Extracts the base version (Major.Minor.Build) from a full Unity version string.
     */
    private fun normalizeVersionForDownload(version: String): String {
        val matcher = UNITY_BASE_VERSION_PATTERN.matcher(version)
        if (matcher.find()) {
            return matcher.group(1) ?: version
        }
        return version
    }

    // Download

    private fun downloadZip(destFile: File, url: URL, onProgress: (String) -> Unit): Boolean {
        BepInExLog.i("$TAG: Downloading Unity base libraries")
        onProgress("Connecting to server...")

        var connection: HttpURLConnection? = null
        try {
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 300_000  // 5 min  -- ZIP can be 100+ MB
                instanceFollowRedirects = true
            }

            val status = connection.responseCode
            if (status !in 200..299) {
                BepInExLog.e("$TAG: HTTP $status  -- cannot download unity base libraries")
                onProgress("Download failed (HTTP $status)")
                return false
            }

            val totalBytes = connection.contentLengthLong
            val totalStr = formatSize(totalBytes)
            BepInExLog.i("$TAG: Downloading $totalStr...")
            onProgress("0 / $totalStr")

            connection.inputStream.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(8192)
                    var downloaded = 0L
                    var lastProgress = 0L
                    var bytes: Int
                    while (input.read(buffer).also { bytes = it } != -1) {
                        output.write(buffer, 0, bytes)
                        downloaded += bytes
                        val now = System.currentTimeMillis()
                        if (now - lastProgress > 500) {
                            val pct = if (totalBytes > 0) (downloaded * 100 / totalBytes).toInt() else 0
                            onProgress("$pct%  ${formatSize(downloaded)} / $totalStr")
                            lastProgress = now
                        }
                    }
                }
            }

            if (totalBytes >= 0 && destFile.length() != totalBytes) return false
            BepInExLog.i("$TAG: Download complete (${formatSize(destFile.length())})")
            return true

        } catch (e: Exception) {
            BepInExLog.e("$TAG: Download failed", e)
            destFile.delete()
            return false
        } finally {
            connection?.disconnect()
        }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes < 0 -> "? B"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> "%.1f MB".format(bytes.toDouble() / (1024 * 1024))
    }
}
