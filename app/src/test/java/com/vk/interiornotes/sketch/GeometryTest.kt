package com.vk.interiornotes.sketch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryTest {

    @Test
    fun straightenTurnsWobblyQuadIntoRectangle() {
        val wobbly = listOf(Pt(100f, 104f), Pt(402f, 96f), Pt(396f, 305f), Pt(104f, 298f))
        val r = Geometry.straighten(wobbly, closed = true)
        assertEquals(r[0].y, r[1].y, 0.001f)
        assertEquals(r[2].y, r[3].y, 0.001f)
        assertEquals(r[1].x, r[2].x, 0.001f)
        assertEquals(r[3].x, r[0].x, 0.001f)
        assertEquals(100f, r[0].y, 0.001f) // average of 104 and 96
    }

    @Test
    fun straightenKeepsRealSlopes() {
        val slanted = listOf(Pt(0f, 0f), Pt(100f, 60f))
        assertEquals(slanted, Geometry.straighten(slanted, closed = false))
    }

    @Test
    fun freehandRectangleStrokeBecomesFourCornerClosedShape() {
        val stroke = mutableListOf<Pt>()
        fun line(a: Pt, b: Pt) { for (i in 0 until 20) stroke += Pt(a.x + (b.x - a.x) * i / 20f, a.y + (b.y - a.y) * i / 20f + (i % 3)) }
        line(Pt(150f, 100f), Pt(400f, 103f))
        line(Pt(400f, 103f), Pt(405f, 300f))
        line(Pt(405f, 300f), Pt(98f, 296f))
        line(Pt(98f, 296f), Pt(102f, 105f))
        line(Pt(102f, 105f), Pt(140f, 102f))
        val shape = Geometry.strokeToShape(stroke)
        assertNotNull(shape)
        shape!!
        assertTrue(shape.closed)
        assertEquals(4, shape.points.size)
        val b = Geometry.bounds(shape.points)
        for (p in shape.points) {
            assertTrue(p.x == b[0] || p.x == b[2])
            assertTrue(p.y == b[1] || p.y == b[3])
        }
    }

    @Test
    fun axisSnapLocksNearHorizontal() {
        assertEquals(Pt(200f, 50f), Geometry.axisSnap(Pt(0f, 50f), Pt(200f, 58f)))
        assertEquals(Pt(10f, 300f), Geometry.axisSnap(Pt(10f, 0f), Pt(25f, 300f)))
    }

    @Test
    fun parsesSizesAsDesignersWriteThem() {
        assertEquals(2690.0, Measurement.parseNumber("2690")!!, 1e-9)
        assertEquals(6.5, Measurement.parseNumber("6.5")!!, 1e-9)
        assertEquals(2.5, Measurement.parseNumber("2½")!!, 1e-9)
        assertEquals(3.5, Measurement.parseNumber("3 1/2")!!, 1e-9)
        assertEquals(0.75, Measurement.parseNumber("3/4")!!, 1e-9)
        assertNull(Measurement.parseNumber("abc"))
        assertNull(Measurement.parseNumber(""))
    }

    @Test
    fun convertsUnitsToMillimetres() {
        assertEquals(1981.2, Measurement("6.5", LengthUnit.FT).toMillimetres()!!, 1e-6)
        assertEquals(2590.8, Measurement("8", LengthUnit.FT_IN, "6").toMillimetres()!!, 1e-6)
        assertEquals("8' 6\"", Measurement("8", LengthUnit.FT_IN, "6").display())
        assertEquals("2690 mm", Measurement("2690", LengthUnit.MM).display())
    }

    @Test
    fun drawingRoundTripsThroughJson() {
        val d = Drawing(
            elements = listOf(
                ShapeEl(points = Geometry.rect(Pt(0f, 0f), Pt(10f, 20f)), closed = true, label = "Window",
                    edgeSizes = mapOf(0 to Measurement("910", LengthUnit.MM))),
                DimensionEl(a = Pt(1f, 1f), b = Pt(1f, 5f), size = Measurement("530", LengthUnit.MM)),
                TextEl(at = Pt(3f, 3f), text = "Loft"),
            )
        )
        assertEquals(d, Drawing.fromJson(d.toJson()))
    }
}
