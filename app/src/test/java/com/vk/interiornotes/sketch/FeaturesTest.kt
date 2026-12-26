package com.vk.interiornotes.sketch

import com.vk.interiornotes.util.CadExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturesTest {

    private fun wardrobe() = ShapeEl(
        points = listOf(Pt(0f, 0f), Pt(700f, 0f), Pt(700f, 800f), Pt(0f, 800f)),
        closed = true,
        label = "Wardrobe",
        edgeSizes = mapOf(0 to Measurement("7", LengthUnit.FT), 1 to Measurement("8", LengthUnit.FT)),
    )

    @Test fun areaFromWidthAndHeight() {
        assertEquals(56.0, wardrobe().areaSqFt()!!, 0.01)
    }

    @Test fun noAreaWithoutBothSides() {
        val s = wardrobe().copy(edgeSizes = mapOf(0 to Measurement("7", LengthUnit.FT)))
        assertNull(s.areaSqFt())
    }

    @Test fun scaleFromMeasuredLines() {
        val d = Drawing(elements = listOf(wardrobe()))
        assertEquals(304.8 * 7 / 700, d.mmPerUnit()!!, 0.001)
    }

    @Test fun markerSurvivesJson() {
        val d = Drawing(elements = listOf(MarkerEl(at = Pt(10f, 20f), type = MarkerType.AC, note = "7 ft high")))
        val back = Drawing.fromJson(d.toJson()).elements.single() as MarkerEl
        assertEquals(MarkerType.AC, back.type)
        assertEquals("7 ft high", back.note)
    }

    @Test fun dxfHasLinesAndEnds() {
        val dxf = CadExporter.dxf(Drawing(elements = listOf(wardrobe()))).content
        assertEquals(4, Regex("\nLINE\n").findAll(dxf).count())
        assertTrue(dxf.trimEnd().endsWith("EOF"))
        assertTrue(dxf.contains("Wardrobe"))
    }

    @Test fun svgIsInMillimetres() {
        val r = CadExporter.svg(Drawing(width = 1000f, height = 1300f, elements = listOf(wardrobe())))
        assertTrue(r.scaled)
        assertNotNull(Regex("width=\"([0-9.]+)mm\"").find(r.content))
    }
}
