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
object FloorPlan {

    /** A door or window on one side of a room as drawn on the plan (top = back wall, then right, bottom, left). */
    @Serializable
    data class PlanOpening(
        val type: String = "",
        val side: String = "",
        val offsetMm: Float = 0f,
        val widthMm: Float = 0f,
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
        val printed: String = "",
        val estimated: Boolean = false,
        @SerialName("box_2d") val box: List<Float> = emptyList(),
        val openings: List<PlanOpening> = emptyList(),
        /** Sides ("top", "right", "bottom", "left") with no wall, open to the next space. */
        val openSides: List<String> = emptyList(),
    )

    @Serializable
    data class Result(val rooms: List<Room> = emptyList())

    val PROMPT = """
This image is an apartment or house floor plan: a builder / gated-community brochure (furnished, coloured, room
labels like BEDROOM 10'8" X 10'0"), a CAD drawing (black walls with dimension chains), a screenshot or a hand sketch.
How to read it:
- Walls are the thick dark (or hatched) lines. Thin lines are furniture, tiles, fixtures or dimension lines.
- A door is a gap in a wall, usually with a straight leaf line from the hinge and a quarter-circle swing arc
  drawn inside the room it opens into; labels D, D1, MD (main door), FD. Sliding doors are offset thin lines.
- A window is a run of 2-3 thin parallel lines across the wall thickness; labels W, W1. V = ventilator (small high
  window, mostly in toilets and kitchens).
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
- openings: every door, window and ventilator in the room's walls. A door has a swing arc (or a sliding leaf) and
  reaches the floor; a window has no arc and is drawn as thin parallel lines inside the wall. Never call a door with
  a swing arc a window. For each one:
  - type: "door", "sliding door", "window" or "ventilator"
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
  - widthMm: clear width of the opening in millimetres (typical door 750-1000, window 900-2400, ventilator 450-900)

Convert sizes carefully: 12'6" = 12.5 ft = 3810 mm (1 ft = 304.8 mm, 1 in = 25.4 mm); metres x 1000.
Skip the outer boundary, staircase, lift and ducts unless they are labelled as rooms.

Reply only with JSON: {"rooms":[...]}
""".trimIndent()

    /** The two sizes in a printed room size like 10'8" X 10'0", 10'-8"x10', 3.25 x 3.05 m or 3250 x 3050, in mm. */
    fun parsePrinted(printed: String): Pair<Float, Float>? {
        val s = printed.lowercase()
            .replace('’', '\'').replace('‘', '\'').replace('′', '\'').replace('´', '\'')
            .replace('”', '"').replace('“', '"').replace('″', '"').replace("''", "\"")
        val parts = s.split(Regex("""\s*(?:x|×|\*|by)\s*""")).filter { p -> p.any { it.isDigit() } }
        if (parts.size != 2) return null
        val feetInch = Regex("""(\d+(?:\.\d+)?)\s*'\s*-?\s*(\d+(?:\.\d+)?)?""")
        val number = Regex("""\d+(?:\.\d+)?""")
        if (parts.all { feetInch.containsMatchIn(it) }) {
            val mm = parts.map { p ->
                val m = feetInch.find(p)!!
                m.groupValues[1].toFloat() * 304.8f + (m.groupValues[2].toFloatOrNull() ?: 0f) * 25.4f
            }
            return mm[0] to mm[1]
        }
        val n = parts.map { p -> number.find(p)?.value?.toFloatOrNull() ?: return null }
        val mm = when {
            "mm" in s || n.all { it >= 300f } -> n
            "cm" in s -> n.map { it * 10f }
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
            val drawn = ln(bw / bh)
            val asPrinted = abs(ln(a / c) - drawn)
            val swapped = abs(ln(c / a) - drawn)
            val (w, d) = if (asPrinted <= swapped + 0.06f) a to c else c to a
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
        return Result(rooms)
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
        return Result(list.mapNotNull { (it as? JsonObject)?.let(::room) })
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

    /** The plan's doors and windows as 3D openings on the room's walls, with standard heights and sills. */
    fun openings(r: Room): List<Opening> = r.openings.mapNotNull { o ->
        val kind = when {
            o.type.contains("door", true) -> OpeningKind.DOOR
            o.type.contains("window", true) || o.type.contains("vent", true) -> OpeningKind.WINDOW
            else -> return@mapNotNull null
        }
        val wall = wallFor(o.side) ?: return@mapNotNull null
        val wl = if (wall.alongX) r.widthMm else r.depthMm
        if (wl <= 0f) return@mapNotNull null
        val w = (if (o.widthMm > 0f) o.widthMm else kind.width).coerceIn(450f, wl)
        Opening(kind = kind, wall = wall, offset = o.offsetMm.coerceIn(0f, wl - w), width = w, height = kind.height, sill = kind.sill)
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
            val sized = if (current == null) RoomDesign(width = r.widthMm, depth = r.depthMm)
            else DesignPlanner.apply(current, listOf(DesignCommand(action = "room", roomWidthMm = r.widthMm, roomDepthMm = r.depthMm)), false).design
            val open = openWalls(r)
            val planOpenings = openings(r).filter { it.wall !in open }
            val design = DesignPlanner.clampToRoom(sized.copy(openings = planOpenings, openWalls = open))
            repo.updateArea(area.copy(design = design.toJson()))

            val before = SketchSync.wallSketches(repo, id)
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
        val reqId = repo.createRequirement(planArea, photoPath, planDrawing(rooms, w, h, unit))
        repo.getRequirement(reqId)?.let { repo.updateRequirement(it.copy(title = "Floor plan")) }
        return created to updated
    }
}
