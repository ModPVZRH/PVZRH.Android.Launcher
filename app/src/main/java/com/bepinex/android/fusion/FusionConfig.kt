package com.bepinex.android.fusion

import java.io.File

enum class UnityMode { ORIGINAL, BUNDLED, ONLINE }

data class UnityLibrary(
    val mode: UnityMode,
    val library: File,
    val symbols: File? = null,
    val buildId: String? = null
) {
    init {
        require((mode == UnityMode.ORIGINAL) == (symbols == null))
    }
}

/** Configuration passed to the native libfusion.so layer. */
data class FusionConfig(
    /** Directory where the GAME's native libraries are located (Among Us APK lib/arm64-v8a) */
    val gameLibraryDirectory: String,

    /** Directory where OUR native libraries are located (this APK's nativeLibraryDir) */
    val appLibraryDirectory: String,

    /** App-private data directory for staged files (libil2cpp.so, dotnet, copied Data) */
    val appDataDirectory: String,

    /** Root directory for BepInEx (contains core/, plugins/, config/) */
    val bepInExDirectory: String,

    /** Directory containing .NET CoreCLR runtime assemblies */
    val dotnetDirectory: String,

    /** Directory containing the game's Unity Data/ files (copied from APK assets) */
    val unityDataDirectory: String,

    /** Unity engine version string (e.g. "2022.3.62f3") */
    val unityVersion: String,

    /** Installed versionCode and lastUpdateTime, scoped to appDataDirectory. */
    val gameStamp: String,

    /** Resolved once, before either Java or libmain can load the engine. */
    val unity: UnityLibrary,

    /** If true, start CoreCLR with DOTNET_TieredCompilation=0. */
    val disableTieredCompilation: Boolean = false
) {
    /**
     * Serialize to the config file format expected by native fusion.cpp parser.
     *
     * Format: one key=value per line
     */
    fun toConfigFile(): String = buildString {
        appendLine("gameLibraryDirectory=${gameLibraryDirectory}")
        appendLine("appLibraryDirectory=${appLibraryDirectory}")
        appendLine("appDataDirectory=${appDataDirectory}")
        appendLine("bepInExDirectory=${bepInExDirectory}")
        appendLine("dotnetDirectory=${dotnetDirectory}")
        appendLine("unityDataDirectory=${unityDataDirectory}")
        appendLine("unityVersion=${unityVersion}")
        appendLine("gameStamp=$gameStamp")
        appendLine("unityMode=${unity.mode}")
        appendLine("unityPath=${unity.library.absolutePath}")
        appendLine("unitySymbols=${unity.symbols?.absolutePath.orEmpty()}")
        appendLine("disableTieredCompilation=${disableTieredCompilation}")
    }
}
