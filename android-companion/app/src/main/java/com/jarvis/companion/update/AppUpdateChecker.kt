package com.jarvis.companion.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.jarvis.companion.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val releaseUrl: String,
    val apkDownloadUrl: String?,
    val isUpdateAvailable: Boolean,
    val currentVersion: String
)

/**
 * Pure-Kotlin version comparison helper so unit tests run cleanly on the JVM.
 */
object VersionComparator {
    fun parseVersion(raw: String): List<Int>? {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
            .substringBefore("-")
            .substringBefore("+")
        if (cleaned.isBlank()) return null
        val parts = cleaned.split(".")
        if (parts.any { it.toIntOrNull() == null }) return null
        return parts.map { it.toInt() }
    }

    fun isNewer(remoteTag: String, currentVersion: String): Boolean {
        val remote = parseVersion(remoteTag) ?: return false
        val current = parseVersion(currentVersion) ?: return false
        val maxLen = maxOf(remote.size, current.size)
        for (i in 0 until maxLen) {
            val r = remote.getOrElse(i) { 0 }
            val c = current.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }
}

/**
 * Checks public GitHub Releases for newer JARVIS Companion APKs and posts
 * a one-time notification when a newer version is published.
 */
object AppUpdateChecker {
    private const val RELEASES_LATEST_API = "https://api.github.com/repos/Shivamthecoder16/jarvis-ai/releases/latest"
    const val RELEASES_PAGE_URL = "https://github.com/Shivamthecoder16/jarvis-ai/releases"
    private const val PREFS_NAME = "jarvis_update_prefs"
    private const val KEY_AUTO_CHECK = "auto_check_updates"
    private const val KEY_LAST_NOTIFIED_TAG = "last_notified_tag"
    private const val CHANNEL_ID = "jarvis_updates"
    private const val NOTIFICATION_ID = 4102

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun getCurrentVersionName(context: Context): String {
        return runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            info.versionName ?: "1.0.0"
        }.getOrDefault("1.0.0")
    }

    fun isAutoCheckEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_CHECK, true)
    }

    fun setAutoCheckEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_CHECK, enabled)
            .apply()
    }

    suspend fun checkForUpdates(context: Context): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val current = getCurrentVersionName(context)
            val request = Request.Builder()
                .url(RELEASES_LATEST_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "JARVIS-Companion/$current")
                .build()

            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Could not check updates (HTTP ${resp.code}).")
                }
                val body = resp.body?.string() ?: error("Empty response from GitHub Releases.")
                val json = JSONObject(body)
                val tag = json.optString("tag_name").trim()
                val title = json.optString("name").ifBlank { tag }
                val notes = json.optString("body").trim()
                val releaseUrl = json.optString("html_url").ifBlank { RELEASES_PAGE_URL }

                var apkUrl: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name").lowercase()
                        if (name.endsWith(".apk")) {
                            apkUrl = a.optString("browser_download_url").takeIf { it.isNotBlank() }
                            break
                        }
                    }
                }

                ReleaseInfo(
                    tagName = tag,
                    title = title,
                    notes = notes,
                    releaseUrl = releaseUrl,
                    apkDownloadUrl = apkUrl,
                    isUpdateAvailable = VersionComparator.isNewer(tag, current),
                    currentVersion = current
                )
            }
        }
    }

    /**
     * Posts a local system notification if permission allows.
     * When [onlyIfNew] is true, avoids notifying repeatedly for the same tag.
     */
    fun notifyUpdateAvailable(context: Context, info: ReleaseInfo, onlyIfNew: Boolean = true): Boolean {
        if (!info.isUpdateAvailable) return false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (onlyIfNew && prefs.getString(KEY_LAST_NOTIFIED_TAG, null) == info.tagName) {
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }

        ensureChannel(context)

        val downloadIntent = Intent(Intent.ACTION_VIEW, Uri.parse(info.apkDownloadUrl ?: info.releaseUrl)).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getActivity(context, NOTIFICATION_ID, downloadIntent, piFlags)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("JARVIS Update Available (${info.tagName})")
            .setContentText("Tap to download the latest APK. You're on v${info.currentVersion}.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        return runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            prefs.edit().putString(KEY_LAST_NOTIFIED_TAG, info.tagName).apply()
            true
        }.getOrDefault(false)
    }

    fun openReleaseUrl(context: Context, url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        }
    }

    /**
     * Downloads the release APK into cache/updates and opens Android's official
     * package installer via FileProvider.
     */
    suspend fun downloadAndInstallApk(
        context: Context,
        apkUrl: String,
        fileName: String,
        onProgress: (Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = java.io.File(context.cacheDir, "updates").apply { mkdirs() }
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .let { if (it.endsWith(".apk")) it else "$it.apk" }
            val outFile = java.io.File(updatesDir, safeName)

            val downloadClient = client.newBuilder()
                .readTimeout(120, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder()
                .url(apkUrl)
                .header("User-Agent", "JARVIS-AI/${getCurrentVersionName(context)}")
                .build()

            downloadClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Download failed (HTTP ${resp.code}).")
                }
                val body = resp.body ?: error("Empty APK response.")
                val total = body.contentLength()
                body.byteStream().use { input ->
                    java.io.FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        var downloaded = 0L
                        var lastPct = -1
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0L) {
                                val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
            }

            if (outFile.length() < 100_000L) {
                error("Downloaded file looks incomplete (${outFile.length()} bytes).")
            }

            withContext(Dispatchers.Main) {
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    outFile
                )
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                }
                context.startActivity(installIntent)
            }
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "App Updates",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Notifications when a new JARVIS AI APK release is published."
                }
                manager.createNotificationChannel(channel)
            }
        }
    }
}
