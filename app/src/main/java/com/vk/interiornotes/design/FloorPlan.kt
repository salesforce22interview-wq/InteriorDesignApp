package com.vk.interiornotes.design

import com.vk.interiornotes.data.Repository
import com.vk.interiornotes.data.RequirementEntity
import com.vk.interiornotes.sketch.Drawing
import com.vk.interiornotes.sketch.Geometry
import com.vk.interiornotes.sketch.LengthUnit
import com.vk.interiornotes.sketch.Measurement
import com.vk.interiornotes.sketch.Pt
import com.vk.interiornotes.sketch.ShapeEl
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Reads rooms and their printed sizes from a flat's floor plan image (via Gemini) and turns them into project rooms. */
/** Name of the hidden helper room that keeps the uploaded plan for re-reading; it is not a real room to design or price. */
const val PLAN_AREA_NAME = "Floor plan"

fun isPlanArea(name: String): Boolean = name.trim().equals(PLAN_AREA_NAME, ignoreCase = true)

object FloorPlan {

    /** A door or window on one side of a room as drawn on the plan (top = back wall, then right, bottom, left). */
    @Serializable
    data class PlanOpening(
        val type: String = "",
        val side: String = "",
        val offsetMm: Float = 0f,
        val widthMm: Float = 0f,
        val heightMm: Float = 0f,
        val sillMm: Float = -1f,
        @SerialName("box_2d") val box: List<Float> = emptyList(),
        /** Door hinge and latch points `[y, x]` (0-1000): the gap runs between them along the door's wall. */
        @SerialName("hinge_2d") val hinge: List<Float> = emptyList(),
        @SerialName("latch_2d") val latch: List<Float> = emptyList(),
    )

    @Serializable
    data class Room(
        val name: String = "",
        val widthMm: Float = 0f,
        val depthMm: Float = 0f,
        val heightMm: Float = 0f,
        val printed: String = "",
        val estimated: Boolean = false,
        @SerialName("box_2d") val box: List<Float> = emptyList(),
        val openings: List<PlanOpening> = emptyList(),
        /** Sides ("top", "right", "bottom", "left") with no wall, open to the next space. */
        val openSides: List<String> = emptyList(),
    )

    /** [rotation]: degrees the image must be turned clockwise so the room labels read upright. */
    @Serializable
    data class Result(val rooms: List<Room> = emptyList(), val rotation: Int = 0)

    val PROMPT = """
This image is an apartment or house floor plan: a builder / gated-community brochure (furnished, coloured, room
labels like BEDROOM 10'8" X 10'0"), a CAD drawing or its printout / photo, a screenshot or a hand sketch. It may be
turned sideways or upside down.
How to read it:
- Walls are thick dark (or hatched) lines, or two thin parallel lines with a blank strip between them. Coloured
  squares on the walls are columns. Single thin lines are furniture, tiles, fixtures or dimension lines.
- A door is a gap in a wall, usually with a straight leaf line from the hinge and a quarter-circle swing arc
  drawn inside the room it opens into; labels D, D1, MD (main door), FD. Sliding doors are offset thin lines.
- A window is a run of 2-3 thin parallel lines across the wall thickness; labels W, W1. V = ventilator (small high
  window, mostly in toilets and kitchens).
- An arch (open passage) is a gap in a wall with NO swing arc, NO door leaf and NO window lines: the wall simply
  stops and starts again, e.g. between living and dining, or into a kitchen or foyer. It may have a dashed line
  across it or a label ARCH / OPENING. A side with no wall at all is an open side, not an arch.
- Room sizes are the clear floor size, wall face to wall face: two numbers only (length and width, no height).
  The first number usually runs across the page, but the larger number always belongs to the longer side.

List every room or space. For each room return:
- name: as written on the plan, e.g. "Master Bedroom", "Kitchen", "Toilet 1", "Balcony"
- printed: the size text exactly as printed, e.g. 12'0" x 14'6" or 3.65 x 4.42
- widthMm: the room's size along the image's horizontal axis (left to right), in millimetres
- depthMm: the room's size along the image's vertical axis (top to bottom), in millimetres
- estimated: true only if no size is printed and you estimated it from the plan's scale and other rooms
- box_2d: [ymin, xmin, ymax, xmax] normalized to 0-1000 of the room's whole floor, bounded by the INNER faces of
  the thick wall lines that enclose it. Include wardrobes, niches and the door swing area. Do not stop at the
  furniture, the name label, a dimension line or the edge of a door arc.
- open_sides: the sides ("top", "right", "bottom", "left") that have NO wall at all and open straight into the next
  space, e.g. a living room open to the dining area. A side with a wall and a door in it is not open. Usually [].
- openings: every door, window, ventilator and arch in the room's walls. An arch between two rooms appears in both
  rooms' lists. Many rooms have two or more doors: the entry door
  plus doors to an attached toilet, dress / walk-in wardrobe, balcony or utility; list each one. A door between two
  rooms appears in both rooms' lists. A door has a swing arc (or a sliding leaf) and
  reaches the floor; a window has no arc and is drawn as thin parallel lines inside the wall. Never call a door with
  a swing arc a window. For each one:
  - type: "door", "sliding door", "window", "ventilator" or "arch"
  - box_2d: [ymin, xmin, ymax, xmax] normalized to 0-1000 of the gap in the wall line itself (the part of the wall
    the opening replaces), NOT the swing arc
  - hinge_2d (doors only): [y, x] normalized to 0-1000 of the hinge, where the leaf line meets the wall
  - latch_2d (doors only): [y, x] normalized to 0-1000 of the other end of the gap, where the swing arc meets the
    wall again (where the door closes). The gap in the wall runs from hinge_2d to latch_2d.
  - side: the room side whose wall has the gap, as seen on the image: "top", "right", "bottom" or "left". The arc
    sweeps across the gap; the open leaf line stands at right angles to that wall. For a door near a corner the
    open leaf lies alongside the OTHER wall of the corner: that wall is not the side.
  - offsetMm: distance from the room's left corner (for top / bottom sides) or top corner (for left / right
    sides) to the start of the opening, in millimetres, using the room's printed size as the scale
  - widthMm: clear width of the opening in millimetres (typical door 750-1000, window 900-2400, ventilator 450-900,
    arch 900-3000)

Convert sizes carefully: 12'6" = 12.5 ft = 3810 mm (1 ft = 304.8 mm, 1 in = 25.4 mm); metres x 1000.
Skip the outer boundary, staircase, lift and ducts unless they are labelled as rooms.
All positions and sides are as the image is now, even when it is turned.

Also return rotation: 0, 90, 180 or 270, the degrees the image must be turned clockwise for the room labels to
read upright (0 when they already do).

Reply only with JSON: {"rotation":0,"rooms":[...]}
""".trimIndent()

    /** Second pass: several rooms in one request, one zoomed-in image each, the room outlined in magenta. */
    fun roomsPrompt(rooms: List<Room>): String = """
You get ${rooms.size} images, in this order. Each is a zoomed-in part of the same floor plan, with one room outlined by
a thin MAGENTA rectangle:
${rooms.mapIndexed { i, r -> "${i + 1}. \"${r.name}\"" + (if (r.printed.isNotBlank()) " (printed size ${r.printed})" else "") }.joinToString("\n")}
Parts of the neighbouring rooms are visible; for each image describe only the outlined room.
How to read it:
- Walls are thick dark (or hatched) lines, or two thin parallel lines with a blank strip between them. Coloured
  squares are columns (still wall).
- A door is a gap in a wall with a quarter-circle swing arc (or offset sliding leaves). The gap is on the wall the
  arc sweeps across; the open leaf stands at right angles to it. Next to a corner, the leaf lies alongside the
  OTHER wall of the corner: that wall does not have the door.
- A window has no arc: 2-3 thin parallel lines (often lighter or blue) running inside the wall thickness. A
  ventilator is a short window, mostly in toilets and kitchens.
- An arch (open passage) is a gap in a wall with no arc, no door leaf and no window lines: the wall just stops and
  starts again (often living to dining, or into a kitchen / foyer), sometimes with a dashed line across it.

For each image return:
- image: its number (1, 2, ...)
- box_2d: [ymin, xmin, ymax, xmax] normalized to 0-1000 on THAT image: the room's floor up to the inner faces of
  its walls (the magenta rectangle is only a first guess; correct it).
- printed: the room's size text as printed, if visible.
- sides: for "top", "right", "bottom" and "left" of the room (as seen on this image):
  - wall: false only when that side has no wall at all and opens straight into the next space; otherwise true
  - openings: every door, sliding door, window, ventilator and arch in that side's wall. Check all four sides:
    bedrooms usually have two doors (the entry and one into the attached toilet / dress), often on different walls,
    and a door or arch shared with a neighbouring room counts for this room too. Each as
    {"type": "door" | "sliding door" | "window" | "ventilator" | "arch", "from": 0-1, "to": 0-1}
    where from / to are where the opening starts and ends along that side of box_2d: 0 = the left end (top and
    bottom sides) or the top end (left and right sides), 1 = the other end.

Reply only with JSON: {"rooms":[{"image":1,"box_2d":[...],"printed":"...","sides":{"top":{"wall":true,"openings":[]},"right":{...},"bottom":{...},"left":{...}}}, ...]}
""".trimIndent()

    /** The batched second-pass answer: one read per room of the request (null where it is missing). */
    fun parseRoomReads(answer: String, count: Int): List<RoomRead?> {
        val start = answer.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return List(count) { null }
        val text = answer.substring(start)
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: closeTruncated(text) ?: return List(count) { null }
        val list = when (root) {
            is JsonArray -> root
            is JsonObject -> root["rooms"] as? JsonArray
                ?: (if ("sides" in root || "box_2d" in root) JsonArray(listOf(root)) else null)
                ?: root.values.firstOrNull { it is JsonArray } as? JsonArray
                ?: JsonArray(listOf(root))
            else -> return List(count) { null }
        }.mapNotNull { it as? JsonObject }
        val byNumber = list.mapNotNull { o -> o.num("image", "index").roundToInt().takeIf { it in 1..count }?.let { it - 1 to o } }.toMap()
        return List(count) { i -> (byNumber[i] ?: list.getOrNull(i).takeIf { byNumber.isEmpty() })?.let(::roomRead) }
    }

    /** The second pass's answer for one room: [box] on the crop (0-1000), and per side its wall and openings. */
    data class RoomRead(val box: List<Float>, val printed: String, val sides: Map<String, SideRead>)
    data class SideRead(val wall: Boolean, val openings: List<FracOpening>)
    data class FracOpening(val type: String, val from: Float, val to: Float)

    private val sideNames = listOf("top", "right", "bottom", "left")

    fun parseRoomRead(answer: String): RoomRead? = parseRoomReads(answer, 1).single()

    private fun roomRead(root: JsonObject): RoomRead {
        val sidesEl = root["sides"] as? JsonObject
        val sides = sideNames.associateWith { s ->
            val o = (sidesEl?.get(s) ?: root[s]) as? JsonObject ?: return@associateWith SideRead(true, emptyList())
            SideRead(
                wall = !o.str("wall").equals("false", true),
                openings = (o["openings"] as? JsonArray).orEmpty().mapNotNull { e ->
                    val p = e as? JsonObject ?: return@mapNotNull null
                    fun frac(k: String): Float {
                        val v = p.num(k)
                        return if (v > 1.5f) v / 100f else v
                    }
                    val a = frac("from").coerceIn(0f, 1f)
                    val b = frac("to").coerceIn(0f, 1f)
                    if (abs(b - a) < 0.02f) null else FracOpening(p.str("type"), min(a, b), max(a, b))
                },
            )
        }
        return RoomRead(root.box("box_2d", "box"), root.str("printed"), sides)
    }

    /** [printed] sizes put on the horizontal / vertical axes of a [bw] x [bh] box: the drawn shape decides. */
    fun assignSizes(a: Float, c: Float, bw: Float, bh: Float): Pair<Float, Float> {
        if (bw <= 0f || bh <= 0f) return a to c
        val drawn = ln(bw / bh)
        val asPrinted = abs(ln(a / c) - drawn)
        val swapped = abs(ln(c / a) - drawn)
        return if (asPrinted <= swapped + 0.06f) a to c else c to a
    }

    /**
     * Applies a room's zoomed read ([read], on the crop [crop] = `[x0, y0, x1, y1]` in image pixels of an
     * [imageW] x [imageH] image): corrected box, sizes, open sides, and doors / windows at their exact fractions.
     * A swing arc found on the image makes an opening a door.
     */
    fun mergeRoomRead(r: Room, read: RoomRead, crop: FloatArray, imageW: Float, imageH: Float, mask: PlanVision.Mask?): Room {
        val cw = crop[2] - crop[0]
        val ch = crop[3] - crop[1]
        val old = if (r.box.size >= 4) norm(r.box, imageW, imageH) else null
        var b = if (read.box.size >= 4) norm(read.box, cw, ch).let { floatArrayOf(it[0] + crop[0], it[1] + crop[1], it[2] + crop[0], it[3] + crop[1]) } else old
        if (b == null || b[2] - b[0] < 2f || b[3] - b[1] < 2f) return r
        if (old != null && iou(old, b) < 0.4f) b = old
        val bw = b[2] - b[0]
        val bh = b[3] - b[1]

        val printed = r.printed.ifBlank { read.printed }
        val sizes = parsePrinted(printed)?.let { (a, c) -> assignSizes(a, c, bw, bh) }
            ?: (r.widthMm to r.depthMm).takeIf { it.first > 0f && it.second > 0f }?.let { (a, c) -> assignSizes(a, c, bw, bh) }
        val (wMm, dMm) = sizes ?: (r.widthMm to r.depthMm)

        val mk = mask?.let { m -> floatArrayOf(b[0] / imageW * m.w, b[1] / imageH * m.h, b[2] / imageW * m.w, b[3] / imageH * m.h) }
        val open = sideNames.filter { read.sides[it]?.wall == false }
        val firstDoors = r.openings.filter { it.type.contains("door", true) && it.side in sideNames }
        fun overlaps(a: PlanOpening, c: PlanOpening) =
            a.side == c.side && a.offsetMm < c.offsetMm + c.widthMm + 150f && c.offsetMm < a.offsetMm + a.widthMm + 150f
        val zoomed = sideNames.filter { it !in open }.flatMap { side ->
            val horiz = side == "top" || side == "bottom"
            val lenMm = if (horiz) wMm else dMm
            read.sides[side]?.openings.orEmpty().map { f ->
                var type = f.type.ifBlank { "window" }
                if (mask != null && mk != null && !type.contains("door", true)) {
                    val lenPx = if (horiz) mk[2] - mk[0] else mk[3] - mk[1]
                    if (PlanVision.hasSwing(mask, mk, PlanVision.Placed(side, f.from * lenPx, (f.to - f.from) * lenPx))) type = "door"
                }
                val o = PlanOpening(type = type, side = side, offsetMm = f.from * lenMm, widthMm = (f.to - f.from) * lenMm)
                if (!type.contains("door", true) && firstDoors.any { it.hinge.size >= 2 && overlaps(it, o) }) o.copy(type = "door") else o
            }
        }
        val missed = firstDoors.filter { d -> d.side !in open && zoomed.none { overlaps(it, d) } }.map { d ->
            val len = if (d.side == "top" || d.side == "bottom") wMm else dMm
            val wd = min(d.widthMm, len)
            d.copy(widthMm = wd, offsetMm = d.offsetMm.coerceIn(0f, max(0f, len - wd)))
        }
        return r.copy(
            printed = printed,
            widthMm = wMm, depthMm = dMm,
            box = listOf(b[1] / imageH * 1000f, b[0] / imageW * 1000f, b[3] / imageH * 1000f, b[2] / imageW * 1000f),
            openSides = open,
            openings = zoomed + missed,
        )
    }

    private fun passable(type: String) = type.contains("door", true) || isArchType(type)

    /**
     * A door or arch in the wall between two rooms belongs to both (e.g. a bedroom's door into its attached toilet): each door
     * found on one side of such a wall is added to the room on the other side when that room doesn't have it yet.
     * [imageW] x [imageH] gives the boxes' aspect; the wall may be up to about 450 mm thick.
     */
    fun shareDoors(rooms: List<Room>, imageW: Float, imageH: Float): List<Room> {
        val boxes = rooms.map { r -> if (r.box.size >= 4 && r.widthMm > 0f && r.depthMm > 0f) norm(r.box, imageW, imageH) else null }
        val added = List(rooms.size) { mutableListOf<PlanOpening>() }
        val dropped = List(rooms.size) { mutableListOf<PlanOpening>() }
        val opposite = mapOf("top" to "bottom", "bottom" to "top", "left" to "right", "right" to "left")
        rooms.forEachIndexed { i, a ->
            val ab = boxes[i] ?: return@forEachIndexed
            val kx = (ab[2] - ab[0]) / a.widthMm
            val ky = (ab[3] - ab[1]) / a.depthMm
            for (d in a.openings) {
                if (!passable(d.type) || d.side !in sideNames || d.side in a.openSides) continue
                val horiz = d.side == "top" || d.side == "bottom"
                val k = if (horiz) kx else ky
                val s0 = (if (horiz) ab[0] else ab[1]) + d.offsetMm * k
                val s1 = s0 + d.widthMm * k
                val wallAt = when (d.side) { "top" -> ab[1]; "bottom" -> ab[3]; "left" -> ab[0]; else -> ab[2] }
                val reach = 450f * (if (horiz) ky else kx)
                val other = opposite.getValue(d.side)
                rooms.forEachIndexed inner@{ j, b ->
                    val bb = boxes[j] ?: return@inner
                    if (j == i || other in b.openSides) return@inner
                    val face = when (other) { "top" -> bb[1]; "bottom" -> bb[3]; "left" -> bb[0]; else -> bb[2] }
                    if (abs(face - wallAt) > reach) return@inner
                    val lo = if (horiz) bb[0] else bb[1]
                    val hi = if (horiz) bb[2] else bb[3]
                    val mid = (s0 + s1) / 2
                    if (mid < lo || mid > hi) return@inner
                    val kb = if (horiz) (bb[2] - bb[0]) / b.widthMm else (bb[3] - bb[1]) / b.depthMm
                    val len = if (horiz) b.widthMm else b.depthMm
                    val wd = min((s1 - s0) / kb, len)
                    val off = ((max(s0, lo) - lo) / kb).coerceIn(0f, max(0f, len - wd))
                    fun near(o: PlanOpening, slack: Float) =
                        o.side == other && o.offsetMm < off + wd + slack && off < o.offsetMm + o.widthMm + slack
                    val all = b.openings + added[j]
                    if (all.none { passable(it.type) && near(it, 300f) }) {
                        dropped[j] += all.filter { near(it, 0f) }
                        added[j] += PlanOpening(type = d.type, side = other, offsetMm = off, widthMm = wd)
                    }
                }
            }
        }
        return rooms.mapIndexed { j, r ->
            if (added[j].isEmpty()) r else r.copy(openings = r.openings.filter { o -> dropped[j].none { it === o } } + added[j])
        }
    }

    private fun iou(a: FloatArray, b: FloatArray): Float {
        val ix = max(0f, min(a[2], b[2]) - max(a[0], b[0]))
        val iy = max(0f, min(a[3], b[3]) - max(a[1], b[1]))
        val inter = ix * iy
        val union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
        return if (union <= 0f) 0f else inter / union
    }

    /** The read of an image as it would be after turning it [degrees] clockwise (multiples of 90). */
    fun rotate(result: Result, degrees: Int): Result {
        val turns = ((degrees / 90) % 4 + 4) % 4
        if (turns == 0) return result.copy(rotation = 0)
        var rooms = result.rooms
        repeat(turns) { rooms = rooms.map(::rotate90) }
        return Result(rooms, 0)
    }

    private fun rotate90(r: Room): Room {
        fun pt(p: List<Float>) = if (p.size < 2) p else listOf(p[1], 1000f - p[0])
        fun box(b: List<Float>): List<Float> {
            if (b.size < 4) return b
            val a = pt(listOf(b[0], b[1]))
            val c = pt(listOf(b[2], b[3]))
            return listOf(min(a[0], c[0]), min(a[1], c[1]), max(a[0], c[0]), max(a[1], c[1]))
        }
        val next = mapOf("top" to "right", "right" to "bottom", "bottom" to "left", "left" to "top")
        val newWidth = r.depthMm
        val newDepth = r.widthMm
        return r.copy(
            widthMm = newWidth, depthMm = newDepth,
            box = box(r.box),
            openSides = r.openSides.map { next[it] ?: it },
            openings = r.openings.map { o ->
                val side = next[o.side] ?: o.side
                val flip = o.side == "right" || o.side == "left"
                val wl = if (side == "top" || side == "bottom") newWidth else newDepth
                o.copy(
                    side = side,
                    offsetMm = if (flip && wl > 0f) max(0f, wl - o.offsetMm - o.widthMm) else o.offsetMm,
                    box = box(o.box), hinge = pt(o.hinge), latch = pt(o.latch),
                )
            },
        )
    }

    /** The two sizes in a printed room size like 10'8" X 10'0", 10'-8"x10', 3.25 x 3.05 m or 3250 x 3050, in mm. */
    fun parsePrinted(printed: String): Pair<Float, Float>? {
        val s = printed.lowercase()
            .replace('’', '\'').replace('‘', '\'').replace('′', '\'').replace('´', '\'').replace('`', '\'')
            .replace('”', '"').replace('“', '"').replace('″', '"').replace("''", "\"")
            // Text-recognition slips in tiny print: O for 0, l / I / | for 1, inches mark read as a second foot mark.
            .replace(Regex("""(?<=[\d'])o|o(?=[\d'"])"""), "0")
            .replace(Regex("""(?<=[\d'])[il|]|[il|](?=[\d'"])"""), "1")
            .replace(Regex("""(\d+)'(\d{1,2})'(?!\d)"""), "$1'$2\"")
            // 13'0" read without the foot mark as 130" (3-4 digits then an inch mark): last 1-2 digits are inches.
            .replace(Regex("""(?<![\d'.])(\d{1,2})(\d)"""")) { m -> "${m.groupValues[1]}'${m.groupValues[2]}\"" }
        // If a line has both feet and metres like `10'8" x 10'0" (3.25 x 3.05)`, try the part before '(' first.
        if ('(' in s) parsePrinted(s.substringBefore('('))?.let { return it }
        val rawParts = s.split(Regex("""\s*(?:x|×|\*|by)\s*""")).filter { p -> p.any { it.isDigit() } }
        val parts = if (rawParts.size >= 2) rawParts.take(2) else return null
        val feetInch = Regex("""(\d+(?:\.\d+)?)\s*'\s*-?\s*(\d+(?:\.\d+)?)?""")
        val number = Regex("""\d+(?:\.\d+)?""")
        if (parts.any { feetInch.containsMatchIn(it) }) {
            val mm = parts.map { p ->
                val m = feetInch.find(p)
                if (m != null) {
                    m.groupValues[1].toFloat() * 304.8f + (m.groupValues[2].toFloatOrNull() ?: 0f) * 25.4f
                } else {
                    val v = number.find(p)?.value?.toFloatOrNull() ?: return null
                    if (v < 40f) v * 304.8f else return null
                }
            }
            return mm[0] to mm[1]
        }
        val n = parts.map { p -> number.find(p)?.value?.toFloatOrNull() ?: return null }
        val mm = when {
            "mm" in s || n.all { it >= 300f } -> n
            "cm" in s -> n.map { it * 10f }
            "ft" in s || "feet" in s -> n.map { it * 304.8f }
            Regex("""\d\s*m\b""").containsMatchIn(s) || (n.all { it < 15f } && s.contains('.')) -> n.map { it * 1000f }
            n.all { it < 40f } -> n.map { it * 304.8f }
            else -> return null
        }
        return mm[0] to mm[1]
    }

    private fun norm(b: List<Float>, mw: Float, mh: Float) =
        floatArrayOf(min(b[1], b[3]) / 1000f * mw, min(b[0], b[2]) / 1000f * mh, max(b[1], b[3]) / 1000f * mw, max(b[0], b[2]) / 1000f * mh)

    /**
     * Checks the AI's reading against the plan image: room boxes snap to the inner wall faces, each printed size is
     * put on the side whose drawn length matches it, unprinted rooms are sized from the plan's scale, and doors /
     * windows go on the wall that actually has the gap. Works without [mask] too (no snapping or gap checks).
     */
    fun refine(result: Result, mask: PlanVision.Mask?, imageW: Float, imageH: Float): Result {
        val mw = mask?.w?.toFloat() ?: imageW
        val mh = mask?.h?.toFloat() ?: imageH
        if (mw <= 0f || mh <= 0f) return result
        val boxes = result.rooms.map { r ->
            if (r.box.size < 4) null else norm(r.box, mw, mh).let { b -> if (mask != null) PlanVision.snapRoom(mask, b) else b }
        }
        val sized = result.rooms.mapIndexed { i, r ->
            val b = boxes[i] ?: return@mapIndexed r
            val bw = b[2] - b[0]
            val bh = b[3] - b[1]
            if (bw <= 0f || bh <= 0f) return@mapIndexed r
            val (a, c) = parsePrinted(r.printed) ?: (r.widthMm to r.depthMm).takeIf { it.first > 0f && it.second > 0f } ?: return@mapIndexed r
            val (w, d) = assignSizes(a, c, bw, bh)
            r.copy(widthMm = w, depthMm = d)
        }
        val scales = sized.mapIndexedNotNull { i, r ->
            val b = boxes[i] ?: return@mapIndexedNotNull null
            if (r.estimated || r.widthMm <= 0f || r.depthMm <= 0f) null
            else sqrt(r.widthMm * r.depthMm / ((b[2] - b[0]) * (b[3] - b[1])))
        }.sorted()
        val scale = scales.getOrNull(scales.size / 2)

        val rooms = sized.mapIndexed { i, r0 ->
            val b = boxes[i] ?: return@mapIndexed r0
            var r = r0
            if ((r.estimated || r.widthMm <= 0f || r.depthMm <= 0f) && scale != null) {
                r = r.copy(widthMm = (b[2] - b[0]) * scale, depthMm = (b[3] - b[1]) * scale, estimated = true)
            }
            val kx = if (r.widthMm > 0f) r.widthMm / (b[2] - b[0]) else scale ?: 0f
            val ky = if (r.depthMm > 0f) r.depthMm / (b[3] - b[1]) else scale ?: 0f
            val openings = r.openings.map { o ->
                if (kx <= 0f || ky <= 0f) return@map o
                val byHinge = if (o.hinge.size >= 2 && o.latch.size >= 2) {
                    PlanVision.placeDoor(b, o.hinge[1] / 1000f * mw, o.hinge[0] / 1000f * mh, o.latch[1] / 1000f * mw, o.latch[0] / 1000f * mh)
                } else null
                val p = byHinge ?: (if (o.box.size >= 4) PlanVision.place(mask, b, norm(o.box, mw, mh)) else null) ?: return@map o
                val k = if (p.side == "top" || p.side == "bottom") kx else ky
                val isDoor = o.type.contains("door", true) || byHinge != null || (mask != null && PlanVision.hasSwing(mask, b, p))
                val type = if (isDoor && !o.type.contains("door", true)) "door" else o.type
                o.copy(type = type, side = p.side, offsetMm = p.start * k, widthMm = p.length * k)
            }
            val sides = listOf("top", "right", "bottom", "left")
            val open = if (mask == null) r.openSides else {
                val cover = sides.associateWith { PlanVision.sideCover(mask, b, it) }
                val walled = cover.count { it.value >= 0.5f }
                sides.filter { s ->
                    val c = cover.getValue(s)
                    (s in r.openSides && c < 0.4f) || (c < 0.05f && walled == 3)
                }
            }
            r.copy(
                openSides = open,
                openings = openings.filter { it.side !in open },
                box = listOf(b[1] / mh * 1000f, b[0] / mw * 1000f, b[3] / mh * 1000f, b[2] / mw * 1000f),
            )
        }
        return Result(rooms, result.rotation)
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    /**
     * Reads the AI's answer leniently: {"rooms":[...]} or a bare list, numbers written as "900 mm", boxes as
     * objects, extra text around the JSON, and answers cut off part-way (the complete rooms are kept).
     */
    fun parse(answer: String): Result {
        val start = answer.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) throw IllegalArgumentException("The AI answer had no room list. Please try again.")
        val text = answer.substring(start).trim()
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull()
            ?: closeTruncated(text)
            ?: throw IllegalArgumentException("Could not understand the AI answer. Please try again.")
        val list = when (root) {
            is JsonArray -> root
            is JsonObject -> root["rooms"] as? JsonArray ?: root.values.firstOrNull { it is JsonArray } as? JsonArray
            else -> null
        } ?: return Result()
        val rotation = ((root as? JsonObject)?.num("rotation")?.roundToInt() ?: 0).let { ((it / 90) % 4 + 4) % 4 * 90 }
        return Result(list.mapNotNull { (it as? JsonObject)?.let(::room) }, rotation)
    }

    private fun closeTruncated(t: String): JsonElement? {
        var i = t.length
        repeat(400) {
            i = t.lastIndexOf('}', i - 1)
            if (i < 0) return null
            val prefix = t.substring(0, i + 1)
            val closers = ArrayDeque<Char>()
            var inString = false
            var escaped = false
            for (c in prefix) {
                if (inString) {
                    if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') inString = false
                    continue
                }
                when (c) {
                    '"' -> inString = true
                    '{' -> closers.addLast('}')
                    '[' -> closers.addLast(']')
                    '}', ']' -> closers.removeLastOrNull()
                }
            }
            if (!inString) runCatching { return json.parseToJsonElement(prefix + closers.reversed().joinToString("")) }
        }
        return null
    }

    private fun JsonObject.str(vararg keys: String): String =
        keys.firstNotNullOfOrNull { (this[it] as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.content }.orEmpty()

    private fun JsonObject.num(vararg keys: String): Float =
        Regex("""-?\d+(?:\.\d+)?""").find(str(*keys))?.value?.toFloatOrNull() ?: 0f

    private fun JsonObject.box(vararg keys: String): List<Float> {
        val e = keys.firstNotNullOfOrNull { this[it] } ?: return emptyList()
        val nums = when (e) {
            is JsonArray -> e.flatMap { v -> if (v is JsonArray) v.toList() else listOf(v) }
                .map { (it as? JsonPrimitive)?.content?.toFloatOrNull() ?: return emptyList() }
            is JsonObject -> listOf("ymin", "xmin", "ymax", "xmax").map { k -> e.num(k) }
            else -> emptyList()
        }
        return if (nums.size >= 4) nums.take(4) else emptyList()
    }

    private fun JsonObject.point(vararg keys: String): List<Float> {
        val e = keys.firstNotNullOfOrNull { this[it] } ?: return emptyList()
        val nums = when (e) {
            is JsonArray -> e.map { (it as? JsonPrimitive)?.content?.toFloatOrNull() ?: return emptyList() }
            is JsonObject -> listOf(e.num("y"), e.num("x"))
            else -> emptyList()
        }
        return if (nums.size >= 2) nums.take(2) else emptyList()
    }

    private fun room(o: JsonObject) = Room(
        name = o.str("name", "room"),
        widthMm = o.num("widthMm", "width_mm", "width"),
        depthMm = o.num("depthMm", "depth_mm", "depth", "lengthMm", "length"),
        printed = o.str("printed", "size"),
        estimated = o.str("estimated").equals("true", true),
        box = o.box("box_2d", "box", "box2d"),
        openSides = when (val e = o["open_sides"] ?: o["openSides"]) {
            is JsonArray -> e.mapNotNull { (it as? JsonPrimitive)?.content?.lowercase()?.trim() }
            is JsonPrimitive -> e.content.lowercase().split(',', ' ').map { it.trim() }
            else -> emptyList()
        }.filter { it in setOf("top", "right", "bottom", "left") }.distinct(),
        openings = (o["openings"] as? JsonArray).orEmpty().mapNotNull { e ->
            (e as? JsonObject)?.let { p ->
                PlanOpening(
                    type = p.str("type"), side = p.str("side", "wall").lowercase(),
                    offsetMm = p.num("offsetMm", "offset_mm", "offset"), widthMm = p.num("widthMm", "width_mm", "width"),
                    box = p.box("box_2d", "box", "box2d"),
                    hinge = p.point("hinge_2d", "hinge"),
                    latch = p.point("latch_2d", "latch"),
                )
            }
        },
    )

    fun measurement(mm: Float, unit: LengthUnit): Measurement = when (unit) {
        LengthUnit.FT_IN -> {
            val totalIn = (mm / 25.4f).roundToInt()
            Measurement((totalIn / 12).toString(), unit, (totalIn % 12).takeIf { it > 0 }?.toString() ?: "")
        }
        else -> Measurement(Measurement.formatNumber(Math.round(mm / unit.mmPerUnit * 100) / 100.0), unit)
    }

    /** The plan image with every room outlined, named and sized (page coordinates = image pixels). */
    fun planDrawing(rooms: List<Room>, w: Float, h: Float, unit: LengthUnit): Drawing = Drawing(
        width = w, height = h, photoFade = 0.25f,
        elements = rooms.filter { it.box.size >= 4 }.map { r ->
            val y1 = r.box[0] / 1000f * h; val x1 = r.box[1] / 1000f * w
            val y2 = r.box[2] / 1000f * h; val x2 = r.box[3] / 1000f * w
            ShapeEl(
                points = Geometry.rect(Pt(min(x1, x2), min(y1, y2)), Pt(max(x1, x2), max(y1, y2))),
                closed = true,
                label = r.name,
                edgeSizes = buildMap {
                    if (r.widthMm > 0) put(0, measurement(r.widthMm, unit))
                    if (r.depthMm > 0) put(1, measurement(r.depthMm, unit))
                },
            )
        },
    )

    private fun key(s: String) = s.lowercase().replace(Regex("""\(.*?\)"""), "").replace(Regex("""[^a-z0-9 ]"""), " ")
        .split(' ').filter { it.isNotBlank() }.joinToString(" ")

    private fun sameRoom(a: String, b: String): Boolean {
        val ka = key(a); val kb = key(b)
        return ka.isNotEmpty() && kb.isNotEmpty() && (ka == kb || ka.contains(kb) || kb.contains(ka))
    }

    private fun wallFor(side: String): Wall? = when (side.lowercase().trim()) {
        "top" -> Wall.BACK
        "bottom" -> Wall.FRONT
        "left" -> Wall.LEFT
        "right" -> Wall.RIGHT
        else -> null
    }

    fun openWalls(r: Room): Set<Wall> = r.openSides.mapNotNull(::wallFor).toSet()

    /** The plan's doors, windows and open arches as 3D openings on the room's walls, with standard heights and sills. */
    fun openings(r: Room): List<Opening> = r.openings.mapNotNull { o ->
        val kind = when {
            isArchType(o.type) -> OpeningKind.ARCH
            o.type.contains("door", true) -> OpeningKind.DOOR
            o.type.contains("window", true) || o.type.contains("vent", true) -> OpeningKind.WINDOW
            else -> return@mapNotNull null
        }
        val wall = wallFor(o.side) ?: return@mapNotNull null
        val wl = if (wall.alongX) r.widthMm else r.depthMm
        if (wl <= 0f) return@mapNotNull null
        val w = (if (o.widthMm > 0f) o.widthMm else kind.width).coerceIn(450f, wl)
        val h = (if (o.heightMm > 0f) o.heightMm else kind.height).coerceIn(300f, 3600f)
        val sill = (if (o.sillMm >= 0f) o.sillMm else kind.sill).coerceIn(0f, 2400f)
        Opening(kind = kind, wall = wall, offset = o.offsetMm.coerceIn(0f, wl - w), width = w, height = h, sill = sill)
    }

    /**
     * Creates (or updates, matched by name) one project room per plan room with its exact size in the 3D designer,
     * adds a measured sketch for each wall that doesn't have one yet (with its doors and windows drawn in), and
     * saves the plan itself in a "Floor plan" room. Returns how many rooms were created / updated.
     */
    suspend fun apply(
        repo: Repository, projectId: Long, rooms: List<Room>, photoPath: String, w: Float, h: Float, unit: LengthUnit,
    ): Pair<Int, Int> {
        val existing = repo.listAreas(projectId)
        var created = 0
        var updated = 0
        for (r in rooms) {
            if (r.name.isBlank() || r.widthMm <= 0f || r.depthMm <= 0f) continue
            val match = existing.firstOrNull { !it.name.equals("Floor plan", true) && sameRoom(it.name, r.name) }
            val id = match?.id ?: repo.addArea(projectId, r.name.trim()).also { created++ }
            if (match != null) updated++
            val area = repo.getArea(id) ?: continue
            val current = RoomDesign.fromJson(area.design)
            val roomH = r.heightMm.takeIf { it > 0f }
            val sized = if (current == null) RoomDesign(width = r.widthMm, depth = r.depthMm, height = roomH ?: 2800f)
            else DesignPlanner.apply(current, listOf(DesignCommand(action = "room", roomWidthMm = r.widthMm, roomDepthMm = r.depthMm, roomHeightMm = roomH)), false).design
            val open = openWalls(r)
            val planOpenings = openings(r).filter { it.wall !in open }
            val design = DesignPlanner.clampToRoom(sized.copy(openings = planOpenings, openWalls = open))
            repo.updateArea(area.copy(design = design.toJson()))

            val before = SketchSync.wallGroups(repo.listRequirements(id)).values.flatten()
            val staleOpenings = before.flatMap { ws ->
                ws.inner.filter { parseKind(it.label) == null && parseOpening(it.label) != null }.map { it.id }
            }.toSet() + current?.openings.orEmpty().map { it.id }
            SketchSync.pushToSketches(repo, id, design, staleOpenings - design.openings.map { it.id }.toSet(), unit)

            val sketched = before.map { it.wall }.toSet()
            for (wall in Wall.entries) {
                if (wall in sketched || wall in open) continue
                repo.insertRequirement(
                    RequirementEntity(
                        areaId = id, title = SketchSync.titleFor(wall),
                        drawingJson = SketchSync.newWallDrawing(wall, design, unit).toJson(),
                    ),
                )
            }
        }
        val planArea = existing.firstOrNull { it.name.equals("Floor plan", true) }?.id ?: repo.addArea(projectId, "Floor plan")
        val samePlan = repo.listRequirements(planArea).firstOrNull { it.photoPath == photoPath }
        if (samePlan != null) {
            val fresh = planDrawing(rooms, w, h, unit)
            val kept = Drawing.fromJson(samePlan.drawingJson).elements.filter { old ->
                val label = (old as? ShapeEl)?.label.orEmpty()
                rooms.none { sameRoom(it.name, label) }
            }
            repo.updateRequirement(samePlan.copy(drawingJson = fresh.copy(elements = kept + fresh.elements).toJson(), updatedAt = System.currentTimeMillis()))
        } else {
            val reqId = repo.createRequirement(planArea, photoPath, planDrawing(rooms, w, h, unit))
            repo.getRequirement(reqId)?.let { repo.updateRequirement(it.copy(title = "Floor plan")) }
        }
        return created to updated
    }

    /** The most recent floor plan image saved in the project's "Floor plan" room, so it can be read again without re-uploading. */
    suspend fun savedPlanPhoto(repo: Repository, projectId: Long): String? {
        val planArea = repo.listAreas(projectId).firstOrNull { it.name.equals("Floor plan", true) } ?: return null
        return repo.listRequirements(planArea.id)
            .filter { !it.photoPath.isNullOrBlank() && java.io.File(it.photoPath).exists() }
            .maxByOrNull { it.updatedAt }?.photoPath
    }
}
