package com.lensora.app.data.updates

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val latestVersion: String,
    val apkUrl: String,
    val releaseNotes: String?
)

/** Maximum versions. Must handle "1.0.1" vs "1.0.10" correctly. */
fun isNewerVersion(current: String, latest: String): Boolean {
    val a = current.split(".").map { it.toIntOrNull() ?: 0 }
    val b = latest.split(".").map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return y > x
    }
    return false
}

/**
 * Checks the LENSORA GitHub Releases feed for updates. Invoked on demand only
 * (never at startup). Returns null when the feed is unreachable - e.g. while
 * the repository is private or the device is offline.
 */
class UpdateChecker(
    private val endpoint: String = "https://api.github.com/repos/ProjectHub-fie/lensora/releases/latest"
) {

    fun checkLatest(): UpdateInfo? {
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "LENSORA-android")
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            val version = root.getString("tag_name").removePrefix("v")
            var apkUrl: String? = null
            val assets = root.getJSONArray("assets")
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                if (asset.optString("name").endsWith(".apk")) {
                    apkUrl = asset.optString("browser_download_url")
                    break
                }
            }
            if (apkUrl.isNullOrBlank()) return null
            UpdateInfo(version, apkUrl, root.optString("body").ifBlank { null })
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /** Downloads the release APK into [targetDir] and returns the local file. */
    fun download(apkUrl: String, targetDir: File): File? {
        return try {
            val connection = URL(apkUrl).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "LENSORA-android")
            if (connection.responseCode !in 200..299) return null
            val file = File(targetDir, "lensora-update.apk")
            connection.inputStream.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            file
        } catch (_: Exception) {
            null
        }
    }
}
