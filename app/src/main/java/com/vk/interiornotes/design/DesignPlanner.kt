package com.vk.interiornotes.design

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Applies [DesignCommand]s with interior-design defaults: standard sizes, wall placement, no overlaps. */
object DesignPlanner {

    data class Result(val design: RoomDesign, val messages: List<String>)

    private const val STEP = 50f
    private const val MIN_LOFT = 150f

    fun apply(start: RoomDesign, commands: List<DesignCommand>, feet: Boolean, selectedId: String? = null): Result {
        var d = start
        val messages = mutableListOf<String>()
        for (c in commands) {
            val (next, msg) = applyOne(d, c, feet, selectedId)
            d = next
            if (msg != null) messages += msg
        }
        return Result(d, messages)
    }

    private fun applyOne(d: RoomDesign, c: DesignCommand, feet: Boolean, selectedId: String?): Pair<RoomDesign, String?> {
        val kind = parseKind(c.item)
        return when (c.action.lowercase().trim()) {
            "clear", "reset" -> d.copy(items = emptyList()) to "Cleared all furniture"
            "room" -> {
                val nd = d.copy(
                    width = c.roomWidthMm?.coerceIn(1200f, 15000f) ?: d.width,
                    depth = c.roomDepthMm?.coerceIn(1200f, 15000f) ?: d.depth,
                    height = c.roomHeightMm?.coerceIn(2100f, 6000f) ?: d.height,
                )
                refit(nd) to "Room set to ${formatLen(nd.width, feet)} × ${formatLen(nd.depth, feet)}, height ${formatLen(nd.height, feet)}"
            }
            "remove", "delete" -> {
                val targets = when {
                    kind != null -> d.items.filter { it.kind == kind }
                    selectedId != null -> d.items.filter { it.id == selectedId }
                    else -> emptyList()
                }
                if (targets.isEmpty()) d to "Nothing to remove"
                else d.copy(items = d.items - targets.toSet()) to "Removed ${targets.first().kind.label.lowercase()}${if (targets.size > 1) "s" else ""}"
            }
            "add" -> add(d, kind, c, feet)
            "update", "move", "resize", "change" -> {
                val target = d.items.firstOrNull { it.id == selectedId && (kind == null || it.kind == kind) }
                    ?: kind?.let { k -> d.items.lastOrNull { it.kind == k } }
                when {
                    target != null -> modify(d, target, c, feet)
                    kind != null -> add(d, kind, c, feet)
                    else -> d to "Select an item or say which furniture to change"
                }
            }
            else -> d to null
        }
    }

    private fun wardrobeOn(d: RoomDesign, wall: Wall) = d.items.lastOrNull { it.kind == FurnitureKind.WARDROBE && it.wall == wall }
    private fun loftOn(d: RoomDesign, wall: Wall) = d.items.lastOrNull { it.kind == FurnitureKind.LOFT && it.wall == wall }

    private fun defaultWall(d: RoomDesign, kind: FurnitureKind): Wall = when (kind) {
        FurnitureKind.WARDROBE -> Wall.LEFT
        FurnitureKind.LOFT -> d.items.lastOrNull { it.kind == FurnitureKind.WARDROBE }?.wall ?: Wall.LEFT
        FurnitureKind.BED, FurnitureKind.SIDE_TABLE, FurnitureKind.SOFA, FurnitureKind.KITCHEN_COUNTER, FurnitureKind.WALL_PANEL, FurnitureKind.WALLPAPER ->
            d.items.lastOrNull { it.kind == FurnitureKind.BED }?.wall ?: Wall.BACK
        FurnitureKind.DRESSER, FurnitureKind.STUDY_TABLE, FurnitureKind.MIRROR, FurnitureKind.WINDOW_SEATING,
        FurnitureKind.POOJA_UNIT, FurnitureKind.POOJA_THALI, FurnitureKind.POOJA_BELL, FurnitureKind.BOOKSHELF -> Wall.RIGHT
        FurnitureKind.CROCKERY, FurnitureKind.KITCHEN_TALL -> Wall.LEFT
        FurnitureKind.ROLLER_SHUTTER -> d.items.lastOrNull { it.kind == FurnitureKind.KITCHEN_COUNTER }?.wall ?: Wall.BACK
        FurnitureKind.PROFILE_GLASS -> Wall.RIGHT
        FurnitureKind.TV_UNIT, FurnitureKind.SHOE_RACK -> Wall.FRONT
        FurnitureKind.CUSTOM -> Wall.BACK
    }

    private fun offsetFor(wall: Wall, wallLen: Float, length: Float, position: String?, fallback: Float): Float {
        val free = max(0f, wallLen - length)
        val p = position?.lowercase()?.trim()
        return when (p) {
            "center", "centre", "middle" -> free / 2
            "left", "start", "corner" -> if (wall.leftIsLow) 0f else free
            "right", "end" -> if (wall.leftIsLow) free else 0f
            else -> fallback.coerceIn(0f, free)
        }
    }

    private fun add(d: RoomDesign, kind: FurnitureKind?, c: DesignCommand, feet: Boolean): Pair<RoomDesign, String?> {
        if (kind == null) return d to "I couldn't tell which furniture to add"
        if (kind == FurnitureKind.SIDE_TABLE) return addSideTables(d, c, feet)
        val wall = parseWall(c.wall) ?: defaultWall(d, kind)
        val wl = d.wallLength(wall)
        val otherLen = d.wallLength(if (wall.alongX) Wall.LEFT else Wall.BACK)
        val bed = bedSize(c.bedSize)
        val ward = wardrobeOn(d, wall)

        val length = when {
            c.fullWall == true -> wl
            c.lengthMm != null -> c.lengthMm
            kind == FurnitureKind.BED && bed != null -> bed.first
            kind == FurnitureKind.LOFT && ward != null -> ward.length
            else -> kind.length
        }.coerceIn(300f, wl)
        val minDepth = if (kind == FurnitureKind.WALLPAPER) 10f else 25f
        val depth = (c.depthMm ?: if (kind == FurnitureKind.BED) bed?.second ?: kind.depth else kind.depth)
            .coerceIn(minDepth, otherLen * 0.8f)

        var elevation = c.elevationMm?.coerceIn(0f, max(0f, d.height - 100f)) ?: when (kind) {
            FurnitureKind.MIRROR -> 1050f
            FurnitureKind.WALLPAPER -> if (c.toCeiling == true) 0f else 1000f
            FurnitureKind.POOJA_THALI -> 900f
            FurnitureKind.POOJA_BELL -> 1700f
            // Sits on the kitchen counter when there is one on that wall.
            FurnitureKind.ROLLER_SHUTTER -> d.items.lastOrNull { it.kind == FurnitureKind.KITCHEN_COUNTER && it.wall == wall }
                ?.let { it.elevation + it.height } ?: 0f
            else -> 0f
        }
        var height: Float
        if (kind == FurnitureKind.LOFT) {
            elevation = ward?.height ?: 2100f
            height = c.heightMm ?: (d.height - elevation)
            height = height.coerceIn(MIN_LOFT, max(MIN_LOFT, d.height - elevation))
            if (elevation + height > d.height) elevation = max(0f, d.height - height)
        } else {
            val loft = loftOn(d, wall)
            height = when {
                c.toCeiling == true -> d.height - (loft?.height ?: 0f)
                c.heightMm != null -> c.heightMm
                kind == FurnitureKind.WARDROBE && loft != null -> loft.elevation
                else -> kind.height
            }.coerceIn(200f, d.height)
            if (elevation + height > d.height) elevation = max(0f, d.height - height)
        }

        val defaultOffset = when (kind) {
            FurnitureKind.WARDROBE -> 0f
            FurnitureKind.LOFT -> ward?.offset ?: 0f
            else -> (wl - length) / 2
        }
        val offset = c.offsetMm?.coerceIn(0f, max(0f, wl - length))
            ?: offsetFor(wall, wl, length, c.position, defaultOffset)
        val item = DesignItem(
            kind = kind, wall = wall,
            offset = offset,
            length = length, depth = depth, height = height, elevation = elevation,
            finish = parseFinish(c.finish) ?: kind.defaultFinish,
            style = c.style?.lowercase()?.trim()?.takeIf { it.isNotEmpty() },
            customColor = parseHexColor(c.finish),
            name = c.name?.trim()?.takeIf { it.isNotEmpty() },
        )
        val (placed, clash) = fit(d, item)
        val nd = relinkLofts(d.copy(items = d.items + placed))
        val final = nd.items.last { it.id == placed.id }
        return nd to "Added ${describe(final, feet)}" + if (clash) " (overlaps another item, adjust it)" else ""
    }

    private fun addSideTables(d: RoomDesign, c: DesignCommand, feet: Boolean): Pair<RoomDesign, String?> {
        val bed = d.items.lastOrNull { it.kind == FurnitureKind.BED }
        val k = FurnitureKind.SIDE_TABLE
        val length = c.lengthMm ?: k.length
        val depth = c.depthMm ?: k.depth
        val height = c.heightMm ?: k.height
        val finish = parseFinish(c.finish) ?: d.items.lastOrNull { it.kind == k }?.finish ?: k.defaultFinish
        val base = d.copy(items = d.items.filterNot { it.kind == k })
        val wall = bed?.wall ?: parseWall(c.wall) ?: Wall.BACK
        val wl = base.wallLength(wall)
        val pos = c.position?.lowercase()
        val sides = when (pos) {
            "left" -> listOf(wall.leftIsLow)
            "right" -> listOf(!wall.leftIsLow)
            else -> listOf(true, false)
        }
        val added = mutableListOf<DesignItem>()
        for (low in sides) {
            val offset = if (bed != null) {
                if (low) bed.offset - length else bed.offset + bed.length
            } else {
                if (low) wl / 2 - 900f - length else wl / 2 + 900f
            }
            if (offset < 0f || offset + length > wl) continue
            val item = DesignItem(kind = k, wall = wall, offset = offset, length = length, depth = depth, height = height, finish = finish)
            val probe = base.copy(items = base.items + added)
            if (probe.items.none { probe.box(it).overlaps(probe.box(item)) }) added += item
        }
        if (added.isEmpty()) return d to "No room beside the bed for side tables (need at least ${formatLen(length, feet)} free on a side)"
        return base.copy(items = base.items + added) to
            "Added ${added.size} side table${if (added.size > 1) "s" else ""} ${formatLen(length, feet)} × ${formatLen(height, feet)}"
    }

    private fun modify(d: RoomDesign, target: DesignItem, c: DesignCommand, feet: Boolean): Pair<RoomDesign, String?> {
        val wall = parseWall(c.wall) ?: target.wall
        val wl = d.wallLength(wall)
        val bed = bedSize(c.bedSize)
        val changes = mutableListOf<String>()

        var length = when {
            c.fullWall == true -> wl
            c.lengthMm != null -> c.lengthMm
            target.kind == FurnitureKind.BED && bed != null -> bed.first
            else -> target.length
        }.coerceIn(300f, wl)
        if (abs(length - target.length) > 1f) changes += "length ${formatLen(length, feet)}"
        val depth = (c.depthMm ?: if (target.kind == FurnitureKind.BED) bed?.second ?: target.depth else target.depth).coerceIn(25f, 3000f)
        if (abs(depth - target.depth) > 1f) changes += "depth ${formatLen(depth, feet)}"
        var height = when {
            c.toCeiling == true -> d.height - target.elevation - (if (target.kind == FurnitureKind.LOFT) 0f else loftOn(d, wall)?.height ?: 0f)
            c.heightMm != null -> c.heightMm
            else -> target.height
        }.coerceIn(if (target.kind == FurnitureKind.LOFT) MIN_LOFT else 200f, d.height)
        if (abs(height - target.height) > 1f) changes += "height ${formatLen(height, feet)}"
        val hex = parseHexColor(c.finish)
        val namedFinish = if (hex == null) parseFinish(c.finish) else null
        val finish = namedFinish ?: target.finish
        val customColor = when {
            hex != null -> hex
            namedFinish != null -> null
            else -> target.customColor
        }
        if (customColor != null && customColor != target.customColor) changes += "colour $customColor"
        else if (finish != target.finish || (customColor == null && target.customColor != null)) changes += "${finish.label.lowercase()} finish"
        if (bed != null && target.kind == FurnitureKind.BED) changes += "${c.bedSize!!.lowercase()} size"

        val moved = wall != target.wall || c.position != null || c.offsetMm != null
        val offset = when {
            c.offsetMm != null -> c.offsetMm.coerceIn(0f, max(0f, wl - length))
            moved -> {
                val fallback = if (wall == target.wall) target.offset else (wl - length) / 2
                offsetFor(wall, wl, length, c.position, fallback)
            }
            else -> {
                // Grow around the centre so a resized item stays where it was.
                (target.offset + (target.length - length) / 2).coerceIn(0f, max(0f, wl - length))
            }
        }
        val elevation = c.elevationMm?.coerceIn(0f, max(0f, d.height - height)) ?: target.elevation
        if (abs(elevation - target.elevation) > 1f) changes += "elevation ${formatLen(elevation, feet)}"
        if (wall != target.wall) changes += "moved to ${wall.label.lowercase()}"
        else if (c.position != null) changes += "moved to ${c.position.lowercase()}"
        if (target.kind == FurnitureKind.LOFT && height + elevation > d.height) height = d.height - elevation
        length = min(length, wl)

        val style = c.style?.lowercase()?.trim()?.takeIf { it.isNotEmpty() } ?: target.style
        if (style != target.style && style != null) changes += "$style style"
        val name = c.name?.trim()?.takeIf { it.isNotEmpty() } ?: target.name
        if (name != target.name && name != null) changes += "renamed to $name"
        var updated = target.copy(wall = wall, offset = offset, length = length, depth = depth, height = height, elevation = elevation, finish = finish, style = style, customColor = customColor, name = name)
        val others = d.copy(items = d.items.filterNot { it.id == target.id })
        val (placed, clash) = fit(others, updated)
        updated = placed

        var items = d.items.map { if (it.id == target.id) updated else it }
        if (target.kind == FurnitureKind.WARDROBE) {
            // A loft built over this wardrobe follows it.
            items = items.map { l ->
                if (l.kind == FurnitureKind.LOFT && l.wall == target.wall &&
                    abs(l.offset - target.offset) < 20f && abs(l.length - target.length) < 20f
                ) l.copy(wall = updated.wall, offset = updated.offset, length = updated.length) else l
            }
        }
        var nd = relinkLofts(d.copy(items = items))
        if (target.kind == FurnitureKind.BED && nd.items.any { it.kind == FurnitureKind.SIDE_TABLE }) {
            nd = addSideTables(nd, DesignCommand(action = "add", item = "side_table"), feet).first
        }
        val what = if (changes.isEmpty()) "no change" else changes.joinToString(", ")
        return nd to "${target.displayName}: $what" + if (clash) " (overlaps another item)" else ""
    }

    /** Slides [item] along its wall to the nearest spot that doesn't collide; returns (item, stillOverlaps). */
    private fun fit(d: RoomDesign, item: DesignItem): Pair<DesignItem, Boolean> {
        val others = d.items.filter { it.id != item.id && !stacked(it, item) }.map { d.box(it) }
        fun free(i: DesignItem) = others.none { it.overlaps(d.box(i)) }
        if (free(item)) return item to false
        val maxOffset = max(0f, d.wallLength(item.wall) - item.length)
        var k = 1
        while (k * STEP <= maxOffset + STEP) {
            for (sign in intArrayOf(1, -1)) {
                val o = item.offset + sign * k * STEP
                if (o < 0f || o > maxOffset) continue
                val c = item.copy(offset = o)
                if (free(c)) return c to false
            }
            k++
        }
        return item to true
    }

    /** A loft and a wardrobe on the same wall are re-stacked by [relinkLofts], and wallpaper is flush on the wall behind furniture. */
    private fun stacked(a: DesignItem, b: DesignItem): Boolean = a.wall == b.wall && (
        setOf(a.kind, b.kind) == setOf(FurnitureKind.WARDROBE, FurnitureKind.LOFT) ||
            (a.kind == FurnitureKind.WALLPAPER) != (b.kind == FurnitureKind.WALLPAPER)
        )

    /** Keeps lofts sitting on top of the wardrobe below them and under the ceiling. */
    private fun relinkLofts(d: RoomDesign): RoomDesign = d.copy(items = d.items.map { l ->
        if (l.kind != FurnitureKind.LOFT) return@map l
        val below = d.items.filter {
            it.kind == FurnitureKind.WARDROBE && it.wall == l.wall &&
                it.offset < l.offset + l.length && l.offset < it.offset + it.length
        }
        val elevation = below.maxOfOrNull { it.height } ?: l.elevation
        val height = min(l.height, d.height - elevation).coerceAtLeast(MIN_LOFT)
        l.copy(elevation = min(elevation, d.height - height), height = height)
    })

    /** After a room size change, keeps every item, door and window inside its wall. */
    fun refit(d: RoomDesign): RoomDesign = relinkLofts(clampToRoom(d))

    /** Like [refit] but leaves lofts exactly where they are (used for sizes read from wall sketches). */
    fun clampToRoom(d: RoomDesign): RoomDesign = d.copy(
        items = d.items.map {
            val wl = d.wallLength(it.wall)
            val len = min(it.length, wl)
            it.copy(length = len, offset = it.offset.coerceIn(0f, wl - len), height = min(it.height, d.height))
        },
        openings = d.openings.map {
            val wl = d.wallLength(it.wall)
            val w = min(it.width, wl)
            val h = min(it.height, d.height)
            it.copy(width = w, offset = it.offset.coerceIn(0f, wl - w), height = h, sill = it.sill.coerceIn(0f, d.height - h))
        },
    )

    fun describe(i: DesignItem, feet: Boolean): String {
        val size = if (i.kind == FurnitureKind.BED) "${formatLen(i.length, feet)} × ${formatLen(i.depth, feet)}"
        else "${formatLen(i.length, feet)} × ${formatLen(i.height, feet)}"
        return "${i.displayName.lowercase()} $size on ${i.wall.label.lowercase()} (${i.customColor ?: i.finish.label.lowercase()})"
    }

    /** Moves an item along its wall to [offset] (drag in the plan view), avoiding collisions where possible. */
    fun slide(d: RoomDesign, id: String, offset: Float): RoomDesign {
        val item = d.items.firstOrNull { it.id == id } ?: return d
        return moveTo(d, id, item.wall, offset)
    }

    /** Moves an item to any [wall] and [offset] (drag-and-drop in the plan view), avoiding collisions. */
    fun moveTo(d: RoomDesign, id: String, wall: Wall, offset: Float): RoomDesign {
        val item = d.items.firstOrNull { it.id == id } ?: return d
        val wl = d.wallLength(wall)
        val len = min(item.length, wl)
        val o = offset.coerceIn(0f, max(0f, wl - len))
        val moved = item.copy(wall = wall, length = len, offset = o)
        val others = d.items.filter { it.id != id && !stacked(it, item) }.map { d.box(it) }
        if (others.any { it.overlaps(d.box(moved)) }) return d
        var items = d.items.map { if (it.id == id) moved else it }
        if (item.kind == FurnitureKind.WARDROBE) items = items.map { l ->
            if (l.kind == FurnitureKind.LOFT && l.wall == item.wall && abs(l.offset - item.offset) < 20f && abs(l.length - item.length) < 20f)
                l.copy(wall = wall, offset = o, length = len) else l
        }
        var nd = relinkLofts(d.copy(items = items))
        if (item.kind == FurnitureKind.BED && nd.items.any { it.kind == FurnitureKind.SIDE_TABLE }) {
            nd = addSideTables(nd, DesignCommand(action = "add", item = "side_table"), false).first
        }
        return nd
    }

    /** Moves a door / window to any walled side at [offset] (drag in the plan view). */
    fun moveOpening(d: RoomDesign, id: String, wall: Wall, offset: Float): RoomDesign {
        val o = d.openings.firstOrNull { it.id == id } ?: return d
        if (wall in d.openWalls) return d
        val wl = d.wallLength(wall)
        val w = min(o.width, wl)
        val moved = o.copy(wall = wall, width = w, offset = offset.coerceIn(0f, max(0f, wl - w)))
        return d.copy(openings = d.openings.map { if (it.id == id) moved else it })
    }

    /** Adds a standard door / window centred on the first walled side with a free stretch for it. */
    fun addOpening(d: RoomDesign, kind: OpeningKind): Pair<RoomDesign, Opening?> {
        for (wall in listOf(Wall.FRONT, Wall.BACK, Wall.LEFT, Wall.RIGHT).filter { it !in d.openWalls }) {
            val wl = d.wallLength(wall)
            val w = min(kind.width, wl)
            val taken = d.openings.filter { it.wall == wall }.map { it.offset to it.offset + it.width }
            val start = listOf((wl - w) / 2, 0f, wl - w).firstOrNull { s -> taken.none { (a, b) -> s < b && a < s + w } } ?: continue
            val o = Opening(kind = kind, wall = wall, offset = start, width = w, height = min(kind.height, d.height), sill = kind.sill)
            return d.copy(openings = d.openings + o) to o
        }
        return d to null
    }

    /**
     * Turns an item 90° clockwise in plan (Back → Right → Front → Left), keeping its length and depth and its
     * place along the wall as a fraction of the wall. Returns [d] unchanged when the new spot is blocked.
     */
    fun rotate(d: RoomDesign, id: String): RoomDesign {
        val item = d.items.firstOrNull { it.id == id } ?: return d
        val next = when (item.wall) {
            Wall.BACK -> Wall.RIGHT
            Wall.RIGHT -> Wall.FRONT
            Wall.FRONT -> Wall.LEFT
            Wall.LEFT -> Wall.BACK
        }
        // Clockwise, the start of a Right or Left wall is at the opposite end from where its offset is measured.
        val flip = item.wall == Wall.RIGHT || item.wall == Wall.LEFT
        val wl = max(1f, d.wallLength(item.wall))
        val frac = ((item.offset + item.length / 2f) / wl).coerceIn(0f, 1f)
        val f2 = if (flip) 1f - frac else frac
        val offset = f2 * d.wallLength(next) - item.length / 2f
        return moveTo(d, id, next, offset)
    }

    /** Changes an item's height (its top moves; it stays on the floor or on its elevation), avoiding collisions. */
    fun resizeHeight(d: RoomDesign, id: String, height: Float): RoomDesign {
        val item = d.items.firstOrNull { it.id == id } ?: return d
        val h = height.coerceIn(100f, max(100f, d.height - item.elevation))
        val resized = item.copy(height = h)
        val others = d.items.filter { it.id != id && !stacked(it, item) }.map { d.box(it) }
        if (others.any { it.overlaps(d.box(resized)) }) return d
        return d.copy(items = d.items.map { if (it.id == id) resized else it })
    }

    /** Resizes an item's [offset], [length] and/or [depth] by dragging handles in the plan view. */
    fun resize(d: RoomDesign, id: String, offset: Float, length: Float, depth: Float): RoomDesign {
        val item = d.items.firstOrNull { it.id == id } ?: return d
        val wl = d.wallLength(item.wall)
        val otherLen = d.wallLength(if (item.wall.alongX) Wall.LEFT else Wall.BACK)
        val len = length.coerceIn(300f, wl)
        val o = offset.coerceIn(0f, max(0f, wl - len))
        val dep = depth.coerceIn(25f, otherLen * 0.85f)
        val resized = item.copy(offset = o, length = len, depth = dep)
        val others = d.items.filter { it.id != id && !stacked(it, item) }.map { d.box(it) }
        if (others.any { it.overlaps(d.box(resized)) }) return d
        var items = d.items.map { if (it.id == id) resized else it }
        if (item.kind == FurnitureKind.WARDROBE) items = items.map { l ->
            if (l.kind == FurnitureKind.LOFT && l.wall == item.wall && abs(l.offset - item.offset) < 20f && abs(l.length - item.length) < 20f)
                l.copy(offset = o, length = len) else l
        }
        return relinkLofts(d.copy(items = items))
    }
}
