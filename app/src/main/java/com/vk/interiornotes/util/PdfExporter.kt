package com.vk.interiornotes.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.vk.interiornotes.data.AreaEntity
import com.vk.interiornotes.data.ProjectEntity
import com.vk.interiornotes.data.ProjectMoney
import com.vk.interiornotes.data.QuoteVersion
import com.vk.interiornotes.data.Repository
import com.vk.interiornotes.data.RequirementEntity
import com.vk.interiornotes.data.SITE_CHECKLIST
import com.vk.interiornotes.design.DesignPlanner
import com.vk.interiornotes.design.DesignRenderer
import com.vk.interiornotes.design.RoomDesign
import com.vk.interiornotes.design.formatLen
import com.vk.interiornotes.sketch.LengthUnit
import com.vk.interiornotes.sketch.DimensionEl
import com.vk.interiornotes.sketch.Drawing
import com.vk.interiornotes.sketch.MarkerEl
import com.vk.interiornotes.sketch.ShapeEl
import com.vk.interiornotes.sketch.SketchRenderer
import com.vk.interiornotes.sketch.ViewTransform
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Branded A4 exports: a project / room PDF, or a single item as a JPEG with the same letterhead. */
class PdfExporter(private val context: Context, private val repo: Repository, private val prefs: Prefs) {

    private val pageW = 595
    private val pageH = 842
    private val margin = 36f
    private val footerSpace = 26f

    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 20f; typeface = Typeface.DEFAULT_BOLD; color = Color.parseColor("#1F3A5F")
    }
    private val bigTitlePaint = TextPaint(titlePaint).apply { textSize = 24f }
    private val headPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11f; typeface = Typeface.DEFAULT_BOLD; color = Color.parseColor("#212529")
    }
    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10.5f; color = Color.parseColor("#343A40") }
    private val mutedPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Color.parseColor("#868E96") }
    private val linePaint = Paint().apply { color = Color.parseColor("#DEE2E6"); strokeWidth = 1f }

    /** Builds a PDF for the whole project, or only one area when [onlyAreaId] is given. */
    suspend fun export(projectId: Long, onlyAreaId: Long? = null): File? {
        val project = repo.getProject(projectId) ?: return null
        val areas = repo.listAreas(projectId).filter { onlyAreaId == null || it.id == onlyAreaId }
        val itemsByArea = areas.associateWith { repo.listRequirements(it.id) }
        val brand = BrandingPainter(prefs.branding, 1f)
        val renderer = SketchRenderer(density = 0.8f)
        val doc = PdfDocument()
        var pageNo = 0
        fun newPage(): PdfDocument.Page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, ++pageNo).create())

        newPage().also { page ->
            drawCover(page.canvas, project, itemsByArea, brand, pageNo)
            doc.finishPage(page)
        }
        for ((area, items) in itemsByArea) {
            for (item in items) {
                val page = newPage()
                drawItem(page.canvas, project, area, item, renderer, brand, "Page $pageNo")
                doc.finishPage(page)
            }
            val design = RoomDesign.fromJson(area.design)
            if (design != null && (design.items.isNotEmpty() || design.openings.isNotEmpty())) {
                val page = newPage()
                drawDesignPage(page.canvas, area, design, brand, "Page $pageNo")
                doc.finishPage(page)
            }
        }
        val estimate = if (onlyAreaId == null) Estimator.forProject(repo, prefs, projectId) else null
        if (onlyAreaId == null && (project.checkedItems.isNotEmpty() || project.isSigned || estimate?.isEmpty == false || prefs.rates.isNotEmpty())) {
            val page = newPage()
            drawSummary(page.canvas, project, estimate, brand, "Page $pageNo")
            doc.finishPage(page)
        }
        brand.recycle()

        val file = File(exportDir(), "${safeName(project.name)}_requirements.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    /** Formal client Quotation PDF with branding, itemized rooms, discount, GST, payment milestones & terms. */
    suspend fun exportQuotation(projectId: Long): File? {
        val project = repo.getProject(projectId) ?: return null
        val estimate = Estimator.forProject(repo, prefs, projectId)
        val previous = ProjectMoney.quotes(project.quoteVersions)
        val version = (previous.maxOfOrNull { it.number } ?: 0) + 1
        val brand = BrandingPainter(prefs.branding, 1f)
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
        val c = page.canvas

        var y = brand.drawHeader(c, margin, margin - 8f, pageW - 2 * margin) + 22f
        c.drawText(if (version > 1) "QUOTATION (Rev. $version)" else "QUOTATION", margin, y, bigTitlePaint)
        val dateStr = "Date: " + dateFmt.format(Date())
        c.drawText(dateStr, pageW - margin - mutedPaint.measureText(dateStr), y, mutedPaint)
        y += 16f
        c.drawText(project.name, margin, y, headPaint)
        y += 12f
        val clientLine = listOf(project.clientName, project.phone, project.site).filter { it.isNotBlank() }.joinToString("  •  ")
        if (clientLine.isNotBlank()) { c.drawText(clientLine, margin, y, mutedPaint); y += 12f }
        c.drawLine(margin, y, pageW - margin, y, linePaint)
        y += 18f

        val cols = floatArrayOf(margin, margin + 150f, margin + 300f, margin + 370f, pageW - margin)
        listOf("Room", "Item", "Qty", "Rate").forEachIndexed { i, h -> c.drawText(h, cols[i], y, headPaint) }
        val amtH = "Amount"
        c.drawText(amtH, cols[4] - headPaint.measureText(amtH), y, headPaint)
        y += 5f
        c.drawLine(margin, y, pageW - margin, y, linePaint)
        y += 14f

        val tableBottom = pageH - margin - footerSpace - 230f
        if (estimate.isEmpty) {
            c.drawText("No priced items yet. Set your rate card and measure labelled shapes.", margin, y, mutedPaint)
            y += 18f
        } else {
            for (line in estimate.lines) {
                if (y > tableBottom) { c.drawText("… (more items)", margin, y, mutedPaint); y += 14f; break }
                c.drawText(ellipsize(line.room, bodyPaint, 145f), cols[0], y, bodyPaint)
                c.drawText(ellipsize(line.label, bodyPaint, 145f), cols[1], y, bodyPaint)
                c.drawText(line.qtyText, cols[2], y, bodyPaint)
                c.drawText(estimate.money(line.rate), cols[3], y, bodyPaint)
                val amt = estimate.money(line.amount)
                c.drawText(amt, cols[4] - bodyPaint.measureText(amt), y, bodyPaint)
                y += 15f
            }
        }

        c.drawLine(margin, y - 4f, pageW - margin, y - 4f, linePaint)
        y += 12f

        val subtotal = estimate.total
        val discountAmt = subtotal * (project.discountPct.coerceIn(0.0, 100.0) / 100.0)
        val afterDiscount = subtotal - discountAmt
        val gstAmt = afterDiscount * (project.gstPct.coerceIn(0.0, 100.0) / 100.0)
        val grandTotal = afterDiscount + gstAmt

        fun drawTotalRow(label: String, amount: String, bold: Boolean = false) {
            val p = if (bold) headPaint else bodyPaint
            c.drawText(label, margin + 260f, y, p)
            c.drawText(amount, pageW - margin - p.measureText(amount), y, p)
            y += if (bold) 18f else 14f
        }

        drawTotalRow("Subtotal (%.1f sq.ft)".format(estimate.totalSqft), estimate.money(subtotal))
        if (project.discountPct > 0.0) {
            drawTotalRow("Discount (${"%.1f".format(project.discountPct).trimEnd('0').trimEnd('.')}%)", "- " + estimate.money(discountAmt))
        }
        if (project.gstPct > 0.0) {
            drawTotalRow("GST (${"%.1f".format(project.gstPct).trimEnd('0').trimEnd('.')}%)", estimate.money(gstAmt))
        }
        c.drawLine(margin + 260f, y - 8f, pageW - margin, y - 8f, linePaint)
        drawTotalRow("Grand Total", estimate.money(grandTotal), bold = true)

        y += 8f
        if (project.paymentTerms.isNotBlank()) {
            c.drawText("Payment Schedule", margin, y, headPaint); y += 13f
            y = drawWrapped(c, project.paymentTerms, margin, y - 9f, pageW - 2 * margin, bodyPaint, maxLines = 3) + 12f
        }
        if (project.quoteTerms.isNotBlank()) {
            c.drawText("Terms & Conditions", margin, y, headPaint); y += 13f
            y = drawWrapped(c, project.quoteTerms, margin, y - 9f, pageW - 2 * margin, mutedPaint, maxLines = 4) + 12f
        }

        brand.drawFooter(c, margin, pageH - 18f, pageW - 2 * margin, "Quotation")
        doc.finishPage(page)
        brand.recycle()

        val file = File(exportDir(), "${safeName(project.name)}_quotation_v$version.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()

        val kept = "Quote_v$version.pdf"
        runCatching { file.copyTo(File(QuoteStore.dir(context, projectId), kept), overwrite = true) }.onSuccess {
            val entry = QuoteVersion(
                number = version, subtotal = subtotal, discountPct = project.discountPct, gstPct = project.gstPct,
                total = grandTotal, fileName = kept,
            )
            repo.saveProject(project.copy(quoteVersions = ProjectMoney.encodeQuotes(previous + entry)))
        }
        return file
    }

    /** One item rendered as a branded A4 JPEG (~150 dpi), handy for WhatsApp. */
    suspend fun exportItemImage(requirementId: Long): File? {
        val item = repo.getRequirement(requirementId) ?: return null
        val area = repo.getArea(item.areaId) ?: return null
        val project = repo.getProject(area.projectId) ?: return null
        val scale = 1240f / pageW
        val bmp = Bitmap.createBitmap(1240, (pageH * scale).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        c.scale(scale, scale)
        val brand = BrandingPainter(prefs.branding, 1f)
        drawItem(c, project, area, item, SketchRenderer(density = 0.8f), brand, "")
        brand.recycle()
        val file = File(exportDir(), "${safeName(project.name)}_${safeName(area.name)}_${safeName(item.title)}.jpg")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bmp.recycle()
        return file
    }

    /** The room's 3D design (3D view, top view and furniture list) as a branded A4 JPEG. */
    suspend fun exportDesignImage(areaId: Long): File? {
        val area = repo.getArea(areaId) ?: return null
        val project = repo.getProject(area.projectId) ?: return null
        val design = RoomDesign.fromJson(area.design) ?: return null
        val scale = 1240f / pageW
        val bmp = Bitmap.createBitmap(1240, (pageH * scale).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        c.scale(scale, scale)
        val brand = BrandingPainter(prefs.branding, 1f)
        drawDesignPage(c, area, design, brand, "")
        brand.recycle()
        val file = File(exportDir(), "${safeName(project.name)}_${safeName(area.name)}_3D_design.jpg")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bmp.recycle()
        return file
    }

    private fun drawDesignPage(c: Canvas, area: AreaEntity, design: RoomDesign, brand: BrandingPainter, pageLabel: String) {
        val feet = prefs.lastUnit in setOf(LengthUnit.FT, LengthUnit.FT_IN, LengthUnit.IN)
        var y = brand.drawHeader(c, margin, margin - 8f, pageW - 2 * margin) + 14f
        c.drawText("${area.name} – 3D design", margin, y + 14f, titlePaint)
        val dims = "Room ${formatLen(design.width, feet)} × ${formatLen(design.depth, feet)} × ${formatLen(design.height, feet)}"
        c.drawText(dims, pageW - margin - mutedPaint.measureText(dims), y + 12f, mutedPaint)
        y += 26f
        val r = DesignRenderer(density = 0.75f)
        val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.parseColor("#DEE2E6"); strokeWidth = 1f }
        val view3d = RectF(margin, y, pageW - margin, y + 320f)
        r.draw3D(c, design, view3d, -32f, 32f, null, feet)
        c.drawRect(view3d, frame)
        y = view3d.bottom + 8f
        val plan = RectF(margin, y, pageW - margin, y + 240f)
        r.drawPlan(c, design, plan, null, feet)
        c.drawRect(plan, frame)
        y = plan.bottom + 18f
        c.drawText("Furniture", margin, y, headPaint)
        y += 14f
        for (i in design.items) {
            if (y > pageH - margin - footerSpace) break
            c.drawText("•  " + DesignPlanner.describe(i, feet).replaceFirstChar { it.uppercase() }, margin, y, bodyPaint)
            y += 14f
        }
        brand.drawFooter(c, margin, pageH - 18f, pageW - 2 * margin, pageLabel)
    }

    /** Item sketch as DXF (AutoCAD / SketchUp) or SVG, in millimetres. */
    suspend fun exportCad(requirementId: Long, dxf: Boolean): Pair<File, Boolean>? {
        val item = repo.getRequirement(requirementId) ?: return null
        val area = repo.getArea(item.areaId) ?: return null
        val project = repo.getProject(area.projectId) ?: return null
        val drawing = Drawing.fromJson(item.drawingJson)
        val result = if (dxf) CadExporter.dxf(drawing) else CadExporter.svg(drawing)
        val ext = if (dxf) "dxf" else "svg"
        val file = File(exportDir(), "${safeName(project.name)}_${safeName(area.name)}_${safeName(item.title)}.$ext")
        file.writeText(result.content)
        return file to result.scaled
    }

    fun open(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(view, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun share(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val (mime, title) = when (file.extension.lowercase()) {
            "pdf" -> "application/pdf" to if (file.name.contains("uote")) "Share quotation" else "Share requirements PDF"
            "dxf" -> "application/octet-stream" to "Share DXF drawing"
            "svg" -> "image/svg+xml" to "Share SVG drawing"
            "jpg" -> "image/jpeg" to if (file.name.contains("3D_design")) "Share 3D design" else "Share sketch image"
            else -> "image/jpeg" to "Share sketch image"
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun drawSummary(c: Canvas, p: ProjectEntity, estimate: Estimate?, brand: BrandingPainter, pageLabel: String) {
        var y = brand.drawHeader(c, margin, margin - 8f, pageW - 2 * margin) + 22f
        c.drawText("Summary & sign-off", margin, y, titlePaint)
        y += 10f
        c.drawLine(margin, y, pageW - margin, y, linePaint)
        y += 20f
        val bottomLimit = pageH - margin - footerSpace - 110f

        val done = p.checkedItems
        if (done.isNotEmpty() || p.checklistNotes.isNotBlank()) {
            c.drawText("Site readiness checklist (${SITE_CHECKLIST.count { it in done }}/${SITE_CHECKLIST.size})", margin, y, headPaint)
            y += 15f
            val colW = (pageW - 2 * margin) / 2
            SITE_CHECKLIST.forEachIndexed { i, item ->
                val col = i % 2
                val row = i / 2
                val x = margin + col * colW
                val ly = y + row * 14f
                c.drawText((if (item in done) "[✓] " else "[  ] ") + item, x, ly, if (item in done) bodyPaint else mutedPaint)
            }
            y += ((SITE_CHECKLIST.size + 1) / 2) * 14f + 2f
            if (p.checklistNotes.isNotBlank()) {
                y = drawWrapped(c, "Notes: " + p.checklistNotes, margin, y - 8f, pageW - 2 * margin, bodyPaint, maxLines = 3) + 10f
            }
            y += 12f
        }

        if (prefs.rates.isNotEmpty() && y < bottomLimit - 36f) {
            c.drawText("Rate card (per sq.ft)", margin, y, headPaint)
            y += 13f
            val cur = prefs.currency
            val rateLine = prefs.rates.entries.joinToString("  •  ") { (k, v) ->
                val num = if (v % 1.0 == 0.0) v.toLong().toString() else "%.0f".format(v)
                "$k: $cur$num"
            }
            y = drawWrapped(c, rateLine, margin, y - 9f, pageW - 2 * margin, bodyPaint, maxLines = 4) + 12f
        }

        if (estimate != null && !estimate.isEmpty) {
            c.drawText("Rough estimate", margin, y, headPaint)
            y += 14f
            val cols = floatArrayOf(margin, margin + 150f, margin + 300f, margin + 370f, pageW - margin)
            listOf("Room", "Item", "Qty", "Rate").forEachIndexed { i, h -> c.drawText(h, cols[i], y, mutedPaint) }
            val amtH = "Amount"
            c.drawText(amtH, cols[4] - mutedPaint.measureText(amtH), y, mutedPaint)
            y += 4f
            c.drawLine(margin, y, pageW - margin, y, linePaint)
            y += 12f
            for (line in estimate.lines) {
                if (y > bottomLimit - 30f) { c.drawText("…", margin, y, bodyPaint); y += 12f; break }
                c.drawText(ellipsize(line.room, bodyPaint, 145f), cols[0], y, bodyPaint)
                c.drawText(ellipsize(line.label, bodyPaint, 145f), cols[1], y, bodyPaint)
                c.drawText(line.qtyText, cols[2], y, bodyPaint)
                c.drawText(estimate.money(line.rate), cols[3], y, bodyPaint)
                val amt = estimate.money(line.amount)
                c.drawText(amt, cols[4] - bodyPaint.measureText(amt), y, bodyPaint)
                y += 13f
            }
            c.drawLine(margin, y - 6f, pageW - margin, y - 6f, linePaint)
            y += 6f
            val total = "Total: " + estimate.money(estimate.total)
            c.drawText("%.1f sq.ft".format(estimate.totalSqft), cols[2], y, headPaint)
            c.drawText(total, pageW - margin - headPaint.measureText(total), y, headPaint)
            y += 12f
            c.drawText("Approximate, excluding taxes, hardware and site changes.", margin, y, mutedPaint)
            y += 20f
        }

        val sigTop = pageH - margin - footerSpace - 100f
        c.drawLine(margin, sigTop - 8f, pageW - margin, sigTop - 8f, linePaint)
        c.drawText("Client confirmation", margin, sigTop + 6f, headPaint)
        c.drawText("Measurements and requirements above are confirmed.", margin, sigTop + 20f, mutedPaint)
        val sigBox = RectF(pageW - margin - 200f, sigTop, pageW - margin, sigTop + 60f)
        val sig = p.signaturePath?.let { runCatching { android.graphics.BitmapFactory.decodeFile(it) }.getOrNull() }
        if (sig != null) {
            val s = minOf(sigBox.width() / sig.width, sigBox.height() / sig.height)
            val w = sig.width * s
            val h = sig.height * s
            val dst = RectF(sigBox.centerX() - w / 2, sigBox.centerY() - h / 2, sigBox.centerX() + w / 2, sigBox.centerY() + h / 2)
            c.drawBitmap(sig, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
            sig.recycle()
        }
        c.drawLine(sigBox.left, sigBox.bottom + 4f, sigBox.right, sigBox.bottom + 4f, headPaint)
        val who = p.signedBy.ifBlank { p.clientName }.ifBlank { "Client signature" }
        c.drawText(who, sigBox.left, sigBox.bottom + 16f, bodyPaint)
        p.signedAt?.let { c.drawText(signFmt.format(Date(it)), sigBox.left, sigBox.bottom + 28f, mutedPaint) }
        brand.drawFooter(c, margin, pageH - 18f, pageW - 2 * margin, pageLabel)
    }

    private fun ellipsize(t: String, p: TextPaint, w: Float) =
        android.text.TextUtils.ellipsize(t, p, w, android.text.TextUtils.TruncateAt.END).toString()

    private val signFmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())

    private fun exportDir() = File(context.cacheDir, "exports").apply { mkdirs() }

    private fun safeName(s: String) =
        s.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "item" }.replace(' ', '_')

    private fun drawCover(
        c: Canvas,
        p: ProjectEntity,
        items: Map<AreaEntity, List<RequirementEntity>>,
        brand: BrandingPainter,
        pageNo: Int,
    ) {
        var y = brand.drawHeader(c, margin, margin - 8f, pageW - 2 * margin) + 22f
        c.drawText(p.name, margin, y, bigTitlePaint)
        y += 18f
        c.drawText("Requirement gathering • " + dateFmt.format(Date()), margin, y, mutedPaint)
        y += 14f
        c.drawLine(margin, y, pageW - margin, y, linePaint)
        y += 20f
        val mapText = when {
            p.mapLat != null && p.mapLng != null -> MapLinks.webUrl(MapPoint(p.mapLat, p.mapLng))
            else -> p.mapLink
        }
        val rows = listOf(
            "Owner" to p.clientName, "Phone" to p.phone, "Email" to p.email, "Location" to p.site,
            "Map" to mapText, "Measured by" to p.measuredBy,
        )
        for ((k, v) in rows) {
            if (v.isBlank()) continue
            c.drawText("$k:", margin, y, headPaint)
            y = drawWrapped(c, v, margin + 78f, y - 10f, pageW - 2 * margin - 78f, bodyPaint, maxLines = 2) + 14f
        }
        if (p.notes.isNotBlank()) {
            y += 4f
            c.drawText("Notes:", margin, y, headPaint)
            y += 6f
            y = drawWrapped(c, p.notes, margin, y, pageW - 2 * margin, bodyPaint, maxLines = 10)
        }
        y += 18f
        c.drawText("Rooms / Areas", margin, y, headPaint)
        y += 8f
        c.drawLine(margin, y, pageW - margin, y, linePaint)
        y += 18f
        for ((area, list) in items) {
            if (y > pageH - margin - footerSpace) break
            c.drawText("• ${area.name}", margin, y, bodyPaint)
            val count = "${list.size} item" + if (list.size == 1) "" else "s"
            c.drawText(count, pageW - margin - bodyPaint.measureText(count), y, mutedPaint)
            y += 12f
            if (area.hasRequirements) {
                y = drawWrapped(c, area.requirementSummary(), margin + 12f, y - 8f, pageW - 2 * margin - 12f, bodyPaint, maxLines = 3) + 10f
            }
            val titles = list.joinToString(", ") { it.title }
            y = if (titles.isNotBlank()) {
                drawWrapped(c, titles, margin + 12f, y - 8f, pageW - 2 * margin - 12f, mutedPaint, maxLines = 2) + 6f
            } else y + 4f
        }
        brand.drawFooter(c, margin, pageH - 18f, pageW - 2 * margin, "Page $pageNo")
    }

    private fun drawItem(
        c: Canvas,
        project: ProjectEntity,
        area: AreaEntity,
        item: RequirementEntity,
        renderer: SketchRenderer,
        brand: BrandingPainter,
        pageLabel: String,
    ) {
        var y = brand.drawHeader(c, margin, margin - 8f, pageW - 2 * margin) + 12f
        val crumb = "${project.name}  ›  ${area.name}"
        c.drawText(crumb, margin, y, mutedPaint)
        if (project.measuredBy.isNotBlank()) {
            val mb = "Measured by ${project.measuredBy}"
            c.drawText(mb, pageW - margin - mutedPaint.measureText(mb), y, mutedPaint)
        }
        y += 22f
        c.drawText(item.title, margin, y, titlePaint)
        y += 8f
        if (item.notes.isNotBlank()) y = drawWrapped(c, item.notes, margin, y, pageW - 2 * margin, bodyPaint, maxLines = 6)
        y += 10f

        val drawing = Drawing.fromJson(item.drawingJson)
        val sizes = sizeSummary(drawing)
        val summaryHeight = if (sizes.isEmpty()) 0f else 22f + 13f * minOf(sizes.size, 10)
        val box = RectF(margin, y, pageW - margin, pageH - margin - footerSpace - summaryHeight + 12f)
        val photo = item.photoPath?.let { PhotoStore.load(it, 1600) }
        val t = ViewTransform.fit(drawing.width, drawing.height, box.width(), box.height()).let {
            ViewTransform(it.scale, it.dx + box.left, it.dy + box.top)
        }
        c.save()
        c.clipRect(box)
        renderer.draw(c, drawing, photo, t)
        c.restore()
        photo?.recycle()

        if (sizes.isNotEmpty()) {
            var sy = box.bottom + 18f
            c.drawText("Sizes", margin, sy, headPaint)
            sy += 4f
            for (line in sizes.take(10)) {
                sy += 13f
                c.drawText(line, margin, sy, bodyPaint)
            }
        }
        brand.drawFooter(c, margin, pageH - 18f, pageW - 2 * margin, pageLabel)
    }

    private fun sizeSummary(d: Drawing): List<String> {
        val out = mutableListOf<String>()
        var unnamed = 0
        for (el in d.elements) {
            when (el) {
                is ShapeEl -> if (el.edgeSizes.isNotEmpty()) {
                    val name = el.label.ifBlank { "Shape ${++unnamed}" }
                    val sizes = el.edgeSizes.toSortedMap().values.joinToString(" × ") { it.display() }
                    val area = el.areaSqFt()?.let { "  (%.1f sq.ft)".format(it) } ?: ""
                    out += "$name: $sizes$area"
                }
                is DimensionEl -> el.size?.let { out += "Dimension: ${it.display()}" }
                is MarkerEl -> {
                    val note = if (el.note.isNotBlank()) ": ${el.note}" else ""
                    out += "${el.kind.label} (${el.kind.code})$note"
                }
                else -> Unit
            }
        }
        return out
    }

    private fun drawWrapped(c: Canvas, text: String, x: Float, y: Float, width: Float, paint: TextPaint, maxLines: Int): Float {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()
        c.save()
        c.translate(x, y)
        layout.draw(c)
        c.restore()
        return y + layout.height
    }

    private val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
}
