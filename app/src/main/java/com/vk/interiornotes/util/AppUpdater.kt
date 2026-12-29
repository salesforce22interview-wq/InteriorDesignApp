package com.vk.interiornotes.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/**
 * Checks GitHub Releases for a newer debug APK; if already up to date, reports so without downloading.
 * Otherwise downloads the APK and launches Android's package installer directly.
 */
object AppUpdater {
    private const val RELEASE_API =
        "https://api.github.com/repos/salesforce22interview-wq/InteriorDesignApp/releases/tags/latest"
    private const val APK_URL =
        "https://github.com/salesforce22interview-wq/InteriorDesignApp/releases/download/latest/Inteqo-debug.apk"
    private const val PREF_NAME = "app_updater"
    private const val KEY_INSTALLED_TAG = "installed_updated_at"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** True from the version check until the installer opens (or it fails). */
    var running by mutableStateOf(false)
        private set

    /** Download progress 0..1, or null while checking / when the size is unknown. */
    var progress by mutableStateOf<Float?>(null)
        private set

    /**
     * Checks and downloads in the background, independent of any screen, so the app stays usable meanwhile.
     * [onMessage] gets "up to date", permission and failure messages.
     */
    fun start(context: Context, onMessage: (String) -> Unit) {
        if (running) return
        val app = context.applicationContext
        running = true
        progress = null
        scope.launch {
            val res = downloadAndInstall(app)
            running = false
            progress = null
            res.onSuccess { msg -> if (msg != "Installer opened.") onMessage(msg) }
                .onFailure {
                    runCatching {
                        val browser = Intent(Intent.ACTION_VIEW, Uri.parse(APK_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        app.startActivity(browser)
                        onMessage("Direct download failed (${it.message}). Opening in browser instead…")
                    }.onFailure { _ ->
                        onMessage("Update failed: ${it.message}")
                    }
                }
        }
    }

    suspend fun downloadAndInstall(context: Context): Result<String> = runCatching {
        val sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val remoteUpdatedAt = withContext(Dispatchers.IO) { fetchLatestAssetUpdatedAt() }
        if (remoteUpdatedAt != null) {
            val saved = sp.getString(KEY_INSTALLED_TAG, null)
            val remoteMs = runCatching { Instant.parse(remoteUpdatedAt).toEpochMilli() }.getOrNull()
            val installedMs = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
            }.getOrDefault(0L)
            if (saved == remoteUpdatedAt || (remoteMs != null && installedMs > remoteMs)) {
                return@runCatching "You're already on the latest version."
            }
        }

        if (!context.packageManager.canRequestPackageInstalls()) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return@runCatching "Allow 'Install unknown apps' for Inteqo, then tap Update again."
        }

        val apk = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val out = File(dir, "Inteqo-update.apk")
            var lastErr: Exception? = null
            for (attempt in 1..3) {
                try {
                    downloadFollowRedirects(APK_URL, out)
                    lastErr = null
                    break
                } catch (e: Exception) {
                    lastErr = e
                    if (attempt < 3) Thread.sleep(1500L)
                }
            }
            if (lastErr != null) throw lastErr
            out
        }

        if (remoteUpdatedAt != null) sp.edit().putString(KEY_INSTALLED_TAG, remoteUpdatedAt).apply()

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        val install = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(install)
        "Installer opened."
    }

    private fun fetchLatestAssetUpdatedAt(): String? = runCatching {
        val conn = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            if (conn.responseCode == 200) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = json.parseToJsonElement(body) as? JsonObject ?: return@runCatching null
                val assets = root["assets"] as? JsonArray ?: return@runCatching null
                val apk = assets.firstNotNullOfOrNull { el ->
                    val obj = el as? JsonObject ?: return@firstNotNullOfOrNull null
                    if (obj["name"]?.jsonPrimitive?.content == "Inteqo-debug.apk") obj else null
                } ?: return@runCatching null
                return@runCatching apk["updated_at"]?.jsonPrimitive?.content
            }
        } finally {
            conn.disconnect()
        }
        // Fallback when api.github.com is rate-limited (403): the redirect path on github.com contains the unique asset ID.
        val head = (URL(APK_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = false
            connectTimeout = 10_000
            readTimeout = 10_000
        }
        try {
            val loc = head.getHeaderField("Location") ?: return@runCatching null
            loc.substringBefore('?').substringAfterLast('/').takeIf { it.isNotBlank() }
        } finally {
            head.disconnect()
        }
    }.getOrNull()

    private fun downloadFollowRedirects(startUrl: String, out: File) {
        var url = startUrl
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 60_000
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    url = conn.getHeaderField("Location") ?: error("Redirect missing Location")
                    redirects++
                    continue
                }
                if (code != 200) error("HTTP $code")
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var shown = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            done += n
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt()
                                if (pct != shown) { shown = pct; progress = pct / 100f }
                            }
                        }
                    }
                }
                return
            } finally {
                conn.disconnect()
            }
        }
        error("Too many redirects")
    }
}
