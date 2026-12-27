package com.vk.interiornotes.sketch

import com.vk.interiornotes.design.FloorPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoSketchTest {

    @Test
    fun homographyMapsCorners() {
        val src = listOf(Pt(100f, 80f), Pt(900f, 140f), Pt(880f, 760f), Pt(120f, 820f))
        val dst = listOf(Pt(0f, 0f), Pt(1000f, 0f), Pt(1000f, 700f), Pt(0f, 700f))
        val h = Homography.fromQuads(src, dst)
        src.zip(dst).forEach { (s, d) ->
            val m = h.map(s)
            assertEquals(d.x, m.x, 0.5f)
            assertEquals(d.y, m.y, 0.5f)
        }
    }

    @Test
    fun beamBecomesStraightBoxAlongTheTop() {
        // A wall photographed at an angle, with a beam hanging below the ceiling across its full width.
        val answer = """
            {"wall":{"corners":[[100,80],[150,920],[880,900],[930,100]]},
             "elements":[{"label":"Concrete beam","box_2d":[100,80,220,920]},
                         {"label":"Switchboard","box_2d":[500,700,540,740]}]}
        """.trimIndent()
        val det = AutoSketch.parse(answer)
        assertEquals("wall outline, Beam, Switchboard", AutoSketch.summary(det))

        val d = AutoSketch.cleanSketch(det, 2000f, 1500f)
        val wall = d.elements.filterIsInstance<ShapeEl>().single { it.label == "Wall" }
        val beam = d.elements.filterIsInstance<ShapeEl>().single { it.label == "Beam" }
        val top = wall.points.minOf { it.y }
        // Beam snaps to the ceiling line and spans the wall, as if drawn by hand.
        assertEquals(top, beam.points.minOf { it.y }, 0.5f)
        assertEquals(wall.points.minOf { it.x }, beam.points.minOf { it.x }, 0.5f)
        assertEquals(wall.points.maxOf { it.x }, beam.points.maxOf { it.x }, 0.5f)
        assertTrue(beam.points.maxOf { it.y } > top)
        assertEquals(1, d.elements.filterIsInstance<MarkerEl>().size)
    }

    @Test
    fun overPhotoUsesImagePixels() {
        val det = AutoSketch.parse("""{"elements":[{"label":"Window","box_2d":[250,500,750,750]}]}""")
        val shape = AutoSketch.overPhoto(det, 4000f, 3000f).single() as ShapeEl
        assertEquals("Window", shape.label)
        assertEquals(2000f, shape.points.minOf { it.x }, 0.1f)
        assertEquals(750f, shape.points.minOf { it.y }, 0.1f)
        assertEquals(3000f, shape.points.maxOf { it.x }, 0.1f)
    }

    @Test
    fun floorPlanParsingAndSizes() {
        val plan = FloorPlan.parse(
            """{"rooms":[{"name":"Master Bedroom","printed":"12'0\" x 14'6\"","widthMm":3657.6,"depthMm":4419.6,"box_2d":[100,100,400,400]}]}""",
        )
        val r = plan.rooms.single()
        assertEquals("Master Bedroom", r.name)
        val m = FloorPlan.measurement(r.depthMm, LengthUnit.FT_IN)
        assertEquals("14", m.value)
        assertEquals("6", m.inches)
        val d = FloorPlan.planDrawing(plan.rooms, 1000f, 800f, LengthUnit.FT)
        val s = d.elements.single() as ShapeEl
        assertEquals("12", s.edgeSizes[0]!!.value)
    }
}
