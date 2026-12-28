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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Reads rooms and their printed sizes from a flat's floor plan image (via Gemini) and turns them into project rooms. */
object FloorPlan {

    /** A door or window on one side of a room as drawn on the plan (top = back wall, then right, bottom, left). */
    @Serializable
    data class PlanOpening(
        val type: String = "",
        val side: String = "",
        val offsetMm: Float = 0f,
        val widthMm: Float = 0f,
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
    )

    @Serializable
    data class Result(val rooms: List<Room> = emptyList())

    val PROMPT = """
This image is an apartment or house floor plan (builder brochure, CAD print, screenshot or hand drawing).
List every room or space.

For each room return:
- name: as written on the plan, e.g. "Master Bedroom", "Kitchen", "Toilet 1", "Balcony"
- printed: the size text exactly as printed, e.g. 12'0" x 14'6" or 3.65 x 4.42
- widthMm: the room's horizontal size as drawn on the image, in millimetres
- depthMm: the room's vertical size as drawn on the image, in millimetres
- estimated: true only if no size is printed and you estimated it from the plan's scale and other rooms
- box_2d: [ymin, xmin, ymax, xmax] of the room on the image, normalized to 0-1000
- openings: every door and window in the room's walls, as drawn on the plan (door = gap with a swing arc or
  leaf, window = thin double/triple line in the wall). For each one:
  - type: "door" or "window"
  - side: which side of the room it is on as seen on the image: "top", "right", "bottom" or "left"
  - offsetMm: distance from the room's left corner (for top / bottom sides) or top corner (for left / right
    sides) to the start of the opening, in millimetres, using the room's printed size as the scale
  - widthMm: clear width of the opening in millimetres (typical door 750-1000, window 900-2400)

Convert sizes carefully: 12'6" = 12.5 ft = 3810 mm (1 ft = 304.8 mm, 1 in = 25.4 mm); metres x 1000.
Match each printed size to the room's drawn proportions so the longer printed side goes on the longer drawn side.
Skip the outer boundary, staircase, lift and ducts unless they are labelled as rooms.

Reply only with JSON: {"rooms":[...]}
""".trimIndent()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    fun parse(answer: String): Result = json.decodeFromString(Result.serializer(), answer)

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

    /** The plan's doors and windows as 3D openings on the room's walls, with standard heights and sills. */
    fun openings(r: Room): List<Opening> = r.openings.mapNotNull { o ->
        val kind = when {
            o.type.contains("door", true) -> OpeningKind.DOOR
            o.type.contains("window", true) || o.type.contains("vent", true) -> OpeningKind.WINDOW
            else -> return@mapNotNull null
        }
        val wall = when (o.side.lowercase().trim()) {
            "top" -> Wall.BACK
            "bottom" -> Wall.FRONT
            "left" -> Wall.LEFT
            "right" -> Wall.RIGHT
            else -> return@mapNotNull null
        }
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
            val planOpenings = openings(r)
            val design = DesignPlanner.clampToRoom(if (planOpenings.isEmpty()) sized else sized.copy(openings = planOpenings))
            repo.updateArea(area.copy(design = design.toJson()))

            val sketched = SketchSync.wallSketches(repo, id).map { it.wall }.toSet()
            for (wall in Wall.entries) {
                if (wall in sketched) continue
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
