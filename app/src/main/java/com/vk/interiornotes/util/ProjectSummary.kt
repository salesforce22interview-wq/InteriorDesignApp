package com.vk.interiornotes.util

import android.content.Context
import android.content.Intent
import com.vk.interiornotes.data.Repository
import com.vk.interiornotes.data.SITE_CHECKLIST
import com.vk.interiornotes.sketch.DimensionEl
import com.vk.interiornotes.sketch.Drawing
import com.vk.interiornotes.sketch.MarkerEl
import com.vk.interiornotes.sketch.ShapeEl
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Plain-text project summary formatted for WhatsApp (*bold*, _italic_). */
object ProjectSummary {

    suspend fun build(repo: Repository, prefs: Prefs, projectId: Long): String? {
        val p = repo.getProject(projectId) ?: return null
        val brand = prefs.branding
        val sb = StringBuilder()
        sb.append("*").append(p.name).append("*\n")
        if (p.clientName.isNotBlank()) sb.append("Owner: ").append(p.clientName).append('\n')
        if (p.site.isNotBlank()) sb.append("Location: ").append(p.site).append('\n')
        if (p.mapLat != null && p.mapLng != null) sb.append("Map: ").append(MapLinks.webUrl(MapPoint(p.mapLat, p.mapLng))).append('\n')
        else if (p.mapLink.isNotBlank()) sb.append("Map: ").append(p.mapLink).append('\n')
        if (p.measuredBy.isNotBlank()) sb.append("Measured by: ").append(p.measuredBy).append('\n')
        sb.append("Date: ").append(SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date())).append('\n')

        for (area in repo.listAreas(projectId)) {
            sb.append("\n*").append(area.name).append("*\n")
            if (area.hasRequirements) sb.append("_").append(area.requirementSummary()).append("_\n")
            val items = repo.listRequirements(area.id)
            val refs = items.count { it.isReference }
            for (item in items.filter { !it.isReference }) {
                val lines = itemLines(Drawing.fromJson(item.drawingJson))
                sb.append("• ").append(item.title)
                if (item.notes.isNotBlank()) sb.append(" – ").append(item.notes.replace('\n', ' '))
                sb.append('\n')
                lines.forEach { sb.append("   ").append(it).append('\n') }
            }
            if (refs > 0) sb.append("   + $refs reference photo${if (refs == 1) "" else "s"}\n")
        }

        val done = p.checkedItems
        if (done.isNotEmpty()) {
            sb.append("\n*Site checklist* (${SITE_CHECKLIST.count { it in done }}/${SITE_CHECKLIST.size})\n")
            SITE_CHECKLIST.forEach { sb.append(if (it in done) "✅ " else "⬜ ").append(it).append('\n') }
            if (p.checklistNotes.isNotBlank()) sb.append("Notes: ").append(p.checklistNotes).append('\n')
        }

        val estimate = Estimator.forProject(repo, prefs, projectId)
        if (!estimate.isEmpty) {
            sb.append("\n*Rough estimate*\n")
            estimate.lines.forEach {
                sb.append("• ").append(it.room).append(" – ").append(it.label).append(": ")
                    .append(it.qtyLong).append(" × ").append(estimate.money(it.rate))
                    .append(" = ").append(estimate.money(it.amount)).append('\n')
            }
            estimate.extras.forEach {
                sb.append("• ").append(it.section).append(" – ").append(it.name).append(": ")
                    .append(it.qtyText).append(" = ").append(estimate.money(it.amount)).append('\n')
            }
            sb.append("*Total: ").append(estimate.money(estimate.total)).append("* (approx., excl. taxes)\n")
        }

        if (p.isSigned) {
            sb.append("\nConfirmed by client: ").append(p.signedBy.ifBlank { p.clientName })
            p.signedAt?.let { sb.append(" on ").append(SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(it))) }
            sb.append('\n')
        }
        if (!brand.isEmpty) {
            sb.append("\n— ").append(brand.title)
            if (brand.phone.isNotBlank()) sb.append(" | ").append(brand.phone)
            sb.append('\n')
        }
        return sb.toString().trim()
    }

    fun itemLines(d: Drawing): List<String> {
        val out = mutableListOf<String>()
        var unnamed = 0
        for (el in d.elements) {
            when (el) {
                is ShapeEl -> if (el.edgeSizes.isNotEmpty()) {
                    val name = el.label.ifBlank { "Shape ${++unnamed}" }
                    val sizes = el.edgeSizes.toSortedMap().values.joinToString(" × ") { it.display() }
                    val area = el.areaSqFt()?.let { " (%.1f sq.ft)".format(it) } ?: ""
                    out += "$name: $sizes$area"
                }
                is DimensionEl -> el.size?.let { out += "Offset: ${it.display()}" }
                is MarkerEl -> out += el.kind.label + if (el.note.isNotBlank()) ": ${el.note}" else ""
                else -> Unit
            }
        }
        return out
    }

    fun shareText(context: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(send, "Send summary").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
