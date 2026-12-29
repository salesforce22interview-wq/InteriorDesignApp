package com.vk.interiornotes.util

import com.vk.interiornotes.data.Repository
import com.vk.interiornotes.design.RoomDesign
import com.vk.interiornotes.sketch.Drawing
import com.vk.interiornotes.sketch.ShapeEl
import java.text.NumberFormat
import java.util.Locale

/** Units the rate card prices per sq.ft; walls, windows, doors etc. are measured but never costed. */
val RATE_PRESETS = listOf(
    "Wardrobe", "Loft", "TV Unit", "Crockery", "Kitchen Counter", "Study Table", "Dressing",
    "Shoe Rack", "Pooja Unit", "Partition", "Bed", "False Ceiling", "Wall Panelling", "Custom Unit",
)

data class EstimateLine(val room: String, val item: String, val label: String, val sqft: Double, val rate: Double) {
    val amount: Double get() = sqft * rate
}

data class Estimate(val lines: List<EstimateLine>, val currency: String) {
    val total: Double get() = lines.sumOf { it.amount }
    val totalSqft: Double get() = lines.sumOf { it.sqft }
    val isEmpty: Boolean get() = lines.isEmpty()
    fun money(v: Double): String = currency + moneyFormat.format(Math.round(v))
}

private val moneyFormat: NumberFormat = NumberFormat.getIntegerInstance(Locale("en", "IN"))

object Estimator {

    /** Rough estimate: every labelled, measured 4-sided shape whose label has a rate. */
    suspend fun forProject(repo: Repository, prefs: Prefs, projectId: Long): Estimate {
        val rates = prefs.rates.mapKeys { it.key.lowercase() }
        val lines = mutableListOf<EstimateLine>()
        for (area in repo.listAreas(projectId)) {
            for (item in repo.listRequirements(area.id)) {
                if (item.isReference) continue
                for (el in Drawing.fromJson(item.drawingJson).elements) {
                    val s = el as? ShapeEl ?: continue
                    if (s.label.isBlank()) continue
                    val rate = rateFor(s.label, rates) ?: continue
                    val sqft = s.areaSqFt() ?: continue
                    lines += EstimateLine(area.name, item.title, s.label, sqft, rate)
                }
            }
            // Furniture placed in the 3D design, unless the same unit was already measured on a sketch.
            val sketched = lines.filter { it.room == area.name }.map { it.label.lowercase() }
            RoomDesign.fromJson(area.design)?.items?.forEach { d ->
                if (d.fromSketch) return@forEach
                val label = if (d.kind == com.vk.interiornotes.design.FurnitureKind.CUSTOM) d.displayName else d.kind.rateLabel
                if (sketched.any { it.contains(label.lowercase()) }) return@forEach
                val rate = rateFor(label, rates) ?: rateFor(d.kind.rateLabel, rates) ?: return@forEach
                lines += EstimateLine(area.name, "3D design", label, d.sqft, rate)
            }
        }
        return Estimate(lines, prefs.currency)
    }

    private fun rateFor(label: String, rates: Map<String, Double>): Double? {
        val l = label.lowercase().trim()
        rates[l]?.let { return it }
        return rates.entries.firstOrNull { it.key.isNotEmpty() && l.contains(it.key) }?.value
    }
}
