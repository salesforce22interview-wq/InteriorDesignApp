package com.vk.interiornotes.util

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Admin device control backed by `devices.json` in the GitHub repository.
 * - Unknown devices are blocked until their Device ID is added to `approved`.
 * - Any device added to `suspended` is locked out on its next check-in.
 * - Approved devices keep working offline for `offlineGraceDays` (default 7 days).
 */
object DeviceGate {
    private const val POLICY_URL =
        "https://raw.githubusercontent.com/salesforce22interview-wq/InteriorDesignApp/main/devices.json"
    private const val PREF_NAME = "device_gate"
    private const val KEY_APPROVED_AT = "approved_at"
    private const val KEY_GRACE_DAYS = "grace_days"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Serializable
    data class Policy(
        val requireApproval: Boolean = true,
        val offlineGraceDays: Int = 7,
        val approved: List<String> = emptyList(),
        val suspended: List<String> = emptyList(),
    )

    enum class Status { CHECKING, ALLOWED, PENDING_APPROVAL, SUSPENDED, OFFLINE_EXPIRED }

    @SuppressLint("HardwareIds")
    fun deviceId(context: Context): String {
        val raw = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?: "${Build.MANUFACTURER}-${Build.MODEL}"
        val digest = MessageDigest.getInstance("SHA-256").digest("inteqo:$raw".toByteArray())
        val hex = digest.take(4).joinToString("") { "%02X".format(it) }
        return "INTQ-${hex.substring(0, 4)}-${hex.substring(4, 8)}"
    }

    fun deviceLabel(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    suspend fun check(context: Context): Status {
        val id = deviceId(context)
        val sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()

        val policy = withContext(Dispatchers.IO) { fetchPolicy() }
        if (policy != null) {
            val suspended = policy.suspended.any { it.equals(id, ignoreCase = true) }
            val approved = !policy.requireApproval || policy.approved.any { it.equals(id, ignoreCase = true) }
            return when {
                suspended -> {
                    sp.edit().remove(KEY_APPROVED_AT).apply()
                    Status.SUSPENDED
                }
                approved -> {
                    sp.edit().putLong(KEY_APPROVED_AT, now).putInt(KEY_GRACE_DAYS, policy.offlineGraceDays).apply()
                    Status.ALLOWED
                }
                else -> {
                    sp.edit().remove(KEY_APPROVED_AT).apply()
                    Status.PENDING_APPROVAL
                }
            }
        }

        // Offline fallback: allow if this device was approved within the offline grace period.
        val lastApproved = sp.getLong(KEY_APPROVED_AT, 0L)
        val graceDays = sp.getInt(KEY_GRACE_DAYS, 7).coerceAtLeast(1)
        val graceMs = graceDays * 86_400_000L
        return if (lastApproved > 0L && now - lastApproved <= graceMs) Status.ALLOWED else Status.OFFLINE_EXPIRED
    }

    private fun fetchPolicy(): Policy? = runCatching {
        val conn = (URL("$POLICY_URL?t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            useCaches = false
        }
        try {
            if (conn.responseCode != 200) return@runCatching null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            json.decodeFromString<Policy>(body)
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
