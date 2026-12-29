package com.vk.interiornotes.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * A line added by hand to a project's quotation: hardware and accessories (tandem drawers, bottle pull-out),
 * or other work that isn't drawn on a sketch (false ceiling, mouldings, painting, transport).
 */
@Serializable
data class QuoteExtra(
    val id: String = UUID.randomUUID().toString(),
    /** Heading it is grouped under on the quotation: "Hardware & accessories", "Other works" or a room name. */
    val section: String = HARDWARE_SECTION,
    val name: String,
    val qty: Double = 1.0,
    /** "nos", "sq.ft", "rft" or "lump sum". */
    val unit: String = "nos",
    val rate: Double = 0.0,
    /** Brand / material note printed in the Material column, e.g. "Hettich", "8mm toughened". */
    val spec: String = "",
) {
    val isLumpSum: Boolean get() = unit == LUMP_SUM
    val amount: Double get() = if (isLumpSum) rate else qty * rate
    val qtyText: String
        get() = when {
            isLumpSum -> "Lump sum"
            qty % 1.0 == 0.0 -> "${qty.toLong()} $unit"
            else -> "%.1f %s".format(qty, unit)
        }

    companion object {
        const val HARDWARE_SECTION = "Hardware & accessories"
        const val OTHER_SECTION = "Other works"
        const val LUMP_SUM = "lump sum"
    }
}

/** Everything about a project's quotation that isn't measured: manual items and project-specific rates. */
@Serializable
data class QuoteSetup(
    val extras: List<QuoteExtra> = emptyList(),
    /** Rate per sq.ft (or per piece) for one line in this project only, keyed by [key]. */
    val rates: Map<String, Double> = emptyMap(),
) {
    fun rateFor(room: String, label: String): Double? = rates[key(room, label)]

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun key(room: String, label: String) = "${room.trim().lowercase()}|${label.trim().lowercase()}"

        fun parse(raw: String): QuoteSetup =
            if (raw.isBlank()) QuoteSetup() else runCatching { json.decodeFromString(serializer(), raw) }.getOrDefault(QuoteSetup())

        fun encode(s: QuoteSetup): String = if (s.extras.isEmpty() && s.rates.isEmpty()) "" else json.encodeToString(serializer(), s)
    }
}

/** Common extras with their usual unit and section, for one-tap adding. */
data class ExtraPreset(val name: String, val unit: String, val section: String, val spec: String = "")

val EXTRA_PRESETS = listOf(
    ExtraPreset("Tandem drawer", "nos", QuoteExtra.HARDWARE_SECTION, "Hettich"),
    ExtraPreset("Bottle pull-out", "nos", QuoteExtra.HARDWARE_SECTION, "Hettich"),
    ExtraPreset("Pantry / tall pull-out", "nos", QuoteExtra.HARDWARE_SECTION),
    ExtraPreset("Cutlery tray", "nos", QuoteExtra.HARDWARE_SECTION),
    ExtraPreset("Corner carousel", "nos", QuoteExtra.HARDWARE_SECTION),
    ExtraPreset("Rolling shutter", "nos", QuoteExtra.HARDWARE_SECTION),
    ExtraPreset("Profile glass shutter", "sq.ft", QuoteExtra.HARDWARE_SECTION),
    ExtraPreset("Profile handle", "rft", QuoteExtra.HARDWARE_SECTION),
    ExtraPreset("Mirror", "sq.ft", QuoteExtra.HARDWARE_SECTION),
    ExtraPreset("Loft lift-up", "nos", QuoteExtra.HARDWARE_SECTION),
    ExtraPreset("False ceiling", "sq.ft", QuoteExtra.OTHER_SECTION, "Gypsum"),
    ExtraPreset("Mouldings / wall design", QuoteExtra.LUMP_SUM, QuoteExtra.OTHER_SECTION),
    ExtraPreset("CNC jali panel", "sq.ft", QuoteExtra.OTHER_SECTION),
    ExtraPreset("Glass shutter", "sq.ft", QuoteExtra.OTHER_SECTION),
    ExtraPreset("Wallpaper", "sq.ft", QuoteExtra.OTHER_SECTION),
    ExtraPreset("Painting", "sq.ft", QuoteExtra.OTHER_SECTION),
    ExtraPreset("Electrical work", QuoteExtra.LUMP_SUM, QuoteExtra.OTHER_SECTION),
    ExtraPreset("Profile / strip lights", "rft", QuoteExtra.OTHER_SECTION),
    ExtraPreset("Transport & installation", QuoteExtra.LUMP_SUM, QuoteExtra.OTHER_SECTION),
    ExtraPreset("Design fee", QuoteExtra.LUMP_SUM, QuoteExtra.OTHER_SECTION),
)

val EXTRA_UNITS = listOf("nos", "sq.ft", "rft", QuoteExtra.LUMP_SUM)

/** Fuller terms in the format clients see from modular workshops: validity, timeline, inclusions, exclusions. */
const val STANDARD_QUOTE_TERMS = """Quotation valid for 15 days from the date above.
Completion period is 35 to 45 days after design finalisation and booking advance.
Price includes material, labour, transportation and installation.
Internal colour of cabinets is white by default unless specified.
Plain glass of required thickness is used for glass work unless specified.
Granite, tiles, appliances, electronics, plumbing fixtures and deep cleaning are not included.
Changes after production starts will be charged extra as per actuals.
Final billing as per site measurements on actuals."""
