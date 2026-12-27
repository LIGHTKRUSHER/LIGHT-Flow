package com.lightkrusher.flow

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class FlowRelease(
    val version: String,
    val tag: String,
    val notes: String,
    val apkUrl: String?,
    val apkName: String?,
    val htmlUrl: String
)

/** Checks GitHub Releases (LIGHTKRUSHER/LIGHT-Flow) for a newer APK. */
object UpdateChecker {
    private const val REPO = "LIGHTKRUSHER/LIGHT-Flow"
    private const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun fetchLatest(callback: (FlowRelease?, String?) -> Unit) {
        io.execute {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(LATEST_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12000
                    readTimeout = 12000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "LIGHT-Flow-Android")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    main.post { callback(null, "HTTP $code") }
                    return@execute
                }
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(text)
                val tag = json.optString("tag_name", "").ifBlank { "v0.0.0" }
                val version = tag.removePrefix("v").removePrefix("V")
                val notes = json.optString("body", "").trim()
                val htmlUrl = json.optString("html_url", "https://github.com/$REPO/releases")
                var apkUrl: String? = null
                var apkName: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    var fallbackUrl: String? = null
                    var fallbackName: String? = null
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name", "")
                        val url = a.optString("browser_download_url", "")
                        if (!name.endsWith(".apk", true) || url.isBlank()) continue
                        if (name.startsWith("LIGHT-Flow", true)) {
                            apkUrl = url
                            apkName = name
                            break
                        }
                        if (fallbackUrl == null) {
                            fallbackUrl = url
                            fallbackName = name
                        }
                    }
                    if (apkUrl == null) {
                        apkUrl = fallbackUrl
                        apkName = fallbackName
                    }
                }
                val release = FlowRelease(version, tag, notes, apkUrl, apkName, htmlUrl)
                main.post { callback(release, null) }
            } catch (t: Throwable) {
                main.post { callback(null, t.message ?: t.javaClass.simpleName) }
            } finally {
                conn?.disconnect()
            }
        }
    }

    fun isNewer(latest: String, current: String): Boolean {
        fun parts(v: String): List<Int> = v.trim()
            .removePrefix("v")
            .removePrefix("V")
            .split(Regex("[^0-9]+"))
            .filter { it.isNotEmpty() }
            .map { it.toIntOrNull() ?: 0 }
        val a = parts(latest)
        val b = parts(current)
        val count = maxOf(a.size, b.size)
        for (i in 0 until count) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    fun downloadedApkFile(context: Context, fileName: String): File {
        return if (Build.VERSION.SDK_INT >= 29) {
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), fileName)
        } else {
            File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), fileName)
        }
    }

    fun startDownload(context: Context, release: FlowRelease, fileName: String): Long {
        val url = release.apkUrl ?: return -1L
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(fileName)
            .setDescription("LIGHT-Flow ${release.tag}")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
        // Public Downloads on Android 10+ so the Shizuku shell can copy the APK
        // to /data/local/tmp and run `pm install -r` for a true one-tap update.
        if (Build.VERSION.SDK_INT >= 29) {
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
        } else {
            request.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName)
        }
        return dm.enqueue(request)
    }

    data class InstallResult(val ok: Boolean, val message: String)

    /** One-tap update: copy the downloaded APK to /data/local/tmp and run `pm install -r` via Shizuku. */
    fun installViaShizuku(file: File, timeoutMs: Long = 180_000L): InstallResult {
        if (!Shell.granted()) {
            return InstallResult(false, L.t(
                "Shizuku belum aktif atau izin belum diberikan",
                "Shizuku is not running or permission not granted"
            ))
        }
        if (!file.exists()) {
            return InstallResult(false, L.t(
                "File APK update nggak ketemu",
                "Update APK file not found"
            ))
        }
        val quoted = "'" + file.absolutePath.replace("'", "'\\''") + "'"
        val remote = "/data/local/tmp/light_flow_update.apk"
        val cmd = "cp $quoted $remote && pm install -r $remote; rc=\$?; rm -f $remote; exit \$rc"
        return try {
            val r = Shell.exec(cmd, timeoutMs)
            val out = r.output.replace(Regex("\\s+"), " ").trim()
            InstallResult(r.ok, out.ifBlank { if (r.ok) "Success" else "exit ${r.exit}" })
        } catch (t: Throwable) {
            InstallResult(false, t.message ?: t.javaClass.simpleName)
        }
    }
}
