package com.vk.interiornotes.design

import com.vk.interiornotes.data.RequirementEntity
import com.vk.interiornotes.data.Repository
import com.vk.interiornotes.sketch.DimensionEl
import com.vk.interiornotes.sketch.Drawing
import com.vk.interiornotes.sketch.Element
import com.vk.interiornotes.sketch.Geometry
import com.vk.interiornotes.sketch.InkEl
import com.vk.interiornotes.sketch.LengthUnit
import com.vk.interiornotes.sketch.Measurement
import com.vk.interiornotes.sketch.Pt
import com.vk.interiornotes.sketch.ShapeEl
import com.vk.interiornotes.sketch.TextEl
import com.vk.interiornotes.sketch.mmPerUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Keeps a room's wall sketches and its 3D design in step.
 *
 * Each wall sketch is an elevation seen from inside the room: the largest closed 4-sided shape is the wall,
 * and every labelled box inside it ("Window", "Door", "Wardrobe", "Loft"...) is placed on that wall in 3D at
 * its measured size and position. Sketch shape ids double as 3D item / opening ids, which is how edits made
 * in 3D find their way back to the right box on the right sketch.
 */
object SketchSync {

    private const val PAGE_HOST = "__page_host__"

    class WallSketch(
        val requirement: RequirementEntity,
        val wall: Wall,
        val drawing: Drawing,
        val host: ShapeEl,
        val lengthMm: Float,
        val heightMm: Float,
    ) {
        val hb: FloatArray = Geometry.bounds(host.points)
        val pxW: Float get() = hb[2] - hb[0]
        val pxH: Float get() = hb[3] - hb[1]

        /** Every box drawn inside the wall, except details drawn inside another box (drawers, handles...). */
        val inner: List<ShapeEl> by lazy {
            val boxes = drawing.elements.filterIsInstance<ShapeEl>().filter { s ->
                s.id != host.id && s.closed && s.points.size >= 3 &&
                    Geometry.centroid(s.points).let { c -> c.x in hb[0]..hb[2] && c.y in hb[1]..hb[3] }
            }
            val bounds = boxes.associate { it.id to Geometry.bounds(it.points) }
            boxes.filter { s ->
                val b = bounds.getValue(s.id)
                boxes.none { o ->
                    if (o.id == s.id) return@none false
                    val oKind = parseKind(labelOf(o))
                    if (oKind == FurnitureKind.WALL_PANEL || oKind == FurnitureKind.WALLPAPER) return@none false
                    val ob = bounds.getValue(o.id)
                    val bigger = (ob[2] - ob[0]) * (ob[3] - ob[1]) > (b[2] - b[0]) * (b[3] - b[1])
                    bigger && b[0] >= ob[0] && b[1] >= ob[1] && b[2] <= ob[2] && b[3] <= ob[3]
                }
            }
        }

        private val texts: List<TextEl> by lazy { drawing.elements.filterIsInstance<TextEl>().filter { it.text.isNotBlank() } }

        /** The box's own label, or the text written inside it on the sketch. */
        fun labelOf(s: ShapeEl): String {
            if (s.label.isNotBlank()) return s.label
            val b = Geometry.bounds(s.points)
            return texts.filter { it.at.x in b[0]..b[2] && it.at.y in b[1]..b[3] }.joinToString(" ") { it.text.trim() }
        }
    }

    data class Placement(val left: Float, val width: Float, val bottom: Float, val height: Float)

    private val WORD_WALLS = listOf(
        Regex("""\b(back|rear)\b""") to Wall.BACK,
        Regex("""\b(front|entrance|entry)\b""") to Wall.FRONT,
        Regex("""\bleft\b""") to Wall.LEFT,
        Regex("""\bright\b""") to Wall.RIGHT,
    )
    private val LETTER = Regex("""\bwall\s*([a-d])\b""")

    /** "Wall A" is the back wall, then clockwise: B right, C front (entrance), D left. Direction words win. */
    fun wallFor(title: String): Wall? {
        val t = title.lowercase()
        WORD_WALLS.firstOrNull { it.first.containsMatchIn(t) }?.let { return it.second }
        return when (LETTER.find(t)?.groupValues?.get(1)) {
            "a" -> Wall.BACK
            "b" -> Wall.RIGHT
            "c" -> Wall.FRONT
            "d" -> Wall.LEFT
            else -> null
        }
    }

    fun titleFor(wall: Wall): String = when (wall) {
        Wall.BACK -> "Wall A (Back)"
        Wall.RIGHT -> "Wall B (Right)"
        Wall.FRONT -> "Wall C (Front)"
        Wall.LEFT -> "Wall D (Left)"
    }

    private fun isHorizontal(a: Pt, b: Pt) = abs(b.x - a.x) >= abs(b.y - a.y)

    /** The size typed on any horizontal (or vertical) edge of [s]. */
    fun measured(s: ShapeEl, horizontal: Boolean): Float? = s.edgeSizes.entries.sortedBy { it.key }.firstNotNullOfOrNull { (i, m) ->
        if (i >= s.edgeCount) return@firstNotNullOfOrNull null
        val (a, b) = s.edge(i)
        if (isHorizontal(a, b) == horizontal) m.toMillimetres()?.toFloat()?.takeIf { it > 0f } else null
    }

    private fun isFurnitureOrOpening(label: String) = parseKind(label) != null || parseOpening(label) != null

    /**
     * A freehand pen loop that ends near where it started becomes a closed shape (same id) so units sketched by hand
     * reach 3D too. A loop that is roughly a rectangle becomes a clean box; anything else (triangle, star, circle,
     * arch, any custom outline) keeps its own shape. Open scribbles stay ink. Photo traces are left alone: circles
     * there usually mark site issues, not furniture.
     */
    fun inkLoopsAsBoxes(d: Drawing): Drawing {
        if (d.elements.none { it is InkEl }) return d
        return d.copy(elements = d.elements.map { el ->
            val ink = el as? InkEl ?: return@map el
            if (ink.points.size < 8) return@map el
            val b = Geometry.bounds(ink.points)
            val w = b[2] - b[0]
            val h = b[3] - b[1]
            if (w < 12f || h < 12f) return@map el
            val first = ink.points.first()
            val last = ink.points.last()
            val gap = kotlin.math.hypot(last.x - first.x, last.y - first.y)
            if (gap > max(w, h) * 0.2f) return@map el
            ShapeEl(id = ink.id, points = loopOutline(ink.points, b), closed = true)
        })
    }

    /** The corners of a hand-drawn closed loop, or its bounding rectangle when the loop is essentially a box. */
    internal fun loopOutline(points: List<Pt>, b: FloatArray = Geometry.bounds(points)): List<Pt> {
        val w = b[2] - b[0]
        val h = b[3] - b[1]
        val box = Geometry.rect(Pt(b[0], b[1]), Pt(b[2], b[3]))
        val diag = kotlin.math.hypot(w, h)
        fun closedSimplify(eps: Float): List<Pt> {
            val s = Geometry.simplify(points, eps)
            return if (s.size > 3 && Geometry.dist(s.first(), s.last()) < diag * 0.2f) s.dropLast(1) else s
        }
        val fine = Geometry.removeCollinear(closedSimplify(max(diag * 0.015f, 1.5f)), closed = true, turnDeg = 8.0, minEdge = diag * 0.02f)
        if (fine.size < 3) return box
        val coarse = Geometry.removeCollinear(closedSimplify(diag * 0.05f), closed = true, turnDeg = 25.0, minEdge = diag * 0.06f)
        val fill = abs(Geometry.signedArea(fine)) / (w * h)
        return if (coarse.size == 4 && fill >= 0.82f) box else fine
    }

    /**
     * [s]'s outline in 0..1 of its bounding box (x left to right, y top to bottom) for 3D, or null when [s] is a
     * plain axis-aligned box.
     */
    fun outlineOf(s: ShapeEl): List<Float>? {
        if (!s.closed || s.points.size < 3) return null
        val b = Geometry.bounds(s.points)
        val w = b[2] - b[0]
        val h = b[3] - b[1]
        if (w < 1f || h < 1f) return null
        val tol = kotlin.math.hypot(w, h) * 0.02f
        val boxy = s.points.size == 4 && (0 until 4).all { i ->
            val (a, c) = s.edge(i)
            abs(a.x - c.x) <= tol || abs(a.y - c.y) <= tol
        }
        if (boxy) return null
        return s.points.flatMap { listOf((it.x - b[0]) / w, (it.y - b[1]) / h) }
    }

    fun wallSketch(
        r: RequirementEntity,
        wall: Wall,
        fallbackWidthMm: Float = 3600f,
        fallbackHeightMm: Float = 2900f,
    ): WallSketch? {
        val raw = Drawing.fromJson(r.drawingJson)
        val d = if (r.photoPath == null) inkLoopsAsBoxes(raw) else raw
        val shapes = d.elements.filterIsInstance<ShapeEl>().filter { it.closed && it.points.size >= 3 }
        if (shapes.isEmpty()) return null
        // The wall outline: the biggest box that isn't furniture and is clearly the wall (large, measured, labelled
        // "wall" or has boxes drawn inside). Otherwise the whole page is the wall and every box is something on it.
        val pageArea = max(1f, d.width * d.height)
        val explicitHost = shapes
            .filter { !isFurnitureOrOpening(it.label) }
            .maxByOrNull { abs(Geometry.signedArea(it.points)) }
            ?.takeIf { s ->
                val b = Geometry.bounds(s.points)
                abs(Geometry.signedArea(s.points)) >= pageArea * 0.2f || s.edgeSizes.isNotEmpty() ||
                    s.label.contains("wall", ignoreCase = true) ||
                    shapes.any { o -> o.id != s.id && Geometry.centroid(o.points).let { c -> c.x in b[0]..b[2] && c.y in b[1]..b[3] } }
            }
        val host = explicitHost ?: ShapeEl(
            id = PAGE_HOST,
            points = Geometry.rect(Pt(0f, 0f), Pt(d.width, d.height)),
            closed = true,
            label = "Wall",
        )
        val b = Geometry.bounds(host.points)
        val pxW = b[2] - b[0]
        val pxH = b[3] - b[1]
        if (pxW < 4f || pxH < 4f) return null
        val scale = d.mmPerUnit()?.toFloat()
        val len = measured(host, true) ?: scale?.times(pxW) ?: fallbackWidthMm
        val h = measured(host, false) ?: scale?.times(pxH) ?: fallbackHeightMm
        return WallSketch(r, wall, d, host, len, h)
    }

    /**
     * Every sketch of each wall, most recently edited first. A wall can have several (a photo trace and the clean
     * sketch made from the floor plan); the one edited last is what the user means right now.
     */
    fun wallGroups(reqs: List<RequirementEntity>, fallback: RoomDesign = RoomDesign()): Map<Wall, List<WallSketch>> {
        val valid = reqs.filterNot { it.isReference }
        val named = valid.mapNotNull { r ->
            val w = wallFor(r.title) ?: return@mapNotNull null
            wallSketch(r, w, fallback.wallLength(w), fallback.height)
        }.groupBy { it.wall }
            .mapValues { (_, list) ->
                list.sortedWith(compareBy({ -it.requirement.updatedAt }, { it.requirement.photoPath != null }))
            }.toMutableMap()
        // Any remaining non-reference sketch with an unrecognized title maps to the first unused wall.
        val unused = Wall.entries.filter { it !in named }.toMutableList()
        for (r in valid) {
            if (wallFor(r.title) != null || unused.isEmpty()) continue
            val w = unused.first()
            val ws = wallSketch(r, w, fallback.wallLength(w), fallback.height) ?: continue
            named[w] = listOf(ws)
            unused.removeAt(0)
        }
        return named
    }

    /** The sketch that drives each wall: the most recently edited one. */
    fun pickWalls(reqs: List<RequirementEntity>, fallback: RoomDesign = RoomDesign()): List<WallSketch> =
        wallGroups(reqs, fallback).values.map { it.first() }

    suspend fun wallSketches(repo: Repository, areaId: Long): List<WallSketch> = pickWalls(repo.listRequirements(areaId))

    /** Where [s] sits on the wall in mm; typed sizes and gap lines win over the drawn geometry. */
    fun placement(ws: WallSketch, s: ShapeEl): Placement {
        val kx = ws.lengthMm / ws.pxW
        val ky = ws.heightMm / ws.pxH
        val hb = ws.hb
        val sb = Geometry.bounds(s.points)
        val w = (measured(s, true) ?: ((sb[2] - sb[0]) * kx)).coerceIn(50f, ws.lengthMm)
        val h = (measured(s, false) ?: ((sb[3] - sb[1]) * ky)).coerceIn(50f, ws.heightMm)
        val gaps = ws.drawing.elements.filterIsInstance<DimensionEl>().filter { it.ownerShapeId == s.id && it.size != null }
        val tolX = ws.pxW * 0.02f + 1f
        val tolY = ws.pxH * 0.02f + 1f
        fun gap(pred: (DimensionEl) -> Boolean) = gaps.firstOrNull(pred)?.size?.toMillimetres()?.toFloat()
        fun horiz(g: DimensionEl) = isHorizontal(g.a, g.b)
        val left = gap { horiz(it) && abs(min(it.a.x, it.b.x) - hb[0]) <= tolX }
            ?: gap { horiz(it) && abs(max(it.a.x, it.b.x) - hb[2]) <= tolX }?.let { ws.lengthMm - it - w }
            ?: ((sb[0] - hb[0]) * kx)
        val bottom = gap { !horiz(it) && abs(max(it.a.y, it.b.y) - hb[3]) <= tolY }
            ?: gap { !horiz(it) && abs(min(it.a.y, it.b.y) - hb[1]) <= tolY }?.let { ws.heightMm - it - h }
            ?: ((hb[3] - sb[3]) * ky)
        return Placement(
            left.coerceIn(0f, max(0f, ws.lengthMm - w)), w,
            bottom.coerceIn(0f, max(0f, ws.heightMm - h)), h,
        )
    }

    private fun defaultDepth(k: FurnitureKind) = k.depth

    /**
     * Rebuilds [current] from the wall sketches: room size from the measured walls, and every labelled box as a
     * door, window or piece of furniture. Items added only in 3D (not yet on a sketch) are kept.
     */
    fun derive(walls: List<WallSketch>, current: RoomDesign): RoomDesign {
        if (walls.isEmpty()) return current
        val byWall = walls.associateBy { it.wall }
        val width = (byWall[Wall.BACK]?.lengthMm ?: byWall[Wall.FRONT]?.lengthMm ?: current.width).coerceIn(1200f, 15000f)
        val depth = (byWall[Wall.LEFT]?.lengthMm ?: byWall[Wall.RIGHT]?.lengthMm ?: current.depth).coerceIn(1200f, 15000f)
        val height = walls.maxOf { it.heightMm }.coerceIn(2100f, 6000f)
        val prev = current.items.associateBy { it.id }
        val items = mutableListOf<DesignItem>()
        val openings = mutableListOf<Opening>()
        for (ws in walls) {
            val wl = if (ws.wall.alongX) width else depth
            val sx = wl / ws.lengthMm
            for (s in ws.inner) {
                val p = placement(ws, s)
                val len = (p.width * sx).coerceIn(50f, wl)
                val left = (p.left * sx).coerceIn(0f, max(0f, wl - len))
                val offset = if (ws.wall.leftIsLow) left else wl - left - len
                val h = min(p.height, height)
                val elevation = p.bottom.coerceIn(0f, max(0f, height - h))
                val label = ws.labelOf(s).trim()
                val opening = if (parseKind(label) == null) parseOpening(label) else null
                if (opening != null) {
                    openings += Opening(id = s.id, kind = opening, wall = ws.wall, offset = offset, width = len, height = h, sill = elevation)
                } else {
                    val kind = parseKind(label) ?: FurnitureKind.CUSTOM
                    val old = prev[s.id]
                    items += DesignItem(
                        id = s.id, kind = kind, wall = ws.wall, offset = offset, length = len,
                        depth = old?.depth ?: defaultDepth(kind), height = h, elevation = elevation,
                        finish = old?.finish ?: kind.defaultFinish, style = old?.style, fromSketch = true,
                        customColor = old?.customColor,
                        name = label.takeIf { it.isNotEmpty() && (kind == FurnitureKind.CUSTOM || kind == FurnitureKind.WALLPAPER) } ?: old?.name,
                        outline = outlineOf(s),
                        imagePath = old?.imagePath,
                    )
                }
            }
        }
        val derivedIds = items.map { it.id }.toSet()
        val kept = current.items.filter { it.id !in derivedIds && (!it.fromSketch || it.wall !in byWall) }
        val keptOpenings = current.openings.filter { it.wall !in byWall }
        val ordered = current.items.mapNotNull { old -> items.firstOrNull { it.id == old.id } ?: kept.firstOrNull { it.id == old.id } } +
            items.filter { n -> current.items.none { it.id == n.id } }
        val next = current.copy(width = width, depth = depth, height = height, items = ordered, openings = keptOpenings + openings)
        return DesignPlanner.clampToRoom(next)
    }

    fun measurement(mm: Float, unit: LengthUnit): Measurement = FloorPlan.measurement(mm, unit)

    private fun gapLines(shapeId: String, sb: FloatArray, hb: FloatArray, kx: Float, ky: Float, unit: LengthUnit): List<Element> {
        val cx = sb[0] + (sb[2] - sb[0]) * 0.25f
        val cy = sb[1] + (sb[3] - sb[1]) * 0.25f
        val minGap = 6f
        return buildList {
            if (sb[1] - hb[1] > minGap) add(DimensionEl(a = Pt(cx, hb[1]), b = Pt(cx, sb[1]), size = measurement((sb[1] - hb[1]) / ky, unit), ownerShapeId = shapeId))
            if (hb[3] - sb[3] > minGap) add(DimensionEl(a = Pt(cx, sb[3]), b = Pt(cx, hb[3]), size = measurement((hb[3] - sb[3]) / ky, unit), ownerShapeId = shapeId))
            if (sb[0] - hb[0] > minGap) add(DimensionEl(a = Pt(hb[0], cy), b = Pt(sb[0], cy), size = measurement((sb[0] - hb[0]) / kx, unit), ownerShapeId = shapeId))
            if (hb[2] - sb[2] > minGap) add(DimensionEl(a = Pt(sb[2], cy), b = Pt(hb[2], cy), size = measurement((hb[2] - sb[2]) / kx, unit), ownerShapeId = shapeId))
        }
    }

    /** Sets every measured horizontal (or vertical) edge of [s] to [mm], or the first such edge when none is measured. */
    private fun withSize(s: ShapeEl, horizontal: Boolean, mm: Float, unit: LengthUnit): ShapeEl {
        val current = measured(s, horizontal)
        if (current != null && abs(current - mm) <= 2f) return s
        val edges = (0 until s.edgeCount).filter { val (a, b) = s.edge(it); isHorizontal(a, b) == horizontal }
        if (edges.isEmpty()) return s
        val measuredEdges = edges.filter { it in s.edgeSizes }.ifEmpty { listOf(edges.first()) }
        return s.copy(edgeSizes = s.edgeSizes + measuredEdges.associateWith { measurement(mm, unit) })
    }

    private data class Target(val id: String, val label: String, val wall: Wall, val offset: Float, val length: Float, val bottom: Float, val height: Float)

    /**
     * Writes the 3D design's furniture, doors and windows on [ws]'s wall back into its sketch: boxes are moved /
     * resized to the 3D positions with fresh sizes and gap lines, new 3D items get a labelled box, and boxes of
     * items that were deleted in 3D or moved to another wall are removed. Untouched boxes stay exactly as drawn.
     * With [prune], any door / window / furniture box that isn't in the design is removed too.
     */
    fun writeBack(ws: WallSketch, d: RoomDesign, removedIds: Set<String>, unit: LengthUnit, prune: Boolean = false): Drawing {
        val wl = d.wallLength(ws.wall)
        val host = withSize(withSize(ws.host, true, wl, unit), false, d.height, unit)
        val hostChanged = host != ws.host
        val ws2 = WallSketch(ws.requirement, ws.wall, ws.drawing.copy(elements = ws.drawing.elements.map { if (it.id == host.id) host else it }), host, wl, d.height)
        val kx = ws2.pxW / wl
        val ky = ws2.pxH / d.height
        val hb = ws2.hb

        val targets = d.items.filter { it.wall == ws.wall }.map { Target(it.id, it.displayName, it.wall, it.offset, it.length, it.elevation, it.height) } +
            d.openings.filter { it.wall == ws.wall }.map { Target(it.id, it.kind.label, it.wall, it.offset, it.width, it.sill, it.height) }
        val otherWallIds = (d.items.filter { it.wall != ws.wall }.map { it.id } + d.openings.filter { it.wall != ws.wall }.map { it.id }).toSet()
        val designIds = d.items.map { it.id }.toSet() + d.openings.map { it.id }
        val orphans = if (prune) ws.inner.filter { ws.labelOf(it).isNotBlank() && it.id !in designIds }.map { it.id } else emptyList()
        val drop = removedIds + otherWallIds + orphans

        var elements = ws2.drawing.elements.filterNot { el ->
            el.id in drop || (el is DimensionEl && el.ownerShapeId != null && el.ownerShapeId in drop)
        }
        for (t in targets) {
            val left = if (ws.wall.leftIsLow) t.offset else wl - t.offset - t.length
            val existing = elements.firstOrNull { it.id == t.id } as? ShapeEl
            if (existing != null && !hostChanged) {
                val p = placement(ws2, existing)
                if (abs(p.left - left) <= 3f && abs(p.width - t.length) <= 3f && abs(p.bottom - t.bottom) <= 3f && abs(p.height - t.height) <= 3f) continue
            }
            val x1 = hb[0] + left * kx
            val y2 = hb[3] - t.bottom * ky
            val y1 = y2 - t.height * ky
            val x2 = x1 + t.length * kx
            // A custom outline (triangle, star...) is moved / scaled into the new spot instead of becoming a box.
            val outline = existing?.let { outlineOf(it) }
            val pts = outline?.chunked(2)?.map { (fx, fy) -> Pt(x1 + fx * (x2 - x1), y1 + fy * (y2 - y1)) }
                ?: Geometry.rect(Pt(x1, y1), Pt(x2, y2))
            val shape = ShapeEl(
                id = t.id, points = pts, closed = true, label = existing?.label ?: t.label,
                edgeSizes = if (outline != null) emptyMap() else mapOf(0 to measurement(t.length, unit), 1 to measurement(t.height, unit)),
            )
            val sb = Geometry.bounds(pts)
            elements = elements.filterNot { it.id == t.id || (it is DimensionEl && it.ownerShapeId == t.id) } +
                shape + gapLines(t.id, sb, hb, kx, ky, unit)
        }
        return ws2.drawing.copy(elements = elements)
    }

    /** A blank elevation sketch of [wall] with the wall outline and every door / window / item on it. */
    fun newWallDrawing(wall: Wall, d: RoomDesign, unit: LengthUnit): Drawing {
        val wl = d.wallLength(wall)
        val pageW = Drawing.BLANK_WIDTH
        val pageH = Drawing.BLANK_HEIGHT
        val margin = 90f
        val k = min((pageW - 2 * margin) / wl, (pageH * 0.6f) / d.height)
        val w = wl * k
        val h = d.height * k
        val x1 = (pageW - w) / 2
        val y1 = (pageH - h) / 2
        val host = ShapeEl(
            points = Geometry.rect(Pt(x1, y1), Pt(x1 + w, y1 + h)), closed = true, label = "Wall",
            edgeSizes = mapOf(0 to measurement(wl, unit), 1 to measurement(d.height, unit)),
        )
        val base = Drawing(elements = listOf(host))
        val ws = WallSketch(RequirementEntity(areaId = 0, title = titleFor(wall)), wall, base, host, wl, d.height)
        return writeBack(ws, d, emptySet(), unit)
    }

    /**
     * Writes [d] into the sketches of each wall: the driving sketch keeps any box it has, and the other sketches of
     * the same wall (with a drawn wall outline) are brought fully in line. Returns the walls that have a sketch.
     */
    fun pushPlan(groups: Map<Wall, List<WallSketch>>, d: RoomDesign, removedIds: Set<String>, unit: LengthUnit, skip: Set<Long> = emptySet()): List<Pair<RequirementEntity, Drawing>> =
        groups.values.flatMap { list ->
            list.mapIndexedNotNull { i, ws ->
                if (ws.requirement.id in skip) return@mapIndexedNotNull null
                if (i > 0 && ws.host.id == PAGE_HOST) return@mapIndexedNotNull null
                val updated = writeBack(ws, d, removedIds, unit, prune = i > 0)
                if (updated != ws.drawing) ws.requirement to updated else null
            }
        }

    suspend fun pushToSketches(repo: Repository, areaId: Long, d: RoomDesign, removedIds: Set<String>, unit: LengthUnit): Set<Wall> {
        val groups = wallGroups(repo.listRequirements(areaId), d)
        for ((r, drawing) in pushPlan(groups, d, removedIds, unit)) repo.updateRequirement(r.copy(drawingJson = drawing.toJson()))
        return groups.keys
    }

    /**
     * Adds a room of the given size: its 3D design ([lengthMm] along the back / front walls, [widthMm] along the
     * left / right walls) and a measured elevation sketch for each of the four walls, already linked to the 3D.
     */
    suspend fun createRoom(repo: Repository, projectId: Long, name: String, lengthMm: Float, widthMm: Float, heightMm: Float?, unit: LengthUnit): Long {
        val id = repo.addArea(projectId, name.trim())
        val design = RoomDesign(
            width = lengthMm.coerceIn(1200f, 15000f),
            depth = widthMm.coerceIn(1200f, 15000f),
            height = (heightMm ?: RoomDesign().height).coerceIn(2100f, 6000f),
        )
        repo.getArea(id)?.let { repo.updateArea(it.copy(design = design.toJson())) }
        for (wall in Wall.entries) {
            repo.insertRequirement(RequirementEntity(areaId = id, title = titleFor(wall), drawingJson = newWallDrawing(wall, design, unit).toJson()))
        }
        return id
    }

    /**
     * Sketch → 3D, whether or not the design screen is open: rebuilds the room's saved design from the most recently
     * edited sketch of each wall and lines the room's other sketches of those walls up with it.
     */
    suspend fun pullFromSketches(repo: Repository, areaId: Long, unit: LengthUnit): RoomDesign? {
        val area = repo.getArea(areaId) ?: return null
        val current = RoomDesign.fromJson(area.design) ?: RoomDesign()
        val groups = wallGroups(repo.listRequirements(areaId), current)
        if (groups.isEmpty()) return current
        val next = derive(groups.values.map { it.first() }, current)
        if (next != current) repo.updateArea(area.copy(design = next.toJson()))
        val removed = (current.items.map { it.id } + current.openings.map { it.id }).toSet() -
            (next.items.map { it.id } + next.openings.map { it.id }).toSet()
        val drivers = groups.values.map { it.first().requirement.id }.toSet()
        for ((r, drawing) in pushPlan(groups, next, removed, unit, skip = drivers)) {
            repo.updateRequirement(r.copy(drawingJson = drawing.toJson()))
        }
        return next
    }
}
