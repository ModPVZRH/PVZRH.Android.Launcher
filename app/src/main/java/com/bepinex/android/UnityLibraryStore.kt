package com.bepinex.android

import com.bepinex.android.fusion.UnityLibrary
import com.bepinex.android.fusion.UnityMode
import com.bepinex.android.modpack.DirectoryTransaction
import com.bepinex.android.update.UpdateChecker.LibSource
import com.bepinex.android.update.UpdateChecker.LibSources
import java.io.File

internal interface UnityInspector {
    fun build(library: String): String?
    fun pairId(library: String, symbols: String, online: Boolean): String?
}

/** Called under the per-game lease. All fallback decisions happen before loading Unity. */
internal class UnityLibraryStore(
    private val root: File,
    private val installed: File,
    private val bundledLib: AssetEntry,
    private val bundledSym: AssetEntry,
    private val inspector: UnityInspector,
    private val preferProxy: Boolean,
    private val extractSymbols: (File) -> Unit,
    private val download: (String, File, Long) -> Unit,
    private val warn: (String) -> Unit
) {
    private val transaction = DirectoryTransaction(root)

    fun select(gameBuild: String, sources: LibSources): UnityLibrary {
        transaction.recover()
        val online = !sources.offline && sources.unityBuild == gameBuild && sources.abi == "arm64-v8a" &&
            sources.buildId.matches(Regex("(?:[a-f0-9]{2}){1,64}")) &&
            sources.lib.valid() && sources.sym.valid()
        if (!sources.offline && !online) warn("Incomplete or incompatible release for $gameBuild")
        val same = sources.lib.entry() == bundledLib && sources.sym.entry() == bundledSym

        if (online && !same) {
            try {
                return onlinePair(gameBuild, sources)
            } catch (e: Exception) {
                warn("Online pair rejected (${e.message}), checking installed Unity")
            }
        }
        try {
            return bundledPair(gameBuild)
        } catch (e: Exception) {
            if (!online || !same) throw IllegalStateException("No verified libunity pair for $gameBuild. ${e.message}", e)
            warn("Installed pair unavailable (${e.message}), checking matching online release")
            return onlinePair(gameBuild, sources)
        }
    }

    private fun bundledPair(gameBuild: String): UnityLibrary {
        check(installed.matches(bundledLib) && inspector.build(installed.absolutePath) == gameBuild) {
            "Bundled Unity missing or incompatible with $gameBuild"
        }
        val symbols = File(root, "libunity.sym.so")
        if (!symbols.matches(bundledSym)) {
            transaction.replace(setOf(symbols.name)) { staged ->
                val file = File(staged, symbols.name)
                extractSymbols(file)
                check(file.matches(bundledSym)) { "Damaged bundled Unity symbols" }
            }
        }
        val id = checkNotNull(inspector.pairId(installed.absolutePath, symbols.absolutePath, false)) {
            "Bundled Unity symbol check failed"
        }
        return UnityLibrary(UnityMode.BUNDLED, installed, symbols, id)
    }

    private fun onlinePair(gameBuild: String, sources: LibSources): UnityLibrary {
        fun pair(dir: File) = UnityLibrary(
            UnityMode.ONLINE, File(dir, "libunity.so"), File(dir, "libunity.sym.so"), sources.buildId
        )
        fun compatible(pair: UnityLibrary) =
            inspector.build(pair.library.absolutePath) == gameBuild &&
                inspector.pairId(pair.library.absolutePath, requireNotNull(pair.symbols).absolutePath, true) ==
                sources.buildId

        val live = pair(File(root, "online"))
        if (live.library.matches(sources.lib.entry()) && requireNotNull(live.symbols).matches(sources.sym.entry()) &&
            compatible(live)) return live

        // Keep the last complete directory until both new files pass hash and ELF checks.
        transaction.replace(setOf("online")) { staged ->
            val dir = File(staged, "online")
            DirectoryTransaction.directory(dir)
            val candidate = pair(dir)
            fetch(sources.lib, candidate.library)
            fetch(sources.sym, requireNotNull(candidate.symbols))
            check(compatible(candidate)) { "Wrong Unity build, Build ID or missing symbols" }
        }
        return live
    }

    private fun fetch(source: LibSource, file: File) {
        for (url in source.downloadUrls(preferProxy)) {
            if (!url.startsWith("https://", ignoreCase = true)) continue
            try {
                download(url, file, source.size)
                check(file.matches(source.entry())) { "Size or SHA-256 mismatch" }
                return
            } catch (e: Exception) {
                warn("Mirror failed for ${file.name}: ${e.message}")
            }
        }
        error("No verified download for ${file.name}")
    }

    private fun LibSource.entry() = AssetEntry(size, sha256)
    private fun LibSource.valid() = size in 1L..(256L * 1024 * 1024) && sha256.matches(Regex("[a-f0-9]{64}"))
    private fun File.matches(entry: AssetEntry) = isFile && length() == entry.size && sha256() == entry.sha256
}
