package com.vk.interiornotes.design

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Image steps of the floor plan import: clean-up of the saved plan photo and the zoomed per-room crops. */
object PlanImage {

    private fun save(bmp: Bitmap, path: String) {
        FileOutputStream(File(path)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
    }

    private fun lum(c: Int) = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)

    /**
     * Cuts away black bands around the plan (screenshots and phone photos of a printout) and saves the result over
     * [path]. Returns the new width and height.
     */
    fun trimDarkBorders(path: String): Pair<Int, Int>? {
        val bmp = BitmapFactory.decodeFile(path) ?: return null
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        fun rowDark(y: Int): Boolean { var s = 0f; for (x in 0 until w step 2) s += lum(px[y * w + x]); return s / ((w + 1) / 2) < 45f }
        fun colDark(x: Int): Boolean { var s = 0f; for (y in 0 until h step 2) s += lum(px[y * w + x]); return s / ((h + 1) / 2) < 45f }
        var top = 0; while (top < h - 1 && rowDark(top)) top++
        var bottom = h - 1; while (bottom > top && rowDark(bottom)) bottom--
        var left = 0; while (left < w - 1 && colDark(left)) left++
        var right = w - 1; while (right > left && colDark(right)) right--
        val nw = right - left + 1
        val nh = bottom - top + 1
        if (nw < w * 0.2f || nh < h * 0.2f || (nw >= w - 4 && nh >= h - 4)) { bmp.recycle(); return w to h }
        val out = Bitmap.createBitmap(bmp, left, top, nw, nh)
        save(out, path)
        if (out !== bmp) out.recycle()
        bmp.recycle()
        return nw to nh
    }

    /** Turns the plan photo at [path] [degrees] clockwise in place. Returns the new width and height. */
    fun rotate(path: String, degrees: Int): Pair<Int, Int>? {
        val bmp = BitmapFactory.decodeFile(path) ?: return null
        val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
        save(out, path)
        val size = out.width to out.height
        if (out !== bmp) out.recycle()
        bmp.recycle()
        return size
    }

    /** A room's crop for the zoomed read: JPEG bytes and the crop's `[x0, y0, x1, y1]` in image pixels. */
    class Crop(val jpeg: ByteArray, val rect: FloatArray)

    /**
     * One crop per room box (`[x0, y0, x1, y1]` image pixels; null = no crop): the room plus a margin so its walls
     * and doors show, scaled to about [side] px, with the room outlined in magenta.
     */
    fun roomCrops(path: String, boxes: List<FloatArray?>, side: Int = 1024): List<Crop?> {
        val bmp = BitmapFactory.decodeFile(path) ?: return boxes.map { null }
        val w = bmp.width
        val h = bmp.height
        val result = boxes.map { b ->
            if (b == null) return@map null
            runCatching {
                val bw = b[2] - b[0]
                val bh = b[3] - b[1]
                val margin = max(max(bw, bh) * 0.22f, max(w, h) * 0.03f)
                val x0 = max(0, (b[0] - margin).toInt())
                val y0 = max(0, (b[1] - margin).toInt())
                val x1 = min(w, (b[2] + margin).roundToInt())
                val y1 = min(h, (b[3] + margin).roundToInt())
                if (x1 - x0 < 8 || y1 - y0 < 8) return@runCatching null
                val scale = side.toFloat() / max(x1 - x0, y1 - y0)
                val ow = max(1, ((x1 - x0) * scale).roundToInt())
                val oh = max(1, ((y1 - y0) * scale).roundToInt())
                val part = Bitmap.createBitmap(bmp, x0, y0, x1 - x0, y1 - y0)
                val scaled = Bitmap.createScaledBitmap(part, ow, oh, true).copy(Bitmap.Config.ARGB_8888, true)
                if (part !== bmp) part.recycle()
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = Color.MAGENTA
                    strokeWidth = max(2f, side / 400f)
                }
                Canvas(scaled).drawRect((b[0] - x0) * scale, (b[1] - y0) * scale, (b[2] - x0) * scale, (b[3] - y0) * scale, paint)
                val bytes = ByteArrayOutputStream().use { s -> scaled.compress(Bitmap.CompressFormat.JPEG, 90, s); s.toByteArray() }
                scaled.recycle()
                Crop(bytes, floatArrayOf(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat()))
            }.getOrNull()
        }
        bmp.recycle()
        return result
    }
}
