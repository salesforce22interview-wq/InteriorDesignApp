package com.vk.interiornotes.design

import android.graphics.BitmapFactory
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pixel checks on a floor plan image: walls are the thick dark lines, so a room box suggested by the AI is snapped
 * to the inner faces of the walls around it, and each door / window is put on the wall that actually has the gap.
 * Boxes are `[x0, y0, x1, y1]` in mask pixels.
 */
object PlanVision {

    /**
     * [dark]: wall-dark pixels; [ink]: any drawn line, including the lighter grey of door arcs. Walls drawn as two
     * thin parallel lines are closed into one solid band (across the wall only) before the thickness checks.
     */
    class Mask(
        val w: Int, val h: Int, val dark: BooleanArray, val ink: BooleanArray = dark,
        /** Window glass: the blue-tinted strips coloured brochures draw inside the wall. */
        val glass: BooleanArray = BooleanArray(w * h),
        /** A coloured brochure (grey walls, glass windows): a wall gap without glass is a door, not a window. */
        val brochure: Boolean = false,
    ) {
        val minT = max(3, (max(w, h) * 0.0025f).roundToInt())
        val maxT = max(minT + 2, (max(w, h) * 0.035f).roundToInt())
        private val gapMax = max(if (brochure) 4 else 6, (max(w, h) * if (brochure) 0.006f else 0.012f).roundToInt())

        /** Dark closed along rows (joins the two lines of a vertical wall), with its run lengths. */
        private val rowsClosed = close(horizontal = true)
        private val rcH = runs(rowsClosed, horizontal = true)
        private val rcV = runs(rowsClosed, horizontal = false)
        private val colsClosed = close(horizontal = false)
        private val ccH = runs(colsClosed, horizontal = true)
        private val ccV = runs(colsClosed, horizontal = false)

        private fun close(horizontal: Boolean): BooleanArray {
            val out = dark.copyOf()
            val (outer, inner) = if (horizontal) h to w else w to h
            for (o in 0 until outer) {
                var lastDark = -1
                for (i in 0 until inner) {
                    val idx = if (horizontal) o * w + i else i * w + o
                    if (!dark[idx]) continue
                    if (lastDark >= 0 && i - lastDark - 1 in 1..gapMax) {
                        for (k in lastDark + 1 until i) out[if (horizontal) o * w + k else k * w + o] = true
                    }
                    lastDark = i
                }
            }
            return out
        }

        private fun runs(m: BooleanArray, horizontal: Boolean): ShortArray {
            val r = ShortArray(w * h)
            val (outer, inner) = if (horizontal) h to w else w to h
            for (o in 0 until outer) {
                var i = 0
                while (i < inner) {
                    fun idx(k: Int) = if (horizontal) o * w + k else k * w + o
                    if (!m[idx(i)]) { i++; continue }
                    var e = i
                    while (e < inner && m[idx(e)]) e++
                    val len = min(e - i, Short.MAX_VALUE.toInt()).toShort()
                    for (k in i until e) r[idx(k)] = len
                    i = e
                }
            }
            return r
        }

        /** Part of a vertical wall: wall-thick across, and long downwards (not a text stroke). */
        fun vWall(x: Int, y: Int): Boolean {
            if (x !in 0 until w || y !in 0 until h) return false
            val i = y * w + x
            return rowsClosed[i] && rcH[i] in minT..maxT && rcV[i] >= minT * 3
        }

        fun hWall(x: Int, y: Int): Boolean {
            if (x !in 0 until w || y !in 0 until h) return false
            val i = y * w + x
            return colsClosed[i] && ccV[i] in minT..maxT && ccH[i] >= minT * 3
        }

        companion object {
            /**
             * Thresholds follow the image: a photo of a printout is greyer than a digital brochure. In coloured
             * brochures walls are dark GREY while wood, beds and sofas are coloured, so only grey pixels count as
             * wall there, and blue-tinted strips are window glass. Tinted photos (no grey walls) skip that.
             */
            fun fromArgb(w: Int, h: Int, argb: IntArray): Mask {
                val n = w * h
                val lum = IntArray(n)
                val chroma = IntArray(n)
                val blue = IntArray(n)
                for (i in 0 until n) {
                    val c = argb[i]
                    val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                    lum[i] = (0.299f * r + 0.587f * g + 0.114f * b).toInt().coerceIn(0, 255)
                    chroma[i] = max(r, max(g, b)) - min(r, min(g, b))
                    blue[i] = b - r
                }
                val t = otsu(lum)
                val darkT = (t - 25).coerceIn(80, 140)
                val inkT = (t + 5).coerceIn(130, 200)
                var darkCount = 0
                var greyDark = 0
                for (i in 0 until n) if (lum[i] < darkT) { darkCount++; if (chroma[i] < GREY) greyDark++ }
                val greyWalls = darkCount > 0 && greyDark >= darkCount * 0.5f
                val darkMask = BooleanArray(n) { lum[it] < darkT && (!greyWalls || chroma[it] < GREY) }
                val inkMask = BooleanArray(n) { lum[it] < inkT }
                val glassMask = if (greyWalls) BooleanArray(n) { blue[it] >= 18 && lum[it] in 70..225 } else BooleanArray(n)
                // Coloured brochures have blue glass strips and dark grey solid walls; CAD drawings / printout photos
                // have no glass strips and often thin, lighter double-line walls, so use the ink mask with wider closing.
                val hasGlass = glassMask.count { it } >= n * 0.001f
                return if (!hasGlass) {
                    Mask(w, h, inkMask, inkMask, BooleanArray(n), brochure = false)
                } else {
                    Mask(w, h, darkMask, inkMask, glassMask, brochure = greyWalls)
                }
            }

            private const val GREY = 24

            fun otsu(lum: IntArray): Int {
                val hist = IntArray(256)
                for (v in lum) hist[v]++
                val total = lum.size.toDouble()
                var sum = 0.0
                for (i in 0..255) sum += i * hist[i].toDouble()
                var sumB = 0.0; var wB = 0.0; var best = 0.0; var t = 128
                for (i in 0..255) {
                    wB += hist[i]
                    if (wB == 0.0) continue
                    val wF = total - wB
                    if (wF == 0.0) break
                    sumB += i * hist[i].toDouble()
                    val mB = sumB / wB
                    val mF = (sum - sumB) / wF
                    val between = wB * wF * (mB - mF) * (mB - mF)
                    if (between > best) { best = between; t = i }
                }
                return t
            }
        }
    }

    fun load(path: String, maxSide: Int = 1200): Mask? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bm = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val px = IntArray(bm.width * bm.height)
        bm.getPixels(px, 0, bm.width, 0, 0, bm.width, bm.height)
        Mask.fromArgb(bm.width, bm.height, px).also { bm.recycle() }
    }.getOrNull()

    private fun colScore(m: Mask, x: Int, y0: Int, y1: Int): Float {
        if (y1 <= y0) return 0f
        var c = 0
        for (y in y0..y1) if (m.vWall(x, y)) c++
        return c.toFloat() / (y1 - y0 + 1)
    }

    private fun rowScore(m: Mask, y: Int, x0: Int, x1: Int): Float {
        if (x1 <= x0) return 0f
        var c = 0
        for (x in x0..x1) if (m.hWall(x, y)) c++
        return c.toFloat() / (x1 - x0 + 1)
    }

    /**
     * Inner face of the wall nearest [edge] within [from]..[to]; [inward] is +1 when the room lies at higher
     * coordinates. Walls with door gaps still score well; null when no wall line is found.
     */
    private fun face(score: (Int) -> Float, edge: Float, from: Int, to: Int, inward: Int): Float? {
        if (to <= from) return null
        val s = FloatArray(to - from + 1) { score(from + it) }
        val best = s.maxOrNull() ?: return null
        if (best < 0.3f) return null
        var i = s.indices.filter { s[it] >= best * 0.8f }.minByOrNull { abs(from + it - edge) } ?: return null
        while (i + inward in s.indices && s[i + inward] >= best * 0.4f) i += inward
        return from + i + if (inward > 0) 1f else 0f
    }

    /**
     * [box] snapped to the inner faces of the surrounding walls; sides with no wall line found keep their position.
     * Each edge looks [outward] / [inward] (shares of the box size) beyond / inside itself for a wall.
     */
    fun snapRoom(m: Mask, box: FloatArray, outward: Float = 0.4f, inward: Float = 0.25f): FloatArray {
        var (x0, y0, x1, y1) = box
        repeat(2) {
            val bw = x1 - x0
            val bh = y1 - y0
            if (bw < 8 || bh < 8) return floatArrayOf(x0, y0, x1, y1)
            val ya = (y0 + bh * 0.15f).toInt()
            val yb = (y1 - bh * 0.15f).toInt()
            val col = { x: Int -> colScore(m, x, ya, yb) }
            val nx0 = face(col, x0, max(0, (x0 - bw * outward).toInt()), min(m.w - 1, (x0 + bw * inward).toInt()), +1) ?: x0
            val nx1 = face(col, x1, max(0, (x1 - bw * inward).toInt()), min(m.w - 1, (x1 + bw * outward).toInt()), -1) ?: x1
            if (nx1 - nx0 in bw * 0.5f..bw * 1.8f) { x0 = nx0; x1 = nx1 }

            val nw = x1 - x0
            val xa = (x0 + nw * 0.15f).toInt()
            val xb = (x1 - nw * 0.15f).toInt()
            val row = { y: Int -> rowScore(m, y, xa, xb) }
            val ny0 = face(row, y0, max(0, (y0 - bh * outward).toInt()), min(m.h - 1, (y0 + bh * inward).toInt()), +1) ?: y0
            val ny1 = face(row, y1, max(0, (y1 - bh * inward).toInt()), min(m.h - 1, (y1 + bh * outward).toInt()), -1) ?: y1
            if (ny1 - ny0 in bh * 0.5f..bh * 1.8f) { y0 = ny0; y1 = ny1 }
        }
        return floatArrayOf(x0, y0, x1, y1)
    }

    /** An opening on one side of a room: [start] from the left / top corner and [length], in pixels. */
    data class Placed(val side: String, val start: Float, val length: Float)

    private fun horizontalSide(side: String) = side == "top" || side == "bottom"

    /** Share of [side] of [room] that has a wall line behind it (doors make gaps; an open side has almost none). */
    fun sideCover(m: Mask, room: FloatArray, side: String): Float {
        val (x0, y0, x1, y1) = room
        val lo = (if (horizontalSide(side)) x0 else y0).toInt()
        val hi = (if (horizontalSide(side)) x1 else y1).toInt()
        if (hi - lo < 4) return 0f
        var c = 0
        for (t in lo until hi) if (wallAt(m, room, side, t)) c++
        return c.toFloat() / (hi - lo)
    }

    /**
     * True when a door swing arc (a quarter circle with the opening's width as radius, hinged at either end of the
     * gap, opening to either side of the wall) is drawn at [p]. Windows have no arc.
     */
    fun hasSwing(m: Mask, room: FloatArray, p: Placed): Boolean {
        val (x0, y0, x1, y1) = room
        val horiz = horizontalSide(p.side)
        val r = p.length
        if (r < 8f) return false
        val face = when (p.side) { "top" -> y0; "bottom" -> y1; "left" -> x0; else -> x1 }
        val a = (if (horiz) x0 else y0) + p.start
        val b = a + r
        fun ink(x: Float, y: Float): Boolean {
            val xi = x.roundToInt(); val yi = y.roundToInt()
            for (dy in -2..2) for (dx in -2..2) {
                val px = xi + dx; val py = yi + dy
                if (px in 0 until m.w && py in 0 until m.h && m.ink[py * m.w + px]) return true
            }
            return false
        }
        for (shift in listOf(0, 1, -1, 2, -2, 3, -3).map { it * m.minT }) for (hinge in listOf(a, b)) for (dir in listOf(1f, -1f)) {
            val toward = if (hinge == a) 1f else -1f
            var hits = 0
            var n = 0
            var deg = 15
            while (deg <= 75) {
                val t = Math.toRadians(deg.toDouble())
                fun at(radius: Float): Pair<Float, Float> {
                    val along = hinge + toward * radius * kotlin.math.cos(t).toFloat()
                    val across = face + shift + dir * radius * kotlin.math.sin(t).toFloat()
                    return if (horiz) along to across else across to along
                }
                fun inkAt(q: Pair<Float, Float>): Boolean {
                    val px = q.first.roundToInt(); val py = q.second.roundToInt()
                    return px in 0 until m.w && py in 0 until m.h && m.ink[py * m.w + px]
                }
                n++
                val (x, y) = at(r)
                if (ink(x, y) && !inkAt(at(r * 0.8f)) && !inkAt(at(r * 1.2f))) hits++
                deg += 5
            }
            if (hits >= n * 0.7f) return true
        }
        return false
    }

    /**
     * A door from its hinge ([hx], [hy]) and latch ([lx], [ly]) points: the gap runs between them, so its direction
     * picks the wall even at a corner, where the open leaf lies alongside the other wall. A gap reaching past the
     * room's corner is kept at that end of the wall.
     */
    fun placeDoor(room: FloatArray, hx: Float, hy: Float, lx: Float, ly: Float): Placed? {
        val (x0, y0, x1, y1) = room
        val dx = abs(lx - hx)
        val dy = abs(ly - hy)
        if (max(dx, dy) < 2f) return null
        val flat = dx >= dy
        val mx = (hx + lx) / 2
        val my = (hy + ly) / 2
        val side = if (flat) (if (abs(my - y0) <= abs(my - y1)) "top" else "bottom")
        else (if (abs(mx - x0) <= abs(mx - x1)) "left" else "right")
        val d = if (flat) min(abs(my - y0), abs(my - y1)) else min(abs(mx - x0), abs(mx - x1))
        if (d > (if (flat) y1 - y0 else x1 - x0) * 0.35f) return null
        val lo = if (flat) x0 else y0
        val hi = if (flat) x1 else y1
        val len = min(if (flat) dx else dy, hi - lo)
        val start = (if (flat) min(hx, lx) else min(hy, ly)).coerceIn(lo, hi - len)
        return Placed(side, start - lo, len)
    }

    /** Is pixel [t] along [side] of [room] covered by the wall (just outside the room's inner face)? */
    private fun wallAt(m: Mask, room: FloatArray, side: String, t: Int): Boolean {
        val (x0, y0, x1, y1) = room
        for (k in 1..m.minT) {
            val hit = when (side) {
                "top" -> m.hWall(t, y0.toInt() - k)
                "bottom" -> m.hWall(t, y1.toInt() + k - 1)
                "left" -> m.vWall(x0.toInt() - k, t)
                else -> m.vWall(x1.toInt() + k - 1, t)
            }
            if (hit) return true
        }
        return false
    }

    /**
     * Which side of [room] the opening drawn at [o] is on, and where along it. The wall line runs through the
     * opening's gap, so the side whose wall is missing there wins; the gap itself gives the exact start and width.
     */
    fun place(m: Mask?, room: FloatArray, o: FloatArray): Placed? {
        val (x0, y0, x1, y1) = room
        val ow = o[2] - o[0]
        val oh = o[3] - o[1]
        val cx = (o[0] + o[2]) / 2
        val cy = (o[1] + o[3]) / 2
        val flat = ow >= oh * 1.3f
        val tall = oh >= ow * 1.3f
        val sides = buildList {
            if (!tall) { add("top" to abs(cy - y0)); add("bottom" to abs(cy - y1)) }
            if (!flat) { add("left" to abs(cx - x0)); add("right" to abs(cx - x1)) }
        }.filter { (side, d) -> d <= (if (horizontalSide(side)) y1 - y0 else x1 - x0) * 0.35f }
        if (sides.isEmpty()) return null

        fun raw(side: String) = if (horizontalSide(side)) o[0] to o[2] else o[1] to o[3]

        fun cover(side: String): Float {
            if (m == null) return 0f
            val (s, e) = raw(side)
            if (e - s < 2) return 1f
            var c = 0; var n = 0
            for (t in s.toInt()..e.toInt()) { n++; if (wallAt(m, room, side, t)) c++ }
            return c.toFloat() / n
        }

        val side = sides.minWithOrNull(compareBy<Pair<String, Float>>({ (cover(it.first) * 4).roundToInt() }, { it.second }))!!.first
        val lo0 = if (horizontalSide(side)) x0 else y0
        val hi0 = if (horizontalSide(side)) x1 else y1
        val (rs, re) = raw(side)
        val len0 = min(re - rs, hi0 - lo0)
        if (len0 < 2) return null
        var s = rs.coerceIn(lo0, hi0 - len0)
        var e = s + len0

        if (m != null) {
            val lo = (if (horizontalSide(side)) x0 else y0).toInt()
            val hi = (if (horizontalSide(side)) x1 else y1).toInt()
            val mid = ((s + e) / 2).toInt()
            if (!wallAt(m, room, side, mid)) {
                var a = mid; var b = mid
                while (a - 1 >= lo && !wallAt(m, room, side, a - 1)) a--
                while (b + 1 < hi && !wallAt(m, room, side, b + 1)) b++
                val gap = (b - a + 1).toFloat()
                if (gap in (e - s) * 0.5f..(e - s) * 1.6f) { s = a.toFloat(); e = b + 1f }
            }
        }
        val origin = if (horizontalSide(side)) x0 else y0
        return Placed(side, s - origin, e - s)
    }

    /** Contiguous gaps in the wall along [side] of [room] with pixel length in [minPx]..[maxPx]. */
    fun findGaps(m: Mask, room: FloatArray, side: String, minPx: Int, maxPx: Int): List<Placed> {
        val (x0, y0, x1, y1) = room
        val lo = (if (horizontalSide(side)) x0 else y0).toInt()
        val hi = (if (horizontalSide(side)) x1 else y1).toInt()
        if (hi - lo < minPx) return emptyList()
        val out = mutableListOf<Placed>()
        var t = lo
        while (t < hi) {
            if (wallAt(m, room, side, t)) { t++; continue }
            val start = t
            while (t < hi && !wallAt(m, room, side, t)) t++
            val len = t - start
            if (len in minPx..maxPx) out += Placed(side, (start - lo).toFloat(), len.toFloat())
        }
        return out
    }

    /** Is there window glass in the wall just outside [side] of [room] at pixel [t] along it? */
    private fun glassAt(m: Mask, room: FloatArray, side: String, t: Int): Boolean {
        val (x0, y0, x1, y1) = room
        val band = max(m.minT * 3, 8)
        for (k in 1..band) {
            val (px, py) = when (side) {
                "top" -> t to y0.toInt() - k
                "bottom" -> t to y1.toInt() + k - 1
                "left" -> x0.toInt() - k to t
                else -> x1.toInt() + k - 1 to t
            }
            if (px in 0 until m.w && py in 0 until m.h && m.glass[py * m.w + px]) return true
        }
        return false
    }

    /** Share of [p] (along [side] of [room]) with window glass in the wall. */
    fun glassShare(m: Mask, room: FloatArray, p: Placed): Float {
        val lo = ((if (horizontalSide(p.side)) room[0] else room[1]) + p.start).toInt()
        val n = p.length.toInt()
        if (n <= 0) return 0f
        var c = 0
        for (t in lo until lo + n) if (glassAt(m, room, p.side, t)) c++
        return c.toFloat() / n
    }

    /** Windows drawn as glass strips inside the wall along [side] of [room], at least [minPx] long. */
    fun glassRuns(m: Mask, room: FloatArray, side: String, minPx: Int): List<Placed> {
        val (x0, y0, x1, y1) = room
        val lo = (if (horizontalSide(side)) x0 else y0).toInt()
        val hi = (if (horizontalSide(side)) x1 else y1).toInt()
        val out = mutableListOf<Placed>()
        var t = lo
        while (t < hi) {
            if (!glassAt(m, room, side, t)) { t++; continue }
            val start = t
            var end = t
            var miss = 0
            while (t < hi && miss <= m.minT) {
                if (glassAt(m, room, side, t)) { end = t + 1; miss = 0 } else miss++
                t++
            }
            if (end - start >= minPx) out += Placed(side, (start - lo).toFloat(), (end - start).toFloat())
        }
        return out
    }

    /** True when the wall gap [p] contains thin parallel ink lines (the standard floor-plan symbol for a window). */
    fun hasWindowLines(m: Mask, room: FloatArray, p: Placed): Boolean {
        val (x0, y0, x1, y1) = room
        val horiz = horizontalSide(p.side)
        val lo = ((if (horiz) x0 else y0) + p.start + p.length * 0.15f).toInt()
        val hi = ((if (horiz) x0 else y0) + p.start + p.length * 0.85f).toInt()
        if (hi <= lo) return false
        val band = max(m.minT * 2, 6)
        val face = when (p.side) { "top" -> y0.toInt(); "bottom" -> y1.toInt(); "left" -> x0.toInt(); else -> x1.toInt() }
        val step = if (p.side == "top" || p.side == "left") -1 else 1
        var inkCols = 0
        for (t in lo..hi) {
            var hasInk = false
            for (k in 1..band) {
                val px = if (horiz) t else face + step * k
                val py = if (horiz) face + step * k else t
                if (px in 0 until m.w && py in 0 until m.h && m.ink[py * m.w + px]) { hasInk = true; break }
            }
            if (hasInk) inkCols++
        }
        return inkCols >= (hi - lo + 1) * 0.6f
    }
}
