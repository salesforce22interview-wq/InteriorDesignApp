package com.vk.interiornotes.sketch

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Ready-made outlines for the Shapes tool, placed by dragging out the box they fill. */
enum class ShapeKind(val label: String) {
    BOX("Box"),
    TRIANGLE("Triangle"),
    CIRCLE("Circle"),
    ARCH("Arch"),
    STAR("Star"),
    HEXAGON("Hexagon"),
    DIAMOND("Diamond"),
    L_SHAPE("L-shape");

    /** Corners in 0..1 of the box (x right, y down). BOX matches [Geometry.rect]'s corner order. */
    val unit: List<Pt> by lazy { normalize(raw()) }

    private fun raw(): List<Pt> = when (this) {
        BOX -> listOf(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f))
        TRIANGLE -> listOf(Pt(0.5f, 0f), Pt(1f, 1f), Pt(0f, 1f))
        CIRCLE -> (0 until 32).map { k ->
            val a = 2 * PI * k / 32
            Pt((0.5 + 0.5 * cos(a)).toFloat(), (0.5 + 0.5 * sin(a)).toFloat())
        }
        ARCH -> buildList {
            add(Pt(0f, 1f))
            for (k in 0..12) {
                val a = PI - k * PI / 12
                add(Pt((0.5 + 0.5 * cos(a)).toFloat(), (0.5 - 0.5 * sin(a)).toFloat()))
            }
            add(Pt(1f, 1f))
        }
        STAR -> (0 until 10).map { k ->
            val r = if (k % 2 == 0) 0.5 else 0.2
            val a = -PI / 2 + k * PI / 5
            Pt((0.5 + r * cos(a)).toFloat(), (0.5 + r * sin(a)).toFloat())
        }
        HEXAGON -> listOf(Pt(0.25f, 0f), Pt(0.75f, 0f), Pt(1f, 0.5f), Pt(0.75f, 1f), Pt(0.25f, 1f), Pt(0f, 0.5f))
        DIAMOND -> listOf(Pt(0.5f, 0f), Pt(1f, 0.5f), Pt(0.5f, 1f), Pt(0f, 0.5f))
        L_SHAPE -> listOf(Pt(0f, 0f), Pt(0.4f, 0f), Pt(0.4f, 0.6f), Pt(1f, 0.6f), Pt(1f, 1f), Pt(0f, 1f))
    }

    /** The outline filling the box with opposite corners [a] and [b]. */
    fun fit(a: Pt, b: Pt): List<Pt> {
        val l = min(a.x, b.x); val r = max(a.x, b.x)
        val t = min(a.y, b.y); val btm = max(a.y, b.y)
        return unit.map { Pt(l + it.x * (r - l), t + it.y * (btm - t)) }
    }

    private companion object {
        fun normalize(pts: List<Pt>): List<Pt> {
            val b = Geometry.bounds(pts)
            val w = (b[2] - b[0]).coerceAtLeast(1e-6f)
            val h = (b[3] - b[1]).coerceAtLeast(1e-6f)
            return pts.map { Pt((it.x - b[0]) / w, (it.y - b[1]) / h) }
        }
    }
}
