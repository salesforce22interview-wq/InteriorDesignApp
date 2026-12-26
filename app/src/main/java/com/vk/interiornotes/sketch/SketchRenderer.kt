package com.vk.interiornotes.sketch

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.hypot

/** Maps page coordinates to canvas pixels: screen = page * scale + (dx, dy). */
data class ViewTransform(val scale: Float, val dx: Float, val dy: Float) {
    fun sx(x: Float) = x * scale + dx
    fun sy(y: Float) = y * scale + dy
    fun toPage(x: Float, y: Float) = Pt((x - dx) / scale, (y - dy) / scale)

    companion object {
        /** Fits a page of [pageW] x [pageH] centred inside [viewW] x [viewH] with [padding] pixels around it. */
        fun fit(pageW: Float, pageH: Float, viewW: Float, viewH: Float, padding: Float = 0f): ViewTransform {
            val availW = (viewW - 2 * padding).coerceAtLeast(1f)
            val availH = (viewH - 2 * padding).coerceAtLeast(1f)
            val s = minOf(availW / pageW, availH / pageH)
            return ViewTransform(s, (viewW - pageW * s) / 2f, (viewH - pageH * s) / 2f)
        }
    }
}

data class Selection(val elementId: String? = null)

/**
 * Draws a [Drawing] onto an android [Canvas]. Stroke widths and text sizes are in screen units ([density]
 * pixels per dp) so they stay readable at any zoom level.
 */
class SketchRenderer(private val density: Float) {

    private fun dp(v: Float) = v * density

    private val shapeColor = Color.parseColor("#1F3A5F")
    private val selectedColor = Color.parseColor("#E8590C")
    private val dimColor = Color.parseColor("#C2255C")
    private val inkColor = Color.parseColor("#E03131")

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(13f)
        isFakeBoldText = true
    }
    private val gridPaint = Paint().apply {
        color = Color.parseColor("#E3EAF2")
        strokeWidth = 1f
    }

    fun draw(
        canvas: Canvas,
        drawing: Drawing,
        photo: Bitmap?,
        t: ViewTransform,
        selection: Selection = Selection(),
        showEditHints: Boolean = false,
    ) {
        drawBackground(canvas, drawing, photo, t)
        for (el in drawing.elements) {
            val selected = el.id == selection.elementId
            when (el) {
                is ShapeEl -> drawShape(canvas, el, t, selected, showEditHints)
                is DimensionEl -> drawDimension(canvas, el, t, selected)
                is TextEl -> drawText(canvas, el, t, selected)
                is InkEl -> drawInk(canvas, el, t, selected)
                is MarkerEl -> drawMarker(canvas, el, t, selected)
            }
        }
    }

    private fun drawBackground(canvas: Canvas, drawing: Drawing, photo: Bitmap?, t: ViewTransform) {
        val page = RectF(t.sx(0f), t.sy(0f), t.sx(drawing.width), t.sy(drawing.height))
        if (photo != null) {
            canvas.drawBitmap(photo, null, page, Paint(Paint.FILTER_BITMAP_FLAG))
            if (drawing.photoFade > 0f) {
                fill.color = Color.argb((drawing.photoFade.coerceIn(0f, 1f) * 255).toInt(), 255, 255, 255)
                canvas.drawRect(page, fill)
            }
            return
        }
        fill.color = Color.WHITE
        canvas.drawRect(page, fill)
        val step = 50f
        var x = step
        while (x < drawing.width) {
            canvas.drawLine(t.sx(x), page.top, t.sx(x), page.bottom, gridPaint); x += step
        }
        var y = step
        while (y < drawing.height) {
            canvas.drawLine(page.left, t.sy(y), page.right, t.sy(y), gridPaint); y += step
        }
    }

    private fun pathOf(points: List<Pt>, closed: Boolean, t: ViewTransform): Path {
        val path = Path()
        points.forEachIndexed { i, p ->
            if (i == 0) path.moveTo(t.sx(p.x), t.sy(p.y)) else path.lineTo(t.sx(p.x), t.sy(p.y))
        }
        if (closed) path.close()
        return path
    }

    private fun strokeWithHalo(canvas: Canvas, path: Path, color: Int, width: Float) {
        stroke.pathEffect = null
        stroke.color = Color.argb(170, 255, 255, 255)
        stroke.strokeWidth = width + dp(2.5f)
        canvas.drawPath(path, stroke)
        stroke.color = color
        stroke.strokeWidth = width
        canvas.drawPath(path, stroke)
    }

    private fun fillFor(label: String): Int? {
        val l = label.lowercase()
        return when {
            "window" in l -> Color.argb(70, 116, 192, 252)
            "door" in l -> Color.argb(60, 160, 82, 45)
            else -> null
        }
    }

    private fun drawShape(canvas: Canvas, s: ShapeEl, t: ViewTransform, selected: Boolean, hints: Boolean) {
        if (s.points.isEmpty()) return
        val path = pathOf(s.points, s.closed, t)
        if (s.closed) fillFor(s.label)?.let { fill.color = it; canvas.drawPath(path, fill) }
        strokeWithHalo(canvas, path, if (selected) selectedColor else shapeColor, dp(2.5f))

        for (i in 0 until s.edgeCount) {
            val size = s.edgeSizes[i] ?: continue
            val (a, b) = s.edge(i)
            drawEdgeSize(canvas, s, a, b, size.display(), t)
        }

        val areaText = s.areaSqFt()?.let { "%.1f sq.ft".format(it) }
        val tag = listOfNotNull(s.label.takeIf { it.isNotBlank() }, areaText).joinToString(" • ")
        if (tag.isNotBlank()) {
            val bb = Geometry.bounds(s.points)
            val x = t.sx(bb[0]) + dp(6f)
            val y = t.sy(bb[1]) + dp(6f)
            drawLabelBox(canvas, tag, x, y, if (selected) selectedColor else shapeColor, anchorCenter = false, small = true)
        }

        if (selected) {
            if (hints) {
                for (i in 0 until s.edgeCount) {
                    if (s.edgeSizes.containsKey(i)) continue
                    val (a, b) = s.edge(i)
                    drawPlusHint(canvas, t.sx((a.x + b.x) / 2), t.sy((a.y + b.y) / 2))
                }
            }
            for (p in s.points) drawHandle(canvas, t.sx(p.x), t.sy(p.y))
        }
    }

    /** Outward unit normal (screen space) for the edge a->b of [shape]. */
    private fun outwardNormal(shape: ShapeEl, ax: Float, ay: Float, bx: Float, by: Float): Pair<Float, Float> {
        val dx = bx - ax
        val dy = by - ay
        val len = hypot(dx, dy).coerceAtLeast(0.001f)
        val clockwise = !shape.closed || Geometry.signedArea(shape.points) > 0
        return if (clockwise) (dy / len) to (-dx / len) else (-dy / len) to (dx / len)
    }

    private fun drawEdgeSize(canvas: Canvas, shape: ShapeEl, a: Pt, b: Pt, label: String, t: ViewTransform) {
        val ax = t.sx(a.x); val ay = t.sy(a.y)
        val bx = t.sx(b.x); val by = t.sy(b.y)
        val (nx, ny) = outwardNormal(shape, ax, ay, bx, by)
        val off = dp(16f)
        val gap = dp(3f)
        stroke.color = dimColor
        stroke.strokeWidth = dp(1.2f)
        stroke.pathEffect = null
        canvas.drawLine(ax + nx * gap, ay + ny * gap, ax + nx * (off + gap), ay + ny * (off + gap), stroke)
        canvas.drawLine(bx + nx * gap, by + ny * gap, bx + nx * (off + gap), by + ny * (off + gap), stroke)
        drawArrowLine(canvas, ax + nx * off, ay + ny * off, bx + nx * off, by + ny * off)
        drawLabelBox(canvas, label, (ax + bx) / 2 + nx * off, (ay + by) / 2 + ny * off, dimColor, anchorCenter = true)
    }

    private fun drawDimension(canvas: Canvas, d: DimensionEl, t: ViewTransform, selected: Boolean) {
        val ax = t.sx(d.a.x); val ay = t.sy(d.a.y)
        val bx = t.sx(d.b.x); val by = t.sy(d.b.y)
        val len = hypot(bx - ax, by - ay).coerceAtLeast(0.001f)
        val nx = -(by - ay) / len * dp(6f)
        val ny = (bx - ax) / len * dp(6f)
        val color = if (selected) selectedColor else dimColor
        stroke.color = color
        stroke.strokeWidth = dp(1.4f)
        stroke.pathEffect = null
        canvas.drawLine(ax - nx, ay - ny, ax + nx, ay + ny, stroke)
        canvas.drawLine(bx - nx, by - ny, bx + nx, by + ny, stroke)
        drawArrowLine(canvas, ax, ay, bx, by, color)
        drawLabelBox(canvas, d.size?.display() ?: "?", (ax + bx) / 2, (ay + by) / 2, color, anchorCenter = true)
        if (selected) {
            drawHandle(canvas, ax, ay)
            drawHandle(canvas, bx, by)
        }
    }

    private fun drawText(canvas: Canvas, el: TextEl, t: ViewTransform, selected: Boolean) {
        drawLabelBox(
            canvas, el.text, t.sx(el.at.x), t.sy(el.at.y),
            if (selected) selectedColor else Color.parseColor("#212529"), anchorCenter = true,
        )
    }

    private fun drawMarker(canvas: Canvas, m: MarkerEl, t: ViewTransform, selected: Boolean) {
        val cx = t.sx(m.at.x)
        val cy = t.sy(m.at.y)
        val r = dp(13f)
        val bg = Color.parseColor(m.type.colorHex)
        fill.color = Color.WHITE
        canvas.drawCircle(cx, cy, r + dp(2.5f), fill)
        fill.color = bg
        canvas.drawCircle(cx, cy, r, fill)
        if (selected) {
            stroke.color = selectedColor
            stroke.strokeWidth = dp(2.5f)
            stroke.pathEffect = null
            canvas.drawCircle(cx, cy, r + dp(3.5f), stroke)
        }
        text.textSize = dp(9.5f)
        text.color = Color.WHITE
        val tw = text.measureText(m.type.code)
        val fm = text.fontMetrics
        canvas.drawText(m.type.code, cx - tw / 2, cy - (fm.ascent + fm.descent) / 2, text)
        if (m.note.isNotBlank()) {
            drawLabelBox(canvas, m.note, cx, cy + r + dp(12f), bg, anchorCenter = true, small = true)
        }
    }

    private fun drawInk(canvas: Canvas, el: InkEl, t: ViewTransform, selected: Boolean) {
        if (el.points.size < 2) return
        strokeWithHalo(canvas, pathOf(el.points, false, t), if (selected) selectedColor else inkColor, dp(3f))
    }

    private fun drawArrowLine(canvas: Canvas, ax: Float, ay: Float, bx: Float, by: Float, color: Int = dimColor) {
        stroke.color = color
        stroke.strokeWidth = dp(1.4f)
        canvas.drawLine(ax, ay, bx, by, stroke)
        val len = hypot(bx - ax, by - ay)
        if (len < dp(24f)) return
        val ux = (bx - ax) / len
        val uy = (by - ay) / len
        val head = dp(7f)
        val w = dp(3.5f)
        fill.color = color
        for ((px, py, dir) in listOf(Triple(ax, ay, 1f), Triple(bx, by, -1f))) {
            val path = Path()
            path.moveTo(px, py)
            path.lineTo(px + ux * head * dir - uy * w, py + uy * head * dir + ux * w)
            path.lineTo(px + ux * head * dir + uy * w, py + uy * head * dir - ux * w)
            path.close()
            canvas.drawPath(path, fill)
        }
    }

    private fun drawLabelBox(
        canvas: Canvas,
        label: String,
        x: Float,
        y: Float,
        color: Int,
        anchorCenter: Boolean,
        small: Boolean = false,
    ) {
        text.textSize = if (small) dp(11f) else dp(13f)
        val w = text.measureText(label)
        val fm = text.fontMetrics
        val h = fm.descent - fm.ascent
        val pad = dp(4f)
        val left = if (anchorCenter) x - w / 2 - pad else x
        val top = if (anchorCenter) y - h / 2 - pad / 2 else y
        val box = RectF(left, top, left + w + 2 * pad, top + h + pad)
        fill.color = Color.argb(235, 255, 255, 255)
        canvas.drawRoundRect(box, dp(4f), dp(4f), fill)
        stroke.color = color
        stroke.strokeWidth = dp(1f)
        stroke.pathEffect = null
        canvas.drawRoundRect(box, dp(4f), dp(4f), stroke)
        text.color = color
        canvas.drawText(label, box.left + pad, box.top + pad / 2 - fm.ascent, text)
    }

    private fun drawHandle(canvas: Canvas, x: Float, y: Float) {
        fill.color = Color.WHITE
        canvas.drawCircle(x, y, dp(7f), fill)
        stroke.color = selectedColor
        stroke.strokeWidth = dp(2f)
        stroke.pathEffect = null
        canvas.drawCircle(x, y, dp(7f), stroke)
    }

    private fun drawPlusHint(canvas: Canvas, x: Float, y: Float) {
        fill.color = selectedColor
        canvas.drawCircle(x, y, dp(10f), fill)
        stroke.color = Color.WHITE
        stroke.strokeWidth = dp(2f)
        stroke.pathEffect = null
        canvas.drawLine(x - dp(5f), y, x + dp(5f), y, stroke)
        canvas.drawLine(x, y - dp(5f), x, y + dp(5f), stroke)
    }

    // ---- Overlays for shapes that are still being drawn (screen coordinates already transformed) ----

    fun drawPreviewPolyline(canvas: Canvas, points: List<Pt>, closed: Boolean, t: ViewTransform, dashed: Boolean) {
        if (points.size < 2) return
        val path = pathOf(points, closed, t)
        stroke.color = selectedColor
        stroke.strokeWidth = dp(2.5f)
        stroke.pathEffect = if (dashed) DashPathEffect(floatArrayOf(dp(8f), dp(6f)), 0f) else null
        canvas.drawPath(path, stroke)
        stroke.pathEffect = null
    }

    fun drawPreviewPoints(canvas: Canvas, points: List<Pt>, t: ViewTransform) {
        points.forEachIndexed { i, p ->
            fill.color = if (i == 0) Color.parseColor("#2F9E44") else selectedColor
            canvas.drawCircle(t.sx(p.x), t.sy(p.y), dp(if (i == 0) 8f else 5f), fill)
        }
    }

    fun drawPreviewDimension(canvas: Canvas, a: Pt, b: Pt, t: ViewTransform) {
        drawArrowLine(canvas, t.sx(a.x), t.sy(a.y), t.sx(b.x), t.sy(b.y), selectedColor)
    }

    fun drawPreviewInk(canvas: Canvas, points: List<Pt>, t: ViewTransform, color: Int = inkColor) {
        if (points.size < 2) return
        stroke.color = color
        stroke.strokeWidth = dp(3f)
        stroke.pathEffect = null
        canvas.drawPath(pathOf(points, false, t), stroke)
    }
}
