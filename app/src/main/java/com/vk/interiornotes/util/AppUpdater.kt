package com.vk.interiornotes.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads the latest debug APK from GitHub Releases and launches Android's package installer directly,
 * so new builds can be installed in one tap from inside the app.
 */
object AppUpdater {
    private const val APK_URL =
        "https://github.com/salesforce22interview-wq/InteriorDesignApp/releases/download/latest/Inteqo-debug.apk"

    suspend fun downloadAndInstall(context: Context): Result<String> = runCatching {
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
            downloadFollowRedirects(APK_URL, out)
            out
        }

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        val install = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(install)
        "Installer opened."
    }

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
                conn.inputStream.use { input ->
                    out.outputStream().use { output -> input.copyTo(output) }
                }
                return
            } finally {
                conn.disconnect()
            }
        }
        error("Too many redirects")
    }
}
