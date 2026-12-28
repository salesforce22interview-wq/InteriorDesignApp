package com.vk.interiornotes.design

import com.vk.interiornotes.data.RequirementEntity
import com.vk.interiornotes.sketch.Drawing
import com.vk.interiornotes.sketch.Geometry
import com.vk.interiornotes.sketch.LengthUnit
import com.vk.interiornotes.sketch.Measurement
import com.vk.interiornotes.sketch.Pt
import com.vk.interiornotes.sketch.ShapeEl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SketchSyncTest {

    private fun req(title: String, d: Drawing, id: Long = 1) =
        RequirementEntity(id = id, areaId = 1, title = title, drawingJson = d.toJson())

    private fun mm(v: String) = Measurement(v, LengthUnit.MM)

    /** 3600 x 2900 wall at 10 mm per page unit: a 1200 x 1200 window 600 from the left at 900 sill, a wardrobe at the right end. */
    private fun wall(windowSizes: Map<Int, Measurement> = emptyMap()): Drawing {
        val host = ShapeEl(
            id = "host", points = Geometry.rect(Pt(100f, 100f), Pt(460f, 390f)), closed = true, label = "Wall",
            edgeSizes = mapOf(0 to mm("3600"), 1 to mm("2900")),
        )
        val window = ShapeEl(id = "win", points = Geometry.rect(Pt(160f, 180f), Pt(280f, 300f)), closed = true, label = "Window", edgeSizes = windowSizes)
        val wardrobe = ShapeEl(id = "ward", points = Geometry.rect(Pt(400f, 180f), Pt(460f, 390f)), closed = true, label = "Wardrobe")
        return Drawing(elements = listOf(host, window, wardrobe))
    }

    @Test
    fun wallTitles() {
        assertEquals(Wall.BACK, SketchSync.wallFor("Wall A"))
        assertEquals(Wall.RIGHT, SketchSync.wallFor("Wall B – sketch"))
        assertEquals(Wall.FRONT, SketchSync.wallFor("Wall C (Front)"))
        assertEquals(Wall.LEFT, SketchSync.wallFor("Wall D"))
        assertEquals(Wall.LEFT, SketchSync.wallFor("Left wall – TV unit"))
        assertNull(SketchSync.wallFor("Floor plan"))
        assertNull(SketchSync.wallFor("Reference 1"))
    }

    @Test
    fun labelledBoxesBecomeWindowAndFurnitureIn3D() {
        val d = SketchSync.derive(SketchSync.pickWalls(listOf(req("Wall A", wall()))), RoomDesign())
        assertEquals(3600f, d.width, 1f)
        assertEquals(2900f, d.height, 1f)
        val w = d.openings.single()
        assertEquals(OpeningKind.WINDOW, w.kind)
        assertEquals(Wall.BACK, w.wall)
        assertEquals(600f, w.offset, 1f)
        assertEquals(1200f, w.width, 1f)
        assertEquals(900f, w.sill, 1f)
        assertEquals(1200f, w.height, 1f)
        val ward = d.items.single()
        assertEquals(FurnitureKind.WARDROBE, ward.kind)
        assertEquals(3000f, ward.offset, 1f)
        assertEquals(2100f, ward.height, 1f)
        assertTrue(ward.fromSketch)
    }

    @Test
    fun typedSizeWinsOverDrawnSize() {
        val d = SketchSync.derive(SketchSync.pickWalls(listOf(req("Wall A", wall(mapOf(0 to mm("1500")))))), RoomDesign())
        assertEquals(1500f, d.openings.single().width, 1f)
    }

    @Test
    fun leftWallIsMirroredWhenSeenFromInside() {
        val d = SketchSync.derive(SketchSync.pickWalls(listOf(req("Wall D", wall()))), RoomDesign())
        assertEquals(3600f, d.depth, 1f)
        val w = d.openings.single()
        assertEquals(Wall.LEFT, w.wall)
        assertEquals(3600f - 600f - 1200f, w.offset, 1f)
    }

    @Test
    fun movingDeletingAndAddingIn3DUpdatesTheSketch() {
        val r = req("Wall A", wall())
        val d = SketchSync.derive(SketchSync.pickWalls(listOf(r)), RoomDesign())

        val moved = DesignPlanner.moveTo(d, "ward", Wall.BACK, 2000f)
        val ws = SketchSync.pickWalls(listOf(r)).single()
        val r2 = r.copy(drawingJson = SketchSync.writeBack(ws, moved, emptySet(), LengthUnit.MM).toJson())
        val d2 = SketchSync.derive(SketchSync.pickWalls(listOf(r2)), moved)
        assertEquals(2000f, d2.items.single { it.id == "ward" }.offset, 2f)
        assertEquals(600f, d2.openings.single().offset, 2f)

        val withLoft = DesignPlanner.apply(d2, listOf(DesignCommand(action = "add", item = "loft", wall = "back")), false).design
        val r3 = r2.copy(drawingJson = SketchSync.writeBack(SketchSync.pickWalls(listOf(r2)).single(), withLoft, emptySet(), LengthUnit.MM).toJson())
        assertTrue(Drawing.fromJson(r3.drawingJson).elements.any { it is ShapeEl && it.label == "Loft" })
        val d3 = SketchSync.derive(SketchSync.pickWalls(listOf(r3)), withLoft)
        assertTrue(d3.items.any { it.kind == FurnitureKind.LOFT && it.fromSketch })

        val noWardrobe = d3.copy(items = d3.items.filterNot { it.id == "ward" })
        val r4 = r3.copy(drawingJson = SketchSync.writeBack(SketchSync.pickWalls(listOf(r3)).single(), noWardrobe, setOf("ward"), LengthUnit.MM).toJson())
        val d4 = SketchSync.derive(SketchSync.pickWalls(listOf(r4)), noWardrobe)
        assertTrue(d4.items.none { it.id == "ward" })
    }

    @Test
    fun floorPlanWallSketchCarriesItsDoor() {
        val design = RoomDesign(width = 3000f, depth = 4000f, openings = listOf(Opening(kind = OpeningKind.DOOR, wall = Wall.FRONT, offset = 400f, width = 900f, height = 2100f, sill = 0f)))
        val drawing = SketchSync.newWallDrawing(Wall.FRONT, design, LengthUnit.MM)
        val d = SketchSync.derive(SketchSync.pickWalls(listOf(req(SketchSync.titleFor(Wall.FRONT), drawing))), design)
        val door = d.openings.single()
        assertEquals(OpeningKind.DOOR, door.kind)
        assertEquals(400f, door.offset, 2f)
        assertEquals(900f, door.width, 2f)
        assertEquals(2100f, door.height, 2f)
    }
}
