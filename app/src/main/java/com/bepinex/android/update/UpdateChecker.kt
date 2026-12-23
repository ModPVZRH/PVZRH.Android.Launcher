package com.bepinex.android.update

import android.content.Context
import com.bepinex.android.BepInExLog
import com.bepinex.android.settings.AppSettings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

object UpdateChecker {

    private const val INFO_URL_GITHUB =
        "https://raw.githubusercontent.com/ModPVZRH/PVZRH.Launcher-release/refs/heads/main/info.json"
    private const val INFO_URL_GH_PROXY =
        "https://v6.gh-proxy.org/https://github.com/ModPVZRH/PVZRH.Launcher-release/raw/refs/heads/main/info.json"

    private const val PREFS_NAME = "update_checker"
    private const val KEY_UNITY = "unitySources.v2"
    private const val KEY_UNITY_AT = "unitySources.at"
    private const val KEY_URL_MARKET = "urlMarket"

    data class LibSource(
        val offlineMode: Boolean,
        val github: String = "",
        val ghProxy: String = "",
        val cos: String = "",
        val sha256: String = "",
        val size: Long = 0
    ) {
        fun downloadUrls(preferProxy: Boolean): List<String> {
            val ordered = if (preferProxy) {
                listOf(ghProxy, github, cos)
            } else {
                listOf(github, ghProxy, cos)
            }
            return ordered.map { cleanUrl(it) }.filter { it.isNotEmpty() }.distinct()
        }

        fun toJson(): JSONObject = JSONObject().apply {
            put("offline-mode", offlineMode)
            put("github", github)
            put("gh-proxy", ghProxy)
            put("cos", cos)
            put("sha256", sha256)
            put("size", size)
        }

        companion object {
            val OFFLINE = LibSource(offlineMode = true)

            fun fromJson(obj: JSONObject): LibSource = LibSource(
                offlineMode = boolValue(obj, "offline-mode", default = true),
                github = cleanUrl(obj.optString("github")),
                ghProxy = cleanUrl(obj.optString("gh-proxy")),
                cos = cleanUrl(obj.optString("cos")),
                sha256 = obj.optString("sha256").lowercase(),
                size = obj.optLong("size", 0L)
            )

            fun cleanUrl(value: String): String {
                val trimmed = value.trim()
                return if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) "" else trimmed
            }

            private fun boolValue(obj: JSONObject, key: String, default: Boolean): Boolean {
                if (!obj.has(key) || obj.isNull(key)) return default
                return when (val value = obj.opt(key)) {
                    is Boolean -> value
                    is Number -> value.toInt() != 0
                    is String -> when (value.trim().lowercase()) {
                        "true", "1" -> true
                        "false", "0" -> false
                        else -> default
                    }
                    else -> default
                }
            }
        }
    }

    data class LibSources(
        val unityBuild: String,
        val abi: String,
        val buildId: String,
        val lib: LibSource,
        val sym: LibSource
    ) {
        val offline get() = lib.offlineMode || sym.offlineMode

        fun toJson() = JSONObject()
            .put("unityBuild", unityBuild).put("abi", abi).put("buildId", buildId)
            .put("urlLib", lib.toJson()).put("urlLibSym", sym.toJson())
    }

    internal fun parseLibSources(json: JSONObject) = LibSources(
        json.optString("unityBuild"), json.optString("abi"), json.optString("buildId").lowercase(),
        parseLibSource(json, "urlLib"), parseLibSource(json, "urlLibSym")
    )

    data class UpdateInfo(
        val version: String,
        val allowStart: Boolean,
        val announcementDate: String,
        val announcementZh: String,
        val announcementEn: String,
        val urlApk: String,
        val unity: LibSources,
        val urlMarket: String,
        val urlGameBanner: String? = null
    )

    /** Parse [text](url) markdown links into pairs */
    fun parseLinks(text: String): List<Pair<String, String>> {
        val regex = Regex("""\[([^\]]+)]\s*\(([^)]+)\)""")
        return regex.findAll(text).map { it.groupValues[1] to it.groupValues[2] }.toList()
    }

    private fun isChinese(context: Context): Boolean {
        return when (AppSettings.getLanguage(context)) {
            AppSettings.Language.CHINESE, AppSettings.Language.CHINESE_TW -> true
            AppSettings.Language.SYSTEM ->
                context.resources.configuration.locales[0]?.language?.equals("zh", ignoreCase = true) == true
            else -> false
        }
    }

    private fun infoJsonUrl(context: Context): String =
        if (isChinese(context)) INFO_URL_GH_PROXY else INFO_URL_GITHUB

    private fun fetchJson(url: String): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.instanceFollowRedirects = url != INFO_URL_GITHUB
            conn.setRequestProperty("User-Agent", "PVZRH-Launcher/1.0")
            check(conn.responseCode == 200) { "info.json HTTP ${conn.responseCode}" }
            return conn.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally {
            conn.disconnect()
        }
    }

    fun fetchInfo(context: Context): UpdateInfo? {
        return try {
            val url = infoJsonUrl(context)
            val json = fetchJson(url)

            val version = json.optString("version", "")
            val allowStart = json.optString("allowStart", "true") == "true"

            val announcement = json.optJSONObject("announcement") ?: JSONObject()
            val announcementDate = announcement.optString("Date", "")
            val announcementZh = announcement.optString("SChinese", "")
            val announcementEn = announcement.optString("English", "")

            val isZh = isChinese(context)
            val urlsApk = json.optJSONObject("urlApk") ?: JSONObject()
            val apkPrefix = if (isZh) "gh-proxy" else "github"
            val urlApk = urlsApk.optString(apkPrefix, urlsApk.optString("github", ""))
            val advertised = parseLibSources(json)
            // A mirror may serve the files, but cannot authorize new native code.
            val unity = if (url == INFO_URL_GITHUB || advertised.offline) advertised else {
                try {
                    parseLibSources(fetchJson(INFO_URL_GITHUB))
                } catch (error: Exception) {
                    BepInExLog.w("Cannot verify Unity manifest at origin: ${error.message}")
                    null
                }
            }
            if (unity != null) cacheLibSources(context, unity)
            val urlMarket = parseMarketBackend(json)

            BepInExLog.i(
                "info.json fetched: version=$version, allowStart=$allowStart, " +
                    "unity.offline=${unity?.offline}, " +
                    "urlMarket=$urlMarket"
            )
            cacheMarketBackend(context, urlMarket)

            UpdateInfo(
                version = version,
                allowStart = allowStart,
                announcementDate = announcementDate,
                announcementZh = announcementZh,
                announcementEn = announcementEn,
                urlApk = urlApk,
                unity = unity ?: loadCachedLibSources(context) ?: parseLibSources(JSONObject()),
                urlMarket = urlMarket,
                urlGameBanner = parseGameBannerUrl(json)
            )
        } catch (e: Exception) {
            BepInExLog.e("Failed to fetch info.json", e)
            null
        }
    }

    fun preferProxyMirrors(context: Context): Boolean = isChinese(context)

    // A missing or invalid optional banner must not affect update or launch checks.
    internal fun parseGameBannerUrl(json: JSONObject): String? {
        val value = (json.opt("urlGameBanner") as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        return value.takeIf {
            uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null && (uri.port == -1 || uri.port in 1..65535)
        }
    }

    /**
     * Resolve the market API host from info.json `urlMarket.backed`.
     * Uses the last cached value when the network fetch fails.
     */
    fun resolveMarketBackend(context: Context): String {
        loadCachedMarketBackend(context)?.let { if (it.isNotEmpty()) return it }
        fetchInfo(context)
        return loadCachedMarketBackend(context).orEmpty()
    }

    /** Reuse the launcher's update check in the fresh game process, including offline launches. */
    fun resolveLibSources(context: Context): LibSources {
        val cached = loadCachedLibSources(context)
        val at = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getLong(KEY_UNITY_AT, 0L)
        if (cached != null && System.currentTimeMillis() - at in 0L..3_600_000L) return cached
        return fetchInfo(context)?.unity ?: cached ?: parseLibSources(JSONObject())
    }

    private fun parseMarketBackend(json: JSONObject): String {
        val value = json.opt("urlMarket") ?: return ""
        if (value is JSONObject) return LibSource.cleanUrl(value.optString("backed"))
        return LibSource.cleanUrl(value.toString())
    }

    private fun cacheMarketBackend(context: Context, url: String) {
        if (url.isEmpty()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_URL_MARKET, url)
            .commit()
    }

    private fun loadCachedMarketBackend(context: Context): String? {
        val url = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_URL_MARKET, null)
            ?.let(LibSource::cleanUrl)
        return url?.takeIf { it.isNotEmpty() }
    }

    private fun parseLibSource(json: JSONObject, key: String): LibSource {
        val value = json.opt(key) ?: return LibSource.OFFLINE
        if (value is JSONObject) return LibSource.fromJson(value)
        val url = LibSource.cleanUrl(value.toString())
        return if (url.isEmpty()) LibSource.OFFLINE
        else LibSource(offlineMode = false, github = url)
    }

    private fun cacheLibSources(context: Context, sources: LibSources) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_UNITY, sources.toJson().toString())
            .putLong(KEY_UNITY_AT, System.currentTimeMillis())
            .commit()
    }

    private fun loadCachedLibSources(context: Context): LibSources? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_UNITY, null) ?: return null
        return try {
            parseLibSources(JSONObject(raw))
        } catch (e: Exception) {
            BepInExLog.w("Failed to read cached libunity sources: ${e.message}")
            null
        }
    }

    /**
     * Compare current version with remote version, ignoring -ci.XXX suffix.
     */
    fun hasUpdate(currentVersion: String, remoteVersion: String): Boolean {
        val currentBase = currentVersion.replace(Regex("-ci\\.\\d+$"), "")
        return currentBase != remoteVersion
    }

    fun shouldBlockStart(remoteVersion: String, currentVersion: String): Boolean {
        val currentBase = currentVersion.replace(Regex("-ci\\.\\d+$"), "")
        return currentBase > remoteVersion
    }
}
