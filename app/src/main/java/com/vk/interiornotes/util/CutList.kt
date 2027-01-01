package com.vk.interiornotes.util

import com.vk.interiornotes.design.DesignItem
import com.vk.interiornotes.design.FurnitureKind
import com.vk.interiornotes.design.RoomDesign
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** One board size to cut: [lengthMm] × [widthMm], [qty] pieces, in 18 mm ply unless [back] (8 mm back panel). */
data class Panel(
    val room: String,
    val unit: String,
    val part: String,
    val lengthMm: Int,
    val widthMm: Int,
    val qty: Int,
    val back: Boolean = false,
    val shutter: Boolean = false,
) {
    val sqft: Double get() = qty * lengthMm * widthMm / (304.8 * 304.8)
}

data class CutList(
    val panels: List<Panel>,
    val boardSheets: Int,
    val backSheets: Int,
    val laminateSheets: Int,
    val edgeBandM: Int,
    val hinges: Int,
    val handles: Int,
    val channels: Int,
) {
    val isEmpty: Boolean get() = panels.isEmpty()
    val boardSqft: Double get() = panels.filterNot { it.back }.sumOf { it.sqft }
    val backSqft: Double get() = panels.filter { it.back }.sumOf { it.sqft }

    fun toText(projectName: String): String = buildString {
        append("*Cut list – ").append(projectName).append("*\n")
        append("Sizes in mm (length × width). 18 mm ply unless marked back (8 mm).\n")
        panels.groupBy { it.room to it.unit }.forEach { (key, ps) ->
            append("\n*").append(key.first).append(" – ").append(key.second).append("*\n")
            ps.forEach { p ->
                append("• ").append(p.part).append(": ").append(p.lengthMm).append(" × ").append(p.widthMm)
                    .append(" × ").append(p.qty).append(if (p.back) " (8 mm)" else "").append('\n')
            }
        }
        append("\n*Material (incl. ~10% wastage)*\n")
        append("• 18 mm ply 8×4: ").append(boardSheets).append(" sheets (%.0f sq.ft)\n".format(boardSqft))
        append("• 8 mm back ply 8×4: ").append(backSheets).append(" sheets (%.0f sq.ft)\n".format(backSqft))
        append("• Laminate 8×4: ").append(laminateSheets).append(" sheets\n")
        append("• Edge banding: ").append(edgeBandM).append(" m\n")
        append("• Hinges: ").append(hinges).append(" • Handles: ").append(handles)
        if (channels > 0) append(" • Drawer channels: ").append(channels).append(" pairs")
        append('\n')
    }

    companion object {
        private const val T = 18
        private const val SHEET_SQFT = 32.0
        private const val WASTAGE = 1.10

        /** Units without shutters (open shelving). */
        /** No board shutters: open units, plus units fronted by a rolling shutter or aluminium profile-glass doors. */
        private val OPEN = setOf(FurnitureKind.BOOKSHELF, FurnitureKind.WINDOW_SEATING, FurnitureKind.ROLLER_SHUTTER, FurnitureKind.PROFILE_GLASS)
        /** Bought or decorative items: no carpentry panels. */
        private val SKIP = setOf(FurnitureKind.MIRROR, FurnitureKind.SOFA, FurnitureKind.POOJA_BELL)

        fun from(rooms: List<Pair<String, RoomDesign>>): CutList {
            val panels = mutableListOf<Panel>()
            var hinges = 0
            var handles = 0
            var channels = 0
            var edge = 0.0
            for ((room, design) in rooms) {
                for (item in design.items) {
                    if (item.kind in SKIP) continue
                    val r = panelsFor(room, item)
                    panels += r.panels
                    hinges += r.hinges
                    handles += r.handles
                    channels += r.channels
                    edge += r.edgeMm
                }
            }
            val board = panels.filterNot { it.back }.sumOf { it.sqft }
            val back = panels.filter { it.back }.sumOf { it.sqft }
            val laminate = panels.filter { it.shutter }.sumOf { it.sqft } * 2 + panels.filterNot { it.back || it.shutter }.sumOf { it.sqft } * 0.5
            fun sheets(sqft: Double) = if (sqft <= 0.0) 0 else ceil(sqft * WASTAGE / SHEET_SQFT).toInt()
            return CutList(
                panels = panels,
                boardSheets = sheets(board),
                backSheets = sheets(back),
                laminateSheets = sheets(laminate),
                edgeBandM = (edge * WASTAGE / 1000.0).roundToInt(),
                hinges = hinges,
                handles = handles,
                channels = channels,
            )
        }

        private class ItemPanels(val panels: List<Panel>, val hinges: Int, val handles: Int, val channels: Int, val edgeMm: Double)

        private fun panelsFor(room: String, i: DesignItem): ItemPanels {
            val l = i.length.roundToInt()
            val d = i.depth.roundToInt()
            val h = i.height.roundToInt()
            val name = i.displayName
            val out = mutableListOf<Panel>()
            fun add(part: String, a: Int, b: Int, qty: Int, back: Boolean = false, shutter: Boolean = false) {
                if (a > 0 && b > 0 && qty > 0) out += Panel(room, name, part, max(a, b), minOf(a, b), qty, back, shutter)
            }
            when (i.kind) {
                FurnitureKind.WALL_PANEL -> {
                    add("Panel", l, h, 1)
                    return ItemPanels(out, 0, 0, 0, 2.0 * (l + h))
                }
                FurnitureKind.POOJA_THALI -> {
                    add("Shelf", l, d, 1)
                    return ItemPanels(out, 0, 0, 0, l.toDouble())
                }
                FurnitureKind.STUDY_TABLE -> {
                    add("Top", l, d, 1)
                    add("Side", h - T, d, 2)
                    add("Modesty", l - 2 * T, 300, 1)
                    add("Drawer front", 450, 150, 1, shutter = true)
                    return ItemPanels(out, 0, 1, 1, l + 2.0 * d + 2.0 * (h - T))
                }
                FurnitureKind.BED -> {
                    add("Top / platform", l, d, 1)
                    add("Side rail", d, h, 2)
                    add("End rail", l - 2 * T, h, 2)
                    add("Headboard", l, 900, 1)
                    return ItemPanels(out, 0, 0, 0, 2.0 * (l + d) + 2.0 * l)
                }
                else -> Unit
            }
            // Box carcass: wardrobes, lofts, crockery, TV unit, shoe rack, kitchen base, custom units...
            val inner = l - 2 * T
            add("Side", h, d, 2)
            add("Top / bottom", inner, d, 2)
            add("Back", l, h, 1, back = true)
            val bays = if (l > 1000) ceil(l / 900.0).toInt() else 1
            add("Partition", h - 2 * T, d - 20, bays - 1)
            val shelvesPerBay = max(0, h / 400 - 1)
            val bayWidth = (inner - (bays - 1) * T) / bays
            add("Shelf", bayWidth, d - 20, shelvesPerBay * bays)
            var hinges = 0
            var handles = 0
            var edge = 2.0 * h + 2.0 * inner + (bays - 1) * (h - 2.0 * T) + shelvesPerBay * bays * bayWidth.toDouble()
            if (i.kind !in OPEN) {
                val doors = max(1, ceil(l / 600.0).toInt())
                val dw = l / doors - 3
                val dh = h - 3
                add("Shutter", dw, dh, doors, shutter = true)
                hinges = doors * when { dh <= 900 -> 2; dh <= 1500 -> 3; else -> 4 }
                handles = doors
                edge += doors * 2.0 * (dw + dh)
            }
            return ItemPanels(out, hinges, handles, 0, edge)
        }
    }
}
