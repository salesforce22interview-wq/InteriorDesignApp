package com.vk.interiornotes.design

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Draws a [RoomDesign] as a shaded, to-scale 3D view or a dimensioned top (plan) view on an android Canvas. */
class DesignRenderer(private val density: Float) {

    private fun dp(v: Float) = v * density

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bitmaps = mutableMapOf<String, Bitmap?>()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#212529") }
    private val accent = Color.parseColor("#E8590C")
    private val wallColor = Color.parseColor("#EFE9E1")
    private val floorColor = Color.parseColor("#D8C7AE")
    private val edgeColor = Color.parseColor("#5C4B3B")

    private fun safeColor(hex: String?, fallback: Int): Int =
        hex?.let { runCatching { Color.parseColor(it) }.getOrNull() } ?: fallback

    enum class Detail { NONE, SHUTTERS, LOFT_SHUTTERS, DRAWERS, ONE_DRAWER, MIRROR_GLASS, FLUTED, ROLLER, PROFILE_GLASS }

    private class Part(val box: Box3, val color: Int, val item: DesignItem, val detail: Detail = Detail.NONE, val outline: List<Float>? = null)

    // ---------------------------------------------------------------- 3D

    private class View3D(d: RoomDesign, yawDeg: Float, pitchDeg: Float, val bounds: RectF, pad: Float) {
        val cx = d.width / 2
        val cy = d.depth / 2
        val sinY = sin(Math.toRadians(yawDeg.toDouble())).toFloat()
        val cosY = cos(Math.toRadians(yawDeg.toDouble())).toFloat()
        val sinP = sin(Math.toRadians(pitchDeg.toDouble())).toFloat()
        val cosP = cos(Math.toRadians(pitchDeg.toDouble())).toFloat()
        var scale = 1f
        var ox = 0f
        var oy = 0f

        init {
            var minU = Float.MAX_VALUE; var maxU = -Float.MAX_VALUE; var minV = Float.MAX_VALUE; var maxV = -Float.MAX_VALUE
            for (x in floatArrayOf(0f, d.width)) for (y in floatArrayOf(0f, d.depth)) for (z in floatArrayOf(0f, d.height)) {
                val u = u(x, y); val v = v(x, y, z)
                minU = min(minU, u); maxU = max(maxU, u); minV = min(minV, v); maxV = max(maxV, v)
            }
            scale = min((bounds.width() - 2 * pad) / (maxU - minU), (bounds.height() - 2 * pad) / (maxV - minV))
            ox = bounds.centerX() - (minU + maxU) / 2 * scale
            oy = bounds.centerY() - (minV + maxV) / 2 * scale
        }

        private fun u(x: Float, y: Float) = (x - cx) * cosY - (y - cy) * sinY
        private fun v(x: Float, y: Float, z: Float) = ((x - cx) * sinY + (y - cy) * cosY) * sinP - z * cosP
        fun depth(x: Float, y: Float, z: Float) = ((x - cx) * sinY + (y - cy) * cosY) * cosP + z * sinP
        fun pt(x: Float, y: Float, z: Float) = PointF(ox + u(x, y) * scale, oy + v(x, y, z) * scale)
        fun visible(nx: Float, ny: Float, nz: Float) = (nx * sinY + ny * cosY) * cosP + nz * sinP > 1e-4f

        /** World direction in which depth grows (towards the viewer). */
        val g = floatArrayOf(sinY * cosP, cosY * cosP, sinP)
    }

    /** The walls (and their units) a 3D view from [yawDeg] / [pitchDeg] shows, e.g. "Wall A (Back) & Wall D (Left)". */
    fun wallsInView(d: RoomDesign, yawDeg: Float, pitchDeg: Float): String {
        val v = View3D(d, yawDeg, pitchDeg, RectF(0f, 0f, 100f, 100f), 0f)
        return Wall.entries.filter { facesCamera(v, it) }.sortedBy { "ABCD".indexOf(SketchSync.titleFor(it)[5]) }
            .joinToString(" & ") { SketchSync.titleFor(it) }
    }

    /** Whether [wall]'s inner face looks towards the camera, i.e. it is one of the walls drawn in the cut-away view. */
    private fun facesCamera(v: View3D, wall: Wall): Boolean = when (wall) {
        Wall.BACK -> v.visible(0f, 1f, 0f)
        Wall.FRONT -> v.visible(0f, -1f, 0f)
        Wall.LEFT -> v.visible(1f, 0f, 0f)
        Wall.RIGHT -> v.visible(-1f, 0f, 0f)
    }

    fun draw3D(canvas: Canvas, d: RoomDesign, bounds: RectF, yawDeg: Float, pitchDeg: Float, selectedId: String?, feet: Boolean) {
        val v = View3D(d, yawDeg, pitchDeg, bounds, dp(24f))
        canvas.save()
        canvas.clipRect(bounds)

        // Floor with 600 mm tiles.
        val floor = poly(v, listOf(floatArrayOf(0f, 0f, 0f), floatArrayOf(d.width, 0f, 0f), floatArrayOf(d.width, d.depth, 0f), floatArrayOf(0f, d.depth, 0f)))
        fill.color = safeColor(d.floorColor, floorColor)
        canvas.drawPath(floor, fill)
        stroke.color = Color.argb(50, 92, 75, 59); stroke.strokeWidth = dp(0.7f); stroke.pathEffect = null
        var t = 600f
        while (t < d.width) { line(canvas, v.pt(t, 0f, 0f), v.pt(t, d.depth, 0f)); t += 600f }
        t = 600f
        while (t < d.depth) { line(canvas, v.pt(0f, t, 0f), v.pt(d.width, t, 0f)); t += 600f }

        // Far walls only (their inner face looks at the camera), so the room reads like a cut-away.
        val walls = listOf(
            Triple(floatArrayOf(0f, 1f, 0f), listOf(floatArrayOf(0f, 0f, 0f), floatArrayOf(d.width, 0f, 0f), floatArrayOf(d.width, 0f, d.height), floatArrayOf(0f, 0f, d.height)), Wall.BACK),
            Triple(floatArrayOf(0f, -1f, 0f), listOf(floatArrayOf(0f, d.depth, 0f), floatArrayOf(d.width, d.depth, 0f), floatArrayOf(d.width, d.depth, d.height), floatArrayOf(0f, d.depth, d.height)), Wall.FRONT),
            Triple(floatArrayOf(1f, 0f, 0f), listOf(floatArrayOf(0f, 0f, 0f), floatArrayOf(0f, d.depth, 0f), floatArrayOf(0f, d.depth, d.height), floatArrayOf(0f, 0f, d.height)), Wall.LEFT),
            Triple(floatArrayOf(-1f, 0f, 0f), listOf(floatArrayOf(d.width, 0f, 0f), floatArrayOf(d.width, d.depth, 0f), floatArrayOf(d.width, d.depth, d.height), floatArrayOf(d.width, 0f, d.height)), Wall.RIGHT),
        )
        val wallLabels = mutableListOf<Pair<String, PointF>>()
        for ((n, corners, wall) in walls) {
            if (!v.visible(n[0], n[1], n[2])) continue
            if (wall in d.openWalls) {
                wallLabels += "${wall.label}: open" to v.pt((corners[0][0] + corners[1][0]) / 2, (corners[0][1] + corners[1][1]) / 2, 0f)
                continue
            }
            fill.color = shade(safeColor(d.wallColor, wallColor), n)
            canvas.drawPath(poly(v, corners), fill)
            stroke.color = Color.argb(120, 92, 75, 59); stroke.strokeWidth = dp(1f)
            canvas.drawPath(poly(v, corners), stroke)
            for (o in d.openings) if (o.wall == wall) drawOpening3D(canvas, v, d, o, n)
            val mid = corners.fold(floatArrayOf(0f, 0f, 0f)) { a, c -> floatArrayOf(a[0] + c[0] / 4, a[1] + c[1] / 4, a[2] + c[2] / 4) }
            wallLabels += "${wall.label} ${formatLen(d.wallLength(wall), feet)}" to v.pt(mid[0], mid[1], d.height * 0.92f)
        }
        stroke.color = edgeColor; stroke.strokeWidth = dp(1.4f)
        canvas.drawPath(floor, stroke)

        // Units on the cut-away near walls would float in front of the walls in view, so only the walls
        // facing the camera show their units (plus the selected one, so it never vanishes while editing).
        val shown = d.items.filter { facesCamera(v, it.wall) || it.id == selectedId }
        val parts = parts(d.copy(items = shown))
        for (p in orderParts(parts, v)) drawPart(canvas, v, p, p.item.id == selectedId)

        val placed = mutableListOf<RectF>()
        for ((label, at) in wallLabels) placeLabel(canvas, label, at.x, at.y, Color.parseColor("#6C757D"), placed, small = true)
        for (item in shown) {
            val b = d.box(item)
            val at = v.pt(b.x + b.w / 2, b.y + b.d / 2, b.z2)
            placeLabel(canvas, item.labelWithSize, at.x, at.y - dp(10f),
                if (item.id == selectedId) accent else Color.parseColor("#343A40"), placed, small = true)
        }
        d.items.firstOrNull { it.id == selectedId }?.let { sel ->
            for (h in handles3D(d, sel, bounds, yawDeg, pitchDeg)) {
                fill.color = Color.WHITE
                canvas.drawCircle(h.at.x, h.at.y, dp(8f), fill)
                stroke.color = accent
                stroke.strokeWidth = dp(2.4f)
                stroke.pathEffect = null
                canvas.drawCircle(h.at.x, h.at.y, dp(8f), stroke)
            }
        }
        canvas.restore()
    }

    enum class Handle3DKind { LENGTH, DEPTH, HEIGHT }

    /**
     * A drag handle on a selected unit in the 3D view. [at] is where it sits on screen; [dx], [dy] is how far the
     * screen moves per millimetre along that handle's world axis, so a finger movement can be turned into mm.
     */
    class Handle3D(val kind: Handle3DKind, val at: PointF, val dx: Float, val dy: Float)

    /** The three handles of [item]: length at its far end along the wall, depth at its room-facing face, height on top. */
    fun handles3D(d: RoomDesign, item: DesignItem, bounds: RectF, yawDeg: Float, pitchDeg: Float): List<Handle3D> {
        val v = View3D(d, yawDeg, pitchDeg, bounds, dp(24f))
        val b = d.box(item)
        val cx = b.x + b.w / 2
        val cy = b.y + b.d / 2
        val zm = b.z + b.h / 2
        // Length runs along the wall; depth points into the room. Each entry: anchor point, unit direction.
        val (len, dep) = when (item.wall) {
            Wall.BACK -> Triple(b.x2, cy, zm) to Triple(cx, b.y2, zm)
            Wall.FRONT -> Triple(b.x2, cy, zm) to Triple(cx, b.y, zm)
            Wall.LEFT -> Triple(cx, b.y2, zm) to Triple(b.x2, cy, zm)
            Wall.RIGHT -> Triple(cx, b.y2, zm) to Triple(b.x, cy, zm)
        }
        val lenDir = if (item.wall.alongX) floatArrayOf(1f, 0f, 0f) else floatArrayOf(0f, 1f, 0f)
        val depDir = when (item.wall) {
            Wall.BACK -> floatArrayOf(0f, 1f, 0f)
            Wall.FRONT -> floatArrayOf(0f, -1f, 0f)
            Wall.LEFT -> floatArrayOf(1f, 0f, 0f)
            Wall.RIGHT -> floatArrayOf(-1f, 0f, 0f)
        }
        fun handle(kind: Handle3DKind, p: Triple<Float, Float, Float>, dir: FloatArray): Handle3D {
            val a = v.pt(p.first, p.second, p.third)
            val t = v.pt(p.first + dir[0], p.second + dir[1], p.third + dir[2])
            return Handle3D(kind, a, t.x - a.x, t.y - a.y)
        }
        return listOf(
            handle(Handle3DKind.LENGTH, len, lenDir),
            handle(Handle3DKind.DEPTH, dep, depDir),
            handle(Handle3DKind.HEIGHT, Triple(cx, cy, b.z2), floatArrayOf(0f, 0f, 1f)),
        )
    }

    /** The unit under a tap in the 3D view: checks projected bounding boxes (front-most first), falling back to nearest centre. */
    fun hit3D(d: RoomDesign, bounds: RectF, yawDeg: Float, pitchDeg: Float, px: Float, py: Float): DesignItem? {
        val v = View3D(d, yawDeg, pitchDeg, bounds, dp(24f))
        val pad = dp(8f)
        val boxed = d.items.filter { facesCamera(v, it.wall) }.mapNotNull { item ->
            val b = d.box(item)
            var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
            for (x in floatArrayOf(b.x, b.x2)) for (y in floatArrayOf(b.y, b.y2)) for (z in floatArrayOf(b.z, b.z2)) {
                val p = v.pt(x, y, z)
                minX = min(minX, p.x); maxX = max(maxX, p.x)
                minY = min(minY, p.y); maxY = max(maxY, p.y)
            }
            if (px in (minX - pad)..(maxX + pad) && py in (minY - pad)..(maxY + pad)) {
                val depth = v.depth(b.x + b.w / 2, b.y + b.d / 2, b.z + b.h / 2)
                item to depth
            } else null
        }
        if (boxed.isNotEmpty()) {
            return boxed.minWithOrNull(
                compareBy<Pair<DesignItem, Float>> { it.first.kind == FurnitureKind.WALL_PANEL || it.first.kind == FurnitureKind.WALLPAPER }
                    .thenByDescending { it.second },
            )?.first
        }
        val reach = dp(44f)
        return d.items.filter { facesCamera(v, it.wall) }.map { item ->
            val b = d.box(item)
            val c = v.pt(b.x + b.w / 2, b.y + b.d / 2, b.z + b.h / 2)
            item to hypot((c.x - px).toDouble(), (c.y - py).toDouble())
        }.filter { it.second <= reach }.minByOrNull { it.second }?.first
    }

    /** A door or window drawn flush on the inner face of its wall. */
    private fun drawOpening3D(canvas: Canvas, v: View3D, d: RoomDesign, o: Opening, n: FloatArray) {
        fun at(s: Float, z: Float): FloatArray = when (o.wall) {
            Wall.BACK -> floatArrayOf(o.offset + s, 0f, z)
            Wall.FRONT -> floatArrayOf(o.offset + s, d.depth, z)
            Wall.LEFT -> floatArrayOf(0f, o.offset + s, z)
            Wall.RIGHT -> floatArrayOf(d.width, o.offset + s, z)
        }
        fun quad(s0: Float, z0: Float, s1: Float, z1: Float) = poly(v, listOf(at(s0, z0), at(s1, z0), at(s1, z1), at(s0, z1)))
        fun seg(s0: Float, z0: Float, s1: Float, z1: Float) {
            val a = at(s0, z0); val b = at(s1, z1)
            line(canvas, v.pt(a[0], a[1], a[2]), v.pt(b[0], b[1], b[2]))
        }
        val w = o.width
        val z0 = o.sill
        val z1 = o.sill + o.height
        val frame = 50f
        stroke.pathEffect = null
        when (o.kind) {
            OpeningKind.WINDOW -> {
                fill.color = shade(Color.parseColor("#E9E4DC"), n)
                canvas.drawPath(quad(0f, z0, w, z1), fill)
                fill.color = shade(Color.parseColor("#BFDCEB"), n)
                canvas.drawPath(quad(frame, z0 + frame, w - frame, z1 - frame), fill)
                stroke.color = Color.parseColor("#5D6D7E"); stroke.strokeWidth = dp(1.3f)
                canvas.drawPath(quad(0f, z0, w, z1), stroke)
                canvas.drawPath(quad(frame, z0 + frame, w - frame, z1 - frame), stroke)
                val panes = max(2, (w / 600f).roundToInt())
                stroke.strokeWidth = dp(1f)
                for (k in 1 until panes) { val s = frame + (w - 2 * frame) * k / panes; seg(s, z0 + frame, s, z1 - frame) }
                stroke.color = Color.argb(160, 255, 255, 255); stroke.strokeWidth = dp(1.4f)
                seg(w * 0.2f, z0 + o.height * 0.35f, w * 0.38f, z0 + o.height * 0.7f)
                // Sill ledge
                stroke.color = Color.parseColor("#8D7B68"); stroke.strokeWidth = dp(2.2f)
                seg(-40f, z0, w + 40f, z0)
            }
            OpeningKind.DOOR -> {
                fill.color = shade(Color.parseColor("#6E4B32"), n)
                canvas.drawPath(quad(0f, z0, w, z1), fill)
                fill.color = shade(Color.parseColor("#A47551"), n)
                canvas.drawPath(quad(frame, z0, w - frame, z1 - frame), fill)
                stroke.color = Color.argb(170, 40, 30, 20); stroke.strokeWidth = dp(1f)
                canvas.drawPath(quad(0f, z0, w, z1), stroke)
                canvas.drawPath(quad(frame * 2.5f, z0 + o.height * 0.55f, w - frame * 2.5f, z1 - frame * 3f), stroke)
                canvas.drawPath(quad(frame * 2.5f, z0 + frame * 3f, w - frame * 2.5f, z0 + o.height * 0.45f), stroke)
                stroke.color = Color.parseColor("#D4AF37"); stroke.strokeWidth = dp(2.4f)
                seg(w - frame * 2.2f, z0 + 980f, w - frame * 2.2f - 120f, z0 + 980f)
            }
            OpeningKind.ARCH -> {
                val rise = min(w * 0.25f, min(350f, o.height * 0.3f))
                val steps = 16
                val outline = buildList {
                    add(at(0f, z0))
                    for (k in 0..steps) {
                        val t = k.toFloat() / steps
                        add(at(w * t, z1 - rise + rise * kotlin.math.sin(Math.PI * t).toFloat()))
                    }
                    add(at(w, z0))
                }
                fill.color = shade(Color.parseColor("#CFC6B8"), n)
                canvas.drawPath(poly(v, outline), fill)
                stroke.color = Color.parseColor("#8D7B68"); stroke.strokeWidth = dp(1.6f)
                canvas.drawPath(poly(v, outline), stroke)
            }
        }
    }

    private fun line(c: Canvas, a: PointF, b: PointF) = c.drawLine(a.x, a.y, b.x, b.y, stroke)

    private fun poly(v: View3D, pts: List<FloatArray>): Path = Path().apply {
        pts.forEachIndexed { i, p ->
            val s = v.pt(p[0], p[1], p[2])
            if (i == 0) moveTo(s.x, s.y) else lineTo(s.x, s.y)
        }
        close()
    }

    private val light = floatArrayOf(-0.35f, 0.55f, 0.76f).let { l ->
        val n = sqrt(l[0] * l[0] + l[1] * l[1] + l[2] * l[2]); floatArrayOf(l[0] / n, l[1] / n, l[2] / n)
    }

    private fun shade(color: Int, n: FloatArray): Int {
        val f = 0.66f + 0.34f * max(0f, n[0] * light[0] + n[1] * light[1] + n[2] * light[2])
        return Color.rgb(
            (Color.red(color) * f).roundToInt().coerceIn(0, 255),
            (Color.green(color) * f).roundToInt().coerceIn(0, 255),
            (Color.blue(color) * f).roundToInt().coerceIn(0, 255),
        )
    }

    private fun parts(d: RoomDesign): List<Part> = d.items.flatMap { i ->
        val color = safeColor(i.colorHex, Color.parseColor(i.finish.colorHex))
        i.outline?.takeIf { it.size >= 6 }?.let { return@flatMap listOf(Part(d.box(i), color, i, outline = it)) }
        fun local(s0: Float, t0: Float, z0: Float, ls: Float, lt: Float, h: Float): Box3 = when (i.wall) {
            Wall.BACK -> Box3(i.offset + s0, t0, z0, ls, lt, h)
            Wall.FRONT -> Box3(i.offset + s0, d.depth - t0 - lt, z0, ls, lt, h)
            Wall.LEFT -> Box3(t0, i.offset + s0, z0, lt, ls, h)
            Wall.RIGHT -> Box3(d.width - t0 - lt, i.offset + s0, z0, lt, ls, h)
        }
        when (i.kind) {
            FurnitureKind.CUSTOM, FurnitureKind.WALLPAPER -> listOf(Part(d.box(i), color, i))
            FurnitureKind.WARDROBE -> listOf(Part(d.box(i), color, i, Detail.SHUTTERS))
            FurnitureKind.LOFT -> listOf(Part(d.box(i), color, i, Detail.LOFT_SHUTTERS))
            FurnitureKind.SIDE_TABLE -> listOf(Part(d.box(i), color, i, Detail.ONE_DRAWER))
            FurnitureKind.DRESSER -> buildList {
                add(Part(d.box(i), color, i, Detail.DRAWERS))
                val mw = min(700f, i.length * 0.75f)
                val mz = i.height + 150f
                if (mz + 300f < d.height) add(Part(local((i.length - mw) / 2, 0f, mz, mw, 25f, min(850f, d.height - mz - 100f)), Color.parseColor("#CFE3EA"), i))
            }
            FurnitureKind.STUDY_TABLE -> buildList {
                val topThick = 45f
                val legH = max(100f, i.height - topThick)
                val pedW = min(400f, i.length * 0.35f)
                // Tabletop
                add(Part(local(0f, 0f, legH, i.length, i.depth, topThick), color, i))
                // Left side panel
                add(Part(local(0f, 0f, 0f, 45f, i.depth, legH), color, i))
                // Right drawer pedestal
                add(Part(local(i.length - pedW, 0f, 0f, pedW, i.depth, legH), color, i, Detail.DRAWERS))
            }
            FurnitureKind.TV_UNIT -> buildList {
                add(Part(d.box(i), color, i, Detail.DRAWERS))
                val tvW = min(1200f, i.length * 0.8f)
                val tvH = tvW * 0.56f
                val tvZ = i.height + 250f
                if (tvZ + tvH < d.height) add(Part(local((i.length - tvW) / 2, 0f, tvZ, tvW, 40f, tvH), Color.parseColor("#22252A"), i))
            }
            FurnitureKind.MIRROR -> listOf(Part(d.box(i), color, i, Detail.MIRROR_GLASS))
            FurnitureKind.WINDOW_SEATING -> buildList {
                val cushH = min(110f, i.height * 0.25f)
                val baseH = max(100f, i.height - cushH)
                add(Part(local(0f, 0f, 0f, i.length, i.depth, baseH), color, i, Detail.DRAWERS))
                add(Part(local(15f, 10f, baseH, max(100f, i.length - 30f), max(100f, i.depth - 20f), cushH), Color.parseColor("#F3EFE8"), i))
            }
            FurnitureKind.CROCKERY -> buildList {
                val lowerH = min(850f, i.height * 0.42f)
                add(Part(local(0f, 0f, 0f, i.length, i.depth, lowerH), color, i, Detail.SHUTTERS))
                if (i.height > lowerH + 200f) {
                    add(Part(local(0f, 0f, lowerH, i.length, i.depth * 0.85f, i.height - lowerH), Color.parseColor("#D8E8EE"), i, Detail.SHUTTERS))
                }
            }
            FurnitureKind.SOFA -> buildList {
                val armW = min(180f, i.length * 0.12f)
                val seatH = min(420f, i.height * 0.52f)
                val backD = min(220f, i.depth * 0.28f)
                add(Part(local(0f, 0f, 0f, i.length, backD, i.height), color, i))
                add(Part(local(0f, backD, 0f, armW, i.depth - backD, min(620f, i.height * 0.78f)), color, i))
                add(Part(local(i.length - armW, backD, 0f, armW, i.depth - backD, min(620f, i.height * 0.78f)), color, i))
                add(Part(local(armW, backD, 0f, max(100f, i.length - 2 * armW), i.depth - backD, seatH), shade(color, floatArrayOf(0f, 0f, 1f)), i))
            }
            FurnitureKind.SHOE_RACK -> listOf(Part(d.box(i), color, i, Detail.SHUTTERS))
            FurnitureKind.POOJA_UNIT -> buildList {
                val baseH = min(750f, i.height * 0.36f)
                val topH = min(260f, i.height * 0.14f)
                add(Part(local(0f, 0f, 0f, i.length, i.depth, baseH), color, i, Detail.DRAWERS))
                if (i.height > baseH + topH + 100f) {
                    add(Part(local(0f, 0f, baseH, i.length, 40f, i.height - baseH - topH), Color.parseColor("#F5EBD6"), i))
                    add(Part(local(0f, 0f, i.height - topH, i.length, i.depth, topH), color, i))
                }
            }
            FurnitureKind.BOOKSHELF -> buildList {
                add(Part(local(0f, 0f, 0f, i.length, 30f, i.height), color, i))
                val shelves = max(2, (i.height / 380f).roundToInt())
                for (k in 0..shelves) {
                    val z = min(i.height - 25f, k * (i.height / shelves))
                    add(Part(local(0f, 0f, z, i.length, i.depth, 25f), color, i))
                }
            }
            FurnitureKind.KITCHEN_COUNTER -> buildList {
                val slabH = 45f
                add(Part(local(0f, 0f, 0f, i.length, i.depth, max(100f, i.height - slabH)), color, i, Detail.SHUTTERS))
                add(Part(local(0f, 0f, max(100f, i.height - slabH), i.length, i.depth + 20f, slabH), Color.parseColor("#3E4348"), i))
            }
            FurnitureKind.KITCHEN_TALL -> buildList {
                val lowerH = min(1400f, i.height * 0.62f)
                add(Part(local(0f, 0f, i.elevation, i.length, i.depth, lowerH), color, i, Detail.SHUTTERS))
                if (i.height > lowerH + 150f) add(Part(local(0f, 0f, i.elevation + lowerH, i.length, i.depth, i.height - lowerH), color, i, Detail.LOFT_SHUTTERS))
            }
            FurnitureKind.ROLLER_SHUTTER -> listOf(Part(d.box(i), color, i, Detail.ROLLER))
            FurnitureKind.PROFILE_GLASS -> buildList {
                val glassT = min(25f, i.depth * 0.2f)
                add(Part(local(0f, 0f, i.elevation, i.length, i.depth - glassT, i.height), color, i))
                add(Part(local(0f, i.depth - glassT, i.elevation, i.length, glassT, i.height), Color.parseColor("#DCE6E8"), i, Detail.PROFILE_GLASS))
            }
            FurnitureKind.WALL_PANEL -> listOf(Part(d.box(i), color, i, Detail.FLUTED))
            FurnitureKind.POOJA_THALI -> buildList {
                // Wooden diya / thali shelf + brass thali plate on top
                val shelfH = min(40f, i.height * 0.4f)
                add(Part(local(0f, 0f, i.elevation, i.length, i.depth, shelfH), color, i))
                val plateW = min(260f, i.length * 0.65f)
                val plateD = min(200f, i.depth * 0.75f)
                add(Part(local((i.length - plateW) / 2, (i.depth - plateD) / 2, i.elevation + shelfH, plateW, plateD, 25f), Color.parseColor("#D4AF37"), i))
            }
            FurnitureKind.POOJA_BELL -> buildList {
                // Top wooden arch bar + brass hanging bell
                add(Part(local(0f, 0f, i.elevation + i.height - 45f, i.length, i.depth, 45f), color, i))
                val bellW = min(110f, i.length * 0.45f)
                add(Part(local((i.length - bellW) / 2, (i.depth - bellW) / 2, i.elevation + 40f, bellW, bellW, max(80f, i.height - 100f)), Color.parseColor("#D4AF37"), i))
            }
            FurnitureKind.BED -> buildList {
                val head = 80f
                add(Part(local(0f, 0f, 0f, i.length, head, min(1050f, d.height)), color, i))
                val baseH = min(300f, i.height)
                add(Part(local(0f, head, 0f, i.length, i.depth - head, baseH), color, i))
                val mattressH = max(60f, i.height - baseH)
                add(Part(local(30f, head + 20f, baseH, i.length - 60f, i.depth - head - 50f, mattressH), Color.parseColor("#F2EEE6"), i))
                val n = if (i.length > 1200f) 2 else 1
                val gap = 60f
                val pw = (i.length - gap * (n + 1)) / n
                for (k in 0 until n) {
                    add(Part(local(gap + k * (pw + gap), head + 50f, baseH + mattressH, pw, 380f, 110f), Color.WHITE, i))
                }
            }
        }
    }

    /** Painter's order: a part is drawn before any part it is behind (separated on an axis, away from the viewer). */
    private fun orderParts(parts: List<Part>, v: View3D): List<Part> {
        val n = parts.size
        val rects = parts.map { p ->
            val b = p.box
            val pts = listOf(
                v.pt(b.x, b.y, b.z), v.pt(b.x2, b.y, b.z), v.pt(b.x, b.y2, b.z), v.pt(b.x2, b.y2, b.z),
                v.pt(b.x, b.y, b.z2), v.pt(b.x2, b.y, b.z2), v.pt(b.x, b.y2, b.z2), v.pt(b.x2, b.y2, b.z2),
            )
            RectF(pts.minOf { it.x }, pts.minOf { it.y }, pts.maxOf { it.x }, pts.maxOf { it.y })
        }
        fun isWallSurface(k: FurnitureKind) = k == FurnitureKind.WALL_PANEL || k == FurnitureKind.WALLPAPER
        fun wallInwardDot(w: Wall) = when (w) {
            Wall.BACK -> v.g[1]
            Wall.FRONT -> -v.g[1]
            Wall.LEFT -> v.g[0]
            Wall.RIGHT -> -v.g[0]
        }
        fun protrusion(b: Box3, w: Wall) = when (w) {
            Wall.BACK -> b.y2
            Wall.FRONT -> -b.y
            Wall.LEFT -> b.x2
            Wall.RIGHT -> -b.x
        }
        fun behind(pa: Part, pb: Part): Boolean? {
            val a = pa.box
            val b = pb.box
            val eps = 0.5f
            val axes = listOf(
                Triple(a.x, a.x2, b.x to b.x2), Triple(a.y, a.y2, b.y to b.y2), Triple(a.z, a.z2, b.z to b.z2),
            )
            axes.forEachIndexed { k, (aMin, aMax, bRange) ->
                val (bMin, bMax) = bRange
                if (aMax <= bMin + eps && v.g[k] > 1e-4f) return true
                if (aMax <= bMin + eps && v.g[k] < -1e-4f) return false
                if (bMax <= aMin + eps && v.g[k] < -1e-4f) return true
                if (bMax <= aMin + eps && v.g[k] > 1e-4f) return false
            }
            // Overlapping boxes on the same wall (e.g. TV, storage or switchboard mounted on wall panelling):
            // the wall backing / shallower unit sits behind whatever protrudes further into the room.
            if (pa.item.wall == pb.item.wall) {
                val dot = wallInwardDot(pa.item.wall)
                if (abs(dot) > 1e-4f) {
                    val aSurf = isWallSurface(pa.item.kind)
                    val bSurf = isWallSurface(pb.item.kind)
                    if (aSurf != bSurf) return if (dot > 0f) aSurf else !aSurf
                    val diff = protrusion(b, pa.item.wall) - protrusion(a, pa.item.wall)
                    if (abs(diff) > eps) return if (dot > 0f) diff > 0f else diff < 0f
                }
            }
            return null
        }
        val after = Array(n) { mutableListOf<Int>() }
        val inDeg = IntArray(n)
        for (i in 0 until n) for (j in i + 1 until n) {
            if (!RectF.intersects(rects[i], rects[j])) continue
            when (behind(parts[i], parts[j])) {
                true -> { after[i] += j; inDeg[j]++ }
                false -> { after[j] += i; inDeg[i]++ }
                null -> Unit
            }
        }
        fun centerDepth(p: Part) = v.depth(p.box.x + p.box.w / 2, p.box.y + p.box.d / 2, p.box.z + p.box.h / 2)
        val result = mutableListOf<Part>()
        val done = BooleanArray(n)
        while (result.size < n) {
            val ready = (0 until n).filter { !done[it] && inDeg[it] == 0 }
            val next = ready.minByOrNull { centerDepth(parts[it]) }
                ?: (0 until n).filter { !done[it] }.minBy { centerDepth(parts[it]) }
            done[next] = true
            result += parts[next]
            for (j in after[next]) inDeg[j]--
        }
        return result
    }

    /** A unit drawn as any closed shape on its wall sketch: that outline pushed out from the wall by the unit's depth. */
    private fun drawPrism(canvas: Canvas, v: View3D, p: Part, selected: Boolean) {
        val b = p.box
        val o = p.outline ?: return
        val wall = p.item.wall
        // s: 0..1 across the face, left to right from inside the room; f: 0..1 top to bottom; t: 0 at the wall, 1 in front.
        fun at(s: Float, f: Float, t: Float): FloatArray {
            val z = b.z2 - f * b.h
            return when (wall) {
                Wall.BACK -> floatArrayOf(b.x + s * b.w, b.y + t * b.d, z)
                Wall.FRONT -> floatArrayOf(b.x2 - s * b.w, b.y2 - t * b.d, z)
                Wall.LEFT -> floatArrayOf(b.x + t * b.w, b.y2 - s * b.d, z)
                Wall.RIGHT -> floatArrayOf(b.x2 - t * b.w, b.y + s * b.d, z)
            }
        }
        // World direction of +s, and the face's width along it, for turning 2D outline normals into 3D ones.
        val (sDir, sLen) = when (wall) {
            Wall.BACK -> floatArrayOf(1f, 0f, 0f) to b.w
            Wall.FRONT -> floatArrayOf(-1f, 0f, 0f) to b.w
            Wall.LEFT -> floatArrayOf(0f, -1f, 0f) to b.d
            Wall.RIGHT -> floatArrayOf(0f, 1f, 0f) to b.d
        }
        val outward = when (wall) {
            Wall.BACK -> floatArrayOf(0f, 1f, 0f)
            Wall.FRONT -> floatArrayOf(0f, -1f, 0f)
            Wall.LEFT -> floatArrayOf(1f, 0f, 0f)
            Wall.RIGHT -> floatArrayOf(-1f, 0f, 0f)
        }
        val n = o.size / 2
        val flat = (0 until n).map { com.vk.interiornotes.sketch.Pt(o[2 * it], o[2 * it + 1]) }
        val front = flat.map { at(it.x, it.y, 1f) }
        val back = flat.map { at(it.x, it.y, 0f) }

        fun outline(path: Path) {
            stroke.pathEffect = null
            stroke.color = if (selected) accent else Color.argb(170, 40, 30, 20)
            stroke.strokeWidth = if (selected) dp(2.2f) else dp(0.9f)
            canvas.drawPath(path, stroke)
        }

        val sides = (0 until n).mapNotNull { k ->
            val k2 = (k + 1) % n
            val a = flat[k]
            val c = flat[k2]
            val ds = c.x - a.x
            val df = c.y - a.y
            if (abs(ds) < 1e-5f && abs(df) < 1e-5f) return@mapNotNull null
            // 2D normal of the edge, flipped if it points into the shape.
            var ns = df
            var nf = -ds
            val probe = com.vk.interiornotes.sketch.Pt((a.x + c.x) / 2 + ns * 1e-3f, (a.y + c.y) / 2 + nf * 1e-3f)
            if (com.vk.interiornotes.sketch.Geometry.pointInPolygon(probe, flat)) { ns = -ns; nf = -nf }
            // +f runs down (world -z); dividing by the face size keeps the normal right after stretching.
            val ws = ns / max(sLen, 1f)
            val wz = -nf / max(b.h, 1f)
            val nx = sDir[0] * ws
            val ny = sDir[1] * ws
            val len = sqrt(nx * nx + ny * ny + wz * wz)
            if (len < 1e-9f) return@mapNotNull null
            val normal = floatArrayOf(nx / len, ny / len, wz / len)
            if (!v.visible(normal[0], normal[1], normal[2])) return@mapNotNull null
            val quad = listOf(front[k], front[k2], back[k2], back[k])
            val mid = quad.fold(floatArrayOf(0f, 0f, 0f)) { acc, q -> floatArrayOf(acc[0] + q[0] / 4, acc[1] + q[1] / 4, acc[2] + q[2] / 4) }
            Triple(normal, quad, v.depth(mid[0], mid[1], mid[2]))
        }.sortedBy { it.third }
        for ((normal, quad, _) in sides) {
            val path = poly(v, quad)
            fill.color = shade(p.color, normal)
            canvas.drawPath(path, fill)
            outline(path)
        }
        if (v.visible(outward[0], outward[1], outward[2])) {
            val path = poly(v, front)
            fill.color = shade(p.color, outward)
            canvas.drawPath(path, fill)
            outline(path)
        }
    }

    private fun drawPart(canvas: Canvas, v: View3D, p: Part, selected: Boolean) {
        if (p.outline != null) { drawPrism(canvas, v, p, selected); return }
        val b = p.box
        val faces = listOf(
            floatArrayOf(0f, 0f, 1f) to listOf(floatArrayOf(b.x, b.y, b.z2), floatArrayOf(b.x2, b.y, b.z2), floatArrayOf(b.x2, b.y2, b.z2), floatArrayOf(b.x, b.y2, b.z2)),
            floatArrayOf(0f, -1f, 0f) to listOf(floatArrayOf(b.x, b.y, b.z), floatArrayOf(b.x2, b.y, b.z), floatArrayOf(b.x2, b.y, b.z2), floatArrayOf(b.x, b.y, b.z2)),
            floatArrayOf(0f, 1f, 0f) to listOf(floatArrayOf(b.x, b.y2, b.z), floatArrayOf(b.x2, b.y2, b.z), floatArrayOf(b.x2, b.y2, b.z2), floatArrayOf(b.x, b.y2, b.z2)),
            floatArrayOf(-1f, 0f, 0f) to listOf(floatArrayOf(b.x, b.y, b.z), floatArrayOf(b.x, b.y2, b.z), floatArrayOf(b.x, b.y2, b.z2), floatArrayOf(b.x, b.y, b.z2)),
            floatArrayOf(1f, 0f, 0f) to listOf(floatArrayOf(b.x2, b.y, b.z), floatArrayOf(b.x2, b.y2, b.z), floatArrayOf(b.x2, b.y2, b.z2), floatArrayOf(b.x2, b.y, b.z2)),
            floatArrayOf(0f, 0f, -1f) to listOf(floatArrayOf(b.x, b.y, b.z), floatArrayOf(b.x2, b.y, b.z), floatArrayOf(b.x2, b.y2, b.z), floatArrayOf(b.x, b.y2, b.z)),
        )
        for ((n, corners) in faces) {
            if (!v.visible(n[0], n[1], n[2])) continue
            val path = poly(v, corners)
            fill.color = shade(p.color, n)
            canvas.drawPath(path, fill)
            stroke.pathEffect = null
            stroke.color = if (selected) accent else Color.argb(170, 40, 30, 20)
            stroke.strokeWidth = if (selected) dp(2.2f) else dp(0.9f)
            canvas.drawPath(path, stroke)
        }
        if (p.item.imagePath != null) drawFrontImage(canvas, v, p)
        if (p.detail != Detail.NONE) drawFrontDetail(canvas, v, p)
    }

    /** Maps a custom photo (e.g. wallpaper / mural) onto whichever main face (front or back) of [p] is facing the camera. */
    private fun drawFrontImage(canvas: Canvas, v: View3D, p: Part) {
        val path = p.item.imagePath ?: return
        val n = when (p.item.wall) {
            Wall.BACK -> floatArrayOf(0f, 1f, 0f)
            Wall.FRONT -> floatArrayOf(0f, -1f, 0f)
            Wall.LEFT -> floatArrayOf(1f, 0f, 0f)
            Wall.RIGHT -> floatArrayOf(-1f, 0f, 0f)
        }
        val front = v.visible(n[0], n[1], n[2])
        if (!front && !v.visible(-n[0], -n[1], -n[2])) return
        val bmp = bitmaps.getOrPut(path) { runCatching { BitmapFactory.decodeFile(path) }.getOrNull() } ?: return
        val b = p.box
        fun at(s: Float, z: Float): PointF = when (p.item.wall) {
            Wall.BACK -> v.pt(b.x + s * b.w, if (front) b.y2 else b.y, z)
            Wall.FRONT -> v.pt(b.x + s * b.w, if (front) b.y else b.y2, z)
            Wall.LEFT -> v.pt(if (front) b.x2 else b.x, b.y + s * b.d, z)
            Wall.RIGHT -> v.pt(if (front) b.x else b.x2, b.y + s * b.d, z)
        }
        val sL = if (p.item.wall.leftIsLow == front) 0f else 1f
        val sR = 1f - sL
        val tl = at(sL, b.z2); val tr = at(sR, b.z2); val bl = at(sL, b.z)
        // Orthographic projection turns any rectangle into a parallelogram, so a 3-point affine map is exact and works at every angle.
        val src = floatArrayOf(0f, 0f, bmp.width.toFloat(), 0f, 0f, bmp.height.toFloat())
        val dst = floatArrayOf(tl.x, tl.y, tr.x, tr.y, bl.x, bl.y)
        val m = Matrix()
        if (m.setPolyToPoly(src, 0, dst, 0, 3)) canvas.drawBitmap(bmp, m, bmpPaint)
    }

    /** Shutter / drawer lines on the face that looks into the room. */
    private fun drawFrontDetail(canvas: Canvas, v: View3D, p: Part) {
        val b = p.box
        val n = when (p.item.wall) {
            Wall.BACK -> floatArrayOf(0f, 1f, 0f)
            Wall.FRONT -> floatArrayOf(0f, -1f, 0f)
            Wall.LEFT -> floatArrayOf(1f, 0f, 0f)
            Wall.RIGHT -> floatArrayOf(-1f, 0f, 0f)
        }
        if (!v.visible(n[0], n[1], n[2])) return
        fun at(s: Float, zz: Float): PointF {
            val z = b.z + zz * b.h
            return when (p.item.wall) {
                Wall.BACK -> v.pt(b.x + s * b.w, b.y2, z)
                Wall.FRONT -> v.pt(b.x + s * b.w, b.y, z)
                Wall.LEFT -> v.pt(b.x2, b.y + s * b.d, z)
                Wall.RIGHT -> v.pt(b.x, b.y + s * b.d, z)
            }
        }
        val len = if (p.item.wall.alongX) b.w else b.d
        stroke.color = Color.argb(150, 40, 30, 20); stroke.strokeWidth = dp(0.8f); stroke.pathEffect = null
        val handle = Paint(stroke).apply { strokeWidth = dp(1.6f); color = Color.argb(200, 60, 60, 60) }
        when (p.detail) {
            Detail.SHUTTERS, Detail.LOFT_SHUTTERS -> {
                val count = max(1, (len / 500f).roundToInt())
                for (k in 1 until count) { val s = k.toFloat() / count; line(canvas, at(s, 0.02f), at(s, 0.98f)) }
                for (k in 0 until count) {
                    val s = (k + if (k % 2 == 0) 0.88f else 0.12f) / count
                    val (z1, z2) = if (p.detail == Detail.SHUTTERS) 0.44f to 0.56f else 0.12f to 0.3f
                    val a = at(s, z1); val c = at(s, z2)
                    canvas.drawLine(a.x, a.y, c.x, c.y, handle)
                }
            }
            Detail.DRAWERS, Detail.ONE_DRAWER -> {
                val rows = if (p.detail == Detail.DRAWERS) 3 else 1
                val top = if (p.detail == Detail.DRAWERS) 0.95f else 0.75f
                for (k in 1..rows) {
                    val zz = top - (top / rows) * k + 0.02f
                    line(canvas, at(0.03f, zz), at(0.97f, zz))
                    val mid = zz + (top / rows) / 2
                    val a = at(0.42f, mid); val c = at(0.58f, mid)
                    canvas.drawLine(a.x, a.y, c.x, c.y, handle)
                }
            }
            Detail.MIRROR_GLASS -> {
                val style = p.item.style ?: "rect"
                val glass = Path()
                val steps = 28
                when (style) {
                    "round", "oval" -> {
                        for (k in 0..steps) {
                            val a = 2.0 * Math.PI * k / steps
                            val pt = at(0.5f + 0.44f * cos(a).toFloat(), 0.5f + 0.44f * sin(a).toFloat())
                            if (k == 0) glass.moveTo(pt.x, pt.y) else glass.lineTo(pt.x, pt.y)
                        }
                        glass.close()
                    }
                    "arch" -> {
                        val bl = at(0.06f, 0.06f); val br = at(0.94f, 0.06f)
                        glass.moveTo(bl.x, bl.y); glass.lineTo(br.x, br.y)
                        for (k in 0..steps) {
                            val a = Math.PI * k / steps
                            val pt = at(0.5f + 0.44f * cos(a).toFloat(), 0.56f + 0.38f * sin(a).toFloat())
                            glass.lineTo(pt.x, pt.y)
                        }
                        glass.close()
                    }
                    else -> {
                        listOf(at(0.06f, 0.06f), at(0.94f, 0.06f), at(0.94f, 0.94f), at(0.06f, 0.94f)).forEachIndexed { idx, pt ->
                            if (idx == 0) glass.moveTo(pt.x, pt.y) else glass.lineTo(pt.x, pt.y)
                        }
                        glass.close()
                    }
                }
                fill.color = Color.parseColor("#CFE3EA")
                canvas.drawPath(glass, fill)
                stroke.color = Color.argb(180, 70, 90, 105); stroke.strokeWidth = dp(1.2f)
                canvas.drawPath(glass, stroke)
                // Diagonal reflection sheen
                stroke.color = Color.argb(150, 255, 255, 255); stroke.strokeWidth = dp(1.4f)
                line(canvas, at(0.28f, 0.72f), at(0.62f, 0.38f))
            }
            Detail.FLUTED -> {
                val slats = max(6, (len / 75f).roundToInt())
                for (k in 1 until slats) { val s = k.toFloat() / slats; line(canvas, at(s, 0.01f), at(s, 0.99f)) }
            }
            Detail.ROLLER -> {
                val slats = max(6, (b.h / 60f).roundToInt())
                for (k in 1 until slats) { val zz = k.toFloat() / slats; line(canvas, at(0.02f, zz), at(0.98f, zz)) }
                val a = at(0.4f, 0.06f); val c = at(0.6f, 0.06f)
                canvas.drawLine(a.x, a.y, c.x, c.y, handle)
            }
            Detail.PROFILE_GLASS -> {
                val doors = max(1, (len / 450f).roundToInt())
                val reeds = max(4, (len / doors / 35f).roundToInt())
                val reed = Paint(stroke).apply { color = Color.argb(70, 60, 80, 90); strokeWidth = dp(0.6f) }
                for (dk in 0 until doors) {
                    val s0 = dk.toFloat() / doors
                    val s1 = (dk + 1f) / doors
                    for (r in 1 until reeds) {
                        val s = s0 + (s1 - s0) * r / reeds
                        val a = at(s, 0.03f); val c = at(s, 0.97f)
                        canvas.drawLine(a.x, a.y, c.x, c.y, reed)
                    }
                }
                val frame = Paint(stroke).apply { color = Color.parseColor("#2E3338"); strokeWidth = dp(2f) }
                for (dk in 0..doors) {
                    val s = dk.toFloat() / doors
                    val a = at(s, 0f); val c = at(s, 1f)
                    canvas.drawLine(a.x, a.y, c.x, c.y, frame)
                }
                for (zz in floatArrayOf(0f, 1f)) { val a = at(0f, zz); val c = at(1f, zz); canvas.drawLine(a.x, a.y, c.x, c.y, frame) }
                for (dk in 0 until doors) {
                    val s = (dk + if (dk % 2 == 0) 0.9f else 0.1f) / doors
                    val a = at(s, 0.42f); val c = at(s, 0.58f)
                    canvas.drawLine(a.x, a.y, c.x, c.y, handle)
                }
            }
            Detail.NONE -> Unit
        }
    }

    // ---------------------------------------------------------------- Plan

    class PlanView(d: RoomDesign, val bounds: RectF, pad: Float) {
        val scale = min((bounds.width() - 2 * pad) / d.width, (bounds.height() - 2 * pad) / d.depth)
        val ox = bounds.centerX() - d.width * scale / 2
        val oy = bounds.centerY() - d.depth * scale / 2
        fun sx(x: Float) = ox + x * scale
        fun sy(y: Float) = oy + y * scale
        fun wx(px: Float) = (px - ox) / scale
        fun wy(py: Float) = (py - oy) / scale
    }

    fun planView(d: RoomDesign, bounds: RectF) = PlanView(d, bounds, dp(40f))

    enum class PlanHandle { START, END, DEPTH }

    fun planHandles(d: RoomDesign, bounds: RectF, item: DesignItem): Map<PlanHandle, PointF> {
        val v = planView(d, bounds)
        val b = d.box(item)
        val r = RectF(v.sx(b.x), v.sy(b.y), v.sx(b.x2), v.sy(b.y2))
        return when (item.wall) {
            Wall.BACK -> mapOf(
                PlanHandle.START to PointF(r.left, r.centerY()),
                PlanHandle.END to PointF(r.right, r.centerY()),
                PlanHandle.DEPTH to PointF(r.centerX(), r.bottom),
            )
            Wall.FRONT -> mapOf(
                PlanHandle.START to PointF(r.left, r.centerY()),
                PlanHandle.END to PointF(r.right, r.centerY()),
                PlanHandle.DEPTH to PointF(r.centerX(), r.top),
            )
            Wall.LEFT -> mapOf(
                PlanHandle.START to PointF(r.centerX(), r.top),
                PlanHandle.END to PointF(r.centerX(), r.bottom),
                PlanHandle.DEPTH to PointF(r.right, r.centerY()),
            )
            Wall.RIGHT -> mapOf(
                PlanHandle.START to PointF(r.centerX(), r.top),
                PlanHandle.END to PointF(r.centerX(), r.bottom),
                PlanHandle.DEPTH to PointF(r.left, r.centerY()),
            )
        }
    }

    fun hitPlanHandle(d: RoomDesign, bounds: RectF, item: DesignItem, px: Float, py: Float): PlanHandle? {
        val tol = dp(20f)
        return planHandles(d, bounds, item).entries.minByOrNull { (_, p) ->
            val dx = p.x - px; val dy = p.y - py; sqrt(dx * dx + dy * dy)
        }?.takeIf { (_, p) ->
            val dx = p.x - px; val dy = p.y - py; sqrt(dx * dx + dy * dy) <= tol
        }?.key
    }

    /** Item under a plan-view touch; floor items win over lofts above them. */
    fun hitPlan(d: RoomDesign, bounds: RectF, px: Float, py: Float): DesignItem? {
        val v = planView(d, bounds)
        val x = v.wx(px); val y = v.wy(py)
        val tol = dp(8f) / v.scale
        return d.items.filter {
            val b = d.box(it)
            x >= b.x - tol && x <= b.x2 + tol && y >= b.y - tol && y <= b.y2 + tol
        }.sortedWith(compareBy({ it.kind == FurnitureKind.LOFT }, { it.length * it.depth })).firstOrNull()
    }

    /** Door / window under a plan-view touch on its wall line. */
    fun hitPlanOpening(d: RoomDesign, bounds: RectF, px: Float, py: Float): Opening? {
        val v = planView(d, bounds)
        val x = v.wx(px); val y = v.wy(py)
        val tol = dp(18f) / v.scale
        return d.openings.filter { o ->
            val (ax, ay, bx, by) = openingLine(d, o)
            x >= min(ax, bx) - tol && x <= max(ax, bx) + tol && y >= min(ay, by) - tol && y <= max(ay, by) + tol
        }.minByOrNull { it.width }
    }

    private fun openingLine(d: RoomDesign, o: Opening): List<Float> = when (o.wall) {
        Wall.BACK -> listOf(o.offset, 0f, o.offset + o.width, 0f)
        Wall.FRONT -> listOf(o.offset, d.depth, o.offset + o.width, d.depth)
        Wall.LEFT -> listOf(0f, o.offset, 0f, o.offset + o.width)
        Wall.RIGHT -> listOf(d.width, o.offset, d.width, o.offset + o.width)
    }

    fun drawPlan(canvas: Canvas, d: RoomDesign, bounds: RectF, selectedId: String?, feet: Boolean) {
        val v = planView(d, bounds)
        canvas.save()
        canvas.clipRect(bounds)
        val room = RectF(v.sx(0f), v.sy(0f), v.sx(d.width), v.sy(d.depth))
        fill.color = Color.parseColor("#F4EEE6")
        canvas.drawRect(room, fill)
        val sides = mapOf(
            Wall.BACK to floatArrayOf(room.left, room.top, room.right, room.top),
            Wall.RIGHT to floatArrayOf(room.right, room.top, room.right, room.bottom),
            Wall.FRONT to floatArrayOf(room.left, room.bottom, room.right, room.bottom),
            Wall.LEFT to floatArrayOf(room.left, room.top, room.left, room.bottom),
        )
        for ((wall, s) in sides) {
            val open = wall in d.openWalls
            stroke.color = Color.parseColor(if (open) "#ADB5BD" else "#495057")
            stroke.strokeWidth = dp(if (open) 1.5f else 5f)
            stroke.pathEffect = if (open) DashPathEffect(floatArrayOf(dp(6f), dp(4f)), 0f) else null
            canvas.drawLine(s[0], s[1], s[2], s[3], stroke)
        }
        stroke.pathEffect = null

        val placed = mutableListOf<RectF>()
        // Room dimensions outside the walls.
        placeLabel(canvas, "${Wall.BACK.label} ${formatLen(d.width, feet)}", room.centerX(), room.top - dp(16f), Color.parseColor("#495057"), placed, small = true)
        placeLabel(canvas, Wall.FRONT.label, room.centerX(), room.bottom + dp(16f), Color.parseColor("#868E96"), placed, small = true)
        canvas.save(); canvas.rotate(-90f, room.left - dp(16f), room.centerY())
        placeLabel(canvas, "${Wall.LEFT.label} ${formatLen(d.depth, feet)}", room.left - dp(16f), room.centerY(), Color.parseColor("#495057"), mutableListOf(), small = true)
        canvas.restore()
        canvas.save(); canvas.rotate(90f, room.right + dp(16f), room.centerY())
        placeLabel(canvas, Wall.RIGHT.label, room.right + dp(16f), room.centerY(), Color.parseColor("#868E96"), mutableListOf(), small = true)
        canvas.restore()

        for (o in d.openings) drawOpeningPlan(canvas, v, d, o, feet, placed)
        d.openings.firstOrNull { it.id == selectedId }?.let { o ->
            val (ax, ay, bx, by) = openingLine(d, o)
            stroke.pathEffect = null
            stroke.strokeCap = Paint.Cap.ROUND
            stroke.color = Color.argb(170, 230, 119, 0); stroke.strokeWidth = dp(7f)
            canvas.drawLine(v.sx(ax), v.sy(ay), v.sx(bx), v.sy(by), stroke)
            stroke.strokeCap = Paint.Cap.BUTT
        }

        val ordered = d.items.sortedBy { if (it.kind == FurnitureKind.LOFT) 1 else 0 }
        for (i in ordered) {
            val b = d.box(i)
            val r = RectF(v.sx(b.x), v.sy(b.y), v.sx(b.x2), v.sy(b.y2))
            val c = safeColor(i.colorHex, Color.parseColor(i.finish.colorHex))
            val selected = i.id == selectedId
            if (i.kind == FurnitureKind.LOFT) {
                fill.color = Color.argb(40, Color.red(c), Color.green(c), Color.blue(c))
                canvas.drawRect(r, fill)
                stroke.pathEffect = DashPathEffect(floatArrayOf(dp(6f), dp(4f)), 0f)
            } else {
                fill.color = Color.argb(225, Color.red(c), Color.green(c), Color.blue(c))
                canvas.drawRect(r, fill)
                stroke.pathEffect = null
            }
            stroke.color = if (selected) accent else Color.argb(200, 40, 30, 20)
            stroke.strokeWidth = if (selected) dp(3f) else dp(1.2f)
            canvas.drawRect(r, stroke)
            stroke.pathEffect = null
            if (i.kind == FurnitureKind.BED) drawBedPlanDetail(canvas, i, r)
        }
        for (i in ordered) {
            val b = d.box(i)
            val r = RectF(v.sx(b.x), v.sy(b.y), v.sx(b.x2), v.sy(b.y2))
            val size = if (i.kind == FurnitureKind.BED) "${formatLen(i.length, feet)} × ${formatLen(i.depth, feet)}"
            else "${formatLen(i.length, feet)} × ${formatLen(i.depth, feet)}, ${formatLen(i.height, feet)} H"
            val y = if (i.kind == FurnitureKind.LOFT) r.bottom - dp(10f) else r.centerY()
            placeLabel(canvas, "${i.displayName}  $size", r.centerX(), y, if (i.id == selectedId) accent else Color.parseColor("#212529"), placed, small = true)
        }
        // Draw resize handles on top of the selected item so they are easy to grab.
        d.items.firstOrNull { it.id == selectedId }?.let { sel ->
            val rad = dp(6.5f)
            for ((_, pt) in planHandles(d, bounds, sel)) {
                fill.color = Color.WHITE
                canvas.drawCircle(pt.x, pt.y, rad, fill)
                stroke.color = accent; stroke.strokeWidth = dp(2.4f); stroke.pathEffect = null
                canvas.drawCircle(pt.x, pt.y, rad, stroke)
            }
        }
        canvas.restore()
    }

    /** Window: glazed gap in the wall line. Door: gap with the leaf and its swing into the room. */
    private fun drawOpeningPlan(canvas: Canvas, v: PlanView, d: RoomDesign, o: Opening, feet: Boolean, placed: MutableList<RectF>) {
        val (ax, ay, bx, by) = openingLine(d, o)
        val x1 = v.sx(ax); val y1 = v.sy(ay); val x2 = v.sx(bx); val y2 = v.sy(by)
        stroke.pathEffect = null
        stroke.strokeCap = Paint.Cap.BUTT
        stroke.color = Color.parseColor("#F4EEE6"); stroke.strokeWidth = dp(6f)
        canvas.drawLine(x1, y1, x2, y2, stroke)
        val labelAt: PointF
        when (o.kind) {
            OpeningKind.WINDOW -> {
                stroke.color = Color.parseColor("#4A78A8"); stroke.strokeWidth = dp(1.4f)
                val off = dp(2.2f)
                val (nx, ny) = if (o.wall.alongX) 0f to off else off to 0f
                canvas.drawLine(x1 - nx, y1 - ny, x2 - nx, y2 - ny, stroke)
                canvas.drawLine(x1 + nx, y1 + ny, x2 + nx, y2 + ny, stroke)
                canvas.drawLine(x1, y1, x2, y2, stroke)
                val inward = dp(16f)
                labelAt = when (o.wall) {
                    Wall.BACK -> PointF((x1 + x2) / 2, y1 + inward)
                    Wall.FRONT -> PointF((x1 + x2) / 2, y1 - inward)
                    Wall.LEFT -> PointF(x1 + inward * 2.4f, (y1 + y2) / 2)
                    Wall.RIGHT -> PointF(x1 - inward * 2.4f, (y1 + y2) / 2)
                }
            }
            OpeningKind.DOOR -> {
                val r = o.width * v.scale
                val (start, leafX, leafY) = when (o.wall) {
                    Wall.BACK -> Triple(0f, x1, y1 + r)
                    Wall.FRONT -> Triple(270f, x1, y1 - r)
                    Wall.LEFT -> Triple(0f, x1 + r, y1)
                    Wall.RIGHT -> Triple(90f, x1 - r, y1)
                }
                stroke.color = Color.parseColor("#7A5235"); stroke.strokeWidth = dp(2f)
                canvas.drawLine(x1, y1, leafX, leafY, stroke)
                stroke.color = Color.argb(150, 122, 82, 53); stroke.strokeWidth = dp(1f)
                stroke.pathEffect = DashPathEffect(floatArrayOf(dp(4f), dp(3f)), 0f)
                canvas.drawArc(RectF(x1 - r, y1 - r, x1 + r, y1 + r), start, 90f, false, stroke)
                stroke.pathEffect = null
                labelAt = PointF((x1 + leafX + x2) / 3 + (leafX - x1) * 0.1f, (y1 + leafY + y2) / 3 + (leafY - y1) * 0.1f)
            }
            OpeningKind.ARCH -> {
                stroke.color = Color.parseColor("#2F7D5B"); stroke.strokeWidth = dp(1.2f)
                stroke.pathEffect = DashPathEffect(floatArrayOf(dp(4f), dp(3f)), 0f)
                canvas.drawLine(x1, y1, x2, y2, stroke)
                stroke.pathEffect = null
                stroke.strokeWidth = dp(2f)
                val jamb = dp(5f)
                val (jx, jy) = if (o.wall.alongX) 0f to jamb else jamb to 0f
                canvas.drawLine(x1 - jx, y1 - jy, x1 + jx, y1 + jy, stroke)
                canvas.drawLine(x2 - jx, y2 - jy, x2 + jx, y2 + jy, stroke)
                val inward = dp(16f)
                labelAt = when (o.wall) {
                    Wall.BACK -> PointF((x1 + x2) / 2, y1 + inward)
                    Wall.FRONT -> PointF((x1 + x2) / 2, y1 - inward)
                    Wall.LEFT -> PointF(x1 + inward * 2.4f, (y1 + y2) / 2)
                    Wall.RIGHT -> PointF(x1 - inward * 2.4f, (y1 + y2) / 2)
                }
            }
        }
        stroke.strokeCap = Paint.Cap.BUTT
        val labelColor = when (o.kind) {
            OpeningKind.WINDOW -> Color.parseColor("#4A78A8")
            OpeningKind.ARCH -> Color.parseColor("#2F7D5B")
            OpeningKind.DOOR -> Color.parseColor("#7A5235")
        }
        placeLabel(canvas, "${o.kind.label} ${formatLen(o.width, feet)}", labelAt.x, labelAt.y, labelColor, placed, small = true)
    }

    private fun drawBedPlanDetail(canvas: Canvas, i: DesignItem, r: RectF) {
        val pillowColor = Color.WHITE
        fill.color = pillowColor
        stroke.color = Color.argb(120, 40, 30, 20); stroke.strokeWidth = dp(0.8f)
        val n = if (i.length > 1200f) 2 else 1
        val alongX = i.wall.alongX
        val along = if (alongX) r.width() else r.height()
        val across = if (alongX) r.height() else r.width()
        val gap = along * 0.05f
        val pw = (along - gap * (n + 1)) / n
        val pd = across * 0.17f
        for (k in 0 until n) {
            val s0 = gap + k * (pw + gap)
            val t0 = across * 0.06f
            val pr = when (i.wall) {
                Wall.BACK -> RectF(r.left + s0, r.top + t0, r.left + s0 + pw, r.top + t0 + pd)
                Wall.FRONT -> RectF(r.left + s0, r.bottom - t0 - pd, r.left + s0 + pw, r.bottom - t0)
                Wall.LEFT -> RectF(r.left + t0, r.top + s0, r.left + t0 + pd, r.top + s0 + pw)
                Wall.RIGHT -> RectF(r.right - t0 - pd, r.top + s0, r.right - t0, r.top + s0 + pw)
            }
            canvas.drawRoundRect(pr, dp(4f), dp(4f), fill)
            canvas.drawRoundRect(pr, dp(4f), dp(4f), stroke)
        }
    }

    // ---------------------------------------------------------------- Labels

    private fun placeLabel(canvas: Canvas, label: String, x: Float, y: Float, color: Int, placed: MutableList<RectF>, small: Boolean) {
        text.textSize = if (small) dp(11f) else dp(13f)
        val w = text.measureText(label)
        val fm = text.fontMetrics
        val h = fm.descent - fm.ascent
        val pad = dp(4f)
        var box = RectF(x - w / 2 - pad, y - h / 2 - pad / 2, x + w / 2 + pad, y + h / 2 + pad / 2)
        val step = box.height() + dp(2f)
        for (k in listOf(0, 1, -1, 2, -2, 3, -3)) {
            val c = RectF(box).apply { offset(0f, k * step) }
            if (placed.none { RectF.intersects(it, c) }) { box = c; break }
        }
        placed += box
        fill.color = Color.argb(235, 255, 255, 255)
        canvas.drawRoundRect(box, dp(4f), dp(4f), fill)
        stroke.pathEffect = null; stroke.color = color; stroke.strokeWidth = dp(1f)
        canvas.drawRoundRect(box, dp(4f), dp(4f), stroke)
        text.color = color
        canvas.drawText(label, box.left + pad, box.top + pad / 2 - fm.ascent, text)
    }
}
