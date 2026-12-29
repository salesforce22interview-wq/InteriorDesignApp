package com.vk.interiornotes.util

import android.content.Context
import com.vk.interiornotes.sketch.LengthUnit
import java.io.File

/** The interior designer's own business details, printed on every PDF and shared image. */
data class Branding(
    val studioName: String = "",
    val designerName: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val website: String = "",
    val logoPath: String? = null,
) {
    val isEmpty: Boolean get() = studioName.isBlank() && designerName.isBlank() && phone.isBlank() && logoPath == null
    val title: String get() = studioName.ifBlank { designerName }
    val contactLine: String get() = listOf(phone, email, website).filter { it.isNotBlank() }.joinToString("  •  ")
}

/** Model used when none is set. gemini-2.5-flash was retired by Google; 3.5 Flash-Lite is its documented replacement. */
const val DEFAULT_AI_MODEL = "gemini-3.5-flash-lite"

/** Retired model names mapped to their replacements, so saved settings keep working without user action. */
private val RETIRED_MODELS = mapOf(
    "gemini-2.5-flash" to "gemini-3.5-flash-lite",
    "gemini-2.5-pro" to "gemini-3.8-flash",
    "gemini-2.0-flash" to "gemini-3.5-flash-lite",
    "gemini-2.0-flash-lite" to "gemini-3.5-flash-lite",
)

fun normalizeAiModel(raw: String?): String {
    val m = raw?.trim()?.removePrefix("models/").orEmpty()
    if (m.isEmpty()) return DEFAULT_AI_MODEL
    return RETIRED_MODELS[m] ?: m
}

class Prefs(private val context: Context) {
    private val sp = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    var lastUnit: LengthUnit
        get() = runCatching { LengthUnit.valueOf(sp.getString("last_unit", null) ?: "") }.getOrDefault(LengthUnit.MM)
        set(value) = sp.edit().putString("last_unit", value.name).apply()

    /** Pre-fills "Measured by" on new projects with whoever measured last on this phone. */
    var lastMeasuredBy: String
        get() = sp.getString("last_measured_by", null) ?: branding.designerName
        set(value) = sp.edit().putString("last_measured_by", value).apply()

    val logoFile: File get() = File(context.filesDir, "branding/logo.png")

    /** Studio rate card: shape label (e.g. "Wardrobe") to price per sq.ft. */
    var rates: Map<String, Double>
        get() = (sp.getString("rate_card", null) ?: "").lines().mapNotNull { line ->
            val i = line.lastIndexOf('=')
            if (i <= 0) null else line.substring(i + 1).trim().toDoubleOrNull()?.let { line.substring(0, i).trim() to it }
        }.toMap()
        set(value) = sp.edit().putString(
            "rate_card",
            value.filter { it.value > 0 }.entries.joinToString("\n") { "${it.key}=${it.value}" },
        ).apply()

    var currency: String
        get() = sp.getString("currency", null) ?: "₹"
        set(value) = sp.edit().putString("currency", value.ifBlank { "₹" }).apply()

    /** Gemini API key for the voice design assistant; blank means offline phrase matching only. */
    var aiKey: String
        get() = sp.getString("ai_key", null) ?: ""
        set(value) = sp.edit().putString("ai_key", value.trim()).apply()

    var aiModel: String
        get() = normalizeAiModel(sp.getString("ai_model", null))
        set(value) = sp.edit().putString("ai_model", normalizeAiModel(value)).apply()

    /** Per-piece prices ("Side table" = 4500) for items priced by count rather than by sq.ft. */
    var unitRates: Map<String, Double>
        get() = (sp.getString("unit_rate_card", null) ?: "").lines().mapNotNull { line ->
            val i = line.lastIndexOf('=')
            if (i <= 0) null else line.substring(i + 1).trim().toDoubleOrNull()?.let { line.substring(0, i).trim() to it }
        }.toMap()
        set(value) = sp.edit().putString("unit_rate_card", value.entries.joinToString("\n") { "${it.key}=${it.value}" }).apply()

    /** Folder (document tree URI) for the daily automatic backup; null when switched off. */
    var autoBackupTree: String?
        get() = sp.getString("auto_backup_tree", null)
        set(value) = sp.edit().putString("auto_backup_tree", value).apply()

    var lastAutoBackupError: String?
        get() = sp.getString("auto_backup_error", null)
        set(value) = sp.edit().putString("auto_backup_error", value).apply()

    var lastBackupAt: Long?
        get() = sp.getLong("last_backup_at", 0L).takeIf { it > 0L }
        set(value) = sp.edit().putLong("last_backup_at", value ?: 0L).apply()

    var branding: Branding
        get() = Branding(
            studioName = sp.getString("b_studio", "") ?: "",
            designerName = sp.getString("b_designer", "") ?: "",
            phone = sp.getString("b_phone", "") ?: "",
            email = sp.getString("b_email", "") ?: "",
            address = sp.getString("b_address", "") ?: "",
            website = sp.getString("b_website", "") ?: "",
            logoPath = logoFile.takeIf { it.exists() }?.absolutePath,
        )
        set(b) = sp.edit()
            .putString("b_studio", b.studioName)
            .putString("b_designer", b.designerName)
            .putString("b_phone", b.phone)
            .putString("b_email", b.email)
            .putString("b_address", b.address)
            .putString("b_website", b.website)
            .apply()
}
