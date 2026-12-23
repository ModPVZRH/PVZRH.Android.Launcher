package com.bepinex.android

import com.bepinex.android.fusion.UnityMode
import com.bepinex.android.update.UpdateChecker
import com.bepinex.android.update.UpdateChecker.LibSource
import com.bepinex.android.update.UpdateChecker.LibSources
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UnityLibraryStoreTest {
    @get:Rule val temp = TemporaryFolder()

    private val build = "2022.3.62f1c1_b0109b07edb8"
    private val cache by lazy { temp.newFolder("libunity") }
    private val installed by lazy { temp.newFile("libunity.so").apply { writeText("installed") } }
    private val requests = mutableListOf<String>()
    private var extracts = 0
    private var onlineBuild = build
    private var onlineId: String? = "abcd"
    private var payload: (String) -> String = { it.substringAfterLast('/') }

    private fun entry(data: String) = AssetEntry(data.length.toLong(), data.byteInputStream().sha256())
    private fun source(data: String) = LibSource(
        false, github = "https://origin/$data", size = entry(data).size, sha256 = entry(data).sha256
    )
    private val release = LibSources(build, "arm64-v8a", "abcd", source("engine"), source("symbols"))
    private val offline = release.copy(lib = LibSource.OFFLINE, sym = LibSource.OFFLINE)
    private val store by lazy {
        UnityLibraryStore(cache, installed, entry("installed"), entry("bundled"), object : UnityInspector {
            override fun build(library: String) = if (File(library) == installed) build else onlineBuild
            override fun pairId(library: String, symbols: String, online: Boolean) =
                if (online) onlineId else "1234"
        }, preferProxy = true, extractSymbols = { extracts++; it.writeText("bundled") },
            download = { url, file, _ -> requests += url; file.writeText(payload(url)) }, warn = {})
    }

    @Test fun releaseFieldsSurviveCacheRoundTrip() {
        val json = JSONObject(release.toJson().toString())
        assertEquals(build, json.getString("unityBuild"))
        assertEquals("arm64-v8a", json.getString("abi"))
        assertEquals("abcd", json.getString("buildId"))
        assertEquals(entry("engine").sha256, json.getJSONObject("urlLib").getString("sha256"))
        assertEquals(7L, json.getJSONObject("urlLibSym").getLong("size"))
        assertEquals(release, UpdateChecker.parseLibSources(json))
        json.getJSONObject("urlLibSym").put("offline-mode", "invalid")
        assertTrue(UpdateChecker.parseLibSources(json).offline)
    }

    @Test fun missingLegacyIncompleteAndIncompatibleSourcesStayBundled() {
        val legacy = JSONObject().put("urlLib", "https://old/lib").put("urlLibSym", "https://old/sym")
        for (sources in listOf(
            UpdateChecker.parseLibSources(JSONObject()), UpdateChecker.parseLibSources(legacy),
            release.copy(lib = LibSource.OFFLINE), release.copy(sym = LibSource.OFFLINE),
            release.copy(unityBuild = build.substringBefore('_')), release.copy(abi = "x86_64"),
            release.copy(buildId = ""), release.copy(sym = release.sym.copy(sha256 = "")),
            release.copy(lib = release.lib.copy(size = -1))
        )) {
            val chosen = store.select(build, sources)
            assertEquals(UnityMode.BUNDLED, chosen.mode)
            assertEquals(installed, chosen.library)
        }
        assertEquals(1, extracts)
        assertTrue(requests.isEmpty())
    }

    @Test fun identicalOnlineReleaseUsesInstalledImageAndRepairsSameSizeSymbolDamage() {
        val same = release.copy(lib = source("installed"), sym = source("bundled"), buildId = "1234")
        val chosen = store.select(build, same)
        assertEquals(UnityMode.BUNDLED, chosen.mode)
        chosen.symbols!!.writeText("damaged")
        assertEquals("bundled", store.select(build, same).symbols!!.readText())
        assertEquals(2, extracts)
        assertTrue(requests.isEmpty())
    }

    @Test fun unavailableInstalledImageCanUseVerifiedIdenticalDownload() {
        val same = release.copy(lib = source("installed"), sym = source("bundled"))
        assertTrue(installed.delete())
        assertEquals(UnityMode.ONLINE, store.select(build, same).mode)
        assertEquals(2, requests.size)
    }

    @Test fun cacheMustMatchBothCurrentDigestsEvenWhenFileLengthsMatch() {
        val chosen = store.select(build, release)
        assertEquals(UnityMode.ONLINE, chosen.mode)
        assertEquals(chosen, store.select(build, release))
        assertEquals(2, requests.size)
        chosen.library.writeText("broken")
        assertEquals("engine", store.select(build, release).library.readText())
        assertEquals(4, requests.size)
        chosen.symbols!!.writeText("corrupt")
        assertEquals("symbols", store.select(build, release).symbols!!.readText())
        assertEquals(6, requests.size)
        assertEquals(UnityMode.BUNDLED, store.select(build, offline).mode)
    }

    @Test fun interruptedSecondFilePreservesPreviousPairAndFallsBackAsAUnit() {
        val previous = store.select(build, release)
        payload = { if (it.endsWith("new-symbols")) error("interrupted") else "new-engine" }
        val update = release.copy(lib = source("new-engine"), sym = source("new-symbols"))
        assertEquals(UnityMode.BUNDLED, store.select(build, update).mode)
        assertEquals("engine", previous.library.readText())
        assertEquals("symbols", previous.symbols!!.readText())
        assertFalse(File(cache, ".launcher-transaction").exists())
    }

    @Test fun wrongMirrorDigestTriesNextHttpsMirror() {
        payload = { if ("proxy" in it) "broken" else it.substringAfterLast('/') }
        val source = release.lib.copy(ghProxy = "https://proxy/engine")
        assertEquals(UnityMode.ONLINE, store.select(build, release.copy(lib = source)).mode)
        assertEquals(listOf(source.ghProxy, source.github, release.sym.github), requests)
    }

    @Test fun localCacheCannotAuthorizeItselfAndHttpIsNeverUsed() {
        val old = File(cache, "unstripped").apply { mkdirs() }
        File(old, "libunity.so").writeText("engine")
        File(old, "libunity.sym.so").writeText("symbols")
        val http = release.copy(lib = release.lib.copy(github = "http://origin/engine"))
        assertEquals(UnityMode.BUNDLED, store.select(build, http).mode)
        assertTrue(requests.isEmpty())
        assertEquals(UnityMode.ONLINE, store.select(build, release).mode)
        assertEquals(2, requests.size)
        assertEquals(UnityMode.BUNDLED, store.select(build, release.copy(buildId = "")).mode)
    }

    @Test fun mismatchedElfOrMissingSymbolsNeverCommit() {
        onlineBuild = build + "a"
        assertEquals(UnityMode.BUNDLED, store.select(build, release).mode)
        onlineBuild = build
        onlineId = "0000"
        assertEquals(UnityMode.BUNDLED, store.select(build, release).mode)
        onlineId = null
        assertEquals(UnityMode.BUNDLED, store.select(build, release).mode)
        assertFalse(File(cache, "online").exists())
    }

    @Test fun incompatibleGameWithNoVerifiedReplacementStopsBeforeLoading() {
        assertThrows(IllegalStateException::class.java) { store.select(build + "a", release) }
        assertTrue(requests.isEmpty())
    }
}
