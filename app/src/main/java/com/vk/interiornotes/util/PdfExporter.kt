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
import com.vk.interiornotes.data.Repository
import com.vk.interiornotes.data.RequirementEntity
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
        }
        brand.recycle()

        val file = File(exportDir(), "${safeName(project.name)}_requirements.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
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

    fun share(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val isPdf = file.extension.equals("pdf", true)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = if (isPdf) "application/pdf" else "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, if (isPdf) "Share requirements PDF" else "Share sketch image")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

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
                    out += "${el.type.label} (${el.type.code})$note"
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
