package com.vk.interiornotes.sketch

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToLong

@Serializable
data class Pt(val x: Float, val y: Float) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    operator fun times(s: Float) = Pt(x * s, y * s)
}

@Serializable
enum class LengthUnit(val label: String, val short: String, val mmPerUnit: Double) {
    MM("Millimetre", "mm", 1.0),
    CM("Centimetre", "cm", 10.0),
    M("Metre", "m", 1000.0),
    IN("Inch", "in", 25.4),
    FT("Feet", "ft", 304.8),
    FT_IN("Feet + Inch", "ft-in", 304.8),
}

/**
 * A size as the designer typed it. [value] keeps the original text (e.g. "2½", "6.5", "2 1/2") so it is
 * shown back exactly; [inches] is only used with [LengthUnit.FT_IN].
 */
@Serializable
data class Measurement(
    val value: String,
    val unit: LengthUnit,
    val inches: String = "",
) {
    fun display(): String = when (unit) {
        LengthUnit.FT_IN -> buildString {
            append(value.ifBlank { "0" }).append("'")
            if (inches.isNotBlank()) append(" ").append(inches).append("\"")
        }
        else -> "$value ${unit.short}"
    }

    fun toMillimetres(): Double? {
        val main = parseNumber(value) ?: return null
        return when (unit) {
            LengthUnit.FT_IN -> {
                val inch = if (inches.isBlank()) 0.0 else parseNumber(inches) ?: return null
                main * 304.8 + inch * 25.4
            }
            else -> main * unit.mmPerUnit
        }
    }

    fun isValid(): Boolean = toMillimetres() != null

    companion object {
        private val unicodeFractions = mapOf(
            '¼' to 0.25, '½' to 0.5, '¾' to 0.75, '⅓' to 1.0 / 3, '⅔' to 2.0 / 3,
            '⅛' to 0.125, '⅜' to 0.375, '⅝' to 0.625, '⅞' to 0.875,
        )

        /** Parses "2690", "6.5", "2½", "2 1/2", "2-1/2", "3/4". Returns null for anything else. */
        fun parseNumber(raw: String): Double? {
            var s = raw.trim().replace(',', '.')
            if (s.isEmpty()) return null
            var extra = 0.0
            val last = s.last()
            unicodeFractions[last]?.let {
                extra = it
                s = s.dropLast(1).trim()
                if (s.isEmpty()) return extra
            }
            val mixed = Regex("""^(\d+(?:\.\d+)?)[\s-]+(\d+)/(\d+)$""").find(s)
            if (mixed != null && extra == 0.0) {
                val (whole, num, den) = mixed.destructured
                val d = den.toDouble()
                if (d == 0.0) return null
                return whole.toDouble() + num.toDouble() / d
            }
            val frac = Regex("""^(\d+)/(\d+)$""").find(s)
            if (frac != null && extra == 0.0) {
                val (num, den) = frac.destructured
                val d = den.toDouble()
                if (d == 0.0) return null
                return num.toDouble() / d
            }
            val n = s.toDoubleOrNull() ?: return null
            if (n < 0) return null
            return n + extra
        }

        fun formatNumber(v: Double): String =
            if (abs(v - v.roundToLong()) < 1e-6) v.roundToLong().toString()
            else "%.2f".format(v).trimEnd('0').trimEnd('.')
    }
}

@Serializable
sealed class Element {
    abstract val id: String
}

/**
 * A straightened outline (wall, window, door, wardrobe...). Edge i runs from points[i] to points[i+1]
 * (wrapping to points[0] when [closed]).
 */
@Serializable
@SerialName("shape")
data class ShapeEl(
    override val id: String = newId(),
    val points: List<Pt>,
    val closed: Boolean,
    val label: String = "",
    val edgeSizes: Map<Int, Measurement> = emptyMap(),
) : Element() {
    val edgeCount: Int get() = if (closed) points.size else points.size - 1
    fun edge(i: Int): Pair<Pt, Pt> = points[i] to points[(i + 1) % points.size]

    /** Area in sq.ft when this is a 4-sided closed shape with at least one width and one height measured. */
    fun areaSqFt(): Double? {
        if (!closed || points.size != 4) return null
        val wMm = edgeSizes[0]?.toMillimetres() ?: edgeSizes[2]?.toMillimetres() ?: return null
        val hMm = edgeSizes[1]?.toMillimetres() ?: edgeSizes[3]?.toMillimetres() ?: return null
        if (wMm <= 0 || hMm <= 0) return null
        return (wMm / 304.8) * (hMm / 304.8)
    }
}

/** Free dimension line between two points, e.g. window offset from the ceiling. */
@Serializable
@SerialName("dim")
data class DimensionEl(
    override val id: String = newId(),
    val a: Pt,
    val b: Pt,
    val size: Measurement? = null,
    /** Set on auto-generated gap lines so they update (and delete) automatically when their inner shape moves or resizes. */
    val ownerShapeId: String? = null,
) : Element()

@Serializable
@SerialName("text")
data class TextEl(
    override val id: String = newId(),
    val at: Pt,
    val text: String,
) : Element()

/** Raw pen strokes for quick marks on photos; never straightened. */
@Serializable
@SerialName("ink")
data class InkEl(
    override val id: String = newId(),
    val points: List<Pt>,
) : Element()

@Serializable
enum class MarkerType(val label: String, val code: String, val colorHex: String) {
    SWITCH("Switchboard", "SW", "#D9480F"),
    AC("AC Point", "AC", "#1971C2"),
    PLUMBING("Plumbing", "PL", "#0B7285"),
    BEAM("Beam", "BM", "#5F3DC4"),
    COLUMN("Column", "CL", "#495057"),
    LIGHT("Light / Fan", "LT", "#E67700"),
}

/** Civil / electrical / plumbing marker placed on a wall photo or sketch. */
@Serializable
@SerialName("marker")
data class MarkerEl(
    override val id: String = newId(),
    val at: Pt,
    val kind: MarkerType,
    val note: String = "",
) : Element()

/**
 * Page coordinates: for photos width/height are the image pixels, for blank sketches a virtual sheet.
 * [photoFade] (0..1) washes the photo out so sketch lines stand out.
 */
@Serializable
data class Drawing(
    val width: Float = BLANK_WIDTH,
    val height: Float = BLANK_HEIGHT,
    val elements: List<Element> = emptyList(),
    val photoFade: Float = 0f,
) {
    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        const val BLANK_WIDTH = 1000f
        const val BLANK_HEIGHT = 1300f

        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun fromJson(s: String?): Drawing =
            if (s.isNullOrBlank()) Drawing()
            else runCatching { json.decodeFromString(serializer(), s) }.getOrDefault(Drawing())
    }
}

fun newId(): String = UUID.randomUUID().toString()

val SHAPE_LABEL_PRESETS = listOf(
    "Wall", "Window", "Door", "Wardrobe", "TV Unit", "Crockery", "Partition", "Bed",
    "Loft", "Kitchen Counter", "Study Table", "Dressing", "Shoe Rack", "Pooja Unit", "False Ceiling",
    "Wall Panelling", "Kitchen Tall Unit", "Roller Shutter", "Profile Glass Storage", "Beam", "Column",
)

/** Millimetres per page unit, from the sizes typed on the drawing (median of all measured lines). */
fun Drawing.mmPerUnit(): Double? {
    val ratios = mutableListOf<Double>()
    for (el in elements) {
        when (el) {
            is ShapeEl -> el.edgeSizes.forEach { (i, m) ->
                if (i >= el.edgeCount) return@forEach
                val (a, b) = el.edge(i)
                val len = Geometry.dist(a, b)
                val mm = m.toMillimetres()
                if (len > 0.5f && mm != null && mm > 0) ratios += mm / len
            }
            is DimensionEl -> {
                val len = Geometry.dist(el.a, el.b)
                val mm = el.size?.toMillimetres()
                if (len > 0.5f && mm != null && mm > 0) ratios += mm / len
            }
            else -> Unit
        }
    }
    if (ratios.isEmpty()) return null
    ratios.sort()
    return ratios[ratios.size / 2]
}
