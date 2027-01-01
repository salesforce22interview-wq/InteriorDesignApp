package com.vk.interiornotes.design

import com.vk.interiornotes.design.FurnitureKind as k
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.math.roundToInt

@Serializable
enum class FurnitureKind(
    val label: String,
    val length: Float,
    val depth: Float,
    val height: Float,
    val defaultFinish: Finish,
    val rateLabel: String,
) {
    WARDROBE("Wardrobe", 1800f, 600f, 2100f, Finish.OAK, "Wardrobe"),
    LOFT("Loft", 1800f, 600f, 600f, Finish.OAK, "Loft"),
    BED("Bed", 1525f, 2030f, 450f, Finish.WALNUT, "Bed"),
    SIDE_TABLE("Side table", 450f, 400f, 550f, Finish.WALNUT, "Side Table"),
    DRESSER("Dresser", 900f, 450f, 750f, Finish.OAK, "Dressing"),
    STUDY_TABLE("Study table", 1200f, 600f, 750f, Finish.OAK, "Study Table"),
    TV_UNIT("TV unit", 1500f, 400f, 500f, Finish.WALNUT, "TV Unit"),
    MIRROR("Mirror", 750f, 35f, 1100f, Finish.OAK, "Mirror"),
    WINDOW_SEATING("Window seating", 1500f, 500f, 450f, Finish.BEIGE, "Window Seating"),
    CROCKERY("Crockery unit", 1200f, 450f, 2100f, Finish.WALNUT, "Crockery"),
    SOFA("Sofa", 2000f, 850f, 800f, Finish.GREY, "Sofa"),
    SHOE_RACK("Shoe rack", 900f, 350f, 900f, Finish.OAK, "Shoe Rack"),
    POOJA_UNIT("Pooja unit", 900f, 450f, 2100f, Finish.TEAK, "Pooja Unit"),
    BOOKSHELF("Bookshelf", 900f, 350f, 1800f, Finish.OAK, "Bookshelf"),
    KITCHEN_COUNTER("Kitchen counter", 2100f, 600f, 850f, Finish.WHITE, "Kitchen Counter"),
    KITCHEN_TALL("Kitchen tall unit", 600f, 600f, 2100f, Finish.WHITE, "Kitchen Tall Unit"),
    ROLLER_SHUTTER("Roller shutter unit", 900f, 400f, 750f, Finish.GREY, "Roller Shutter"),
    PROFILE_GLASS("Storage with profile glass", 1200f, 400f, 1800f, Finish.BLACK, "Profile Glass Storage"),
    WALL_PANEL("Wall panel", 1500f, 40f, 2400f, Finish.TEAK, "Wall Panelling"),
    WALLPAPER("Wallpaper", 1800f, 10f, 1500f, Finish.BEIGE, "Wallpaper"),
    POOJA_THALI("Pooja thali / diya shelf", 450f, 250f, 120f, Finish.TEAK, "Pooja Unit"),
    POOJA_BELL("Mandir bell / arch", 300f, 150f, 350f, Finish.TEAK, "Pooja Unit"),
    /** Any other box drawn on a wall sketch (fridge, table, AC, niche...); shown with its sketch label. */
    CUSTOM("Custom unit", 900f, 450f, 900f, Finish.OAK, "Custom Unit"),
}

@Serializable
enum class Finish(val label: String, val colorHex: String) {
    OAK("Oak", "#C8A27A"),
    WALNUT("Walnut", "#7A5235"),
    TEAK("Teak", "#9B6B3D"),
    WHITE("White", "#F1F0EC"),
    GREY("Grey", "#9AA0A6"),
    BEIGE("Beige", "#E3D5B8"),
    BLACK("Black", "#3A3A3A"),
    BLUE("Blue", "#5C7A99"),
    GREEN("Sage", "#8FA58A"),
    PINK("Blush", "#D8A7A0"),
}

/**
 * Walls seen in plan view with the back wall at the top. Offsets along a wall are measured from x = 0
 * (back / front walls) or y = 0 (left / right walls).
 */
@Serializable
enum class Wall(val label: String) {
    BACK("Back wall"), RIGHT("Right wall"), FRONT("Front wall"), LEFT("Left wall");

    val alongX: Boolean get() = this == BACK || this == FRONT

    /** True when "left" (as seen facing this wall from inside the room) is the low-offset end. */
    val leftIsLow: Boolean get() = this == BACK || this == RIGHT
}

/** A piece of furniture standing against [wall]: [length] runs along the wall, [depth] comes into the room. */
@Serializable
data class DesignItem(
    val id: String = UUID.randomUUID().toString(),
    val kind: FurnitureKind,
    val wall: Wall,
    val offset: Float,
    val length: Float,
    val depth: Float,
    val height: Float,
    val elevation: Float = 0f,
    val finish: Finish = kind.defaultFinish,
    /** Optional shape/style variant, e.g. "round", "arch", "oval", "rect" for mirrors. */
    val style: String? = null,
    /** True when this item is drawn on its wall's sketch ([id] is the sketch shape's id), so the two stay in sync. */
    val fromSketch: Boolean = false,
    /** "#RRGGBB" typed by the user; overrides [finish] for the colour. */
    val customColor: String? = null,
    /** The label written on the sketch box when it isn't a known furniture word. */
    val name: String? = null,
    /**
     * Shape drawn on the wall sketch when it isn't a plain box (triangle, star, arch, any closed loop): x, y pairs in
     * 0..1 across the unit's front face, x left to right as seen from inside the room, y top to bottom.
     */
    val outline: List<Float>? = null,
    /** Optional photo file path (e.g. custom wallpaper / mural image) drawn on the unit's front face in 3D. */
    val imagePath: String? = null,
) {
    /** Share of the front face the [outline] covers; 1 for a plain box. */
    val faceFill: Double
        get() {
            val o = outline?.takeIf { it.size >= 6 } ?: return 1.0
            val n = o.size / 2
            var twice = 0.0
            for (k in 0 until n) {
                val k2 = (k + 1) % n
                twice += o[2 * k] * o[2 * k2 + 1] - o[2 * k2] * o[2 * k + 1]
            }
            return (kotlin.math.abs(twice) / 2).coerceIn(0.05, 1.0)
        }

    val colorHex: String get() = customColor ?: finish.colorHex
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: kind.label

    /** Units described by their footprint (length × depth) rather than their front face (length × height). */
    private val byFootprint: Boolean
        get() = kind in setOf(
            FurnitureKind.BED, FurnitureKind.SOFA, FurnitureKind.WINDOW_SEATING, FurnitureKind.SIDE_TABLE,
            FurnitureKind.STUDY_TABLE, FurnitureKind.KITCHEN_COUNTER,
        )

    /** Size the way carpenters say it, in feet to the nearest half foot: "6 × 6.5 ft". */
    val sizeFt: String get() = "${feet(length)} × ${feet(if (byFootprint) depth else height)} ft"

    /** "Bed 6 × 6.5 ft", used on 3D views, quotations and shared summaries. */
    val labelWithSize: String get() = "$displayName $sizeFt"

    private fun feet(mm: Float): String {
        val half = Math.round(mm / 304.8f * 2f) / 2f
        return if (half % 1f == 0f) half.toInt().toString() else half.toString()
    }

    /**
     * Area in sq.ft used for pricing: the same dimensions as [sizeFt] (footprint for floor units, front face for wall
     * units). A wall unit drawn as a non-box shape is priced on the area of that shape, not its bounding box.
     */
    val sqft: Double
        get() = if (byFootprint) (length / 304.8) * (depth / 304.8)
        else (length / 304.8) * (height / 304.8) * faceFill
}

data class Box3(val x: Float, val y: Float, val z: Float, val w: Float, val d: Float, val h: Float) {
    val x2 get() = x + w
    val y2 get() = y + d
    val z2 get() = z + h

    fun overlaps(o: Box3, eps: Float = 1f): Boolean =
        x < o.x2 - eps && o.x < x2 - eps && y < o.y2 - eps && o.y < y2 - eps && z < o.z2 - eps && o.z < z2 - eps
}

@Serializable
enum class OpeningKind(val label: String, val width: Float, val height: Float, val sill: Float) {
    DOOR("Door", 900f, 2100f, 0f),
    WINDOW("Window", 1200f, 1200f, 900f),
    /** An open arch or passage: a gap in the wall with no door or window in it. */
    ARCH("Open arch", 1200f, 2100f, 0f),
}

/** A door or window in [wall]: [offset] along the wall (same convention as [DesignItem.offset]), [sill] above the floor. */
@Serializable
data class Opening(
    val id: String = UUID.randomUUID().toString(),
    val kind: OpeningKind,
    val wall: Wall,
    val offset: Float,
    val width: Float,
    val height: Float,
    val sill: Float,
)

@Serializable
data class RoomDesign(
    val width: Float = 3600f,
    val depth: Float = 3000f,
    val height: Float = 2900f,
    val items: List<DesignItem> = emptyList(),
    val openings: List<Opening> = emptyList(),
    /** Sides with no wall, open to the next space (e.g. a living room open to the dining area). */
    val openWalls: Set<Wall> = emptySet(),
    /** Optional "#RRGGBB" override for wall paint colour. */
    val wallColor: String? = null,
    /** Optional "#RRGGBB" override for floor colour. */
    val floorColor: String? = null,
) {
    fun wallLength(w: Wall): Float = if (w.alongX) width else depth

    fun box(i: DesignItem): Box3 = when (i.wall) {
        Wall.BACK -> Box3(i.offset, 0f, i.elevation, i.length, i.depth, i.height)
        Wall.FRONT -> Box3(i.offset, depth - i.depth, i.elevation, i.length, i.depth, i.height)
        Wall.LEFT -> Box3(0f, i.offset, i.elevation, i.depth, i.length, i.height)
        Wall.RIGHT -> Box3(width - i.depth, i.offset, i.elevation, i.depth, i.length, i.height)
    }

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun fromJson(s: String?): RoomDesign? =
            if (s.isNullOrBlank()) null else runCatching { json.decodeFromString(serializer(), s) }.getOrNull()
    }
}

/**
 * One design change, produced either by the offline phrase parser or by the AI assistant (same JSON shape).
 * action: add | update | move | remove | clear | room
 */
@Serializable
data class DesignCommand(
    val action: String,
    val item: String? = null,
    val wall: String? = null,
    val position: String? = null,
    val fullWall: Boolean? = null,
    val toCeiling: Boolean? = null,
    val lengthMm: Float? = null,
    val heightMm: Float? = null,
    val depthMm: Float? = null,
    val elevationMm: Float? = null,
    val offsetMm: Float? = null,
    val bedSize: String? = null,
    val finish: String? = null,
    val style: String? = null,
    val roomWidthMm: Float? = null,
    val roomDepthMm: Float? = null,
    val roomHeightMm: Float? = null,
    val name: String? = null,
)

fun formatLen(mm: Float, feet: Boolean): String {
    if (!feet) return "${mm.roundToInt()} mm"
    val totalIn = (mm / 25.4f).roundToInt()
    val ft = totalIn / 12
    val inch = totalIn % 12
    return if (inch == 0) "$ft'" else "$ft'$inch\""
}

fun parseKind(s: String?): FurnitureKind? {
    val k = s?.lowercase()?.replace('_', ' ')?.trim() ?: return null
    return when {
        k.contains("loft") -> FurnitureKind.LOFT
        k.contains("profile glass") || k.contains("profile shutter") || k.contains("glass storage") || k.contains("fluted glass") ||
            k.contains("reeded glass") -> FurnitureKind.PROFILE_GLASS
        k.contains("roller") || k.contains("rolling shutter") || k.contains("tambour") -> FurnitureKind.ROLLER_SHUTTER
        k.contains("tall unit") || k.contains("pantry") || k.contains("tandem") -> FurnitureKind.KITCHEN_TALL
        k.contains("wardrobe") || k.contains("almirah") || k.contains("almari") || k.contains("almira") ||
            k.contains("cupboard") || k.contains("closet") || k.contains("storage unit") -> FurnitureKind.WARDROBE
        k.contains("side table") || k.contains("bedside") || k.contains("night") -> FurnitureKind.SIDE_TABLE
        k.contains("study") || k.contains("desk") || k.contains("work table") || k.contains("computer table") -> FurnitureKind.STUDY_TABLE
        k.contains("tv") || k.contains("television") || k.contains("media") || k.contains("entertainment") -> FurnitureKind.TV_UNIT
        k.contains("window seat") || k.contains("window sit") || k.contains("bay seat") || k.contains("seating") || k.contains("bench") -> FurnitureKind.WINDOW_SEATING
        k.contains("crockery") || k.contains("showcase") || k.contains("display unit") -> FurnitureKind.CROCKERY
        k.contains("sofa") || k.contains("couch") || k.contains("settee") -> FurnitureKind.SOFA
        k.contains("shoe") -> FurnitureKind.SHOE_RACK
        k.contains("thali") || k.contains("diya") || k.contains("aarti") -> FurnitureKind.POOJA_THALI
        k.contains("bell") || k.contains("ghanti") -> FurnitureKind.POOJA_BELL
        k.contains("pooja") || k.contains("puja") || k.contains("mandir") || k.contains("temple") -> FurnitureKind.POOJA_UNIT
        k.contains("book") || k.contains("shelf") || k.contains("shelves") -> FurnitureKind.BOOKSHELF
        k.contains("kitchen") || k.contains("counter") -> FurnitureKind.KITCHEN_COUNTER
        k.contains("wallpaper") || k.contains("wall paper") || k.contains("mural") || k.contains("wall art") || k.contains("poster") -> FurnitureKind.WALLPAPER
        k.contains("panel") || k.contains("fluted") || k.contains("louv") -> FurnitureKind.WALL_PANEL
        k.contains("mirror") -> FurnitureKind.MIRROR
        k.contains("dress") || k.contains("vanity") -> FurnitureKind.DRESSER
        k.contains("bed") || Regex("""\b(cot|palang|takht)\b""").containsMatchIn(k) -> FurnitureKind.BED
        else -> null
    }
}

/** Door / window / arch from a sketch label, e.g. "Window", "French window", "Main door", "Ventilator", "Open arch". */
fun parseOpening(s: String?): OpeningKind? {
    val k = s?.lowercase()?.trim() ?: return null
    if (parseKind(k) == FurnitureKind.WINDOW_SEATING) return null
    return when {
        k.contains("door") || k.contains("entrance") || k.contains("entry") -> OpeningKind.DOOR
        k.contains("window") || k.contains("ventilator") || k.contains("vent") -> OpeningKind.WINDOW
        isArchType(k) -> OpeningKind.ARCH
        else -> null
    }
}

/** An opening type meaning an open arch / passage (a gap with no door or window), e.g. "arch", "opening", "open wall". */
fun isArchType(type: String): Boolean {
    val t = type.lowercase().trim()
    if (t.contains("door") || t.contains("window") || t.contains("vent")) return false
    return Regex("""\b(arch|archway|opening|passage)\b""").containsMatchIn(t) || t.contains("open wall") || t == "open"
}

fun parseWall(s: String?): Wall? = when (s?.lowercase()?.trim()) {
    null, "" -> null
    "back", "rear", "far", "back wall" -> Wall.BACK
    "front", "entrance", "door", "front wall" -> Wall.FRONT
    "left", "left wall" -> Wall.LEFT
    "right", "right wall" -> Wall.RIGHT
    else -> null
}

private val HEX_COLOR = Regex("""^#?([0-9a-fA-F]{6}|[0-9a-fA-F]{3})$""")

/** "#A1B2C3", "a1b2c3" or "#abc" as "#A1B2C3"; null when [s] isn't a hex colour. */
private val NAMED_COLORS: Map<String, String> = mapOf(
    // Neutrals & whites
    "white" to "#FFFFFF", "offwhite" to "#FAF9F6", "ivory" to "#FFFFF0", "cream" to "#EFE9E1",
    "eggshell" to "#F0EAD6", "pearl" to "#EAE0C8", "linen" to "#FAF0E6", "snow" to "#FFFAFA",
    "beige" to "#E3D5B8", "sand" to "#C2B280", "khaki" to "#C3B091", "taupe" to "#8B8589",
    "greige" to "#BEB6AA", "champagne" to "#F7E7CE", "vanilla" to "#F3E5AB",
    "lightgrey" to "#D3D3D3", "lightgray" to "#D3D3D3", "silver" to "#C0C0C0",
    "grey" to "#808080", "gray" to "#808080", "warmgrey" to "#9E9589", "warmgray" to "#9E9589",
    "darkgrey" to "#555555", "darkgray" to "#555555", "slate" to "#708090",
    "charcoal" to "#36454F", "graphite" to "#383838", "black" to "#1C1C1C",
    // Woods & browns
    "oak" to "#C8A27A", "lightwood" to "#D8C7AE", "wood" to "#B5895A", "teak" to "#9B6B3D",
    "walnut" to "#7A5235", "darkwood" to "#5C4033", "mahogany" to "#4E2728", "chestnut" to "#954535",
    "brown" to "#8B5A2B", "lightbrown" to "#B5651D", "darkbrown" to "#5C4033",
    "chocolate" to "#4A2C2A", "coffee" to "#6F4E37", "mocha" to "#7B5E57", "tan" to "#D2B48C",
    "caramel" to "#AF6E4D", "bronze" to "#CD7F32", "copper" to "#B87333",
    // Reds, pinks & oranges
    "red" to "#D32F2F", "darkred" to "#8B0000", "crimson" to "#DC143C", "maroon" to "#800000",
    "burgundy" to "#800020", "wine" to "#722F37", "rust" to "#B7410E", "terracotta" to "#E2725B",
    "coral" to "#FF7F50", "salmon" to "#FA8072", "peach" to "#FFCBA4", "apricot" to "#FBCEB1",
    "pink" to "#F48FB1", "lightpink" to "#FFB6C1", "blush" to "#D8A7A0", "rose" to "#E899A8",
    "dustyrose" to "#C08081", "magenta" to "#C2185B", "fuchsia" to "#FF00FF",
    "orange" to "#F57C00", "burntorange" to "#CC5500", "amber" to "#FFBF00",
    // Yellows & golds
    "yellow" to "#FBC02D", "lightyellow" to "#FFF9C4", "lemon" to "#FFF44F",
    "mustard" to "#D4A017", "ochre" to "#CC7722", "gold" to "#D4AF37",
    // Greens
    "green" to "#388E3C", "lightgreen" to "#90EE90", "mint" to "#98FF98", "pastelgreen" to "#B2D8B2",
    "sage" to "#8FA58A", "olive" to "#808000", "pistachio" to "#93C572", "lime" to "#9CCC65",
    "emerald" to "#2E7D32", "forestgreen" to "#228B22", "darkgreen" to "#1B5E20",
    "teal" to "#008080", "turquoise" to "#40E0D0", "aqua" to "#00FFFF", "cyan" to "#00BCD4",
    // Blues & purples
    "blue" to "#1976D2", "lightblue" to "#ADD8E6", "skyblue" to "#87CEEB", "powderblue" to "#B0E0E6",
    "steel" to "#4682B4", "steelblue" to "#4682B4", "denim" to "#4A6FA5", "cobalt" to "#0047AB",
    "royalblue" to "#4169E1", "navy" to "#1B365D", "navyblue" to "#1B365D", "darkblue" to "#0D2B52",
    "indigo" to "#3F51B5", "purple" to "#7B1FA2", "violet" to "#8F00FF", "lavender" to "#C5B4E3",
    "lilac" to "#C8A2C8", "mauve" to "#B784A7", "plum" to "#673147",
)

/** Strict "#RGB" / "#RRGGBB" hex colour parser (used when distinguishing a custom hex from a [Finish] name). */
fun parseHexColor(s: String?): String? {
    val raw = s?.trim().orEmpty()
    val m = HEX_COLOR.find(raw) ?: return null
    if (m.value != raw) return null
    val h = m.groupValues[1].uppercase()
    return "#" + if (h.length == 3) h.map { "$it$it" }.joinToString("") else h
}

/** Accepts either a hex code ("#8B5A2B", "#fff") or a colour name ("cream", "sage", "navy blue"). */
fun parseColorInput(s: String?): String? {
    val raw = s?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val key = raw.lowercase().replace(" ", "").replace("-", "").replace("_", "")
    NAMED_COLORS[key]?.let { return it }
    return parseHexColor(raw)
}

fun parseFinish(s: String?): Finish? {
    val f = s?.lowercase()?.trim() ?: return null
    return when {
        f.contains("oak") || f.contains("natural") || f.contains("light wood") -> Finish.OAK
        f.contains("walnut") || f.contains("dark wood") || f.contains("brown") -> Finish.WALNUT
        f.contains("teak") -> Finish.TEAK
        f.contains("white") || f.contains("ivory") -> Finish.WHITE
        f.contains("grey") || f.contains("gray") -> Finish.GREY
        f.contains("beige") || f.contains("cream") -> Finish.BEIGE
        f.contains("black") -> Finish.BLACK
        f.contains("blue") || f.contains("navy") -> Finish.BLUE
        f.contains("green") || f.contains("sage") -> Finish.GREEN
        f.contains("pink") || f.contains("blush") -> Finish.PINK
        else -> null
    }
}

/** Bed width x length in mm (Indian standard sizes). */
fun bedSize(s: String?): Pair<Float, Float>? = when (s?.lowercase()?.trim()) {
    "single" -> 915f to 1905f
    "double" -> 1370f to 1905f
    "queen" -> 1525f to 2030f
    "king" -> 1830f to 2030f
    else -> null
}

/** Most relevant furniture items for a room name (e.g. Bedroom, Pooja, Kitchen, Living). */
fun kindsForRoom(roomName: String?): List<FurnitureKind> {
    val n = roomName?.lowercase().orEmpty()
    val list = when {
        n.contains("pooja") || n.contains("puja") || n.contains("mandir") || n.contains("temple") ->
            listOf(k.POOJA_UNIT, k.POOJA_THALI, k.POOJA_BELL, k.WALL_PANEL, k.WALLPAPER, k.MIRROR)
        n.contains("kitchen") || n.contains("utility") || n.contains("pantry") ->
            listOf(k.KITCHEN_COUNTER, k.KITCHEN_TALL, k.ROLLER_SHUTTER, k.LOFT, k.PROFILE_GLASS, k.CROCKERY, k.WALL_PANEL)
        n.contains("bed") || n.contains("mbr") || n.contains("cbr") || n.contains("gbr") || n.contains("master") || n.contains("kids") || n.contains("guest") ->
            listOf(k.BED, k.WARDROBE, k.LOFT, k.SIDE_TABLE, k.DRESSER, k.MIRROR, k.STUDY_TABLE, k.TV_UNIT, k.WINDOW_SEATING, k.WALL_PANEL, k.WALLPAPER, k.PROFILE_GLASS)
        n.contains("living") || n.contains("hall") || n.contains("drawing") || n.contains("lounge") || n.contains("family") ->
            listOf(k.SOFA, k.TV_UNIT, k.WALL_PANEL, k.WALLPAPER, k.CROCKERY, k.PROFILE_GLASS, k.SHOE_RACK, k.BOOKSHELF, k.WINDOW_SEATING, k.POOJA_UNIT)
        n.contains("dining") ->
            listOf(k.CROCKERY, k.PROFILE_GLASS, k.WALL_PANEL, k.WALLPAPER, k.MIRROR, k.POOJA_UNIT)
        n.contains("study") || n.contains("office") ->
            listOf(k.STUDY_TABLE, k.BOOKSHELF, k.PROFILE_GLASS, k.WARDROBE, k.WALL_PANEL)
        n.contains("foyer") || n.contains("entry") || n.contains("entrance") || n.contains("lobby") ->
            listOf(k.SHOE_RACK, k.MIRROR, k.WALL_PANEL, k.PROFILE_GLASS, k.POOJA_UNIT)
        n.contains("toilet") || n.contains("bath") || n.contains("wash") || n.contains("powder") ->
            listOf(k.MIRROR, k.DRESSER, k.PROFILE_GLASS)
        n.contains("balcony") || n.contains("deck") || n.contains("terrace") ->
            listOf(k.WINDOW_SEATING, k.SHOE_RACK, k.WALL_PANEL)
        else -> return FurnitureKind.entries
    }
    return list + k.CUSTOM
}

/** Sketch label chips for a room: walls / openings and the room's own units first, everything else second. */
fun shapeLabelsForRoom(roomName: String?): Pair<List<String>, List<String>> {
    val structure = listOf("Wall", "Window", "Door", "Open arch")
    val all = (structure + com.vk.interiornotes.sketch.SHAPE_LABEL_PRESETS + FurnitureKind.entries.map { it.rateLabel }).distinct()
    val kinds = kindsForRoom(roomName)
    if (kinds.size >= FurnitureKind.entries.size) return all to emptyList()
    val first = (structure + kinds.map { it.rateLabel }).distinct()
    return first to all.filterNot { it in first }
}

/** Pre-fills the room from the walls measured in this room's sketches (largest measured shape per sketch). */
fun roomFromMeasurements(drawings: List<com.vk.interiornotes.sketch.Drawing>): RoomDesign {
    val walls = drawings.mapNotNull { d ->
        d.elements.filterIsInstance<com.vk.interiornotes.sketch.ShapeEl>()
            .filter { it.closed && it.points.size == 4 }
            .mapNotNull { s ->
                val w = (s.edgeSizes[0] ?: s.edgeSizes[2])?.toMillimetres() ?: return@mapNotNull null
                val h = (s.edgeSizes[1] ?: s.edgeSizes[3])?.toMillimetres()
                Triple(s, w.toFloat(), h?.toFloat())
            }
            .maxByOrNull { it.second * (it.third ?: 1f) }
    }
    val base = RoomDesign()
    if (walls.isEmpty()) return base
    val width = walls[0].second.coerceIn(1500f, 12000f)
    val depth = walls.getOrNull(1)?.second?.coerceIn(1500f, 12000f) ?: base.depth
    val height = walls.mapNotNull { it.third }.maxOrNull()?.coerceIn(2200f, 5000f) ?: base.height
    return base.copy(width = width, depth = depth, height = height)
}
