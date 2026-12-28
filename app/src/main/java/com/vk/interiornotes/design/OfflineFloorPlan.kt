package com.vk.interiornotes.design

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Fully offline floor-plan parser: combines on-device OCR text boxes ([PlanOcr.TextBox]) with wall / gap / swing-arc
 * pixel analysis ([PlanVision.Mask]) to extract rooms, sizes, open sides, doors and windows without any cloud AI.
 */
object OfflineFloorPlan {

    private val SIDES = listOf("top", "right", "bottom", "left")

    private val ROOM_WORDS = listOf(
        "bedroom", "bed room", "m.bed", "m bed", "c.bed", "g.bed", "master bed", "guest bed", "kids bed",
        "living", "dining", "drawing", "hall", "lounge", "family",
        "kitchen", "pantry", "utility", "wash", "store",
        "toilet", "bath", "w.c", "wc", "powder", "restroom", "attached",
        "balcony", "sitout", "sit out", "verandah", "veranda", "deck", "terrace", "lawn", "garden",
        "pooja", "puja", "prayer", "mandir",
        "foyer", "entry", "entrance", "lobby", "passage", "corridor",
        "study", "office", "work", "dress", "dressing", "wardrobe", "walk-in", "closet", "servant", "maid",
    )

    private val SKIP_WORDS = listOf(
        "floor plan", "typical", "north", "scale", "sq.ft", "sqft", "sq.m", "carpet", "built up", "super built",
        "lift", "elevator", "staircase", "stair", "duct", "shaft", "ots", "o.t.s", "void", "parking", "road",
        "flat no", "unit", "bhk", "tower", "block", "legend", "note:", "all dimensions",
    )

    private data class Seed(
        val name: String,
        val printed: String,
        val sizeMm: Pair<Float, Float>?,
        val cx: Float,
        val cy: Float,
    )

    /**
     * Parses a floor plan offline from its [mask] and OCR [texts] (coordinates in [imageW] x [imageH] pixels).
     * Returns rooms ready for [com.vk.interiornotes.ui.project.FloorPlanReview].
     */
    fun parse(mask: PlanVision.Mask, imageW: Float, imageH: Float, texts: List<PlanOcr.TextBox>): List<FloorPlan.Room> {
        if (imageW <= 0f || imageH <= 0f) return emptyList()
        val seeds = findSeeds(texts, imageW, imageH)
        if (seeds.isEmpty()) return emptyList()

        val sx = mask.w / imageW
        val sy = mask.h / imageH

        // 1. Find each room's wall-bounded box in mask pixels.
        val rawBoxes = seeds.map { s -> findRoomBox(mask, s.cx * sx, s.cy * sy) }

        // 2. Estimate the plan's median scale (mm per mask pixel) from rooms with printed sizes.
        val scales = seeds.mapIndexedNotNull { i, s ->
            val sz = s.sizeMm ?: return@mapIndexedNotNull null
            val b = rawBoxes[i]
            val bw = b[2] - b[0]; val bh = b[3] - b[1]
            if (bw < 12f || bh < 12f) null else sqrt((sz.first * sz.second) / (bw * bh))
        }.sorted()
        val medianScale = scales.getOrNull(scales.size / 2) ?: run {
            // If no printed sizes were readable, derive a proportional scale from the median room box (~3200 mm)
            // so toilets and utility rooms stay proportionally smaller than bedrooms and living areas.
            val spans = rawBoxes.map { max(it[2] - it[0], it[3] - it[1]) }.filter { it >= 12f }.sorted()
            spans.getOrNull(spans.size / 2)?.let { 3200f / it }
        }

        // 3. Build rooms with sizes, open sides, and openings (doors + windows).
        val rooms = seeds.mapIndexed { i, s ->
            var b = rawBoxes[i]
            val bw = b[2] - b[0]; val bh = b[3] - b[1]
            val (wMm, dMm, estimated) = when {
                s.sizeMm != null -> {
                    val (w, d) = FloorPlan.assignSizes(s.sizeMm.first, s.sizeMm.second, bw, bh)
                    Triple(w, d, false)
                }
                medianScale != null -> Triple(bw * medianScale, bh * medianScale, true)
                else -> Triple(3000f, 3000f, true)
            }

            // If a room shot way past its printed size on an open side (e.g. Living -> Dining), trim gently.
            if (medianScale != null && s.sizeMm != null) {
                val expW = wMm / medianScale
                val expH = dMm / medianScale
                if (bw > expW * 1.45f) {
                    val cx = s.cx * sx
                    b = floatArrayOf(max(b[0], cx - expW / 2), b[1], min(b[2], cx + expW / 2), b[3])
                }
                if (bh > expH * 1.45f) {
                    val cy = s.cy * sy
                    b = floatArrayOf(b[0], max(b[1], cy - expH / 2), b[2], min(b[3], cy + expH / 2))
                }
            }

            val (openSides, openings) = walls(mask, b, wMm, dMm)

            FloorPlan.Room(
                name = cleanName(s.name),
                widthMm = wMm,
                depthMm = dMm,
                printed = s.printed,
                estimated = estimated,
                box = listOf(b[1] / mask.h * 1000f, b[0] / mask.w * 1000f, b[3] / mask.h * 1000f, b[2] / mask.w * 1000f),
                openings = openings,
                openSides = openSides,
            )
        }

        // 4. Share doors across walls between adjacent rooms (e.g. bedroom <-> attached toilet).
        return FloorPlan.shareDoors(rooms, imageW, imageH)
    }

    /** Open sides and the doors / windows (gaps in the wall lines) of a [wMm] x [dMm] room at [b] in mask pixels. */
    private fun walls(mask: PlanVision.Mask, b: FloatArray, wMm: Float, dMm: Float): Pair<List<String>, List<FloorPlan.PlanOpening>> {
        if (wMm <= 0f || dMm <= 0f || b[2] - b[0] < 4f || b[3] - b[1] < 4f) return emptyList<String>() to emptyList()
        val cover = SIDES.associateWith { PlanVision.sideCover(mask, b, it) }
        val walled = cover.count { it.value >= 0.45f }
        val openSides = SIDES.filter { side -> cover.getValue(side) < 0.2f && walled >= 2 }
        val kx = wMm / (b[2] - b[0])
        val ky = dMm / (b[3] - b[1])
        val openings = SIDES.filter { it !in openSides }.flatMap { side ->
            val horiz = side == "top" || side == "bottom"
            val k = if (horiz) kx else ky
            val sidePx = if (horiz) b[2] - b[0] else b[3] - b[1]
            val minPx = max(mask.minT * 2, (450f / k).toInt())
            val maxPx = max(minPx, min((sidePx * 0.75f).toInt(), (2600f / k).toInt()))
            val gaps = PlanVision.findGaps(mask, b, side, minPx, maxPx).mapNotNull { gap ->
                val widthMm = gap.length * k
                val type = when {
                    PlanVision.hasSwing(mask, b, gap) -> "door"
                    PlanVision.glassShare(mask, b, gap) >= 0.3f -> "window"
                    mask.brochure -> if (widthMm >= 600f) "door" else null
                    PlanVision.hasWindowLines(mask, b, gap) -> "window"
                    widthMm in 600f..1100f -> "door"
                    else -> "window"
                } ?: return@mapNotNull null
                FloorPlan.PlanOpening(type = type, side = side, offsetMm = gap.start * k, widthMm = widthMm)
            }
            val glass = PlanVision.glassRuns(mask, b, side, max(mask.minT * 3, (300f / k).toInt())).map { g ->
                FloorPlan.PlanOpening(type = "window", side = side, offsetMm = g.start * k, widthMm = g.length * k)
            }.filter { g -> gaps.none { it.offsetMm < g.offsetMm + g.widthMm && g.offsetMm < it.offsetMm + it.widthMm } }
            (gaps + glass).sortedBy { it.offsetMm }
        }
        return openSides to openings
    }

    /**
     * One room from a single tap inside it ([tapX], [tapY] in image pixels): scans outward to the enclosing walls,
     * snaps to their inner faces, then reads name, size, doors and windows inside.
     */
    fun roomFromTap(
        mask: PlanVision.Mask, imageW: Float, imageH: Float, tapX: Float, tapY: Float,
        texts: List<PlanOcr.TextBox>, mmPerPx: Float?, fallbackName: String,
    ): FloorPlan.Room? {
        val sx = mask.w / imageW
        val sy = mask.h / imageH
        val mb = findRoomBox(mask, tapX * sx, tapY * sy)
        val bw = mb[2] - mb[0]; val bh = mb[3] - mb[1]
        if (bw < mask.minT * 4 || bh < mask.minT * 4 || bw > mask.w * 0.85f || bh > mask.h * 0.85f) return null
        val ib = floatArrayOf(mb[0] / sx, mb[1] / sy, mb[2] / sx, mb[3] / sy)
        return roomFromBox(mask, imageW, imageH, ib, texts, mmPerPx, snap = false, fallbackName = fallbackName)
    }

    /**
     * One room from a box the user dragged on the plan ([box] = `[x0, y0, x1, y1]` in image pixels of an [imageW] x
     * [imageH] image). With [snap] the edges move to the nearest wall faces, but only a little, so beds and counters
     * inside can't pull them in. Name and size come from the text read inside the box; without a readable size,
     * [mmPerPx] (from the rooms already sized) estimates it, else it stays 0 for the user to type in.
     */
    fun roomFromBox(
        mask: PlanVision.Mask?, imageW: Float, imageH: Float, box: FloatArray,
        texts: List<PlanOcr.TextBox>, mmPerPx: Float?, snap: Boolean, fallbackName: String,
    ): FloorPlan.Room {
        val sx = (mask?.w ?: imageW.toInt()) / imageW
        val sy = (mask?.h ?: imageH.toInt()) / imageH
        var mb = floatArrayOf(min(box[0], box[2]) * sx, min(box[1], box[3]) * sy, max(box[0], box[2]) * sx, max(box[1], box[3]) * sy)
        if (snap && mask != null) mb = PlanVision.snapRoom(mask, mb, outward = 0.25f, inward = 0.25f)
        val ib = floatArrayOf(mb[0] / sx, mb[1] / sy, mb[2] / sx, mb[3] / sy)
        val bw = ib[2] - ib[0]
        val bh = ib[3] - ib[1]

        val inside = mergeSameLine(texts.filter { it.cx in ib[0]..ib[2] && it.cy in ib[1]..ib[3] })
        val sized = inside.firstNotNullOfOrNull { t ->
            FloorPlan.parsePrinted(t.text)?.takeIf { min(it.first, it.second) >= 600f && max(it.first, it.second) <= 20_000f }?.let { t.text to it }
        }
        val name = inside.firstOrNull { t -> ROOM_WORDS.any { it in t.text.lowercase() } }?.text
            ?.replace(Regex("""\d.*"""), "")?.trim()?.takeIf { it.length >= 2 }
            ?: fallbackName
        val (wMm, dMm, estimated) = when {
            sized != null -> FloorPlan.assignSizes(sized.second.first, sized.second.second, bw, bh).let { Triple(it.first, it.second, false) }
            mmPerPx != null && mmPerPx > 0f -> Triple(bw * mmPerPx, bh * mmPerPx, true)
            else -> Triple(0f, 0f, true)
        }
        val (openSides, openings) = if (mask != null) walls(mask, mb, wMm, dMm) else emptyList<String>() to emptyList()
        return FloorPlan.Room(
            name = cleanName(name),
            widthMm = wMm, depthMm = dMm,
            printed = sized?.first.orEmpty(),
            estimated = estimated,
            box = listOf(ib[1] / imageH * 1000f, ib[0] / imageW * 1000f, ib[3] / imageH * 1000f, ib[2] / imageW * 1000f),
            openings = openings,
            openSides = openSides,
        )
    }

    /** Merges OCR boxes that sit on the same horizontal line (e.g. `10'8"` + `X` + `10'0"`). */
    private fun mergeSameLine(raw: List<PlanOcr.TextBox>): List<PlanOcr.TextBox> {
        if (raw.size <= 1) return raw
        val lines = mutableListOf<MutableList<PlanOcr.TextBox>>()
        for (tb in raw.sortedBy { it.cy }) {
            val line = lines.firstOrNull { grp ->
                val ref = grp.first()
                abs(ref.cy - tb.cy) <= max(ref.h, tb.h) * 0.6f
            }
            if (line != null) line += tb else lines += mutableListOf(tb)
        }
        val out = mutableListOf<PlanOcr.TextBox>()
        for (line in lines) {
            for (tb in line.sortedBy { it.x0 }) {
                val prev = out.lastOrNull()
                if (prev != null &&
                    abs(prev.cy - tb.cy) <= max(prev.h, tb.h) * 0.6f &&
                    (tb.x0 - prev.x1) in -max(prev.h, tb.h) * 0.5f..max(prev.h, tb.h) * 2.5f
                ) {
                    out[out.lastIndex] = PlanOcr.TextBox(
                        text = "${prev.text} ${tb.text}",
                        x0 = min(prev.x0, tb.x0), y0 = min(prev.y0, tb.y0),
                        x1 = max(prev.x1, tb.x1), y1 = max(prev.y1, tb.y1),
                    )
                } else {
                    out += tb
                }
            }
        }
        return out
    }

    /** Pairs room-name text boxes with nearby printed-size text boxes to form room seeds. */
    private fun findSeeds(rawTexts: List<PlanOcr.TextBox>, imageW: Float, imageH: Float): List<Seed> {
        val texts = mergeSameLine(rawTexts)
        val used = BooleanArray(texts.size)
        val seeds = mutableListOf<Seed>()
        val maxDy = max(40f, imageH * 0.08f)
        val maxDx = max(60f, imageW * 0.14f)

        // Pass 1: every text box that contains a printed room size (e.g. "10'8\" X 10'0\"").
        texts.forEachIndexed { i, tb ->
            val sz = FloorPlan.parsePrinted(tb.text) ?: return@forEachIndexed
            if (min(sz.first, sz.second) < 600f || max(sz.first, sz.second) > 20_000f) return@forEachIndexed
            used[i] = true

            // Look for a room name directly above (or overlapping) this size line.
            val nameIdx = texts.indices.filter { j ->
                !used[j] && !isSkipped(texts[j].text) && FloorPlan.parsePrinted(texts[j].text) == null &&
                    texts[j].text.any { it.isLetter() } &&
                    abs(texts[j].cx - tb.cx) <= max(maxDx, max(tb.w, texts[j].w)) &&
                    (tb.y0 - texts[j].y1) in -tb.h..maxDy
            }.minByOrNull { j -> abs(tb.y0 - texts[j].y1) + abs(texts[j].cx - tb.cx) * 0.5f }

            val name = if (nameIdx != null) {
                used[nameIdx] = true
                texts[nameIdx].text
            } else {
                // Sometimes name and size are on the same OCR line: "BEDROOM 10'0\" X 12'0\""
                tb.text.replace(Regex("""\d.*"""), "").trim().ifBlank { "Room ${seeds.size + 1}" }
            }
            if (isSkipped(name)) return@forEachIndexed
            val cx = if (nameIdx != null) (tb.cx + texts[nameIdx].cx) / 2f else tb.cx
            val cy = if (nameIdx != null) (tb.cy + texts[nameIdx].cy) / 2f else tb.cy
            seeds += Seed(name, tb.text, sz, cx, cy)
        }

        // Pass 2: recognizable room-name labels that didn't have a readable printed size.
        texts.forEachIndexed { i, tb ->
            if (used[i] || isSkipped(tb.text)) return@forEachIndexed
            val lower = tb.text.lowercase()
            if (ROOM_WORDS.any { it in lower }) {
                used[i] = true
                seeds += Seed(tb.text, "", null, tb.cx, tb.cy)
            }
        }
        return seeds
    }

    private fun isSkipped(text: String): Boolean {
        val l = text.lowercase().trim()
        return l.length < 2 || SKIP_WORDS.any { it in l }
    }

    private fun cleanName(raw: String): String = raw.trim()
        .replace(Regex("""\s+"""), " ")
        .split(" ")
        .joinToString(" ") { w ->
            if (w.length <= 2) w.uppercase()
            else w.lowercase().replaceFirstChar { it.uppercase() }
        }

    /**
     * Casts outward from ([cx], [cy]) in mask pixels to find the enclosing vertical and horizontal walls, then snaps
     * all four edges to the inner wall faces via [PlanVision.snapRoom]. Uses a wide band so a door or window aligned
     * with the room label does not let the scan shoot past the wall.
     */
    private fun findRoomBox(mask: PlanVision.Mask, cx: Float, cy: Float): FloatArray {
        val x = cx.toInt().coerceIn(0, mask.w - 1)
        val y = cy.toInt().coerceIn(0, mask.h - 1)
        val bandY = max(24, (mask.h * 0.12f).toInt())
        val minSpan = max(mask.minT * 4, 16)

        fun vDensity(px: Int, ya: Int, yb: Int): Float {
            if (yb <= ya) return 0f
            var c = 0
            for (py in ya..yb) if (mask.vWall(px, py)) c++
            return c.toFloat() / (yb - ya + 1)
        }

        fun hDensity(py: Int, xa: Int, xb: Int): Float {
            if (xb <= xa) return 0f
            var c = 0
            for (px in xa..xb) if (mask.hWall(px, py)) c++
            return c.toFloat() / (xb - xa + 1)
        }

        val ya0 = max(0, y - bandY); val yb0 = min(mask.h - 1, y + bandY)
        var x0 = x - minSpan
        while (x0 > 0 && vDensity(x0, ya0, yb0) < 0.2f) x0--
        var x1 = x + minSpan
        while (x1 < mask.w - 1 && vDensity(x1, ya0, yb0) < 0.2f) x1++

        // Scan top/bottom across the full found width [x0, x1] so a centered window or door gap cannot be missed.
        var y0 = y - minSpan
        while (y0 > 0 && hDensity(y0, x0, x1) < 0.25f) y0--
        var y1 = y + minSpan
        while (y1 < mask.h - 1 && hDensity(y1, x0, x1) < 0.25f) y1++

        // Refine left/right across the full found height [y0, y1].
        var rx0 = x - minSpan
        while (rx0 > 0 && vDensity(rx0, y0, y1) < 0.25f) rx0--
        var rx1 = x + minSpan
        while (rx1 < mask.w - 1 && vDensity(rx1, y0, y1) < 0.25f) rx1++

        val raw = floatArrayOf(rx0.toFloat(), y0.toFloat(), rx1.toFloat(), y1.toFloat())
        return PlanVision.snapRoom(mask, raw)
    }
}
