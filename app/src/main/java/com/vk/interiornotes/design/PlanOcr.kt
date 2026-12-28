package com.vk.interiornotes.design

import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.max

/**
 * On-device OCR for floor plans using Google ML Kit (runs 100% offline, no API key or internet).
 * Returns each recognized text line with its bounding box in the original image's pixel coordinates.
 */
object PlanOcr {

    data class TextBox(val text: String, val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
        val cx get() = (x0 + x1) / 2f
        val cy get() = (y0 + y1) / 2f
        val w get() = x1 - x0
        val h get() = y1 - y0
    }

    suspend fun read(path: String, maxSide: Int = 2000): List<TextBox> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return emptyList()
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bm = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return emptyList()
        val sx = bounds.outWidth.toFloat() / bm.width
        val sy = bounds.outHeight.toFloat() / bm.height
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            suspendCancellableCoroutine { cont ->
                client.process(InputImage.fromBitmap(bm, 0))
                    .addOnSuccessListener { result ->
                        val boxes = result.textBlocks.flatMap { block ->
                            block.lines.mapNotNull { line ->
                                val r = line.boundingBox ?: return@mapNotNull null
                                val t = line.text.trim()
                                if (t.isBlank()) null
                                else TextBox(t, r.left * sx, r.top * sy, r.right * sx, r.bottom * sy)
                            }
                        }
                        if (cont.isActive) cont.resume(boxes)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(emptyList())
                    }
            }
        } finally {
            bm.recycle()
            client.close()
        }
    }
}
