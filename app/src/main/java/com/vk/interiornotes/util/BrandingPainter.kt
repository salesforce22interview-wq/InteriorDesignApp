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

/**
 * Draws the designer's letterhead (logo, studio name, contact, address) and footer. All sizes are multiplied
 * by [s] so the same layout works for A4 PDF points and high-resolution PNG pixels.
 */
class BrandingPainter(private val branding: Branding, private val s: Float) {

    private val logo: Bitmap? = branding.logoPath?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }

    private val brandColor = Color.parseColor("#1F3A5F")
    private val name = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 15f * s; typeface = Typeface.DEFAULT_BOLD; color = brandColor
    }
    private val sub = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.5f * s; color = Color.parseColor("#495057") }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E8590C"); strokeWidth = 1.5f * s }
    private val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 7.5f * s; color = Color.parseColor("#868E96") }

    /** Draws the header and returns its bottom y. Without branding only a thin rule is drawn. */
    fun drawHeader(c: Canvas, left: Float, top: Float, width: Float): Float {
        if (branding.isEmpty) return top
        val logoH = 38f * s
        var textLeft = left
        logo?.let { bmp ->
            val w = logoH * bmp.width / bmp.height.coerceAtLeast(1)
            val drawW = w.coerceAtMost(110f * s)
            val drawH = drawW * bmp.height / bmp.width.coerceAtLeast(1)
            c.drawBitmap(bmp, null, RectF(left, top + (logoH - drawH) / 2, left + drawW, top + (logoH + drawH) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            textLeft = left + drawW + 10f * s
        }
        val textW = left + width - textLeft
        var y = top + 13f * s
        if (branding.title.isNotBlank()) {
            c.drawText(ellipsize(branding.title, name, textW), textLeft, y, name)
            y += 11f * s
        }
        if (branding.studioName.isNotBlank() && branding.designerName.isNotBlank()) {
            c.drawText(ellipsize(branding.designerName, sub, textW), textLeft, y, sub); y += 10f * s
        }
        if (branding.contactLine.isNotBlank()) {
            c.drawText(ellipsize(branding.contactLine, sub, textW), textLeft, y, sub); y += 10f * s
        }
        if (branding.address.isNotBlank()) {
            c.drawText(ellipsize(branding.address.replace('\n', ' '), sub, textW), textLeft, y, sub); y += 10f * s
        }
        val bottom = maxOf(top + logoH, y - 4f * s) + 6f * s
        c.drawLine(left, bottom, left + width, bottom, line)
        return bottom + 10f * s
    }

    /** Footer text centred at [baseline]; [right] is e.g. "Page 2". */
    fun drawFooter(c: Canvas, left: Float, baseline: Float, width: Float, right: String) {
        val text = listOf(branding.title, branding.phone, branding.email).filter { it.isNotBlank() }.joinToString("  •  ")
        if (text.isNotBlank()) c.drawText(ellipsize(text, footerPaint, width * 0.75f), left, baseline, footerPaint)
        if (right.isNotBlank()) c.drawText(right, left + width - footerPaint.measureText(right), baseline, footerPaint)
    }

    fun recycle() { logo?.recycle() }

    private fun ellipsize(t: String, p: TextPaint, w: Float) = TextUtils.ellipsize(t, p, w, TextUtils.TruncateAt.END).toString()
}
