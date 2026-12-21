package com.bepinex.android

import android.content.Context
import java.io.File
import com.bepinex.android.modpack.ModpackRuntimeStore

/**
 * Extracts BepInEx and .NET runtime from APK assets to per-game directories.
 */
class FileExtractor(private val context: Context) {

    private val manifest by lazy { FrameworkArchive.readManifest(context.assets.open("launcher-assets.tsv")) }
    private val framework by lazy {
        FrameworkArchive(manifest.getValue(FRAMEWORK), "core", CORE_ASSET_MARKER, core = true)
    }
    private val dotnet by lazy {
        FrameworkArchive(manifest.getValue(DOTNET), "dotnet", ".launcher-dotnet-ready")
    }

    fun extractBepInExIfNeeded(packageName: String, onProgress: (String) -> Unit = {}) {
        val root = BepInExPaths.getGameRootDir(packageName)
        val hit = ModpackRuntimeStore(root).locked {
            framework.ensure(BepInExPaths.getBepInExDir(packageName)) {
                onProgress("Extracting BepInEx for $packageName...")
                GameDiagnosticSession.increment("frameworkArchiveReads")
                context.assets.open(FRAMEWORK)
            }
        }
        GameDiagnosticSession.metric("framework.cache", hit)
    }

    fun extractDotnetIfNeeded(packageName: String, onProgress: (String) -> Unit = {}) {
        val hit = dotnet.ensure(BepInExPaths.getAppDataDir(context.filesDir, packageName)) {
            onProgress("Extracting .NET runtime for $packageName...")
            GameDiagnosticSession.increment("frameworkArchiveReads")
            context.assets.open(DOTNET)
        }
        GameDiagnosticSession.metric("dotnet.cache", hit)
    }

    fun isFrameworkReady(packageName: String): Boolean =
        framework.ready(BepInExPaths.getBepInExDir(packageName)) &&
            dotnet.ready(BepInExPaths.getAppDataDir(context.filesDir, packageName))

    /**
     * Copies dependency files from a modpack `core/` into the active BepInEx core.
     * Files shipped by this APK, including BepInEx itself, are left unchanged.
     * Extras from the previously applied modpack are removed.
     */
    fun mergeModpackCoreExtras(packageName: String, modpackCoreDir: File?) {
        val runtimeCore = File(BepInExPaths.getBepInExDir(packageName), "core")
        if (!framework.ready(runtimeCore.parentFile!!)) extractBepInExIfNeeded(packageName)

        val protected = (framework.protectedPaths + CORE_ASSET_MARKER).map { it.lowercase() }.toSet()
        val extras = linkedMapOf<String, File>()
        if (modpackCoreDir != null && modpackCoreDir.isDirectory) {
            val root = modpackCoreDir.canonicalFile
            modpackCoreDir.walkTopDown().filter { it.isFile }.forEach { file ->
                val relative = coreRelativePath(file.canonicalFile.relativeTo(root).path)
                if (relative.isEmpty() || relative.lowercase() in protected) return@forEach
                extras[relative] = file
            }
        }

        val runtimeRoot = runtimeCore.canonicalFile
        runtimeCore.walkBottomUp().filter { it.isFile }.forEach { file ->
            val relative = coreRelativePath(file.relativeTo(runtimeCore).path)
            if (relative.lowercase() in protected || relative in extras) return@forEach
            if (file.delete()) {
                BepInExLog.i("Removed stale core extra: $relative")
            }
        }
        runtimeCore.walkBottomUp()
            .filter { it.isDirectory && it.canonicalFile != runtimeRoot && it.list().isNullOrEmpty() }
            .forEach { it.delete() }

        var applied = 0
        extras.forEach { (relative, source) ->
            val dest = File(runtimeCore, relative)
            dest.parentFile?.mkdirs()
            if (!dest.canonicalFile.toPath().startsWith(runtimeRoot.toPath())) {
                BepInExLog.w("Skipped core extra outside core: $relative")
                return@forEach
            }
            if (dest.isFile && source.length() == dest.length() && source.sha256() == dest.sha256()) return@forEach
            source.copyTo(dest, overwrite = true)
            applied++
            BepInExLog.i("Applied modpack core extra: $relative")
        }
        if (applied > 0) {
            BepInExLog.i("Applied $applied modpack core extra(s)")
        }
    }

    private fun coreRelativePath(path: String): String =
        path.replace('\\', '/').trim('/').trim()

    /** Only the runtime transaction installs plugins in the live directory. */
    fun stageLauncherUiPlugin(packageName: String) {
        val staged = stagedLauncherUiPlugin(packageName)
        staged.parentFile?.mkdirs()
        val expected = manifest.getValue(ASSET_LAUNCHER_UI).getValue("-")
        if (staged.isFile && staged.length() == expected.size && staged.sha256() == expected.sha256) return
        val temp = File.createTempFile(".ui-", ".tmp", staged.parentFile)
        try {
            context.assets.open(ASSET_LAUNCHER_UI).use { input -> temp.outputStream().use { input.copyTo(it) } }
            check(temp.sha256() == expected.sha256) { "Invalid $ASSET_LAUNCHER_UI" }
            check(temp.renameTo(staged)) { "Cannot stage $ASSET_LAUNCHER_UI" }
        } finally {
            temp.delete()
        }
    }

    companion object {
        const val ASSET_LAUNCHER_UI = "PVZRH.LauncherUi.dll"
        private const val FRAMEWORK = "BepInEx.Android.zip"
        private const val DOTNET = "dotnet.zip"
        private const val CORE_ASSET_MARKER = ".launcher-asset-sha256"

        fun stagedLauncherUiPlugin(packageName: String): File =
            File(BepInExPaths.getGameRootDir(packageName), "launcher/$ASSET_LAUNCHER_UI")
    }
}
