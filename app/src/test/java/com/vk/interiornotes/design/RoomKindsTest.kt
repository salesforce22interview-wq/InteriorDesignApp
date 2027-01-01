package com.vk.interiornotes.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomKindsTest {
    private val rooms = listOf(
        "Pooja", "Kitchen", "Master Bedroom", "Living", "Dining", "Study", "Foyer", "Toilet 1", "Balcony", "Store",
    )

    @Test fun everyRoomListResolves() {
        for (r in rooms) {
            val kinds = kindsForRoom(r)
            assertTrue(r, kinds.isNotEmpty())
            assertEquals(r, kinds.distinct().size, kinds.size)
        }
    }

    @Test fun livingShowsLivingItemsFirstAndHidesKitchenUnits() {
        val living = kindsForRoom("Living room")
        assertTrue(FurnitureKind.TV_UNIT in living)
        assertTrue(FurnitureKind.PROFILE_GLASS in living)
        assertTrue(FurnitureKind.KITCHEN_TALL !in living)
        val (first, more) = shapeLabelsForRoom("Living room")
        assertTrue("TV Unit" in first)
        assertTrue("Kitchen Tall Unit" in more)
    }

    @Test fun newUnitsParseFromLabels() {
        assertEquals(FurnitureKind.KITCHEN_TALL, parseKind("Kitchen Tall Unit"))
        assertEquals(FurnitureKind.ROLLER_SHUTTER, parseKind("Roller Shutter"))
        assertEquals(FurnitureKind.PROFILE_GLASS, parseKind("Profile Glass Storage"))
        assertEquals(FurnitureKind.PROFILE_GLASS, parseKind("storage with profile glass"))
        assertEquals(FurnitureKind.KITCHEN_COUNTER, parseKind("Kitchen Counter"))
        assertEquals(FurnitureKind.CROCKERY, parseKind("Crockery"))
    }
}
