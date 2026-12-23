package com.bepinex.android

import android.content.Context
import android.os.SystemClock
import com.bepinex.android.fusion.UnityLibrary
import com.bepinex.android.update.UpdateChecker
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Only the metadata reader is loaded here. Unity itself must load in the game's namespace. */
internal object UnityInfo : UnityInspector {
    init { System.loadLibrary("unityinfo") }
    external override fun build(library: String): String?
    external override fun pairId(library: String, symbols: String, online: Boolean): String?
}

internal object LibUnityDownloader {
    // readTimeout alone never expires on a mirror that sends a few bytes periodically.
    private const val MIRROR_TIMEOUT_MS = 120_000L

    fun ensureLibUnity(
        context: Context,
        original: File,
        targetDir: File,
        onProgress: (String) -> Unit
    ): UnityLibrary {
        val gameBuild = checkNotNull(UnityInfo.build(original.absolutePath)) {
            "Cannot identify the installed game's ARM64 Unity build"
        }
        GameDiagnosticSession.metric("libunity.gameBuild", gameBuild)
        val manifest = FrameworkArchive.readManifest(context.assets.open("launcher-assets.tsv"))
        val store = UnityLibraryStore(
            root = targetDir,
            installed = File(context.applicationInfo.nativeLibraryDir, "libunity.so"),
            bundledLib = manifest.getValue("libunity.so").getValue("-"),
            bundledSym = manifest.getValue("libunity.sym.so").getValue("-"),
            inspector = UnityInfo,
            preferProxy = UpdateChecker.preferProxyMirrors(context),
            extractSymbols = { file ->
                onProgress(context.getString(R.string.bootstrap_extracting, file.name))
                context.assets.open(file.name).use { input ->
                    file.outputStream().use { input.copyTo(it, 64 * 1024) }
                }
            },
            download = { url, file, size ->
                onProgress(context.getString(R.string.bootstrap_downloading, file.name))
                downloadFile(context, url, file, size, onProgress)
            },
            warn = {
                BepInExLog.w("libunity: $it")
                GameDiagnosticSession.metric("libunity.warning", it)
            }
        )
        return store.select(gameBuild, UpdateChecker.resolveLibSources(context))
    }

    private fun downloadFile(
        context: Context, url: String, file: File, size: Long, onProgress: (String) -> Unit
    ) {
        val conn = URL(url).openConnection() as HttpURLConnection
        val start = SystemClock.elapsedRealtime()
        try {
            BepInExLog.i("Downloading ${file.name} from ${conn.url.host}")
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Accept-Encoding", "identity")
            check(conn.responseCode == 200 && conn.url.protocol == "https") { "HTTP ${conn.responseCode}" }
            check(conn.contentLengthLong == -1L || conn.contentLengthLong == size) { "Unexpected Content-Length" }
            conn.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    val updates = ProgressThrottle()
                    var total = 0L
                    while (true) {
                        check(SystemClock.elapsedRealtime() - start < MIRROR_TIMEOUT_MS) { "Mirror timed out" }
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= size) { "Download exceeds declared size" }
                        output.write(buffer, 0, count)
                        if (updates.shouldReport(total == size)) {
                            onProgress(BootstrapProgress.downloadDetail(context, total, size))
                        }
                    }
                    check(total == size) { "Incomplete download" }
                }
            }
        } finally {
            conn.disconnect()
        }
    }
}
