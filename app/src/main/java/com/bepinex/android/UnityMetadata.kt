package com.bepinex.android

import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Check the deployed pack's settings after game-version-bound overrides have been applied. */
internal object UnityMetadata {
    const val MANAGED = "Managed/Metadata/global-metadata.dat"
    const val LEGACY = "il2cpp_data/Metadata/global-metadata.dat"

    enum class Result { DISABLED, CONFIGURED, FALLBACK, RESTORED, MISSING, CUSTOM_MISSING }

    fun ensure(
        data: File,
        bepinex: File,
        config: UnityLibraryConfig,
        openAsset: (String) -> InputStream
    ): Result {
        if (!config.updateInterop) return Result.DISABLED
        // NEXT_GAME_BINARY is <appDataDir>/libil2cpp.so. Match BepInEx's path expansion.
        val configured = data.parentFile!!.resolve(config.metadataPath
            .replace("{BepInEx}", bepinex.absolutePath)
            .replace("{ProcessName}", "libil2cpp")
            .replace("{GameDataPath}", data.absolutePath)).absoluteFile.normalize()
        if (configured.usable()) return Result.CONFIGURED
        val layouts = when (configured) {
            data.resolve(MANAGED).absoluteFile.normalize() -> listOf(MANAGED, LEGACY)
            data.resolve(LEGACY).absoluteFile.normalize() -> listOf(LEGACY, MANAGED)
            else -> return Result.CUSTOM_MISSING
        }
        if (data.resolve(layouts.last()).usable()) return Result.FALLBACK

        // A version stamp and data.unity3d alone do not prove that the metadata was copied.
        // Only repair a standard location from the currently installed game's APK.
        for (layout in layouts) {
            val input = try {
                openAsset("bin/Data/$layout")
            } catch (_: FileNotFoundException) {
                continue
            }
            if (input.use { restore(it, data.resolve(layout)) }) return Result.RESTORED
        }
        return Result.MISSING
    }

    private fun File.usable() = isFile && length() > 0L

    fun restore(input: InputStream, target: File): Boolean {
        val directory = target.parentFile!!
        directory.mkdirs()
        val temp = File.createTempFile(".metadata-", ".tmp", directory)
        try {
            if (temp.outputStream().use { input.copyTo(it) } == 0L) return false
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
            return true
        } finally {
            temp.delete()
        }
    }
}
