package com.vk.interiornotes.util

import com.vk.interiornotes.sketch.DimensionEl
import com.vk.interiornotes.sketch.Drawing
import com.vk.interiornotes.sketch.InkEl
import com.vk.interiornotes.sketch.MarkerEl
import com.vk.interiornotes.sketch.Pt
import com.vk.interiornotes.sketch.ShapeEl
import com.vk.interiornotes.sketch.TextEl
import com.vk.interiornotes.sketch.mmPerUnit
import java.util.Locale
import kotlin.math.max

/**
 * Writes a sketch as DXF (AutoCAD / SketchUp) or SVG in millimetres. The scale comes from the sizes typed on
 * the drawing, so redraw shapes to scale first for accurate CAD output.
 */
object CadExporter {

    class Result(val content: String, val scaled: Boolean)

    private data class Seg(val a: Pt, val b: Pt, val layer: String)
    private data class Label(val at: Pt, val text: String, val layer: String, val big: Boolean = false)
    private data class Ring(val at: Pt, val r: Double, val layer: String)

    private class Scene(val segs: List<Seg>, val labels: List<Label>, val rings: List<Ring>, val s: Double, val w: Double, val h: Double)

    private fun scene(d: Drawing): Scene {
        val scaleMm = d.mmPerUnit()
        val s = scaleMm ?: 1.0
        val segs = mutableListOf<Seg>()
        val labels = mutableListOf<Label>()
        val rings = mutableListOf<Ring>()
        for (el in d.elements) {
            when (el) {
                is ShapeEl -> {
                    for (i in 0 until el.edgeCount) {
                        val (a, b) = el.edge(i)
                        segs += Seg(a, b, "WALLS")
                        el.edgeSizes[i]?.let { m ->
                            labels += Label(Pt((a.x + b.x) / 2, (a.y + b.y) / 2), m.display(), "SIZES")
                        }
                    }
                    if (el.label.isNotBlank() && el.points.isNotEmpty()) {
                        val cx = el.points.map { it.x }.average().toFloat()
                        val cy = el.points.map { it.y }.average().toFloat()
                        val area = el.areaSqFt()?.let { " (%.1f sq.ft)".format(Locale.US, it) } ?: ""
                        labels += Label(Pt(cx, cy), el.label + area, "LABELS", big = true)
                    }
                }
                is DimensionEl -> {
                    segs += Seg(el.a, el.b, "SIZES")
                    el.size?.let { labels += Label(Pt((el.a.x + el.b.x) / 2, (el.a.y + el.b.y) / 2), it.display(), "SIZES") }
                }
                is TextEl -> labels += Label(el.at, el.text, "NOTES")
                is InkEl -> el.points.zipWithNext().forEach { (a, b) -> segs += Seg(a, b, "PEN") }
                is MarkerEl -> {
                    rings += Ring(el.at, 0.0, "MARKERS")
                    val txt = el.type.code + if (el.note.isNotBlank()) " ${el.note}" else ""
                    labels += Label(el.at, txt, "MARKERS")
                }
            }
        }
        return Scene(segs, labels, rings, s, d.width * s, d.height * s)
    }

    fun dxf(d: Drawing): Result {
        val sc = scene(d)
        val textH = max(sc.w, sc.h) / 70.0
        val sb = StringBuilder()
        fun g(code: Int, v: Any) { sb.append(code).append('\n').append(v).append('\n') }
        fun x(p: Pt) = fmt(p.x * sc.s)
        fun y(p: Pt) = fmt(sc.h - p.y * sc.s)
        g(0, "SECTION"); g(2, "HEADER"); g(9, "\$INSUNITS"); g(70, 4); g(0, "ENDSEC")
        g(0, "SECTION"); g(2, "ENTITIES")
        for (seg in sc.segs) {
            g(0, "LINE"); g(8, seg.layer)
            g(10, x(seg.a)); g(20, y(seg.a)); g(30, 0)
            g(11, x(seg.b)); g(21, y(seg.b)); g(31, 0)
        }
        for (r in sc.rings) {
            g(0, "CIRCLE"); g(8, r.layer); g(10, x(r.at)); g(20, y(r.at)); g(30, 0); g(40, fmt(textH * 1.2))
        }
        for (l in sc.labels) {
            g(0, "TEXT"); g(8, l.layer)
            g(10, x(l.at)); g(20, y(l.at)); g(30, 0)
            g(40, fmt(if (l.big) textH * 1.3 else textH))
            g(1, l.text.replace('\n', ' '))
            g(72, 1); g(73, 2)
            g(11, x(l.at)); g(21, y(l.at)); g(31, 0)
        }
        g(0, "ENDSEC"); g(0, "EOF")
        return Result(sb.toString(), d.mmPerUnit() != null)
    }

    fun svg(d: Drawing): Result {
        val sc = scene(d)
        val textH = max(sc.w, sc.h) / 60.0
        val stroke = max(sc.w, sc.h) / 400.0
        val colors = mapOf("WALLS" to "#1F3A5F", "SIZES" to "#E8590C", "PEN" to "#C92A2A", "MARKERS" to "#1971C2",
            "NOTES" to "#212529", "LABELS" to "#1F3A5F")
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        sb.append("""<svg xmlns="http://www.w3.org/2000/svg" width="${fmt(sc.w)}mm" height="${fmt(sc.h)}mm" viewBox="0 0 ${fmt(sc.w)} ${fmt(sc.h)}">""").append('\n')
        sb.append("""<rect width="100%" height="100%" fill="white"/>""").append('\n')
        for (seg in sc.segs) {
            val w = if (seg.layer == "WALLS") stroke * 1.5 else stroke
            sb.append("""<line x1="${fmt(seg.a.x * sc.s)}" y1="${fmt(seg.a.y * sc.s)}" x2="${fmt(seg.b.x * sc.s)}" y2="${fmt(seg.b.y * sc.s)}" stroke="${colors[seg.layer]}" stroke-width="${fmt(w)}" stroke-linecap="round"/>""").append('\n')
        }
        for (r in sc.rings) {
            sb.append("""<circle cx="${fmt(r.at.x * sc.s)}" cy="${fmt(r.at.y * sc.s)}" r="${fmt(textH * 1.2)}" fill="none" stroke="${colors[r.layer]}" stroke-width="${fmt(stroke)}"/>""").append('\n')
        }
        for (l in sc.labels) {
            val size = if (l.big) textH * 1.3 else textH
            sb.append("""<text x="${fmt(l.at.x * sc.s)}" y="${fmt(l.at.y * sc.s)}" font-family="sans-serif" font-size="${fmt(size)}" fill="${colors[l.layer]}" text-anchor="middle" dominant-baseline="middle" stroke="white" stroke-width="${fmt(size / 6)}" paint-order="stroke">${esc(l.text)}</text>""").append('\n')
        }
        sb.append("</svg>\n")
        return Result(sb.toString(), d.mmPerUnit() != null)
    }

    private fun fmt(v: Double) = String.format(Locale.US, "%.2f", v)
    private fun fmt(v: Float) = fmt(v.toDouble())
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
