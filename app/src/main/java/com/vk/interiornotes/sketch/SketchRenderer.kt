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
        pending.clear()
        overlays.clear()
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
        placeLabels(canvas)
        overlays.forEach { it(canvas) }
        overlays.clear()
    }

    /** Selection handles and "+" hints, drawn after labels so they are always grabbable. */
    private val overlays = mutableListOf<(Canvas) -> Unit>()

    /**
     * Labels are collected while drawing and placed last, so lines never cross them and no label hides another.
     * [slideX]/[slideY] is the direction a label may move (along its dimension line) to find a free spot.
     */
    private class PendingLabel(
        val text: String, val x: Float, val y: Float, val color: Int, val anchorCenter: Boolean,
        val small: Boolean, val slideX: Float, val slideY: Float, val maxSlide: Float, val priority: Int,
    )

    private val pending = mutableListOf<PendingLabel>()

    private fun queueLabel(
        text: String, x: Float, y: Float, color: Int, anchorCenter: Boolean, small: Boolean = false,
        slideX: Float = 0f, slideY: Float = 1f, maxSlide: Float = Float.MAX_VALUE, priority: Int = 1,
    ) {
        pending += PendingLabel(text, x, y, color, anchorCenter, small, slideX, slideY, maxSlide, priority)
    }

    private fun labelBox(label: String, x: Float, y: Float, anchorCenter: Boolean, small: Boolean): RectF {
        text.textSize = if (small) dp(11f) else dp(13f)
        val w = text.measureText(label)
        val fm = text.fontMetrics
        val h = fm.descent - fm.ascent
        val pad = dp(4f)
        val left = if (anchorCenter) x - w / 2 - pad else x
        val top = if (anchorCenter) y - h / 2 - pad / 2 else y
        return RectF(left, top, left + w + 2 * pad, top + h + pad)
    }

    private fun placeLabels(canvas: Canvas) {
        val placed = mutableListOf<RectF>()
        val margin = dp(2f)
        fun overlaps(r: RectF) = placed.any { RectF.intersects(it, RectF(r.left - margin, r.top - margin, r.right + margin, r.bottom + margin)) }
        for (l in pending.sortedBy { it.priority }) {
            val base = labelBox(l.text, l.x, l.y, l.anchorCenter, l.small)
            val len = hypot(l.slideX, l.slideY).coerceAtLeast(0.001f)
            val ux = l.slideX / len
            val uy = l.slideY / len
            // Step by the label's own extent along the slide direction so neighbours stop touching.
            val step = kotlin.math.abs(ux) * base.width() + kotlin.math.abs(uy) * base.height() + dp(3f)
            val px = -uy
            val py = ux
            val pStep = kotlin.math.abs(px) * base.width() + kotlin.math.abs(py) * base.height() + dp(3f)
            var chosen: RectF? = null
            val candidates = buildList {
                add(0f to 0f)
                for (k in 1..6) {
                    val d = step * k
                    if (d <= l.maxSlide) { add(d to 0f); add(-d to 0f) }
                }
                for (k in 1..3) { add(0f to pStep * k); add(0f to -pStep * k) }
            }
            for ((along, across) in candidates) {
                val r = RectF(base)
                r.offset(ux * along + px * across, uy * along + py * across)
                if (!overlaps(r)) { chosen = r; break }
            }
            val box = chosen ?: base
            placed += box
            drawLabelAt(canvas, l.text, box, l.color, l.small)
        }
        pending.clear()
    }

    private fun drawLabelAt(canvas: Canvas, label: String, box: RectF, color: Int, small: Boolean) {
        text.textSize = if (small) dp(11f) else dp(13f)
        val fm = text.fontMetrics
        val pad = dp(4f)
        fill.color = Color.argb(240, 255, 255, 255)
        canvas.drawRoundRect(box, dp(4f), dp(4f), fill)
        stroke.color = color
        stroke.strokeWidth = dp(1f)
        stroke.pathEffect = null
        canvas.drawRoundRect(box, dp(4f), dp(4f), stroke)
        text.color = color
        canvas.drawText(label, box.left + pad, box.top + pad / 2 - fm.ascent, text)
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
            queueLabel(tag, x, y, if (selected) selectedColor else shapeColor, anchorCenter = false, small = true,
                slideX = 0f, slideY = 1f, maxSlide = (t.sy(bb[3]) - t.sy(bb[1])).coerceAtLeast(0f), priority = 2)
        }

        if (selected) {
            if (hints) {
                for (i in 0 until s.edgeCount) {
                    if (s.edgeSizes.containsKey(i)) continue
                    val (a, b) = s.edge(i)
                    overlays += { c -> drawPlusHint(c, t.sx((a.x + b.x) / 2), t.sy((a.y + b.y) / 2)) }
                }
            }
            val box = Geometry.isAxisBox(s.points)
            if (box || s.points.size <= 10) for (p in s.points) overlays += { c -> drawHandle(c, t.sx(p.x), t.sy(p.y)) }
            if (s.closed && !box) {
                // Resize frame: dashed bounding box with square corner handles.
                val bb = Geometry.bounds(s.points)
                overlays += { c ->
                    stroke.color = selectedColor
                    stroke.strokeWidth = dp(1.2f)
                    stroke.pathEffect = DashPathEffect(floatArrayOf(dp(6f), dp(5f)), 0f)
                    c.drawRect(t.sx(bb[0]), t.sy(bb[1]), t.sx(bb[2]), t.sy(bb[3]), stroke)
                    stroke.pathEffect = null
                    for ((x, y) in listOf(bb[0] to bb[1], bb[2] to bb[1], bb[2] to bb[3], bb[0] to bb[3])) {
                        drawSquareHandle(c, t.sx(x), t.sy(y))
                    }
                }
            }
        }
    }

    private fun drawSquareHandle(canvas: Canvas, x: Float, y: Float) {
        val r = dp(7f)
        fill.color = selectedColor
        canvas.drawRect(x - r, y - r, x + r, y + r, fill)
        stroke.color = Color.WHITE
        stroke.strokeWidth = dp(2f)
        stroke.pathEffect = null
        canvas.drawRect(x - r, y - r, x + r, y + r, stroke)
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
        queueLabel(label, (ax + bx) / 2 + nx * off, (ay + by) / 2 + ny * off, dimColor, anchorCenter = true,
            slideX = bx - ax, slideY = by - ay, maxSlide = hypot(bx - ax, by - ay) / 2f)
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
        queueLabel(d.size?.display() ?: "?", (ax + bx) / 2, (ay + by) / 2, color, anchorCenter = true,
            slideX = bx - ax, slideY = by - ay, maxSlide = len / 2f)
        if (selected) {
            overlays += { c -> drawHandle(c, ax, ay) }
            overlays += { c -> drawHandle(c, bx, by) }
        }
    }

    private fun drawText(canvas: Canvas, el: TextEl, t: ViewTransform, selected: Boolean) {
        // User-placed notes stay where they were put; other labels move around them.
        queueLabel(el.text, t.sx(el.at.x), t.sy(el.at.y), if (selected) selectedColor else Color.parseColor("#212529"),
            anchorCenter = true, maxSlide = 0f, priority = 0)
    }

    private fun drawMarker(canvas: Canvas, m: MarkerEl, t: ViewTransform, selected: Boolean) {
        val cx = t.sx(m.at.x)
        val cy = t.sy(m.at.y)
        val r = dp(13f)
        val bg = Color.parseColor(m.kind.colorHex)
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
        val tw = text.measureText(m.kind.code)
        val fm = text.fontMetrics
        canvas.drawText(m.kind.code, cx - tw / 2, cy - (fm.ascent + fm.descent) / 2, text)
        if (m.note.isNotBlank()) {
            queueLabel(m.note, cx, cy + r + dp(12f), bg, anchorCenter = true, small = true, slideX = 0f, slideY = 1f, priority = 2)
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
