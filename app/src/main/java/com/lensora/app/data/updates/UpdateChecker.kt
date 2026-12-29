package com.lensora.app.data.updates

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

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

    data class DownloadedApk(val file: File, val bytes: Long, val sha256: String)

    /**
     * Downloads the release APK into [targetDir]. The byte count is checked
     * against Content-Length when the server provides it, and a SHA-256 digest
     * of the received bytes is returned for display and archival.
     */
    fun download(apkUrl: String, targetDir: File): DownloadedApk? {
        if (!apkUrl.startsWith("https://")) return null
        var connection: HttpURLConnection? = null
        val target = File(targetDir, "lensora-update.apk")
        val temp = File(targetDir, "lensora-update.apk.part")
        return try {
            connection = URL(apkUrl).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "LENSORA-android")
            if (connection.responseCode !in 200..299) return null
            val expected = connection.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            temp.delete()
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > 200L * 1024 * 1024) {
                            temp.delete()
                            return null
                        }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                }
            }
            if (expected > 0 && total != expected) {
                temp.delete()
                return null
            }
            if (total < 1024) {
                temp.delete()
                return null
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            DownloadedApk(target, total, digest.digest().joinToString("") { "%02x".format(it) })
        } catch (_: Exception) {
            temp.delete()
            null
        } finally {
            connection?.disconnect()
        }
    }
}
