package com.vk.interiornotes.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignTest {

    private fun run(text: String, start: RoomDesign = RoomDesign()): RoomDesign =
        DesignPlanner.apply(start, DesignPhraseParser.parse(text, start), feet = true).design

    private fun noOverlaps(d: RoomDesign) {
        for (a in d.items) for (b in d.items) if (a.id != b.id) {
            assertFalse("${a.kind} overlaps ${b.kind}", d.box(a).overlaps(d.box(b)))
        }
    }

    @Test
    fun wardrobeCenterBedFullWallLoft() {
        val d = run("Create wardrobe with center bed and full wall loft")
        val ward = d.items.single { it.kind == FurnitureKind.WARDROBE }
        val bed = d.items.single { it.kind == FurnitureKind.BED }
        val loft = d.items.single { it.kind == FurnitureKind.LOFT }
        assertEquals(Wall.LEFT, ward.wall)
        assertEquals(Wall.BACK, bed.wall)
        assertEquals((d.width - bed.length) / 2, bed.offset, 1f)
        assertEquals(ward.wall, loft.wall)
        assertEquals(d.wallLength(loft.wall), loft.length, 1f)
        assertEquals(ward.height, loft.elevation, 1f)
        assertTrue(loft.elevation + loft.height <= d.height + 1f)
        noOverlaps(d)
    }

    @Test
    fun resizeKeepsLoftOnTop() {
        var d = run("wardrobe on left wall and loft")
        d = run("make the wardrobe 7.5 feet tall", d)
        val ward = d.items.single { it.kind == FurnitureKind.WARDROBE }
        val loft = d.items.single { it.kind == FurnitureKind.LOFT }
        assertEquals(7.5f * 304.8f, ward.height, 1f)
        assertEquals(ward.height, loft.elevation, 1f)
        assertEquals(1, d.items.count { it.kind == FurnitureKind.WARDROBE })
    }

    @Test
    fun moveBedTakesSideTables() {
        var d = run("king size bed in the center and side tables")
        assertEquals(2, d.items.count { it.kind == FurnitureKind.SIDE_TABLE })
        assertEquals(1830f, d.items.single { it.kind == FurnitureKind.BED }.length, 1f)
        d = run("move bed to right wall", d)
        assertTrue(d.items.filter { it.kind != FurnitureKind.WARDROBE }.all { it.wall == Wall.RIGHT })
        noOverlaps(d)
    }

    @Test
    fun roomSizeFinishAndRemove() {
        var d = run("room is 12 by 10 feet")
        assertEquals(12 * 304.8f, d.width, 1f)
        assertEquals(10 * 304.8f, d.depth, 1f)
        d = run("white wardrobe on back wall 6 ft wide", d)
        val w = d.items.single()
        assertEquals(Finish.WHITE, w.finish)
        assertEquals(Wall.BACK, w.wall)
        assertEquals(6 * 304.8f, w.length, 1f)
        d = run("remove wardrobe", d)
        assertTrue(d.items.isEmpty())
    }

    @Test
    fun feetAndInches() {
        val cmds = DesignPhraseParser.parse("dresser 3 feet 6 inches wide", RoomDesign())
        assertEquals(3 * 304.8f + 6 * 25.4f, cmds.single().lengthMm!!, 1f)
    }

    @Test
    fun jsonRoundTrip() {
        val d = run("wardrobe with center bed and full wall loft")
        val back = RoomDesign.fromJson(d.toJson())
        assertNotNull(back)
        assertEquals(d, back)
    }
}
