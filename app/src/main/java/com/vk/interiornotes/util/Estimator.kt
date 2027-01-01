package com.vk.interiornotes.util

import com.vk.interiornotes.data.QuoteExtra
import com.vk.interiornotes.data.QuoteSetup
import com.vk.interiornotes.data.Repository
import com.vk.interiornotes.design.DesignItem
import com.vk.interiornotes.design.FurnitureKind
import com.vk.interiornotes.design.RoomDesign
import com.vk.interiornotes.sketch.Drawing
import com.vk.interiornotes.sketch.ShapeEl
import java.text.NumberFormat
import java.util.Locale

/** Units the rate card prices per sq.ft; walls, windows, doors etc. are measured but never costed. */
val RATE_PRESETS = listOf(
    "Wardrobe", "Loft", "TV Unit", "Crockery", "Kitchen Counter", "Study Table", "Dressing",
    "Shoe Rack", "Pooja Unit", "Partition", "Bed", "False Ceiling", "Wall Panelling", "Custom Unit",
    "Kitchen Tall Unit", "Roller Shutter", "Profile Glass Storage",
)

/** Things usually priced per piece rather than by area. */
val UNIT_RATE_PRESETS = listOf("Side Table", "Mirror", "Sofa", "Bookshelf", "Window Seating", "Light Point", "Handle")

/** A priced line: by area when [qty] is 0, otherwise [qty] pieces at [rate] each. */
data class EstimateLine(
    val room: String,
    val item: String,
    val label: String,
    val sqft: Double,
    val rate: Double,
    val qty: Int = 0,
    /** The studio rate-card rate, before any project-specific rate replaced [rate]. */
    val cardRate: Double = rate,
) {
    val perUnit: Boolean get() = qty > 0
    val amount: Double get() = if (perUnit) qty * rate else sqft * rate
    /** "2 nos" or "24.5" (sq.ft), for the quantity column. */
    val qtyText: String get() = if (perUnit) "$qty nos" else "%.1f".format(sqft)
    val qtyLong: String get() = if (perUnit) "$qty nos" else "%.1f sq.ft".format(sqft)
}

data class Estimate(
    val lines: List<EstimateLine>,
    val currency: String,
    val extras: List<QuoteExtra> = emptyList(),
    /** Room name -> distinct item labels present in the design/sketches that have no rate configured. */
    val unpriced: Map<String, List<String>> = emptyMap(),
) {
    val linesTotal: Double get() = lines.sumOf { it.amount }
    val extrasTotal: Double get() = extras.sumOf { it.amount }
    val total: Double get() = linesTotal + extrasTotal
    val totalSqft: Double get() = lines.filterNot { it.perUnit }.sumOf { it.sqft }
    val isEmpty: Boolean get() = lines.isEmpty() && extras.isEmpty()
    fun money(v: Double): String = currency + moneyFormat.format(Math.round(v))

    /** Subtotal after discount, plus GST; the figure printed as "Grand Total" on the quotation. */
    fun grandTotal(discountPct: Double, gstPct: Double): Double {
        val afterDiscount = total * (1.0 - discountPct.coerceIn(0.0, 100.0) / 100.0)
        return afterDiscount * (1.0 + gstPct.coerceIn(0.0, 100.0) / 100.0)
    }
}

private val moneyFormat: NumberFormat = NumberFormat.getIntegerInstance(Locale("en", "IN"))

object Estimator {

    private val NON_COSTABLE = setOf("wall", "window", "door", "open arch", "arch", "beam", "column")

    private fun isCostable(label: String): Boolean {
        val l = label.lowercase().trim()
        if (l.isEmpty() || l in NON_COSTABLE) return false
        return com.vk.interiornotes.design.parseOpening(l) == null
    }

    /**
     * Rough estimate: every labelled sketch shape and 3D item whose name is on the rate card. A per-piece rate with
     * exactly the same name wins over a per-sq.ft rate; otherwise sq.ft pricing is used when the shape is measured.
     */
    suspend fun forProject(repo: Repository, prefs: Prefs, projectId: Long): Estimate {
        val rates = prefs.rates.filterValues { it > 0 }.mapKeys { it.key.lowercase() }
        val unitRates = prefs.unitRates.filterValues { it > 0 }.mapKeys { it.key.lowercase() }
        val setup = QuoteSetup.parse(repo.getProject(projectId)?.quoteSetup.orEmpty())
        val lines = mutableListOf<EstimateLine>()
        val unpriced = linkedMapOf<String, LinkedHashSet<String>>()
        for (area in repo.listAreas(projectId).filterNot { com.vk.interiornotes.design.isPlanArea(it.name) }) {
            val roomLines = mutableListOf<EstimateLine>()
            fun add(item: String, label: String, sqft: Double?, vararg fallbacks: String) {
                val names = listOf(label) + fallbacks
                val exactUnit = names.firstNotNullOfOrNull { unitRates[it.lowercase().trim()] }
                val areaRate = if (sqft != null) names.firstNotNullOfOrNull { rateFor(it, rates) } else null
                val fallbackUnit = names.firstNotNullOfOrNull { rateFor(it, unitRates) }
                val projectRate = setup.rateFor(area.name, label)?.takeIf { it > 0 }
                when {
                    exactUnit != null -> roomLines += EstimateLine(area.name, item, label, 0.0, exactUnit, qty = 1)
                    areaRate != null && sqft != null -> roomLines += EstimateLine(area.name, item, label, sqft, areaRate)
                    fallbackUnit != null -> roomLines += EstimateLine(area.name, item, label, 0.0, fallbackUnit, qty = 1)
                    projectRate != null && sqft != null -> roomLines += EstimateLine(area.name, item, label, sqft, projectRate)
                    isCostable(label) -> unpriced.getOrPut(area.name) { linkedSetOf() } += label.trim()
                }
            }
            // The 3D design is the source for furniture placed in it (including items synced from sketches).
            // Matching sketch shapes are skipped so 2D wall-elevation areas (e.g. a bed's height × width)
            // never override the 3D unit's footprint/front-face area.
            val designItems = RoomDesign.fromJson(area.design)?.items.orEmpty()
            val designIds = designItems.map { it.id }.toSet()
            val designNames = designItems.map { unitLabel(it).trim().lowercase() }.toSet()
            for (item in repo.listRequirements(area.id)) {
                if (item.isReference) continue
                for (el in Drawing.fromJson(item.drawingJson).elements) {
                    val s = el as? ShapeEl ?: continue
                    if (s.label.isBlank()) continue
                    if (s.id in designIds || s.label.trim().lowercase() in designNames) continue
                    add(item.title, s.label, s.areaSqFt())
                }
            }
            designItems.forEach { d -> add("3D design", unitLabel(d), d.sqft, d.kind.rateLabel) }
            lines += mergePieces(roomLines)
        }
        val priced = lines.map { l -> setup.rateFor(l.room, l.label)?.let { l.copy(rate = it, cardRate = l.rate) } ?: l }
        return Estimate(priced, prefs.currency, setup.extras.filter { it.name.isNotBlank() }, unpriced.mapValues { it.value.toList() })
    }

    /** Collapses identical per-piece lines in one room into "3 × Side Table". */
    private fun mergePieces(lines: List<EstimateLine>): List<EstimateLine> {
        val out = mutableListOf<EstimateLine>()
        for (l in lines) {
            val i = if (l.perUnit) out.indexOfFirst { it.perUnit && it.item == l.item && it.label.equals(l.label, true) && it.rate == l.rate } else -1
            if (i >= 0) out[i] = out[i].copy(qty = out[i].qty + l.qty) else out += l
        }
        return out
    }

    private fun unitLabel(d: DesignItem): String = if (d.kind == FurnitureKind.CUSTOM) d.displayName else d.kind.rateLabel

    private fun rateFor(label: String, rates: Map<String, Double>): Double? {
        val l = label.lowercase().trim()
        rates[l]?.let { return it }
        return rates.entries.firstOrNull { it.key.isNotEmpty() && l.contains(it.key) }?.value
    }
}
