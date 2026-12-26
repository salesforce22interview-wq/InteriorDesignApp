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
