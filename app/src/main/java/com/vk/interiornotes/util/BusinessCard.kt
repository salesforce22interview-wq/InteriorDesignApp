package com.vk.interiornotes.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils

/** The designer's branded visiting card (standard 3.5 × 2 in at 300 dpi), built from the business profile. */
object BusinessCard {

    const val WIDTH = 1050
    const val HEIGHT = 600

    private val navy = Color.parseColor("#1F3A5F")
    private val accent = Color.parseColor("#E8590C")

    fun render(b: Branding): Bitmap {
        val bmp = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)

        val band = 360f
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.color = navy
        c.drawRect(0f, 0f, band, HEIGHT.toFloat(), fill)
        fill.color = accent
        c.drawRect(band, 0f, band + 10f, HEIGHT.toFloat(), fill)

        // Logo in a white rounded tile on the navy band, or the studio's initials when there is no logo.
        val tile = RectF(60f, 150f, 300f, 390f)
        fill.color = Color.WHITE
        c.drawRoundRect(tile, 28f, 28f, fill)
        val logo = b.logoPath?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
        if (logo != null) {
            val inner = RectF(tile.left + 18f, tile.top + 18f, tile.right - 18f, tile.bottom - 18f)
            val scale = minOf(inner.width() / logo.width, inner.height() / logo.height)
            val w = logo.width * scale
            val h = logo.height * scale
            val dst = RectF(inner.centerX() - w / 2, inner.centerY() - h / 2, inner.centerX() + w / 2, inner.centerY() + h / 2)
            c.drawBitmap(logo, null, dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            logo.recycle()
        } else {
            val initials = b.title.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
                .ifBlank { "IQ" }
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = navy; textSize = 96f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
            }
            c.drawText(initials, tile.centerX(), tile.centerY() - (p.descent() + p.ascent()) / 2, p)
        }

        val left = band + 60f
        val textW = WIDTH - left - 50f
        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = navy; textSize = 54f; typeface = Typeface.DEFAULT_BOLD }
        val sub = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#495057"); textSize = 32f }
        val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#212529"); textSize = 30f }
        val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; textSize = 26f; typeface = Typeface.DEFAULT_BOLD }

        var y = 130f
        c.drawText(fit(b.title.ifBlank { "Your studio" }, title, textW), left, y, title)
        y += 48f
        if (b.studioName.isNotBlank() && b.designerName.isNotBlank()) {
            c.drawText(fit(b.designerName, sub, textW), left, y, sub)
            y += 30f
        }
        y += 14f
        fill.color = accent
        c.drawRect(left, y, left + 120f, y + 6f, fill)
        y += 62f

        val rows = listOf("PHONE" to b.phone, "EMAIL" to b.email, "WEB" to b.website, "OFFICE" to b.address.replace('\n', ' '))
            .filter { it.second.isNotBlank() }
        val labelW = 130f
        for ((k, v) in rows) {
            if (y > HEIGHT - 40f) break
            c.drawText(k, left, y, label)
            c.drawText(fit(v, body, textW - labelW), left + labelW, y, body)
            y += 54f
        }
        return bmp
    }

    private fun fit(t: String, p: TextPaint, w: Float) = TextUtils.ellipsize(t, p, w, TextUtils.TruncateAt.END).toString()
}
