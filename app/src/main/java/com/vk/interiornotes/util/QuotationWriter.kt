package com.vk.interiornotes.util

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.vk.interiornotes.data.AreaEntity
import com.vk.interiornotes.data.ProjectEntity
import com.vk.interiornotes.data.ProjectExecution
import com.vk.interiornotes.data.ProjectMoney
import com.vk.interiornotes.data.QuoteExtra
import com.vk.interiornotes.design.DesignPlanner
import com.vk.interiornotes.design.DesignRenderer
import com.vk.interiornotes.design.RoomDesign
import com.vk.interiornotes.design.formatLen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lays out the client quotation over as many A4 pages as needed: a room-grouped price table with material,
 * finish and hardware columns, manual hardware / other items, a pricing summary table, payment schedule,
 * terms, and finally 3D views of each room from four angles (no 2D sketches).
 */
internal class QuotationWriter(
    private val doc: PdfDocument,
    private val brand: BrandingPainter,
    private val feet: Boolean,
) {
    class Totals(val subtotal: Double, val grandTotal: Double)

    private val pageW = 595
    private val pageH = 842
    private val margin = 32f
    private val bottom = pageH - margin - 22f
    private val brandColor = Color.parseColor("#1F3A5F")

    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f; typeface = Typeface.DEFAULT_BOLD; color = brandColor }
    private val headPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; typeface = Typeface.DEFAULT_BOLD; color = Color.parseColor("#212529") }
    private val cellPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.3f; color = Color.parseColor("#343A40") }
    private val cellBold = TextPaint(cellPaint).apply { typeface = Typeface.DEFAULT_BOLD; color = Color.parseColor("#212529") }
    private val headerCell = TextPaint(cellBold).apply { color = Color.WHITE }
    private val mutedPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.5f; color = Color.parseColor("#6C757D") }
    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Color.parseColor("#343A40") }
    private val grid = Paint().apply { color = Color.parseColor("#CED4DA"); strokeWidth = 0.6f; style = Paint.Style.STROKE }
    private val fill = Paint().apply { style = Paint.Style.FILL }

    private var page: PdfDocument.Page? = null
    private lateinit var c: Canvas
    private var y = 0f
    private var pageNo = 0

    private fun startPage() {
        page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, ++pageNo).create())
        c = page!!.canvas
        y = brand.drawHeader(c, margin, margin - 8f, pageW - 2 * margin) + 6f
    }

    private fun endPage() {
        val p = page ?: return
        brand.drawFooter(c, margin, pageH - 18f, pageW - 2 * margin, "Quotation • Page $pageNo")
        doc.finishPage(p)
        page = null
    }

    /** Starts a new page when [h] more points don't fit; returns true when it did. */
    private fun ensure(h: Float, onNewPage: () -> Unit = {}): Boolean {
        if (y + h <= bottom) return false
        endPage()
        startPage()
        onNewPage()
        return true
    }

    // ------------------------------------------------------------ table helpers

    /** Column right edges for the item table: S.No, Product, Qty, Material, Finish, Hardware, Rate, Amount. */
    private val cols: FloatArray = run {
        val widths = floatArrayOf(22f, 150f, 50f, 82f, 82f, 55f, 42f, 48f)
        val total = widths.sum()
        val scale = (pageW - 2 * margin) / total
        var x = margin
        FloatArray(widths.size) { i -> x += widths[i] * scale; x }
    }
    private fun colLeft(i: Int) = if (i == 0) margin else cols[i - 1]
    private val rightAligned = setOf(6, 7)

    private fun fit(t: String, p: TextPaint, w: Float) = TextUtils.ellipsize(t, p, w, TextUtils.TruncateAt.END).toString()

    private fun row(cells: List<String>, paint: TextPaint, h: Float = 15f, bg: Int? = null) {
        val top = y
        bg?.let { fill.color = it; c.drawRect(margin, top, pageW - margin, top + h, fill) }
        cells.forEachIndexed { i, text ->
            if (text.isEmpty()) return@forEachIndexed
            val l = colLeft(i) + 3f
            val w = cols[i] - colLeft(i) - 6f
            val t = fit(text, paint, w)
            val x = if (i in rightAligned) cols[i] - 3f - paint.measureText(t) else l
            c.drawText(t, x, top + h / 2 + paint.textSize / 2.8f, paint)
        }
        c.drawRect(margin, top, pageW - margin, top + h, grid)
        for (i in 0 until cols.size - 1) c.drawLine(cols[i], top, cols[i], top + h, grid)
        y += h
    }

    /** A full-width band such as a room heading or a subtotal. */
    private fun band(left: String, right: String, paint: TextPaint, bg: Int, h: Float = 15f) {
        fill.color = bg
        c.drawRect(margin, y, pageW - margin, y + h, fill)
        c.drawRect(margin, y, pageW - margin, y + h, grid)
        val base = y + h / 2 + paint.textSize / 2.8f
        c.drawText(left, margin + 4f, base, paint)
        if (right.isNotEmpty()) c.drawText(right, pageW - margin - 4f - paint.measureText(right), base, paint)
        y += h
    }

    private fun tableHeader() {
        row(listOf("S.No", "Product", "Sq.ft / Qty", "Material", "Finish", "Hardware", "Rate", "Amount"), headerCell, 18f, brandColor)
    }

    private fun wrappedHeight(text: String, paint: TextPaint, width: Float): Float =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt()).setAlignment(Layout.Alignment.ALIGN_NORMAL).build().height.toFloat()

    private fun drawWrapped(text: String, x: Float, width: Float, paint: TextPaint) {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt()).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        c.save(); c.translate(x, y); layout.draw(c); c.restore()
        y += layout.height
    }

    // ------------------------------------------------------------ content

    private class Group(val title: String, val rows: List<List<String>>, val total: Double)

    fun write(
        project: ProjectEntity,
        areas: List<AreaEntity>,
        estimate: Estimate,
        version: Int,
        studioName: String,
    ): Totals {
        val money = estimate::money
        val areaByName = areas.associateBy { it.name.trim().lowercase() }

        // Room groups in room order, then any room that only has manual items, then the other sections.
        val roomOrder = (areas.map { it.name } + estimate.lines.map { it.room }).distinctBy { it.trim().lowercase() }
        val extrasBySection = estimate.extras.groupBy { it.section.trim() }
        val groups = mutableListOf<Group>()
        fun extraRow(n: Int, x: QuoteExtra) = listOf(
            "$n", x.name, x.qtyText, x.spec, "", "", if (x.isLumpSum) "" else money(x.rate), money(x.amount),
        )
        for (room in roomOrder) {
            val key = room.trim().lowercase()
            val lines = estimate.lines.filter { it.room.trim().lowercase() == key }
            val extras = extrasBySection.entries.firstOrNull { it.key.lowercase() == key }?.value.orEmpty()
            if (lines.isEmpty() && extras.isEmpty()) continue
            val area = areaByName[key]
            val spec = ProjectExecution.materialSpec(area?.materialSpecs.orEmpty())
            val finish = listOf(area?.material.orEmpty(), spec.laminateCode).filter { it.isNotBlank() }.joinToString(" ")
            var n = 0
            val rows = lines.map { l ->
                listOf("${++n}", l.label, l.qtyText, spec.plyBrand, finish, spec.hardwareBrand, money(l.rate), money(l.amount))
            } + extras.map { extraRow(++n, it) }
            groups += Group(room, rows, lines.sumOf { it.amount } + extras.sumOf { it.amount })
        }
        val roomKeys = roomOrder.map { it.trim().lowercase() }.toSet()
        for ((section, list) in extrasBySection) {
            if (section.lowercase() in roomKeys) continue
            var n = 0
            groups += Group(section, list.map { extraRow(++n, it) }, list.sumOf { it.amount })
        }

        val subtotal = estimate.total
        val discountAmt = subtotal * project.discountPct.coerceIn(0.0, 100.0) / 100.0
        val afterDiscount = subtotal - discountAmt
        val gstAmt = afterDiscount * project.gstPct.coerceIn(0.0, 100.0) / 100.0
        val grandTotal = afterDiscount + gstAmt

        // ---- Page 1: title and client block
        startPage()
        c.drawText(if (version > 1) "QUOTATION (Rev. $version)" else "QUOTATION", margin, y + 16f, titlePaint)
        val meta = "Quote No: Q-${project.id}-$version   •   Date: ${dateFmt.format(Date())}"
        c.drawText(meta, pageW - margin - mutedPaint.measureText(meta), y + 14f, mutedPaint)
        y += 26f
        val info = listOf(
            "Customer" to project.clientName.ifBlank { project.name },
            "Mobile" to project.phone,
            "Location" to project.site,
            "Project" to project.name,
        ).filter { it.second.isNotBlank() }
        val boxTop = y
        val half = (pageW - 2 * margin) / 2
        info.forEachIndexed { i, (k, v) ->
            val x = margin + 6f + (i % 2) * half
            val yy = boxTop + 13f + (i / 2) * 14f
            c.drawText("$k:", x, yy, cellBold)
            c.drawText(fit(v, bodyPaint, half - 60f), x + 48f, yy, bodyPaint)
        }
        val boxH = 8f + ((info.size + 1) / 2) * 14f
        c.drawRect(margin, boxTop, pageW - margin, boxTop + boxH, grid)
        y = boxTop + boxH + 12f

        // ---- Item table
        if (groups.isEmpty()) {
            c.drawText("No priced items yet. Set your rate card, measure labelled units, or add items manually.", margin, y + 10f, mutedPaint)
            y += 24f
        } else {
            tableHeader()
            for (g in groups) {
                ensure(15f * 3) { tableHeader() }
                band(g.title.uppercase(Locale.getDefault()), "", cellBold, Color.parseColor("#E7F0FA"))
                for (r in g.rows) {
                    ensure(15f) { tableHeader(); band("${g.title.uppercase(Locale.getDefault())} (contd.)", "", cellBold, Color.parseColor("#E7F0FA")) }
                    row(r, cellPaint)
                }
                ensure(15f) { tableHeader() }
                band("${g.title} total", money(g.total), cellBold, Color.parseColor("#F1F3F5"))
            }
        }

        // ---- Pricing summary table
        val summaryRows = groups.size + 4
        y += 14f
        ensure(28f + summaryRows * 15f)
        c.drawText("Pricing summary", margin, y + 10f, headPaint)
        y += 16f
        val sCols = floatArrayOf(margin + 30f, pageW - margin - 110f, pageW - margin)
        fun sRow(no: String, label: String, amount: String, paint: TextPaint, bg: Int? = null, h: Float = 15f) {
            ensure(h)
            bg?.let { fill.color = it; c.drawRect(margin, y, pageW - margin, y + h, fill) }
            val base = y + h / 2 + paint.textSize / 2.8f
            c.drawText(no, margin + 4f, base, paint)
            c.drawText(fit(label, paint, sCols[1] - sCols[0] - 8f), sCols[0] + 4f, base, paint)
            c.drawText(amount, sCols[2] - 4f - paint.measureText(amount), base, paint)
            c.drawRect(margin, y, pageW - margin, y + h, grid)
            c.drawLine(sCols[0], y, sCols[0], y + h, grid)
            c.drawLine(sCols[1], y, sCols[1], y + h, grid)
            y += h
        }
        sRow("S.No", "Description", "Amount", headerCell, brandColor, 18f)
        groups.forEachIndexed { i, g -> sRow("${i + 1}", g.title, money(g.total), cellPaint) }
        val sqft = estimate.totalSqft
        sRow("", if (sqft > 0) "Subtotal (%.1f sq.ft)".format(sqft) else "Subtotal", money(subtotal), cellBold, Color.parseColor("#F1F3F5"))
        if (project.discountPct > 0.0) sRow("", "Discount (${pct(project.discountPct)}%)", "- " + money(discountAmt), cellPaint)
        if (project.gstPct > 0.0) sRow("", "GST (${pct(project.gstPct)}%)", money(gstAmt), cellPaint)
        val bold = TextPaint(headerCell).apply { textSize = 10f }
        sRow("", "GRAND TOTAL", money(grandTotal), bold, brandColor, 20f)
        AmountWords.inr(grandTotal, estimate.currency)?.let { words ->
            y += 4f
            ensure(14f)
            drawWrapped("Amount in words: $words", margin, pageW - 2 * margin, mutedPaint)
        }

        // ---- Payment schedule
        val milestones = ProjectMoney.milestones(project.paymentTerms)
        if (milestones.isNotEmpty()) {
            y += 12f
            ensure(28f + milestones.size * 15f)
            c.drawText("Payment schedule", margin, y + 10f, headPaint)
            y += 16f
            sRow("%", "Milestone", "Amount", headerCell, brandColor, 18f)
            milestones.forEach { (label, p) -> sRow(pct(p), label, money(grandTotal * p / 100.0), cellPaint) }
        } else if (project.paymentTerms.isNotBlank()) {
            y += 12f
            ensure(40f)
            c.drawText("Payment schedule", margin, y + 10f, headPaint)
            y += 16f
            drawWrapped(project.paymentTerms, margin, pageW - 2 * margin, bodyPaint)
        }

        // ---- Terms
        val terms = project.quoteTerms.lines().map { it.trim().trimStart('-', '•', '*').trim() }.filter { it.isNotEmpty() }
        if (terms.isNotEmpty()) {
            y += 12f
            ensure(40f)
            c.drawText("Terms & conditions", margin, y + 10f, headPaint)
            y += 16f
            terms.forEachIndexed { i, t ->
                val text = "${i + 1}. ${t.removePrefix("${i + 1}.").trim()}"
                ensure(wrappedHeight(text, bodyPaint, pageW - 2 * margin) + 2f)
                drawWrapped(text, margin, pageW - 2 * margin, bodyPaint)
                y += 2f
            }
        }

        // ---- Acceptance
        y += 26f
        ensure(50f)
        y += 24f
        c.drawLine(margin, y, margin + 170f, y, grid)
        c.drawLine(pageW - margin - 170f, y, pageW - margin, y, grid)
        y += 11f
        c.drawText("Customer acceptance", margin, y, mutedPaint)
        val forStudio = "For ${studioName.ifBlank { "the studio" }}"
        c.drawText(fit(forStudio, mutedPaint, 170f), pageW - margin - 170f, y, mutedPaint)
        endPage()

        // ---- 3D views, one page per room
        val renderer = DesignRenderer(density = 0.7f)
        for (area in areas) {
            val design = RoomDesign.fromJson(area.design) ?: continue
            if (design.items.isEmpty() && design.openings.isEmpty()) continue
            draw3DPage(area, design, renderer)
        }
        return Totals(subtotal, grandTotal)
    }

    private fun draw3DPage(area: AreaEntity, design: RoomDesign, renderer: DesignRenderer) {
        startPage()
        c.drawText("${area.name} – 3D views", margin, y + 16f, titlePaint)
        val dims = "Room ${formatLen(design.width, feet)} × ${formatLen(design.depth, feet)} × ${formatLen(design.height, feet)}"
        c.drawText(dims, pageW - margin - mutedPaint.measureText(dims), y + 14f, mutedPaint)
        y += 26f
        val gap = 8f
        val w = (pageW - 2 * margin - gap) / 2
        val h = 245f
        val views = listOf(-35f to "View 1", 35f to "View 2", 145f to "View 3", -145f to "View 4")
        views.forEachIndexed { i, (yaw, label) ->
            val x = margin + (i % 2) * (w + gap)
            val top = y + (i / 2) * (h + gap)
            val r = RectF(x, top, x + w, top + h)
            fill.color = Color.parseColor("#FAFAF8")
            c.drawRect(r, fill)
            renderer.draw3D(c, design, r, yaw, 30f, null, feet)
            c.drawRect(r, grid)
            c.drawText(label, r.left + 5f, r.bottom - 5f, mutedPaint)
        }
        y += 2 * h + gap + 16f
        if (design.items.isNotEmpty()) {
            c.drawText("Units in this room", margin, y, headPaint)
            y += 13f
            val colW = (pageW - 2 * margin) / 2
            design.items.forEachIndexed { i, item ->
                val x = margin + (i % 2) * colW
                if (i % 2 == 0 && i > 0) y += 12f
                if (y > bottom - 4f) return@forEachIndexed
                val text = "•  " + DesignPlanner.describe(item, feet).replaceFirstChar { it.uppercase() }
                c.drawText(fit(text, bodyPaint, colW - 8f), x, y, bodyPaint)
            }
        }
        endPage()
    }

    private fun pct(v: Double) = "%.1f".format(v).trimEnd('0').trimEnd('.')

    private val dateFmt = SimpleDateFormat("dd-MM-yyyy", Locale.getDefault())
}

/** Indian-style amount in words ("Eight Lakh Twenty Seven Thousand Four Hundred Fifty Rupees Only"). */
object AmountWords {
    private val ones = listOf(
        "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven", "Twelve",
        "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen",
    )
    private val tens = listOf("", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety")

    private fun below100(n: Int): String = if (n < 20) ones[n] else listOf(tens[n / 10], ones[n % 10]).filter { it.isNotEmpty() }.joinToString(" ")
    private fun below1000(n: Int): String {
        val h = n / 100
        val r = n % 100
        return listOfNotNull(if (h > 0) "${ones[h]} Hundred" else null, if (r > 0) below100(r) else null).joinToString(" ")
    }

    fun words(amount: Long): String {
        if (amount <= 0L) return "Zero"
        var n = amount
        val parts = mutableListOf<String>()
        val crore = n / 10_000_000; n %= 10_000_000
        val lakh = n / 100_000; n %= 100_000
        val thousand = n / 1000; n %= 1000
        if (crore > 0) parts += "${words(crore)} Crore"
        if (lakh > 0) parts += "${below100(lakh.toInt())} Lakh"
        if (thousand > 0) parts += "${below100(thousand.toInt())} Thousand"
        if (n > 0) parts += below1000(n.toInt())
        return parts.joinToString(" ")
    }

    /** Only for rupee quotations; other currencies get no words line. */
    fun inr(amount: Double, currency: String): String? {
        val c = currency.trim().lowercase()
        if (c != "₹" && c != "rs" && c != "rs." && c != "inr") return null
        return "Rupees ${words(Math.round(amount))} Only"
    }
}
