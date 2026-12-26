package com.vk.interiornotes.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MapLinksTest {

    @Test
    fun prefersDroppedPinOverViewportCentre() {
        val url = "https://www.google.com/maps/place/Sayuk/@17.4400,78.3400,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d17.4412!4d78.3489"
        assertEquals(MapPoint(17.4412, 78.3489), MapLinks.parseCoords(url))
    }

    @Test
    fun readsQueryAndGeoForms() {
        assertEquals(MapPoint(17.385, 78.4867), MapLinks.parseCoords("https://maps.google.com/?q=17.385,78.4867"))
        assertEquals(MapPoint(17.385, 78.4867), MapLinks.parseCoords("https://www.google.com/maps/search/?api=1&query=17.385%2C78.4867"))
        assertEquals(MapPoint(12.97, 77.59), MapLinks.parseCoords("geo:12.97,77.59?q=Flat"))
    }

    @Test
    fun shortLinksHaveNoCoordinatesUntilResolved() {
        assertNull(MapLinks.parseCoords("https://maps.app.goo.gl/AbCdEf123"))
    }

    @Test
    fun extractsLinkFromSharedText() {
        val shared = "Sayuk Apartments\nGachibowli, Hyderabad\nhttps://maps.app.goo.gl/AbCdEf123"
        assertEquals("https://maps.app.goo.gl/AbCdEf123", MapLinks.extractUrl(shared))
    }
}
