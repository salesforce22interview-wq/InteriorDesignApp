package com.vk.interiornotes.util

import android.content.Context
import android.content.Intent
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
import com.vk.interiornotes.sketch.ShapeEl
import com.vk.interiornotes.sketch.SketchRenderer
import com.vk.interiornotes.sketch.ViewTransform
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PdfExporter(private val context: Context, private val repo: Repository) {

    private val pageW = 595
    private val pageH = 842
    private val margin = 36f

    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 20f; typeface = Typeface.DEFAULT_BOLD; color = Color.parseColor("#1F3A5F")
    }
    private val headPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 13f; typeface = Typeface.DEFAULT_BOLD; color = Color.parseColor("#212529")
    }
    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10.5f; color = Color.parseColor("#343A40") }
    private val mutedPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Color.parseColor("#868E96") }
    private val linePaint = Paint().apply { color = Color.parseColor("#DEE2E6"); strokeWidth = 1f }

    /** Builds a PDF for the whole project, or only one area when [onlyAreaId] is given. */
    suspend fun export(projectId: Long, onlyAreaId: Long? = null): File? {
        val project = repo.getProject(projectId) ?: return null
        val areas = repo.listAreas(projectId).filter { onlyAreaId == null || it.id == onlyAreaId }
        val doc = PdfDocument()
        var pageNo = 0
        fun newPage(): PdfDocument.Page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, ++pageNo).create())

        val itemsByArea = areas.associateWith { repo.listRequirements(it.id) }

        newPage().also { page ->
            drawCover(page.canvas, project, itemsByArea)
            doc.finishPage(page)
        }
        val renderer = SketchRenderer(density = 0.8f)
        for ((area, items) in itemsByArea) {
            for (item in items) {
                val page = newPage()
                drawItem(page.canvas, project, area, item, renderer, pageNo)
                doc.finishPage(page)
            }
        }

        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safe = project.name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "project" }.replace(' ', '_')
        val file = File(dir, "${safe}_requirements.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    fun share(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, "Share requirements PDF").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun drawCover(c: Canvas, p: ProjectEntity, items: Map<AreaEntity, List<RequirementEntity>>) {
        var y = margin + 20f
        c.drawText(p.name, margin, y, titlePaint.apply { textSize = 24f })
        titlePaint.textSize = 20f
        y += 14f
        c.drawText("Requirement gathering • " + dateFmt.format(Date()), margin, y + 8f, mutedPaint)
        y += 26f
        c.drawLine(margin, y, pageW - margin, y, linePaint)
        y += 22f
        val mapText = when {
            p.mapLat != null && p.mapLng != null -> MapLinks.webUrl(MapPoint(p.mapLat, p.mapLng))
            else -> p.mapLink
        }
        val rows = listOf(
            "Owner" to p.clientName, "Phone" to p.phone, "Email" to p.email, "Location" to p.site, "Map" to mapText,
        )
        for ((k, v) in rows) {
            if (v.isBlank()) continue
            c.drawText("$k:", margin, y, headPaint)
            y = drawWrapped(c, v, margin + 70f, y - 10f, pageW - 2 * margin - 70f, bodyPaint, maxLines = 2) + 14f
        }
        if (p.notes.isNotBlank()) {
            y += 6f
            c.drawText("Notes:", margin, y, headPaint)
            y += 6f
            y = drawWrapped(c, p.notes, margin, y, pageW - 2 * margin, bodyPaint, maxLines = 12)
        }
        y += 18f
        c.drawText("Rooms / Areas", margin, y, headPaint)
        y += 8f
        c.drawLine(margin, y, pageW - margin, y, linePaint)
        y += 18f
        for ((area, list) in items) {
            if (y > pageH - margin) break
            c.drawText("• ${area.name}", margin, y, bodyPaint)
            val count = "${list.size} item" + if (list.size == 1) "" else "s"
            c.drawText(count, pageW - margin - bodyPaint.measureText(count), y, mutedPaint)
            y += 12f
            val titles = list.joinToString(", ") { it.title }
            if (titles.isNotBlank()) {
                y = drawWrapped(c, titles, margin + 12f, y - 8f, pageW - 2 * margin - 12f, mutedPaint, maxLines = 2) + 6f
            } else y += 4f
        }
    }

    private fun drawItem(
        c: Canvas,
        project: ProjectEntity,
        area: AreaEntity,
        item: RequirementEntity,
        renderer: SketchRenderer,
        pageNo: Int,
    ) {
        var y = margin + 4f
        c.drawText("${project.name}  ›  ${area.name}", margin, y, mutedPaint)
        val pn = "Page $pageNo"
        c.drawText(pn, pageW - margin - mutedPaint.measureText(pn), y, mutedPaint)
        y += 24f
        c.drawText(item.title, margin, y, titlePaint)
        y += 8f
        if (item.notes.isNotBlank()) y = drawWrapped(c, item.notes, margin, y, pageW - 2 * margin, bodyPaint, maxLines = 6)
        y += 10f

        val drawing = Drawing.fromJson(item.drawingJson)
        val sizes = sizeSummary(drawing)
        val summaryHeight = if (sizes.isEmpty()) 0f else 22f + 13f * minOf(sizes.size, 10)
        val box = RectF(margin, y, pageW - margin, pageH - margin - summaryHeight)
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
    }

    private fun sizeSummary(d: Drawing): List<String> {
        val out = mutableListOf<String>()
        var unnamed = 0
        for (el in d.elements) {
            when (el) {
                is ShapeEl -> if (el.edgeSizes.isNotEmpty()) {
                    val name = el.label.ifBlank { "Shape ${++unnamed}" }
                    val sizes = el.edgeSizes.toSortedMap().values.joinToString(" × ") { it.display() }
                    out += "$name: $sizes"
                }
                is DimensionEl -> el.size?.let { out += "Dimension: ${it.display()}" }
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
