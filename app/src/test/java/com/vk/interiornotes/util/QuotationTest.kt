package com.vk.interiornotes.util

import com.vk.interiornotes.data.QuoteExtra
import com.vk.interiornotes.data.QuoteSetup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotationTest {

    @Test
    fun extrasArePricedByQtyOrLumpSum() {
        assertEquals(25_000.0, QuoteExtra(name = "Tandem drawer", qty = 5.0, rate = 5000.0).amount, 0.01)
        assertEquals(12_000.0, QuoteExtra(name = "Mouldings", qty = 3.0, unit = QuoteExtra.LUMP_SUM, rate = 12_000.0).amount, 0.01)
        assertEquals("670 sq.ft", QuoteExtra(name = "Ceiling", qty = 670.0, unit = "sq.ft", rate = 55.0).qtyText)
    }

    @Test
    fun setupRoundTripsAndEmptyEncodesBlank() {
        val s = QuoteSetup(
            extras = listOf(QuoteExtra(name = "Bottle pull-out", rate = 5000.0)),
            rates = mapOf(QuoteSetup.key("Kitchen", "Kitchen Counter") to 1600.0),
        )
        val back = QuoteSetup.parse(QuoteSetup.encode(s))
        assertEquals(s, back)
        assertEquals(1600.0, back.rateFor(" kitchen ", "KITCHEN COUNTER")!!, 0.01)
        assertEquals("", QuoteSetup.encode(QuoteSetup()))
        assertTrue(QuoteSetup.parse("not json").extras.isEmpty())
    }

    @Test
    fun estimateTotalIncludesExtras() {
        val e = Estimate(
            listOf(EstimateLine("MBR", "Wall A", "Wardrobe", 49.0, 1300.0)),
            "₹",
            listOf(QuoteExtra(name = "Tandem drawer", qty = 5.0, rate = 5000.0)),
        )
        assertEquals(63_700.0, e.linesTotal, 0.01)
        assertEquals(88_700.0, e.total, 0.01)
    }

    @Test
    fun unitSizesReadInFeetLikeCarpentersSayThem() {
        val bed = com.vk.interiornotes.design.DesignItem(
            kind = com.vk.interiornotes.design.FurnitureKind.BED, wall = com.vk.interiornotes.design.Wall.BACK,
            offset = 0f, length = 1829f, depth = 1981f, height = 450f,
        )
        assertEquals("Bed 6 × 6.5 ft", bed.labelWithSize)
        val wardrobe = bed.copy(kind = com.vk.interiornotes.design.FurnitureKind.WARDROBE, length = 3658f, depth = 600f, height = 2134f)
        assertEquals("Wardrobe 12 × 7 ft", wardrobe.labelWithSize)
        assertTrue(com.vk.interiornotes.design.isPlanArea(" floor plan "))
    }

    @Test
    fun pricedSqftMatchesTheSizeLabel() {
        // Bed 6 × 6.5 ft is a floor unit: priced on its footprint, not its height.
        val bed = com.vk.interiornotes.design.DesignItem(
            kind = com.vk.interiornotes.design.FurnitureKind.BED, wall = com.vk.interiornotes.design.Wall.BACK,
            offset = 0f, length = 1829f, depth = 1981f, height = 450f,
        )
        assertEquals(39.0, bed.sqft, 0.01)
        // Wardrobe 12 × 7 ft is a wall unit: priced on its front face.
        val wardrobe = bed.copy(kind = com.vk.interiornotes.design.FurnitureKind.WARDROBE, length = 3658f, depth = 600f, height = 2134f)
        assertEquals(84.0, wardrobe.sqft, 0.01)
    }

    @Test
    fun amountInIndianWords() {
        assertEquals("Eight Lakh Twenty Seven Thousand Four Hundred Fifty", AmountWords.words(827_450))
        assertEquals("One Crore Five Lakh", AmountWords.words(10_500_000))
        assertEquals("Rupees Nine Thousand Five Hundred Only", AmountWords.inr(9500.0, "₹"))
        assertNull(AmountWords.inr(9500.0, "$"))
    }
}
