package com.vk.interiornotes.util

import com.vk.interiornotes.data.DEFAULT_PAYMENT_TERMS
import com.vk.interiornotes.data.Payment
import com.vk.interiornotes.data.ProjectMoney
import com.vk.interiornotes.data.QuoteVersion
import com.vk.interiornotes.design.DesignItem
import com.vk.interiornotes.design.FurnitureKind
import com.vk.interiornotes.design.RoomDesign
import com.vk.interiornotes.design.SketchSync
import com.vk.interiornotes.design.Wall
import com.vk.interiornotes.sketch.Drawing
import com.vk.interiornotes.sketch.InkEl
import com.vk.interiornotes.sketch.Pt
import com.vk.interiornotes.sketch.ShapeEl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyAndCutListTest {

    @Test
    fun milestonesComeFromTheDefaultTerms() {
        val m = ProjectMoney.milestones(DEFAULT_PAYMENT_TERMS)
        assertEquals(listOf("Booking", "Production", "Delivery", "Handover"), m.map { it.first })
        assertEquals(100.0, m.sumOf { it.second }, 0.001)
    }

    @Test
    fun receivedMoneyFillsMilestonesInOrder() {
        val s = ProjectMoney.milestoneStatus(DEFAULT_PAYMENT_TERMS, 100_000.0, 30_000.0)
        assertEquals(10_000.0, s[0].third, 0.01)
        assertEquals(20_000.0, s[1].third, 0.01)
        assertEquals(0.0, s[2].third, 0.01)
    }

    @Test
    fun paymentsAndQuotesRoundTrip() {
        val pays = listOf(Payment(amount = 5000.0, mode = "UPI", note = "Booking"))
        assertEquals(pays, ProjectMoney.payments(ProjectMoney.encodePayments(pays)))
        val quotes = listOf(QuoteVersion(number = 1, subtotal = 1000.0, discountPct = 5.0, gstPct = 18.0, total = 1121.0, fileName = "Quote_v1.pdf"))
        assertEquals(quotes, ProjectMoney.quotes(ProjectMoney.encodeQuotes(quotes)))
        assertTrue(ProjectMoney.payments("garbage").isEmpty())
    }

    @Test
    fun grandTotalAppliesDiscountThenGst() {
        val e = Estimate(listOf(EstimateLine("MBR", "Wall A", "Wardrobe", 10.0, 1000.0)), "₹")
        assertEquals(10_000.0 * 0.9 * 1.18, e.grandTotal(10.0, 18.0), 0.01)
    }

    @Test
    fun perPieceLinesCountPiecesNotArea() {
        val l = EstimateLine("MBR", "3D design", "Side Table", 0.0, 4500.0, qty = 2)
        assertEquals(9000.0, l.amount, 0.01)
        assertEquals(0.0, Estimate(listOf(l), "₹").totalSqft, 0.001)
    }

    @Test
    fun wardrobeCutListHasCarcassShuttersAndSheets() {
        val w = DesignItem(kind = FurnitureKind.WARDROBE, wall = Wall.BACK, offset = 0f, length = 1800f, depth = 600f, height = 2100f)
        val cut = CutList.from(listOf("MBR" to RoomDesign(items = listOf(w))))
        val parts = cut.panels.associateBy { it.part }
        assertEquals(2, parts.getValue("Side").qty)
        assertEquals(3, parts.getValue("Shutter").qty)
        assertTrue(parts.getValue("Back").back)
        assertEquals(12, cut.hinges)
        assertTrue(cut.boardSheets in 3..8)
        assertTrue(cut.toText("Test").contains("Shutter"))
    }

    @Test
    fun mirrorsAndSofasNeedNoCarpentry() {
        val items = listOf(
            DesignItem(kind = FurnitureKind.MIRROR, wall = Wall.LEFT, offset = 0f, length = 750f, depth = 35f, height = 1100f),
            DesignItem(kind = FurnitureKind.SOFA, wall = Wall.FRONT, offset = 0f, length = 2000f, depth = 850f, height = 800f),
        )
        assertTrue(CutList.from(listOf("Living" to RoomDesign(items = items))).isEmpty)
    }

    @Test
    fun closedPenLoopBecomesABoxButScribblesStayInk() {
        val loop = InkEl(id = "loop", points = listOf(
            Pt(100f, 100f), Pt(150f, 98f), Pt(200f, 101f), Pt(201f, 150f), Pt(200f, 200f),
            Pt(150f, 202f), Pt(100f, 199f), Pt(99f, 150f), Pt(102f, 104f),
        ))
        val scribble = InkEl(id = "line", points = (0..9).map { Pt(300f + it * 20f, 300f + (it % 2) * 5f) })
        val out = SketchSync.inkLoopsAsBoxes(Drawing(elements = listOf(loop, scribble)))
        val box = out.elements.first { it.id == "loop" }
        assertTrue(box is ShapeEl && box.closed && box.points.size == 4)
        assertTrue(out.elements.first { it.id == "line" } is InkEl)
    }
}
