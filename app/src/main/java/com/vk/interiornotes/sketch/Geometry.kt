package com.vk.interiornotes.sketch

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

object Geometry {

    fun dist(a: Pt, b: Pt): Float = hypot(a.x - b.x, a.y - b.y)

    fun projectOnSegment(p: Pt, a: Pt, b: Pt): Pt {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        if (len2 == 0f) return a
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0f, 1f)
        return Pt(a.x + t * dx, a.y + t * dy)
    }

    fun distToSegment(p: Pt, a: Pt, b: Pt): Float = dist(p, projectOnSegment(p, a, b))

    fun pointInPolygon(p: Pt, poly: List<Pt>): Boolean {
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[j]
            if ((a.y > p.y) != (b.y > p.y) &&
                p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x
            ) inside = !inside
            j = i
        }
        return inside
    }

    /** Positive when the polygon runs clockwise on screen (y grows downwards). */
    fun signedArea(poly: List<Pt>): Float {
        var s = 0f
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[(i + 1) % poly.size]
            s += a.x * b.y - b.x * a.y
        }
        return s / 2f
    }

    fun centroid(points: List<Pt>): Pt {
        if (points.isEmpty()) return Pt(0f, 0f)
        return Pt(points.map { it.x }.average().toFloat(), points.map { it.y }.average().toFloat())
    }

    fun bounds(points: List<Pt>): FloatArray {
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (p in points) {
            minX = min(minX, p.x); minY = min(minY, p.y)
            maxX = max(maxX, p.x); maxY = max(maxY, p.y)
        }
        return floatArrayOf(minX, minY, maxX, maxY)
    }

    /** 0 = horizontal, 90 = vertical, measured in [0, 90]. */
    private fun axisAngle(a: Pt, b: Pt): Double {
        val deg = Math.toDegrees(atan2(abs(b.y - a.y).toDouble(), abs(b.x - a.x).toDouble()))
        return deg
    }

    /**
     * Snaps nearly horizontal / vertical edges to exact horizontal / vertical. Vertices joined by horizontal
     * edges share one y (their average), vertices joined by vertical edges share one x, so corners stay
     * connected and rectangles come out square. Slanted edges outside the tolerance are left alone.
     */
    fun straighten(points: List<Pt>, closed: Boolean, toleranceDeg: Double = 12.0): List<Pt> {
        val n = points.size
        if (n < 2) return points
        val ux = UnionFind(n)
        val uy = UnionFind(n)
        val edges = if (closed) n else n - 1
        for (i in 0 until edges) {
            val j = (i + 1) % n
            val angle = axisAngle(points[i], points[j])
            when {
                angle <= toleranceDeg -> uy.union(i, j)
                angle >= 90 - toleranceDeg -> ux.union(i, j)
            }
        }
        val xs = groupAverage(n, ux) { points[it].x }
        val ys = groupAverage(n, uy) { points[it].y }
        return List(n) { Pt(xs[it], ys[it]) }
    }

    private fun groupAverage(n: Int, uf: UnionFind, value: (Int) -> Float): FloatArray {
        val sum = HashMap<Int, Float>()
        val count = HashMap<Int, Int>()
        for (i in 0 until n) {
            val r = uf.find(i)
            sum[r] = (sum[r] ?: 0f) + value(i)
            count[r] = (count[r] ?: 0) + 1
        }
        return FloatArray(n) { val r = uf.find(it); sum[r]!! / count[r]!! }
    }

    /** Ramer–Douglas–Peucker polyline simplification. */
    fun simplify(points: List<Pt>, epsilon: Float): List<Pt> {
        if (points.size < 3) return points
        var maxD = 0f
        var idx = 0
        val first = points.first()
        val last = points.last()
        for (i in 1 until points.size - 1) {
            val d = distToSegment(points[i], first, last)
            if (d > maxD) { maxD = d; idx = i }
        }
        return if (maxD > epsilon) {
            val left = simplify(points.subList(0, idx + 1), epsilon)
            val right = simplify(points.subList(idx, points.size), epsilon)
            left.dropLast(1) + right
        } else listOf(first, last)
    }

    /** Removes vertices whose turn is smaller than [turnDeg] and vertices that create edges shorter than [minEdge]. */
    fun removeCollinear(points: List<Pt>, closed: Boolean, turnDeg: Double, minEdge: Float): List<Pt> {
        var pts = points.toMutableList()
        var changed = true
        while (changed && pts.size > (if (closed) 3 else 2)) {
            changed = false
            val n = pts.size
            val range = if (closed) 0 until n else 1 until n - 1
            for (i in range) {
                val prev = pts[(i - 1 + n) % n]
                val cur = pts[i]
                val next = pts[(i + 1) % n]
                val shortEdge = dist(prev, cur) < minEdge
                if (shortEdge || turnAngle(prev, cur, next) < turnDeg) {
                    pts.removeAt(i)
                    changed = true
                    break
                }
            }
        }
        if (!closed && pts.size == 2 && dist(pts[0], pts[1]) < minEdge) pts = mutableListOf(pts[0])
        return pts
    }

    /** Direction change at [b] in degrees: 0 means straight on, 90 a right-angle corner. */
    fun turnAngle(a: Pt, b: Pt, c: Pt): Double {
        val v1x = (b.x - a.x).toDouble(); val v1y = (b.y - a.y).toDouble()
        val v2x = (c.x - b.x).toDouble(); val v2y = (c.y - b.y).toDouble()
        val l1 = hypot(v1x, v1y); val l2 = hypot(v2x, v2y)
        if (l1 == 0.0 || l2 == 0.0) return 0.0
        val cos = ((v1x * v2x + v1y * v2y) / (l1 * l2)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cos))
    }

    data class StrokeShape(val points: List<Pt>, val closed: Boolean)

    /**
     * Turns a rough finger stroke into clean corners: simplify, detect whether it was closed, drop
     * near-straight vertices, then snap edges to horizontal / vertical.
     */
    fun strokeToShape(stroke: List<Pt>, snapToAxes: Boolean = true): StrokeShape? {
        if (stroke.size < 2) return null
        val b = bounds(stroke)
        val diag = hypot(b[2] - b[0], b[3] - b[1])
        if (diag < 1f) return null
        var pts = simplify(stroke, max(diag * 0.04f, 2f))
        val closed = pts.size >= 4 && dist(pts.first(), pts.last()) < diag * 0.18f
        if (closed) pts = pts.dropLast(1)
        pts = removeCollinear(pts, closed, turnDeg = 25.0, minEdge = diag * 0.06f)
        if (closed && pts.size < 3) return null
        if (pts.size < 2) return null
        return StrokeShape(if (snapToAxes) straighten(pts, closed) else pts, closed)
    }

    /** Snaps [p] so the segment from [from] is exactly horizontal / vertical when it is close to it. */
    fun axisSnap(from: Pt, p: Pt, toleranceDeg: Double = 8.0): Pt {
        val angle = axisAngle(from, p)
        return when {
            angle <= toleranceDeg -> Pt(p.x, from.y)
            angle >= 90 - toleranceDeg -> Pt(from.x, p.y)
            else -> p
        }
    }

    /** True for a 4-cornered outline whose edges are all horizontal or vertical (a plain box). */
    fun isAxisBox(points: List<Pt>): Boolean {
        if (points.size != 4) return false
        val b = bounds(points)
        val tol = hypot(b[2] - b[0], b[3] - b[1]) * 0.02f
        return points.indices.all { i ->
            val p = points[i]
            val q = points[(i + 1) % 4]
            abs(p.x - q.x) <= tol || abs(p.y - q.y) <= tol
        }
    }

    fun rect(a: Pt, b: Pt): List<Pt> {
        val l = min(a.x, b.x); val r = max(a.x, b.x)
        val t = min(a.y, b.y); val btm = max(a.y, b.y)
        return listOf(Pt(l, t), Pt(r, t), Pt(r, btm), Pt(l, btm))
    }

    private class UnionFind(n: Int) {
        private val parent = IntArray(n) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var c = x
            while (parent[c] != r) { val nx = parent[c]; parent[c] = r; c = nx }
            return r
        }
        fun union(a: Int, b: Int) { parent[find(a)] = find(b) }
    }
}
