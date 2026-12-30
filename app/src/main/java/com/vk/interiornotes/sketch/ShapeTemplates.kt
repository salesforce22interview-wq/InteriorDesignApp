package com.vk.interiornotes.sketch

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Ready-made outlines for the Shapes tool, placed by dragging out the box they fill. */
enum class ShapeKind(val label: String) {
    BOX("Box"),
    ROUNDED_RECT("Rounded box"),
    CIRCLE("Circle"),
    PILL("Capsule"),
    ARCH("Arch"),
    HALF_CIRCLE("Semi-circle"),
    QUARTER_CIRCLE("Quarter arch"),
    L_SHAPE("L-shape"),
    U_SHAPE("U-shape"),
    T_SHAPE("T-shape"),
    TRIANGLE("Triangle"),
    TRAPEZOID("Trapezoid"),
    DIAMOND("Diamond"),
    PENTAGON("Pentagon"),
    HEXAGON("Hexagon"),
    OCTAGON("Octagon"),
    STAR("Star"),
    HEART("Heart");

    /** Corners in 0..1 of the box (x right, y down). BOX matches [Geometry.rect]'s corner order. */
    val unit: List<Pt> by lazy { normalize(raw()) }

    private fun raw(): List<Pt> = when (this) {
        BOX -> listOf(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f))
        ROUNDED_RECT -> roundedBox(0.22f)
        CIRCLE -> (0 until 32).map { k ->
            val a = 2 * PI * k / 32
            Pt((0.5 + 0.5 * cos(a)).toFloat(), (0.5 + 0.5 * sin(a)).toFloat())
        }
        PILL -> roundedBox(0.49f)
        ARCH -> buildList {
            add(Pt(0f, 1f))
            for (k in 0..12) {
                val a = PI - k * PI / 12
                add(Pt((0.5 + 0.5 * cos(a)).toFloat(), (0.5 - 0.5 * sin(a)).toFloat()))
            }
            add(Pt(1f, 1f))
        }
        HALF_CIRCLE -> buildList {
            for (k in 0..16) {
                val a = PI - k * PI / 16
                add(Pt((0.5 + 0.5 * cos(a)).toFloat(), (1.0 - sin(a)).toFloat()))
            }
        }
        QUARTER_CIRCLE -> buildList {
            add(Pt(0f, 1f))
            for (k in 0..12) {
                val a = PI / 2 - k * (PI / 2) / 12
                add(Pt(cos(a).toFloat(), (1.0 - sin(a)).toFloat()))
            }
        }
        L_SHAPE -> listOf(Pt(0f, 0f), Pt(0.4f, 0f), Pt(0.4f, 0.6f), Pt(1f, 0.6f), Pt(1f, 1f), Pt(0f, 1f))
        U_SHAPE -> listOf(
            Pt(0f, 0f), Pt(0.28f, 0f), Pt(0.28f, 0.68f), Pt(0.72f, 0.68f),
            Pt(0.72f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f),
        )
        T_SHAPE -> listOf(
            Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 0.34f), Pt(0.68f, 0.34f),
            Pt(0.68f, 1f), Pt(0.32f, 1f), Pt(0.32f, 0.34f), Pt(0f, 0.34f),
        )
        TRIANGLE -> listOf(Pt(0.5f, 0f), Pt(1f, 1f), Pt(0f, 1f))
        TRAPEZOID -> listOf(Pt(0.2f, 0f), Pt(0.8f, 0f), Pt(1f, 1f), Pt(0f, 1f))
        DIAMOND -> listOf(Pt(0.5f, 0f), Pt(1f, 0.5f), Pt(0.5f, 1f), Pt(0f, 0.5f))
        PENTAGON -> listOf(Pt(0.5f, 0f), Pt(1f, 0.38f), Pt(0.81f, 1f), Pt(0.19f, 1f), Pt(0f, 0.38f))
        HEXAGON -> listOf(Pt(0.25f, 0f), Pt(0.75f, 0f), Pt(1f, 0.5f), Pt(0.75f, 1f), Pt(0.25f, 1f), Pt(0f, 0.5f))
        OCTAGON -> listOf(
            Pt(0.29f, 0f), Pt(0.71f, 0f), Pt(1f, 0.29f), Pt(1f, 0.71f),
            Pt(0.71f, 1f), Pt(0.29f, 1f), Pt(0f, 0.71f), Pt(0f, 0.29f),
        )
        STAR -> (0 until 10).map { k ->
            val r = if (k % 2 == 0) 0.5 else 0.2
            val a = -PI / 2 + k * PI / 5
            Pt((0.5 + r * cos(a)).toFloat(), (0.5 + r * sin(a)).toFloat())
        }
        HEART -> (0 until 28).map { k ->
            val t = 2 * PI * k / 28
            val x = 16 * sin(t).pow(3.0)
            val y = -(13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t))
            Pt(x.toFloat(), y.toFloat())
        }
    }

    /** The outline filling the box with opposite corners [a] and [b]. */
    fun fit(a: Pt, b: Pt): List<Pt> {
        val l = min(a.x, b.x); val r = max(a.x, b.x)
        val t = min(a.y, b.y); val btm = max(a.y, b.y)
        return unit.map { Pt(l + it.x * (r - l), t + it.y * (btm - t)) }
    }

    private companion object {
        fun roundedBox(r: Float): List<Pt> = buildList {
            val corners = listOf(
                Triple(1f - r, r, -PI / 2),
                Triple(1f - r, 1f - r, 0.0),
                Triple(r, 1f - r, PI / 2),
                Triple(r, r, PI),
            )
            for ((cx, cy, start) in corners) {
                for (k in 0..4) {
                    val a = start + k * (PI / 2) / 4
                    add(Pt((cx + r * cos(a)).toFloat(), (cy + r * sin(a)).toFloat()))
                }
            }
        }

        fun normalize(pts: List<Pt>): List<Pt> {
            val b = Geometry.bounds(pts)
            val w = (b[2] - b[0]).coerceAtLeast(1e-6f)
            val h = (b[3] - b[1]).coerceAtLeast(1e-6f)
            return pts.map { Pt((it.x - b[0]) / w, (it.y - b[1]) / h) }
        }
    }
}
