package com.vk.interiornotes.sketch

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Turns an AI detection of a wall photo (wall corners, beams, windows, doors, switchboards...) into sketch
 * elements: either traced over the photo, or as a clean straightened sketch on a blank sheet.
 * Coordinates from Gemini are normalized 0..1000 as [y, x] points and [ymin, xmin, ymax, xmax] boxes.
 */
object AutoSketch {

    @Serializable
    data class Detection(val wall: WallDto? = null, val elements: List<ElementDto> = emptyList())

    @Serializable
    data class WallDto(val corners: List<List<Float>> = emptyList())

    @Serializable
    data class ElementDto(
        val label: String = "",
        @SerialName("box_2d") val box: List<Float> = emptyList(),
    )

    val PROMPT = """
This is a photo of an interior wall taken by an interior designer at a construction site or apartment.
Find the architectural elements so the wall can be redrawn as a clean line sketch.

Return JSON:
{"wall":{"corners":[[y,x],[y,x],[y,x],[y,x]]},
 "elements":[{"label":"Beam","box_2d":[ymin,xmin,ymax,xmax]}]}

All coordinates are normalized to 0-1000 of the image.
wall.corners: the 4 corners of the main wall face in the photo (where it meets the ceiling, floor and side walls),
ordered top-left, top-right, bottom-right, bottom-left. If a corner is outside the photo, extrapolate it.
elements: every beam (concrete drop below the ceiling), column / pillar, window, door, opening, arch, niche, ledge,
ventilator, existing wardrobe / loft / TV unit, switchboard, AC point, light / fan point and plumbing point on that wall.
label is one of: Beam, Column, Window, Door, Opening, Niche, Ledge, Ventilator, Wardrobe, Loft, TV Unit,
Switchboard, AC Point, Light Point, Plumbing.
Ignore people, loose furniture, tools and clutter. If nothing is found return empty elements.
""".trimIndent()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    fun parse(answer: String): Detection = json.decodeFromString(Detection.serializer(), answer)

    private fun normLabel(raw: String): String {
        val l = raw.lowercase()
        return when {
            "beam" in l -> "Beam"
            "column" in l || "pillar" in l -> "Column"
            "window" in l -> "Window"
            "door" in l -> "Door"
            "ventilat" in l -> "Ventilator"
            "niche" in l -> "Niche"
            "ledge" in l || "shelf" in l -> "Ledge"
            "arch" in l || "opening" in l -> "Opening"
            "loft" in l -> "Loft"
            "wardrobe" in l || "cupboard" in l -> "Wardrobe"
            "tv" in l -> "TV Unit"
            else -> raw.trim().replaceFirstChar { it.uppercase() }
        }
    }

    private fun markerKind(raw: String): MarkerType? {
        val l = raw.lowercase()
        return when {
            "switch" in l || "socket" in l -> MarkerType.SWITCH
            l.startsWith("ac") || " ac" in l || "air con" in l -> MarkerType.AC
            "plumb" in l || "pipe" in l || "tap" in l || "geyser" in l -> MarkerType.PLUMBING
            "light" in l || "fan" in l -> MarkerType.LIGHT
            else -> null
        }
    }

    private fun pt(p: List<Float>, w: Float, h: Float) = Pt(p[1] / 1000f * w, p[0] / 1000f * h)

    private fun boxCorners(b: List<Float>, w: Float, h: Float): List<Pt> {
        val y1 = b[0] / 1000f * h; val x1 = b[1] / 1000f * w
        val y2 = b[2] / 1000f * h; val x2 = b[3] / 1000f * w
        return listOf(Pt(min(x1, x2), min(y1, y2)), Pt(max(x1, x2), min(y1, y2)), Pt(max(x1, x2), max(y1, y2)), Pt(min(x1, x2), max(y1, y2)))
    }

    fun summary(d: Detection): String {
        val counts = d.elements.groupingBy { markerKind(it.label)?.label ?: normLabel(it.label) }.eachCount()
        val parts = buildList {
            if (d.wall?.corners?.size == 4) add("wall outline")
            counts.forEach { (k, n) -> add(if (n > 1) "$n × $k" else k) }
        }
        return if (parts.isEmpty()) "Nothing detected" else parts.joinToString(", ")
    }

    /** Elements traced over the photo, in image pixel coordinates (= page coordinates of a photo drawing). */
    fun overPhoto(d: Detection, w: Float, h: Float): List<Element> = buildList {
        d.wall?.corners?.takeIf { it.size == 4 && it.all { c -> c.size >= 2 } }?.let { c ->
            add(ShapeEl(points = c.map { pt(it, w, h) }, closed = true, label = "Wall"))
        }
        for (e in d.elements) {
            if (e.box.size < 4) continue
            val corners = boxCorners(e.box, w, h)
            val kind = markerKind(e.label)
            if (kind != null) {
                add(MarkerEl(at = Pt((corners[0].x + corners[2].x) / 2, (corners[0].y + corners[2].y) / 2), kind = kind))
            } else {
                add(ShapeEl(points = corners, closed = true, label = normLabel(e.label)))
            }
        }
    }

    /**
     * A straight-on sketch on a blank sheet: the wall's perspective is removed (photo corners mapped to a
     * rectangle), every element becomes an axis-aligned box, and edges close to the wall border snap onto it.
     */
    fun cleanSketch(d: Detection, w: Float, h: Float): Drawing {
        val sheetW = Drawing.BLANK_WIDTH
        val sheetH = Drawing.BLANK_HEIGHT
        val margin = 90f
        val wallPts = d.wall?.corners?.takeIf { it.size == 4 && it.all { c -> c.size >= 2 } }?.map { pt(it, w, h) }
        val src = wallPts ?: listOf(Pt(0f, 0f), Pt(w, 0f), Pt(w, h), Pt(0f, h))
        val srcW = (hypot(src[1].x - src[0].x, src[1].y - src[0].y) + hypot(src[2].x - src[3].x, src[2].y - src[3].y)) / 2
        val srcH = (hypot(src[3].x - src[0].x, src[3].y - src[0].y) + hypot(src[2].x - src[1].x, src[2].y - src[1].y)) / 2
        val fit = min((sheetW - 2 * margin) / srcW, (sheetH - 2 * margin) / srcH)
        val rw = srcW * fit
        val rh = srcH * fit
        val left = (sheetW - rw) / 2
        val top = (sheetH - rh) / 2
        val dst = listOf(Pt(left, top), Pt(left + rw, top), Pt(left + rw, top + rh), Pt(left, top + rh))
        val hmg = Homography.fromQuads(src, dst)
        val snap = 0.03f * max(rw, rh)

        val elements = mutableListOf<Element>()
        if (wallPts != null) elements += ShapeEl(points = dst, closed = true, label = "Wall")
        for (e in d.elements) {
            if (e.box.size < 4) continue
            val mapped = boxCorners(e.box, w, h).map { hmg.map(it) }
            var x1 = mapped.minOf { it.x }.coerceIn(left, left + rw)
            var x2 = mapped.maxOf { it.x }.coerceIn(left, left + rw)
            var y1 = mapped.minOf { it.y }.coerceIn(top, top + rh)
            var y2 = mapped.maxOf { it.y }.coerceIn(top, top + rh)
            if (abs(x1 - left) < snap) x1 = left
            if (abs(left + rw - x2) < snap) x2 = left + rw
            if (abs(y1 - top) < snap) y1 = top
            if (abs(top + rh - y2) < snap) y2 = top + rh
            val kind = markerKind(e.label)
            if (kind != null) {
                elements += MarkerEl(at = Pt((x1 + x2) / 2, (y1 + y2) / 2), kind = kind)
            } else if (x2 - x1 > 4f && y2 - y1 > 4f) {
                elements += ShapeEl(points = Geometry.rect(Pt(x1, y1), Pt(x2, y2)), closed = true, label = normLabel(e.label))
            }
        }
        return Drawing(width = sheetW, height = sheetH, elements = elements)
    }
}

/** Projective transform between two quadrilaterals (used to take the perspective out of a wall photo). */
class Homography private constructor(private val m: DoubleArray) {

    fun map(p: Pt): Pt {
        val x = p.x.toDouble(); val y = p.y.toDouble()
        val wz = m[6] * x + m[7] * y + 1.0
        return Pt(((m[0] * x + m[1] * y + m[2]) / wz).toFloat(), ((m[3] * x + m[4] * y + m[5]) / wz).toFloat())
    }

    companion object {
        fun fromQuads(src: List<Pt>, dst: List<Pt>): Homography {
            val a = Array(8) { DoubleArray(9) }
            for (i in 0 until 4) {
                val (x, y) = src[i].x.toDouble() to src[i].y.toDouble()
                val (u, v) = dst[i].x.toDouble() to dst[i].y.toDouble()
                a[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
                a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
            }
            // Gaussian elimination with partial pivoting.
            for (col in 0 until 8) {
                val pivot = (col until 8).maxBy { abs(a[it][col]) }
                val tmp = a[col]; a[col] = a[pivot]; a[pivot] = tmp
                val p = a[col][col]
                if (abs(p) < 1e-12) return Homography(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0))
                for (k in col until 9) a[col][k] /= p
                for (r in 0 until 8) if (r != col) {
                    val f = a[r][col]
                    if (f != 0.0) for (k in col until 9) a[r][k] -= f * a[col][k]
                }
            }
            return Homography(DoubleArray(8) { a[it][8] })
        }
    }
}
