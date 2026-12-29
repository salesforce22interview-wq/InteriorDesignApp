package com.vk.interiornotes.design

import com.vk.interiornotes.data.RequirementEntity
import com.vk.interiornotes.sketch.DimensionEl
import com.vk.interiornotes.sketch.Drawing
import com.vk.interiornotes.sketch.Geometry
import com.vk.interiornotes.sketch.LengthUnit
import com.vk.interiornotes.sketch.Measurement
import com.vk.interiornotes.sketch.Pt
import com.vk.interiornotes.sketch.ShapeEl
import com.vk.interiornotes.sketch.TextEl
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

    /** What the sketch editor does when a box is dragged: shift it, and redraw its gap lines to the wall at the new spot. */
    private fun dragBox(drawing: Drawing, id: String, dxMm: Float): Drawing {
        val host = drawing.elements.filterIsInstance<ShapeEl>().maxBy { kotlin.math.abs(Geometry.signedArea(it.points)) }
        val hb = Geometry.bounds(host.points)
        val k = (hb[2] - hb[0]) / SketchSync.measured(host, true)!!
        val box = drawing.elements.first { it.id == id } as ShapeEl
        val moved = box.copy(points = box.points.map { Pt(it.x + dxMm * k, it.y) })
        val sb = Geometry.bounds(moved.points)
        val cy = (sb[1] + sb[3]) / 2
        val gaps = listOf(
            DimensionEl(a = Pt(hb[0], cy), b = Pt(sb[0], cy), size = mm(((sb[0] - hb[0]) / k).toInt().toString()), ownerShapeId = id),
            DimensionEl(a = Pt(sb[2], cy), b = Pt(hb[2], cy), size = mm(((hb[2] - sb[2]) / k).toInt().toString()), ownerShapeId = id),
        )
        return drawing.copy(
            elements = drawing.elements.filterNot { it is DimensionEl && it.ownerShapeId == id }.map { if (it.id == id) moved else it } + gaps,
        )
    }

    @Test
    fun doorDraggedAcrossTheWallSketchMovesIn3DOnEveryWall() {
        for (wall in Wall.entries) {
            val door = Opening(id = "door", kind = OpeningKind.DOOR, wall = wall, offset = 200f, width = 900f, height = 2100f, sill = 0f)
            val design = RoomDesign(width = 3000f, depth = 4000f, openings = listOf(door))
            val drawing = SketchSync.newWallDrawing(wall, design, LengthUnit.MM)
            val wl = design.wallLength(wall)
            // Seen from inside, the left / right walls run the other way, so "drag right" means a different offset change.
            val dx = if (wall.leftIsLow) wl - 900f - 200f - 200f else -(wl - 900f - 200f - 200f)
            val after = dragBox(drawing, "door", dx)
            val d = SketchSync.derive(SketchSync.pickWalls(listOf(req(SketchSync.titleFor(wall), after))), design)
            val moved = d.openings.single()
            assertEquals("door on $wall", wall, moved.wall)
            assertEquals("door on $wall", wl - 900f - 200f, moved.offset, 3f)
        }
    }

    @Test
    fun bedAndCrockeryMoveBothWays() {
        val bed = DesignItem(id = "bed", kind = FurnitureKind.BED, wall = Wall.BACK, offset = 300f, length = 1525f, depth = 2030f, height = 450f)
        val crockery = DesignItem(id = "crock", kind = FurnitureKind.CROCKERY, wall = Wall.BACK, offset = 2400f, length = 1200f, depth = 450f, height = 2100f)
        val design = RoomDesign(width = 4000f, depth = 4000f, items = listOf(bed, crockery))
        val r = req(SketchSync.titleFor(Wall.BACK), SketchSync.newWallDrawing(Wall.BACK, design, LengthUnit.MM))

        val dragged = r.copy(drawingJson = dragBox(Drawing.fromJson(r.drawingJson), "crock", -400f).toJson())
        val d1 = SketchSync.derive(SketchSync.pickWalls(listOf(dragged)), design)
        assertEquals(2000f, d1.items.single { it.id == "crock" }.offset, 3f)
        assertEquals(300f, d1.items.single { it.id == "bed" }.offset, 3f)

        val bedMoved = d1.copy(items = d1.items.map { if (it.id == "bed") it.copy(offset = 100f) else it })
        val back = SketchSync.writeBack(SketchSync.pickWalls(listOf(dragged)).single(), bedMoved, emptySet(), LengthUnit.MM)
        val d2 = SketchSync.derive(SketchSync.pickWalls(listOf(dragged.copy(drawingJson = back.toJson()))), bedMoved)
        assertEquals(100f, d2.items.single { it.id == "bed" }.offset, 3f)
        assertEquals(2000f, d2.items.single { it.id == "crock" }.offset, 3f)
    }

    @Test
    fun latestEditedSketchOfAWallDrivesThe3DAndTheOtherOneFollows() {
        val door = Opening(id = "door", kind = OpeningKind.DOOR, wall = Wall.BACK, offset = 400f, width = 900f, height = 2100f, sill = 0f)
        val design = RoomDesign(width = 3600f, depth = 3000f, openings = listOf(door))
        val drawing = SketchSync.newWallDrawing(Wall.BACK, design, LengthUnit.MM)
        val clean = req("Wall A (Back)", drawing, id = 1).copy(updatedAt = 1000)
        val photo = req("Wall A", dragBox(drawing, "door", 1600f), id = 2).copy(photoPath = "/p.jpg", updatedAt = 2000)

        val d = SketchSync.derive(SketchSync.pickWalls(listOf(clean, photo), design), design)
        assertEquals(2000f, d.openings.single().offset, 3f)

        val groups = SketchSync.wallGroups(listOf(clean, photo), d)
        val pushed = SketchSync.pushPlan(groups, d, emptySet(), LengthUnit.MM, skip = setOf(photo.id))
        val cleanNow = clean.copy(drawingJson = pushed.single { it.first.id == clean.id }.second.toJson(), updatedAt = 3000)
        val again = SketchSync.derive(SketchSync.pickWalls(listOf(cleanNow, photo), d), d)
        assertEquals(2000f, again.openings.single().offset, 3f)
    }

    @Test
    fun doorsAndWindowsCanBeMovedAndAddedIn3D() {
        val door = Opening(id = "door", kind = OpeningKind.DOOR, wall = Wall.BACK, offset = 400f, width = 900f, height = 2100f, sill = 0f)
        val design = RoomDesign(width = 3600f, depth = 3000f, openings = listOf(door), openWalls = setOf(Wall.LEFT))
        val moved = DesignPlanner.moveOpening(design, "door", Wall.RIGHT, 1500f)
        assertEquals(Wall.RIGHT, moved.openings.single().wall)
        assertEquals(1500f, moved.openings.single().offset, 0.5f)
        assertEquals(design, DesignPlanner.moveOpening(design, "door", Wall.LEFT, 100f))

        val (withWindow, win) = DesignPlanner.addOpening(moved, OpeningKind.WINDOW)
        assertEquals(2, withWindow.openings.size)
        assertTrue(win!!.wall != Wall.LEFT)

        val r = req(SketchSync.titleFor(Wall.RIGHT), SketchSync.newWallDrawing(Wall.RIGHT, design.copy(openings = emptyList()), LengthUnit.MM))
        val back = SketchSync.writeBack(SketchSync.pickWalls(listOf(r)).single(), moved, emptySet(), LengthUnit.MM)
        val d = SketchSync.derive(SketchSync.pickWalls(listOf(r.copy(drawingJson = back.toJson()))), moved)
        assertEquals(1500f, d.openings.single { it.wall == Wall.RIGHT }.offset, 3f)
    }

    @Test
    fun everyBoxDrawnOnTheWallShowsUpIn3D() {
        val base = wall()
        val bedByText = ShapeEl(id = "bed", points = Geometry.rect(Pt(300f, 345f), Pt(390f, 390f)), closed = true)
        val bedText = TextEl(at = Pt(340f, 365f), text = "Bed")
        val fridge = ShapeEl(id = "fridge", points = Geometry.rect(Pt(110f, 300f), Pt(150f, 390f)), closed = true, label = "Fridge")
        val plain = ShapeEl(id = "plain", points = Geometry.rect(Pt(300f, 120f), Pt(380f, 160f)), closed = true)
        val drawer = ShapeEl(id = "drawer", points = Geometry.rect(Pt(405f, 300f), Pt(455f, 330f)), closed = true)
        val d = SketchSync.derive(
            SketchSync.pickWalls(listOf(req("Wall A", base.copy(elements = base.elements + listOf(bedByText, bedText, fridge, plain, drawer))))),
            RoomDesign(),
        )
        assertEquals(FurnitureKind.BED, d.items.single { it.id == "bed" }.kind)
        val f = d.items.single { it.id == "fridge" }
        assertEquals(FurnitureKind.CUSTOM, f.kind)
        assertEquals("Fridge", f.displayName)
        assertEquals(FurnitureKind.CUSTOM, d.items.single { it.id == "plain" }.kind)
        assertTrue("a detail drawn inside the wardrobe is not a separate item", d.items.none { it.id == "drawer" })
    }

    @Test
    fun customColourCodeOverridesTheFinish() {
        assertEquals("#8B5A2B", parseHexColor("8b5a2b"))
        assertEquals("#AABBCC", parseHexColor("#abc"))
        assertNull(parseHexColor("walnut"))
        val start = DesignPlanner.apply(RoomDesign(), listOf(DesignCommand(action = "add", item = "wardrobe")), false).design
        val id = start.items.single().id
        val coloured = DesignPlanner.apply(start, listOf(DesignCommand(action = "update", item = "wardrobe", finish = "#8B5A2B")), false, id).design
        assertEquals("#8B5A2B", coloured.items.single().colorHex)
        val back = DesignPlanner.apply(coloured, listOf(DesignCommand(action = "update", item = "wardrobe", finish = "white")), false, id).design
        assertNull(back.items.single().customColor)
        assertEquals(Finish.WHITE.colorHex, back.items.single().colorHex)
    }

    @Test
    fun newRoomSketchesCarryTheTypedSize() {
        val design = RoomDesign(width = 4200f, depth = 3600f, height = 3000f)
        val reqs = Wall.entries.mapIndexed { i, w -> req(SketchSync.titleFor(w), SketchSync.newWallDrawing(w, design, LengthUnit.MM), id = i + 1L) }
        val d = SketchSync.derive(SketchSync.pickWalls(reqs), RoomDesign())
        assertEquals(4200f, d.width, 2f)
        assertEquals(3600f, d.depth, 2f)
        assertEquals(3000f, d.height, 2f)
        assertTrue(d.items.isEmpty())
    }
}
