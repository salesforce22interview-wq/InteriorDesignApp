package com.vk.interiornotes.design

import com.vk.interiornotes.sketch.Pt
import com.vk.interiornotes.sketch.ShapeEl
import com.vk.interiornotes.ui.project.isRateInput
import com.vk.interiornotes.ui.project.rateOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class ShapeOutlineTest {

    /** A finger stroke along [corners] and back to the start, with [perEdge] points per edge. */
    private fun stroke(corners: List<Pt>, perEdge: Int = 12): List<Pt> = buildList {
        for (k in corners.indices) {
            val a = corners[k]
            val b = corners[(k + 1) % corners.size]
            for (i in 0 until perEdge) {
                val t = i / perEdge.toFloat()
                add(Pt(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t))
            }
        }
        add(corners.first())
    }

    @Test
    fun triangleLoopKeepsThreeCorners() {
        val out = SketchSync.loopOutline(stroke(listOf(Pt(100f, 0f), Pt(200f, 200f), Pt(0f, 200f))))
        assertEquals(3, out.size)
    }

    @Test
    fun roughRectangleLoopBecomesACleanBox() {
        val out = SketchSync.loopOutline(stroke(listOf(Pt(0f, 0f), Pt(300f, 2f), Pt(298f, 200f), Pt(1f, 199f))))
        assertEquals(4, out.size)
        assertNull(SketchSync.outlineOf(ShapeEl(points = out, closed = true)))
    }

    @Test
    fun starLoopKeepsItsPoints() {
        val star = (0 until 10).map { k ->
            val r = if (k % 2 == 0) 100f else 40f
            val a = -PI / 2 + k * PI / 5
            Pt(100f + r * cos(a).toFloat(), 100f + r * sin(a).toFloat())
        }
        val out = SketchSync.loopOutline(stroke(star, perEdge = 6))
        assertEquals(10, out.size)
        assertNotNull(SketchSync.outlineOf(ShapeEl(points = out, closed = true)))
    }

    @Test
    fun circleLoopIsNotABox() {
        val circle = (0 until 48).map { k ->
            val a = k * 2 * PI / 48
            Pt(100f + 100f * cos(a).toFloat(), 100f + 100f * sin(a).toFloat())
        }
        val out = SketchSync.loopOutline(stroke(circle, perEdge = 2))
        assertTrue(out.size > 6)
    }

    @Test
    fun triangleUnitIsPricedOnItsOwnArea() {
        val tri = ShapeEl(points = listOf(Pt(50f, 0f), Pt(100f, 100f), Pt(0f, 100f)), closed = true)
        val item = DesignItem(
            kind = FurnitureKind.CUSTOM, wall = Wall.BACK, offset = 0f,
            length = 1219.2f, depth = 450f, height = 1219.2f, outline = SketchSync.outlineOf(tri),
        )
        assertEquals(0.5, item.faceFill, 0.001)
        assertEquals(8.0, item.sqft, 0.01) // half of a 4 × 4 ft face
    }

    @Test
    fun rateInputAcceptsIndianGroupingAndRejectsSymbols() {
        assertTrue(isRateInput("1,500"))
        assertTrue(isRateInput("1250.50"))
        assertFalse(isRateInput("₹1500"))
        assertFalse(isRateInput("15@0"))
        assertFalse(isRateInput("1.2.3"))
        assertEquals(1500.0, rateOrNull("1,500")!!, 0.001)
        assertNull(rateOrNull("."))
    }

    @Test
    fun everyShapeTemplateFillsTheDraggedBoxAndReachesThreeD() {
        for (k in com.vk.interiornotes.sketch.ShapeKind.entries) {
            val pts = k.fit(Pt(10f, 20f), Pt(110f, 70f))
            val b = com.vk.interiornotes.sketch.Geometry.bounds(pts)
            assertEquals("${k.label} left", 10f, b[0], 0.01f)
            assertEquals("${k.label} top", 20f, b[1], 0.01f)
            assertEquals("${k.label} right", 110f, b[2], 0.01f)
            assertEquals("${k.label} bottom", 70f, b[3], 0.01f)
            val outline = SketchSync.outlineOf(ShapeEl(points = pts, closed = true))
            if (k == com.vk.interiornotes.sketch.ShapeKind.BOX) assertNull(outline) else assertNotNull(k.label, outline)
        }
        assertTrue(com.vk.interiornotes.sketch.Geometry.isAxisBox(com.vk.interiornotes.sketch.ShapeKind.BOX.unit))
        assertFalse(com.vk.interiornotes.sketch.Geometry.isAxisBox(com.vk.interiornotes.sketch.ShapeKind.DIAMOND.unit))
    }

    @Test
    fun colorInputAcceptsNamesAndHexCodesAndRejectsInvalid() {
        assertEquals("#EFE9E1", parseColorInput("cream"))
        assertEquals("#1B365D", parseColorInput("Navy Blue"))
        assertEquals("#8B5A2B", parseColorInput("#8b5a2b"))
        assertEquals("#FFFFFF", parseColorInput("#fff"))
        assertNull(parseColorInput("notacolor"))
        assertNull(parseColorInput("#12345"))
    }
}
