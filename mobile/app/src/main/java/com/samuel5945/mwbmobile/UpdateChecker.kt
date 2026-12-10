package com.samuel5945.mwbmobile

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 官网清单里的一条版本信息。字段跟桌面端启动器读的是同一份 JSON。 */
data class RemoteRelease(
    val version: String,
    val released: String,
    val notes: List<String>,
    val notesEn: List<String>,
    val pageUrl: String,
)

/**
 * 手机端自动检查更新：拉 ligdesign.win/mouse-update.json，跟 BuildConfig.VERSION_NAME 比。
 *
 * 设计上的几条硬规矩：
 * - 只在启动时问一次，且 12 小时内不重复问（跟桌面端一致，别让用户每开一次就被弹）；
 * - 没网 / 清单还没部署 / 解析失败都算「这次不问」，不写检查时间戳，下次启动还能再问；
 * - 「跳过此版本」按版本号记在本机，只压这一版，下个版本照常提醒。
 */
object UpdateChecker {
    /** 默认指向官网清单；出包时由 build.gradle.kts 的 updateUrl 覆盖（自检用）。 */
    val MANIFEST_URL: String get() = BuildConfig.UPDATE_URL
    private const val KEY_CHECKED_AT = "updateCheckedAt"
    private const val KEY_SKIPPED = "updateSkippedVersion"
    private const val CHECK_INTERVAL_MS = 12L * 60 * 60 * 1000

    fun localVersion(): String = BuildConfig.VERSION_NAME

    fun shouldCheck(prefs: SharedPreferences): Boolean {
        val last = prefs.getLong(KEY_CHECKED_AT, 0L)
        return System.currentTimeMillis() - last >= CHECK_INTERVAL_MS
    }

    fun markChecked(prefs: SharedPreferences) {
        prefs.edit().putLong(KEY_CHECKED_AT, System.currentTimeMillis()).apply()
    }

    fun skippedVersion(prefs: SharedPreferences): String =
        prefs.getString(KEY_SKIPPED, "") ?: ""

    fun skip(prefs: SharedPreferences, version: String) {
        prefs.edit().putString(KEY_SKIPPED, version).apply()
    }

    /** 远端比本地新返回 true。版本号按段比，缺位补 0，所以 0.10 > 0.9。 */
    fun isNewer(remote: String, local: String): Boolean {
        val a = segments(remote)
        val b = segments(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun segments(version: String): List<Int> =
        version.trim().removePrefix("v").removePrefix("V")
            .split('.')
            .map { it.trim().toIntOrNull() ?: 0 }

    /** 联网拉清单；失败返回 null（调用方据此判断「这次没查到」而不是「已是最新」）。 */
    suspend fun checkUpdate(context: Context): RemoteRelease? = withContext(Dispatchers.IO) {
        try {
            val release = fetch(MANIFEST_URL)
            android.util.Log.i("MwbUpdate", "manifest ok: " + release.version + " from " + MANIFEST_URL)
            release
        } catch (e: Exception) {
            android.util.Log.w("MwbUpdate", "manifest failed: " + e + " from " + MANIFEST_URL)
            null
        }
    }

    fun fetch(url: String, timeoutMs: Int = 8000): RemoteRelease {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "LigMouse-Android/" + localVersion())
        }

        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("HTTP " + connection.responseCode)
            }
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return parse(text)
        } finally {
            connection.disconnect()
        }
    }

    fun parse(json: String): RemoteRelease {
        val root = JSONObject(json)
        val version = (root.optString("version", "")).trim().removePrefix("v").removePrefix("V")
        if (version.isEmpty() || !version.split('.').all { it.toIntOrNull() != null }) {
            throw IOException("清单 version 不合法：" + version)
        }

        val downloads = root.optJSONObject("downloads")
        val page = listOf(
            downloads?.optString("site").orEmpty(),
            downloads?.optString("github").orEmpty(),
        ).firstOrNull { it.startsWith("http") } ?: "https://ligdesign.win/mouse"

        return RemoteRelease(
            version = version,
            released = root.optString("releaseDate", "").trim(),
            notes = stringList(root.optJSONArray("notes")),
            notesEn = stringList(root.optJSONArray("notesEn")),
            pageUrl = page,
        )
    }

    private fun stringList(array: org.json.JSONArray?): List<String> {
        if (array == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val line = array.optString(i, "").trim().trimStart('•', '·').trim()
            if (line.isNotEmpty()) out.add(line)
        }
        return out
    }
}
