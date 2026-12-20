package org.holidaylink.app.net

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.holidaylink.app.BuildConfig
import org.holidaylink.app.config.AppConfig
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * In-app self-update controlled by admin.
 *
 * The app checks ONLY the HolidayLink server `/app/latest` feed. The server returns the
 * release the admin selected/published (not the latest GitHub build automatically), including
 * version name, notes ("what's new"), and mandatory flag.
 */
object AppUpdater {

    data class Update(
        val versionName: String,
        val code: Int,
        val apkUrl: String,
        val notes: String,
        val publishedAt: String,
        val mandatory: Boolean = false
    ) {
        /** Mandatory when admin marked it mandatory, or (legacy) after 24h from publish time. */
        fun isMandatory(nowMs: Long = System.currentTimeMillis()): Boolean {
            if (mandatory) return true
            val publishedMs = parsePublishedAt(publishedAt) ?: return false
            return nowMs - publishedMs >= 24L * 60L * 60L * 1000L
        }
    }

    private fun parsePublishedAt(raw: String): Long? {
        if (raw.isBlank()) return null
        return runCatching { java.time.Instant.parse(raw).toEpochMilli() }.getOrNull()
            ?: runCatching {
                java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssX", java.util.Locale.US)
                    .parse(raw)?.time
            }.getOrNull()
            ?: runCatching {
                java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSX", java.util.Locale.US)
                    .parse(raw)?.time
            }.getOrNull()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val downloadClient = client.newBuilder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    /**
     * A newer admin-selected version than this build, or null when no update is selected.
     * Uses ONLY the server feed (admin-controlled).
     */
    suspend fun check(context: Context): Update? = withContext(Dispatchers.IO) {
        val serverFeed = AppConfig.resolve(context).trimEnd('/') + "/app/latest"
        parse(fetch(serverFeed))
    }

    /** Downloads the APK (or returns the cached copy) and reports 0-100 progress. */
    suspend fun download(context: Context, update: Update, onProgress: (Int) -> Unit): File? =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                val target = File(dir, "holidaylink-${update.code}.apk")
                if (target.exists() && target.length() > 0L) {
                    onProgress(100)
                    return@runCatching target
                }
                val partial = File(dir, "holidaylink-${update.code}.apk.part")
                partial.delete()
                try {
                    val apkUrl = if (update.apkUrl.startsWith("http://") || update.apkUrl.startsWith("https://")) {
                        update.apkUrl
                    } else {
                        AppConfig.resolve(context).trimEnd('/') + update.apkUrl
                    }
                    val req = Request.Builder().url(apkUrl)
                        .header("User-Agent", "HolidayLink")
                        .build()
                    downloadClient.newCall(req).execute().use { res ->
                        val body = res.body ?: throw IllegalStateException("Empty download")
                        if (!res.isSuccessful) throw IllegalStateException("HTTP ${res.code}")
                        val total = body.contentLength()
                        var read = 0L
                        body.byteStream().use { ins ->
                            partial.outputStream().use { out ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = ins.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    read += n
                                    if (total > 0) onProgress(((read * 100) / total).toInt().coerceIn(1, 99))
                                }
                            }
                        }
                    }
                    if (partial.length() <= 0L) throw IllegalStateException("Empty download")
                    if (target.exists()) target.delete()
                    if (!partial.renameTo(target)) {
                        partial.copyTo(target, overwrite = true)
                        partial.delete()
                    }
                    onProgress(100)
                    target
                } catch (t: Throwable) {
                    partial.delete()
                    throw t
                }
            }.getOrNull()
        }

    /** Android 8+ requires the "install unknown apps" grant for this source. */
    fun canInstall(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else true

    fun requestInstallPermission(context: Context) {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun install(context: Context, file: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    private fun fetch(url: String): String {
        val req = Request.Builder().url(url)
            .header("Accept", "application/vnd.github+json, application/json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "HolidayLink-Android")
            .build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IllegalStateException("HTTP ${res.code}")
            return res.body?.string().orEmpty()
        }
    }

    private fun parse(raw: String): Update? {
        if (raw.isBlank()) return null
        val o = JSONObject(raw)
        val current = BuildConfig.VERSION_CODE

        val name = o.optString("versionName").ifBlank { o.optString("version") }
        val code = o.optInt("code", -1)
        val apk = o.optString("url").ifBlank { o.optString("apk") }
        val notes = o.optString("notes")
        val published = o.optString("publishedAt")
        val mandatory = o.optBoolean("mandatory", false)

        if (code <= current || apk.isBlank()) return null
        return Update(name.ifBlank { "v$code" }, code, apk, notes, published, mandatory)
    }
}
