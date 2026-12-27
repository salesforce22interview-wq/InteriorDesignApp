package com.vk.interiornotes.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

class PhotoStore(private val context: Context) {

    private val photoDir = File(context.filesDir, "photos").apply { mkdirs() }

    /** A temp file + content Uri the system camera app can write into. */
    fun newCaptureTarget(): Pair<File, Uri> {
        val dir = File(context.cacheDir, "capture").apply { mkdirs() }
        val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        return file to FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    data class Imported(val path: String, val width: Int, val height: Int)

    /**
     * Copies a photo into app storage upright (EXIF rotation applied) and downscaled to at most [maxSide]
     * pixels, so sketch coordinates always match the stored image.
     */
    fun import(uri: Uri, maxSide: Int = 2400): Imported? {
        val bmp = decodeUpright(uri, maxSide) ?: return null
        val file = File(photoDir, "${UUID.randomUUID()}.jpg")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        val result = Imported(file.absolutePath, bmp.width, bmp.height)
        bmp.recycle()
        return result
    }

    /** Saves a picked logo as PNG (keeps transparency), at most [maxSide] px. */
    fun importLogo(uri: Uri, dest: File, maxSide: Int = 600): Boolean {
        val bmp = decodeUpright(uri, maxSide) ?: return false
        dest.parentFile?.mkdirs()
        FileOutputStream(dest).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return true
    }

    /**
     * Straightens a tilted wall photo by warping the 4 corner points (TL, TR, BR, BL in image pixel coords)
     * into an upright rectangle, saving a new photo file.
     */
    fun flattenPerspective(sourcePath: String, corners: List<Pair<Float, Float>>): Imported? {
        if (corners.size != 4) return null
        val src = BitmapFactory.decodeFile(sourcePath) ?: return null
        fun dist(a: Pair<Float, Float>, b: Pair<Float, Float>) =
            kotlin.math.hypot((a.first - b.first).toDouble(), (a.second - b.second).toDouble()).toFloat()
        val outW = max(dist(corners[0], corners[1]), dist(corners[3], corners[2])).roundToInt().coerceIn(200, 2400)
        val outH = max(dist(corners[0], corners[3]), dist(corners[1], corners[2])).roundToInt().coerceIn(200, 2400)
        val srcPts = floatArrayOf(
            corners[0].first, corners[0].second,
            corners[1].first, corners[1].second,
            corners[2].first, corners[2].second,
            corners[3].first, corners[3].second,
        )
        val dstPts = floatArrayOf(0f, 0f, outW.toFloat(), 0f, outW.toFloat(), outH.toFloat(), 0f, outH.toFloat())
        val m = Matrix()
        if (!m.setPolyToPoly(srcPts, 0, dstPts, 0, 4)) {
            src.recycle()
            return null
        }
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.drawBitmap(src, m, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG))
        src.recycle()
        val file = File(photoDir, "${UUID.randomUUID()}.jpg")
        FileOutputStream(file).use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        out.recycle()
        return Imported(file.absolutePath, outW, outH)
    }

    /** Decodes any image Uri (JPEG, PNG, WebP, HEIC, GIF, BMP...) upright and downscaled to [maxSide]. */
    private fun decodeUpright(uri: Uri, maxSide: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                val src = ImageDecoder.createSource(context.contentResolver, uri)
                return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val longest = max(w, h)
                    if (longest > maxSide) {
                        val s = maxSide.toFloat() / longest
                        decoder.setTargetSize((w * s).roundToInt().coerceAtLeast(1), (h * s).roundToInt().coerceAtLeast(1))
                    }
                }
            }
        }
        return decodeLegacy(uri, maxSide)
    }

    private fun decodeLegacy(uri: Uri, maxSide: Int): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = resolver.openInputStream(uri) ?: return null
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null

        val rotation = runCatching {
            resolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            }
        }.getOrNull() ?: 0f

        val longest = max(bmp.width, bmp.height)
        val scale = if (longest > maxSide) maxSide.toFloat() / longest else 1f
        if (rotation != 0f || scale != 1f) {
            val m = Matrix().apply { postScale(scale, scale); postRotate(rotation) }
            val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (out != bmp) bmp.recycle()
            bmp = out
        }
        return bmp
    }

    companion object {
        /** Decodes a stored photo, sampled down so its longest side is at most [maxSide]. */
        fun load(path: String, maxSide: Int): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0) return null
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
}
