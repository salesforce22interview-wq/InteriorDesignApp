package com.vk.interiornotes.ui.project

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BorderOuter
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.ui.common.FullScreenDialog
import com.vk.interiornotes.design.FloorPlan
import com.vk.interiornotes.design.isArchType
import com.vk.interiornotes.design.OfflineFloorPlan
import com.vk.interiornotes.design.PlanOcr
import com.vk.interiornotes.design.PlanVision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val SIDES = listOf("top", "right", "bottom", "left")
private fun letter(side: String) = when (side) { "top" -> "A"; "right" -> "B"; "bottom" -> "C"; else -> "D" }

internal class EditOpening(type: String, side: String, offsetMm: Float, widthMm: Float, heightMm: Float = 0f, sillMm: Float = -1f) {
    var type by mutableStateOf(type)
    var side by mutableStateOf(side)
    var offset by mutableFloatStateOf(offsetMm)
    var width by mutableFloatStateOf(widthMm)
    val isDoor get() = type.contains("door", true)
    val isArch get() = isArchType(type)
    val isWindow get() = !isDoor && !isArch
    private val floorLevel = type.contains("door", true) || isArchType(type)
    var height by mutableFloatStateOf(if (heightMm > 0f) heightMm else if (floorLevel) 2100f else 1200f)
    var sill by mutableFloatStateOf(if (sillMm >= 0f) sillMm else if (floorLevel) 0f else 900f)
    val label get() = when { isDoor -> "door"; isArch -> "arch"; else -> "window" }
}

internal class EditRoom(val original: FloorPlan.Room) {
    var include by mutableStateOf(true)
    var name by mutableStateOf(original.name)
    var length by mutableFloatStateOf(original.widthMm)
    var width by mutableFloatStateOf(original.depthMm)
    var height by mutableFloatStateOf(if (original.heightMm > 0f) original.heightMm else 2800f)
    var open by mutableStateOf(original.openSides.toSet())
    var box by mutableStateOf(original.box)
    /** Size guessed from the drawing, not printed on the plan or typed in. */
    var estimated by mutableStateOf(original.estimated)
    val openings = mutableStateListOf<EditOpening>().apply { addAll(edit(original.openings)) }

    fun sideLength(side: String) = if (side == "top" || side == "bottom") length else width

    /** New size; doors and windows keep their place on the drawing. */
    fun resize(newLength: Float, newWidth: Float) {
        val fx = if (length > 0f) newLength / length else 1f
        val fy = if (width > 0f) newWidth / width else 1f
        for (o in openings) {
            val f = if (o.side == "top" || o.side == "bottom") fx else fy
            o.offset *= f
            o.width *= f
        }
        length = newLength
        width = newWidth
    }

    fun toRoom() = original.copy(
        name = name.trim(), widthMm = length, depthMm = width, heightMm = height, openSides = open.toList(), box = box, estimated = estimated,
        openings = openings.filter { it.side !in open }.map {
            FloorPlan.PlanOpening(type = it.type, side = it.side, offsetMm = it.offset, widthMm = it.width, heightMm = it.height, sillMm = it.sill)
        },
    )
}

private fun edit(openings: List<FloorPlan.PlanOpening>) = openings.filter { it.side in SIDES }.map {
    EditOpening(
        when { it.type.contains("door", true) -> it.type.lowercase(); isArchType(it.type) -> "arch"; else -> "window" }, it.side, it.offsetMm, it.widthMm, it.heightMm, it.sillMm)
}

private val ROOM_NAMES = listOf("Bedroom", "Master Bedroom", "Living", "Dining", "Kitchen", "Toilet", "Balcony", "Utility", "Pooja", "Foyer", "Study")

private fun fmtLen(mm: Float, feet: Boolean) =
    if (mm <= 0f) "" else if (feet) "%.2f".format(mm / 304.8f).trimEnd('0').trimEnd('.') else mm.roundToInt().toString()

@Composable
private fun NumField(mm: Float, feet: Boolean, label: String, key: Any, modifier: Modifier, onChange: (Float) -> Unit) {
    var text by remember(key) { mutableStateOf(fmtLen(mm, feet)) }
    OutlinedTextField(
        text,
        { t -> text = t; t.trim().replace(',', '.').toFloatOrNull()?.let { v -> onChange(if (feet) v * 304.8f else v) } },
        label = { Text(label, maxLines = 1, softWrap = false) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier, textStyle = MaterialTheme.typography.bodyMedium,
    )
}

/** A titled card grouping one part of the room details. */
@Composable
private fun ReviewSection(icon: ImageVector, title: String, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Column(Modifier.padding(start = 8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (subtitle != null) {
                        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            content()
        }
    }
}

/** A short tinted hint: amber for a warning, neutral otherwise. */
@Composable
private fun InfoStrip(text: String, warn: Boolean) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (warn) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f) else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (warn) Icons.Filled.Warning else Icons.Filled.Info, null, Modifier.size(18.dp),
                tint = if (warn) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 8.dp),
                color = if (warn) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

/**
 * The plan with the rooms marked on it. The user drags a box around each room (it snaps to the walls, and the
 * room's doors, windows, open sides, name and printed size are read inside it), then fixes anything on the plan or
 * in the fields: drag doors / windows, edit sizes. Nothing is created until "Create".
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FloorPlanReview(
    imagePath: String, imageW: Int, imageH: Int, rooms: List<FloorPlan.Room>, feet: Boolean,
    mask: PlanVision.Mask?, texts: List<PlanOcr.TextBox>,
    onCancel: () -> Unit, onConfirm: (List<FloorPlan.Room>) -> Unit,
    onRetryWithAi: (() -> Unit)? = null,
    onRotate: ((List<FloorPlan.Room>) -> Unit)? = null,
) {
    val edits = remember(rooms) { mutableStateListOf<EditRoom>().apply { addAll(rooms.map(::EditRoom)) } }
    var drawing by remember(rooms) { mutableStateOf(rooms.isEmpty()) }
    var redraw by remember(rooms) { mutableStateOf<EditRoom?>(null) }
    var snap by remember { mutableStateOf(true) }
    var draft by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
    var selRoom by remember(rooms) { mutableIntStateOf(-1) }
    var selOpening by remember { mutableStateOf<EditOpening?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var canvas by remember { mutableStateOf(IntSize.Zero) }
    var moveCount by remember { mutableIntStateOf(0) }
    val unit = if (feet) "ft" else "mm"
    val image by produceState<ImageBitmap?>(null, imagePath, imageW, imageH) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(imagePath, o)
                var s = 1
                while (max(o.outWidth, o.outHeight) / (s * 2) >= 2000) s *= 2
                BitmapFactory.decodeFile(imagePath, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
            }.getOrNull()
        }
    }

    fun box(r: EditRoom): FloatArray? = r.box.takeIf { it.size >= 4 }?.let { b ->
        floatArrayOf(min(b[1], b[3]) / 1000f * imageW, min(b[0], b[2]) / 1000f * imageH, max(b[1], b[3]) / 1000f * imageW, max(b[0], b[2]) / 1000f * imageH)
    }

    /** Opening as a segment in image pixels: start, end. */
    fun segment(r: EditRoom, b: FloatArray, o: EditOpening): Pair<Offset, Offset> {
        val len = r.sideLength(o.side).takeIf { it > 0f } ?: 1f
        val f0 = (o.offset / len).coerceIn(0f, 1f)
        val f1 = ((o.offset + o.width) / len).coerceIn(0f, 1f)
        return when (o.side) {
            "top" -> Offset(b[0] + f0 * (b[2] - b[0]), b[1]) to Offset(b[0] + f1 * (b[2] - b[0]), b[1])
            "bottom" -> Offset(b[0] + f0 * (b[2] - b[0]), b[3]) to Offset(b[0] + f1 * (b[2] - b[0]), b[3])
            "left" -> Offset(b[0], b[1] + f0 * (b[3] - b[1])) to Offset(b[0], b[1] + f1 * (b[3] - b[1]))
            else -> Offset(b[2], b[1] + f0 * (b[3] - b[1])) to Offset(b[2], b[1] + f1 * (b[3] - b[1]))
        }
    }

    fun fit(): Triple<Float, Float, Float> {
        val f = min(canvas.width / imageW.toFloat(), canvas.height / imageH.toFloat())
        return Triple(f, (canvas.width - imageW * f) / 2, (canvas.height - imageH * f) / 2)
    }

    /** Screen position to image pixels, and the touch tolerance in image pixels. */
    fun toImage(pos: Offset): Pair<Offset, Float>? {
        val c = Offset(canvas.width / 2f, canvas.height / 2f)
        val p = (pos - c - pan) / zoom + c
        val (f, left, top) = fit()
        if (f <= 0f) return null
        return Offset((p.x - left) / f, (p.y - top) / f) to 18f / (f * zoom)
    }

    /** The opening drawn under [ip], the selected room's first. */
    fun openingAt(ip: Offset, tol: Float): Pair<Int, EditOpening>? {
        val order = edits.indices.sortedBy { if (it == selRoom) 0 else 1 }
        for (i in order) {
            val r = edits[i]
            val b = box(r) ?: continue
            for (o in r.openings) {
                if (o.side in r.open) continue
                val (a, e) = segment(r, b, o)
                val len2 = (e - a).getDistanceSquared()
                val t = if (len2 == 0f) 0f else (((ip - a).x * (e - a).x + (ip - a).y * (e - a).y) / len2).coerceIn(0f, 1f)
                val q = a + (e - a) * t
                if (hypot(ip.x - q.x, ip.y - q.y) <= tol) return i to o
            }
        }
        return null
    }

    /**
     * Puts [o] on the wall of [r] nearest to [ip] (only within [reach] when given), with the point [grip] mm from
     * the opening's start under [ip]. Returns false when no wall is near enough.
     */
    fun moveTo(r: EditRoom, o: EditOpening, ip: Offset, reach: Float?, grip: Float = o.width / 2): Boolean {
        val b = box(r) ?: return false
        val dist = SIDES.associateWith { s ->
            val horiz = s == "top" || s == "bottom"
            val across = when (s) { "top" -> ip.y - b[1]; "bottom" -> ip.y - b[3]; "left" -> ip.x - b[0]; else -> ip.x - b[2] }
            val along = if (horiz) max(0f, max(b[0] - ip.x, ip.x - b[2])) else max(0f, max(b[1] - ip.y, ip.y - b[3]))
            hypot(across, along)
        }
        val s = dist.entries.minBy { it.value }.takeIf { reach == null || it.value <= reach }?.key ?: return false
        val frac = if (s == "top" || s == "bottom") (ip.x - b[0]) / (b[2] - b[0]) else (ip.y - b[1]) / (b[3] - b[1])
        val len = r.sideLength(s)
        o.side = s
        o.width = min(o.width, len)
        o.offset = (frac * len - grip).coerceIn(0f, max(0f, len - o.width))
        if (s in r.open) r.open = r.open - s
        return true
    }

    /** mm per image pixel from the rooms whose size is printed or typed in (median), or null when there are none. */
    fun mmPerPx(): Float? {
        val ks = edits.filter { !it.estimated && it.length > 0f && it.width > 0f }.mapNotNull { r ->
            box(r)?.let { b -> ((r.length / (b[2] - b[0])) + (r.width / (b[3] - b[1]))) / 2 }
        }.sorted()
        return ks.getOrNull(ks.size / 2)
    }

    /** Re-sizes the estimated rooms once real sizes give the plan's scale. */
    fun rescaleEstimated() {
        val k = mmPerPx() ?: return
        for (r in edits) {
            if (!r.estimated) continue
            val b = box(r) ?: continue
            r.resize((b[2] - b[0]) * k, (b[3] - b[1]) * k)
        }
        moveCount++
    }

    /** Applies a newly detected [room] (either replacing [redraw] or adding a new room and sharing doors). */
    fun commitRoom(room: FloorPlan.Room) {
        val target = redraw
        if (target != null) {
            val keep = !target.estimated
            val fresh = EditRoom(room)
            if (keep) fresh.resize(target.length, target.width)
            target.box = room.box
            target.open = fresh.open
            target.openings.clear()
            target.openings.addAll(fresh.openings)
            if (!keep) { target.length = fresh.length; target.width = fresh.width; target.estimated = fresh.estimated }
            redraw = null
            drawing = false
            selRoom = edits.indexOf(target)
        } else {
            val shared = FloorPlan.shareDoors(edits.map { it.toRoom() } + room, imageW.toFloat(), imageH.toFloat())
            val fresh = EditRoom(shared.last())
            edits.forEachIndexed { i, r ->
                val before = r.toRoom().openings
                shared[i].openings.filter { it !in before && it.type.contains("door", true) }.forEach { r.openings.addAll(edit(listOf(it))) }
            }
            edits.add(fresh)
            selRoom = edits.lastIndex
            if (!fresh.estimated) rescaleEstimated()
        }
        selOpening = null
        moveCount++
    }

    /** A room from the box the user dragged ([a]–[e], image pixels), or that room's new box when redrawing. */
    fun placeRoom(a: Offset, e: Offset) {
        val k = mmPerPx() ?: run {
            3500f / max(kotlin.math.abs(e.x - a.x), kotlin.math.abs(e.y - a.y))
        }
        val room = OfflineFloorPlan.roomFromBox(
            mask, imageW.toFloat(), imageH.toFloat(), floatArrayOf(a.x, a.y, e.x, e.y), texts, k, snap,
            redraw?.name ?: "Room ${edits.size + 1}",
        )
        commitRoom(room)
    }

    /** A room from a single tap inside it ([ip] in image pixels). */
    fun tapRoom(ip: Offset): Boolean {
        val m = mask ?: return false
        val room = OfflineFloorPlan.roomFromTap(
            m, imageW.toFloat(), imageH.toFloat(), ip.x, ip.y, texts, mmPerPx(),
            redraw?.name ?: "Room ${edits.size + 1}",
        ) ?: return false
        val b = room.box
        if (b.size >= 4 && kotlin.math.abs(b[2] - b[0]) * kotlin.math.abs(b[3] - b[1]) > 550_000f) return false
        commitRoom(room)
        return true
    }

    fun onTap(pos: Offset) {
        val (ip, tol) = toImage(pos) ?: return
        val sel = edits.getOrNull(selRoom)
        val selB = sel?.let(::box)
        val moving = selOpening
        if (sel != null && selB != null && moving != null && moving in sel.openings && openingAt(ip, tol)?.second !== moving) {
            val reach = max(tol * 1.5f, min(selB[2] - selB[0], selB[3] - selB[1]) * 0.12f)
            if (moveTo(sel, moving, ip, reach)) { moveCount++; return }
        }
        openingAt(ip, tol)?.let { (i, o) -> selRoom = i; selOpening = o; return }
        val hit = edits.withIndex().filter { (_, r) -> box(r)?.let { ip.x in it[0]..it[2] && ip.y in it[1]..it[3] } == true }
            .minByOrNull { (_, r) -> box(r)!!.let { (it[2] - it[0]) * (it[3] - it[1]) } }
        selRoom = hit?.index ?: -1
        selOpening = null
    }

    /** Corner index (0=TL, 1=TR, 2=BR, 3=BL) of the selected room near [ip], or null. */
    fun cornerAt(ip: Offset, tol: Float): Int? {
        val r = edits.getOrNull(selRoom) ?: return null
        val b = box(r) ?: return null
        val pts = listOf(Offset(b[0], b[1]), Offset(b[2], b[1]), Offset(b[2], b[3]), Offset(b[0], b[3]))
        return pts.withIndex().minByOrNull { (_, p) -> hypot(ip.x - p.x, ip.y - p.y) }
            ?.takeIf { (_, p) -> hypot(ip.x - p.x, ip.y - p.y) <= tol * 1.6f }?.index
    }

    fun dragCorner(r: EditRoom, corner: Int, ip: Offset) {
        val b = r.box.takeIf { it.size >= 4 } ?: return
        var y1 = min(b[0], b[2]); var x1 = min(b[1], b[3])
        var y2 = max(b[0], b[2]); var x2 = max(b[1], b[3])
        val nx = (ip.x / imageW * 1000f).coerceIn(0f, 1000f)
        val ny = (ip.y / imageH * 1000f).coerceIn(0f, 1000f)
        val minSpan = 20f
        when (corner) {
            0 -> { x1 = min(nx, x2 - minSpan); y1 = min(ny, y2 - minSpan) }
            1 -> { x2 = max(nx, x1 + minSpan); y1 = min(ny, y2 - minSpan) }
            2 -> { x2 = max(nx, x1 + minSpan); y2 = max(ny, y1 + minSpan) }
            3 -> { x1 = min(nx, x2 - minSpan); y2 = max(ny, y1 + minSpan) }
        }
        r.box = listOf(y1, x1, y2, x2)
        moveCount++
    }

    FullScreenDialog(onDismissRequest = onCancel) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onCancel) { Text("Cancel") }
                    Text("Check the floor plan", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (onRetryWithAi != null) {
                        TextButton(onClick = onRetryWithAi) { Text("Try AI") }
                    }
                    val n = edits.count { it.include && it.name.isNotBlank() && it.length > 0f && it.width > 0f }
                    TextButton(onClick = { onConfirm(edits.filter { it.include }.map { it.toRoom() }) }, enabled = n > 0) { Text("Create ($n)") }
                }
                Text(
                    when {
                        redraw != null -> "Tap inside ${redraw!!.name.ifBlank { "the room" }} or drag a rough box around it."
                        drawing -> "Tap inside a room (or drag a rough box around it) — it snaps to the walls and finds doors and windows. Pinch to zoom."
                        else -> "Orange = door, blue = window, dashed = open side. Drag a door or window along the walls to move it; tap a room to edit it; pinch to zoom."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (drawing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(selected = drawing, onClick = { drawing = !drawing; redraw = null }, label = { Text(if (drawing) "Drawing rooms – tap to stop" else "Draw rooms") })
                    FilterChip(selected = snap, onClick = { snap = !snap }, label = { Text("Snap to walls") })
                    if (onRotate != null) {
                        OutlinedButton(onClick = { onRotate(edits.map { it.toRoom() }) }) { Text("Rotate 90°", maxLines = 1, softWrap = false) }
                    }
                }
                Box(
                    Modifier.fillMaxWidth().weight(1.15f).clipToBounds().background(Color(0xFFF1F3F5))
                        .onSizeChanged { canvas = it }
                        .pointerInput(edits) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val start = toImage(down.position)
                                val corner = start?.let { (ip, tol) -> cornerAt(ip, tol) }
                                if (corner != null) {
                                    val r = edits.getOrNull(selRoom)
                                    if (r != null) {
                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            val pressed = ev.changes.filter { it.pressed }
                                            if (pressed.isEmpty()) break
                                            if (pressed.size == 1) toImage(pressed.first().position)?.let { dragCorner(r, corner, it.first) }
                                            ev.changes.forEach { it.consume() }
                                        }
                                        if (r.estimated) rescaleEstimated()
                                        return@awaitEachGesture
                                    }
                                }
                                if (drawing) {
                                    var pinch = false
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val pressed = ev.changes.filter { it.pressed }
                                        if (pressed.isEmpty()) break
                                        if (pressed.size > 1) { pinch = true; draft = null }
                                        if (pinch) {
                                            zoom = (zoom * ev.calculateZoom()).coerceIn(1f, 6f)
                                            pan = if (zoom == 1f) Offset.Zero else pan + ev.calculatePan()
                                        } else if (start != null) {
                                            toImage(pressed.first().position)?.let { draft = start.first to it.first }
                                        }
                                        ev.changes.forEach { it.consume() }
                                    }
                                    val d = draft
                                    draft = null
                                    if (pinch) return@awaitEachGesture
                                    val tol = start?.second ?: return@awaitEachGesture
                                    if (d != null && kotlin.math.abs(d.second.x - d.first.x) > tol * 2 && kotlin.math.abs(d.second.y - d.first.y) > tol * 2) {
                                        placeRoom(d.first, d.second)
                                    } else if (start == null || !tapRoom(start.first)) {
                                        onTap(down.position)
                                    }
                                    return@awaitEachGesture
                                }
                                val grab = start?.let { (ip, tol) -> openingAt(ip, tol * 1.4f) }
                                var grip = 0f
                                if (grab != null) {
                                    val (i, o) = grab
                                    selRoom = i; selOpening = o
                                    val r = edits[i]
                                    val b = box(r)!!
                                    val horiz = o.side == "top" || o.side == "bottom"
                                    val sp = start!!.first
                                    val frac = if (horiz) (sp.x - b[0]) / (b[2] - b[0]) else (sp.y - b[1]) / (b[3] - b[1])
                                    grip = (frac * r.sideLength(o.side) - o.offset).coerceIn(0f, o.width)
                                }
                                var moved = false
                                var multi = false
                                var travel = 0f
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val pressed = ev.changes.filter { it.pressed }
                                    if (pressed.isEmpty()) break
                                    if (pressed.size > 1) multi = true
                                    if (grab != null && !multi) {
                                        val ch = pressed.first()
                                        if (!moved && (ch.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                                        if (moved) {
                                            val (ip, _) = toImage(ch.position) ?: continue
                                            val (i, o) = grab
                                            val before = o.side
                                            moveTo(edits[i], o, ip, null, grip)
                                            if (o.side != before) grip = o.width / 2
                                        }
                                    } else {
                                        val z = ev.calculateZoom()
                                        val p = ev.calculatePan()
                                        travel += p.getDistance()
                                        if (multi || travel > viewConfiguration.touchSlop) {
                                            moved = true
                                            zoom = (zoom * z).coerceIn(1f, 6f)
                                            pan = if (zoom == 1f) Offset.Zero else pan + p
                                        }
                                    }
                                    ev.changes.forEach { it.consume() }
                                }
                                if (moved && grab != null && !multi) moveCount++
                                if (!moved && grab == null) onTap(down.position)
                            }
                        },
                ) {
                    Canvas(Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }) {
                        val (f, left, top) = fit()
                        fun at(x: Float, y: Float) = Offset(left + x * f, top + y * f)
                        image?.let { img ->
                            drawImage(img, dstOffset = androidx.compose.ui.unit.IntOffset(left.roundToInt(), top.roundToInt()),
                                dstSize = IntSize((imageW * f).roundToInt(), (imageH * f).roundToInt()), alpha = 0.85f)
                        }
                        val px = 1f / zoom
                        val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            textSize = 11.dp.toPx() * px; isFakeBoldText = true
                        }
                        edits.forEachIndexed { i, r ->
                            val b = box(r) ?: return@forEachIndexed
                            val tl = at(b[0], b[1]); val br = at(b[2], b[3])
                            val selected = i == selRoom
                            val roomColor = if (!r.include) Color(0xFF868E96) else Color(0xFF7048E8)
                            if (selected) drawRect(Color(0x22D6336C), tl, Size(br.x - tl.x, br.y - tl.y))
                            val corners = mapOf(
                                "top" to (tl to Offset(br.x, tl.y)), "right" to (Offset(br.x, tl.y) to br),
                                "bottom" to (Offset(tl.x, br.y) to br), "left" to (tl to Offset(tl.x, br.y)),
                            )
                            for ((side, seg) in corners) {
                                val open = side in r.open
                                drawLine(
                                    if (open) Color(0xFF868E96) else roomColor, seg.first, seg.second,
                                    strokeWidth = (if (selected) 3.dp.toPx() else 1.6.dp.toPx()) * px,
                                    pathEffect = if (open) PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx() * px, 5.dp.toPx() * px)) else null,
                                )
                            }
                            for (o in r.openings) {
                                if (o.side in r.open) continue
                                val (a0, e0) = segment(r, b, o)
                                val a = at(a0.x, a0.y); val e = at(e0.x, e0.y)
                                val hot = o === selOpening
                                val c = when { o.isDoor -> Color(0xFFE8590C); o.isArch -> Color(0xFF2F9E44); else -> Color(0xFF1C7ED6) }
                                drawLine(
                                    c, a, e, strokeWidth = (if (hot) 7.dp.toPx() else 5.dp.toPx()) * px,
                                    pathEffect = if (o.isArch) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx() * px, 4.dp.toPx() * px)) else null,
                                )
                                if (o.isDoor) {
                                    val rad = hypot(e.x - a.x, e.y - a.y)
                                    val start = when (o.side) { "top" -> 0f; "bottom" -> 270f; "left" -> 0f; else -> 90f }
                                    drawArc(c, start, 90f, false, Offset(a.x - rad, a.y - rad), Size(rad * 2, rad * 2),
                                        style = Stroke(1.5.dp.toPx() * px))
                                }
                            }
                            text.color = if (selected) android.graphics.Color.parseColor("#D6336C") else android.graphics.Color.parseColor("#5F3DC4")
                            drawContext.canvas.nativeCanvas.drawText(r.name, tl.x + 3.dp.toPx() * px, tl.y + 13.dp.toPx() * px, text)
                            if (selected) {
                                val rad = 7.dp.toPx() * px
                                for (pt in listOf(tl, Offset(br.x, tl.y), br, Offset(tl.x, br.y))) {
                                    drawCircle(Color.White, rad, pt)
                                    drawCircle(Color(0xFFD6336C), rad, pt, style = Stroke(2.2.dp.toPx() * px))
                                }
                            }
                        }
                        draft?.let { (a, e) ->
                            val tl = at(min(a.x, e.x), min(a.y, e.y))
                            val br = at(max(a.x, e.x), max(a.y, e.y))
                            drawRect(Color(0x33D6336C), tl, Size(br.x - tl.x, br.y - tl.y))
                            drawRect(Color(0xFFD6336C), tl, Size(br.x - tl.x, br.y - tl.y), style = Stroke(
                                2.dp.toPx() * px, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx() * px, 4.dp.toPx() * px)),
                            ))
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    edits.forEachIndexed { i, r ->
                        FilterChip(selected = i == selRoom, onClick = { selRoom = i; selOpening = null },
                            label = { Text((if (r.include) "" else "✕ ") + r.name.ifBlank { "Room" }) })
                    }
                }
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                        .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val r = edits.getOrNull(selRoom)
                    if (r == null) {
                        Text(
                            if (edits.isEmpty()) "Drag a box around each room on the plan, roughly along its walls. It snaps to the walls, " +
                                "reads the name and size printed inside if it can, and finds the doors and windows. Pinch to zoom in for small rooms like toilets."
                            else "Tap a room on the plan (or a chip above) to check its size, walls, doors and windows.",
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 12.dp),
                        )
                        return@Column
                    }
                    ReviewSection(Icons.Filled.MeetingRoom, "Room") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(r.name, { r.name = it }, singleLine = true, label = { Text("Room name") }, modifier = Modifier.weight(1f))
                            IconButton(onClick = { edits.remove(r); selRoom = -1; selOpening = null }) {
                                Icon(Icons.Filled.Delete, "Remove room", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (n in ROOM_NAMES) FilterChip(selected = r.name == n, onClick = { r.name = n }, label = { Text(n) })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(r.include, { r.include = it })
                            Text("Create this room", style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    ReviewSection(Icons.Filled.Straighten, "Size") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NumField(r.length, feet, "Length ↔", r to "L", Modifier.weight(1f)) {
                                if (it > 0f) { r.resize(it, r.width); r.estimated = false; rescaleEstimated() }
                            }
                            NumField(r.width, feet, "Width ↕", r to "W", Modifier.weight(1f)) {
                                if (it > 0f) { r.resize(r.length, it); r.estimated = false; rescaleEstimated() }
                            }
                            NumField(r.height, feet, "Height", r to "H", Modifier.weight(1f)) {
                                if (it > 0f) r.height = it
                            }
                        }
                        Text("All sizes in $unit", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (r.estimated) {
                            InfoStrip(
                                "Estimated from the drawing. Type the size printed on the plan; other estimated rooms then follow its scale.",
                                warn = true,
                            )
                        } else if (r.original.printed.isNotBlank()) {
                            InfoStrip("Printed on the plan: ${r.original.printed}", warn = false)
                        }
                        TextButton(onClick = { redraw = r; drawing = true; selOpening = null }) {
                            Icon(Icons.Filled.CropFree, null, Modifier.size(18.dp))
                            Text("Redraw this room's box", Modifier.padding(start = 6.dp))
                        }
                    }

                    ReviewSection(Icons.Filled.BorderOuter, "Walls", "A top · B right · C bottom · D left, as on the plan") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (s in SIDES) {
                                val open = s in r.open
                                FilterChip(selected = !open, onClick = { r.open = if (open) r.open - s else r.open + s },
                                    label = { Text("${letter(s)} · ${if (open) "open" else "wall"}") })
                            }
                        }
                    }

                    ReviewSection(Icons.Filled.DoorFront, "Doors & windows") {
                        Text(
                            if (selOpening != null) "Drag the highlighted ${selOpening!!.label} on the plan, or tap the wall where it really is."
                            else "Drag a door, window or arch on the plan to move it, even round a corner. Use Arch for an open passage with no door.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (r.openings.isEmpty()) {
                            Text("None yet", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        for (o in r.openings.toList()) {
                            val hot = o === selOpening
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (hot) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                                tonalElevation = if (hot) 0.dp else 1.dp,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    fun setType(t: String) {
                                        val wasWindow = o.isWindow
                                        o.type = t
                                        if (wasWindow && !o.isWindow) { o.sill = 0f; if (o.height < 2000f) o.height = 2100f }
                                        if (!wasWindow && o.isWindow) { o.sill = 900f; o.height = 1200f }
                                        selOpening = o
                                        moveCount++
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        FilterChip(selected = o.isDoor, onClick = { if (!o.isDoor) setType("door") else selOpening = o }, label = { Text("Door") })
                                        FilterChip(selected = o.isWindow, onClick = { if (!o.isWindow) setType("window") else selOpening = o }, label = { Text("Window") })
                                        FilterChip(selected = o.isArch, onClick = { if (!o.isArch) setType("arch") else selOpening = o }, label = { Text("Arch") })
                                        Box(Modifier.weight(1f))
                                        IconButton(onClick = { r.openings.remove(o); if (hot) selOpening = null }) {
                                            Icon(Icons.Filled.Delete, "Remove", tint = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                    TextButton(onClick = {
                                        o.side = SIDES[(SIDES.indexOf(o.side) + 1) % 4]
                                        o.offset = o.offset.coerceIn(0f, max(0f, r.sideLength(o.side) - o.width))
                                        selOpening = o
                                        moveCount++
                                    }) { Text("On wall ${letter(o.side)} · tap to move to the next wall") }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        NumField(o.offset, feet, "From corner", listOf(o, "o", moveCount), Modifier.weight(1f)) { o.offset = it; selOpening = o }
                                        NumField(o.width, feet, "Width", listOf(o, "w", moveCount), Modifier.weight(1f)) { o.width = it; selOpening = o }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        NumField(o.height, feet, "Height", listOf(o, "h", moveCount), Modifier.weight(1f)) { if (it > 0f) o.height = it; selOpening = o }
                                        if (o.isWindow) {
                                            NumField(o.sill, feet, "Sill", listOf(o, "s", moveCount), Modifier.weight(1f)) { if (it >= 0f) o.sill = it; selOpening = o }
                                        } else Box(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = {
                                val s = SIDES.firstOrNull { it !in r.open } ?: "top"
                                val o = EditOpening("door", s, 0f, min(900f, r.sideLength(s)))
                                r.openings.add(o); selOpening = o
                            }, modifier = Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
                                Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Text("Door", Modifier.padding(start = 4.dp))
                            }
                            OutlinedButton(onClick = {
                                val s = SIDES.firstOrNull { it !in r.open } ?: "top"
                                val w = min(1200f, r.sideLength(s))
                                val o = EditOpening("window", s, max(0f, (r.sideLength(s) - w) / 2), w)
                                r.openings.add(o); selOpening = o
                            }, modifier = Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
                                Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Text("Window", Modifier.padding(start = 4.dp))
                            }
                            OutlinedButton(onClick = {
                                val s = SIDES.firstOrNull { it !in r.open } ?: "top"
                                val w = min(1200f, r.sideLength(s))
                                val o = EditOpening("arch", s, max(0f, (r.sideLength(s) - w) / 2), w)
                                r.openings.add(o); selOpening = o
                            }, modifier = Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
                                Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Text("Arch", Modifier.padding(start = 4.dp))
                            }
                        }
                        Text("Sizes in $unit. \"From corner\" is from the left end of walls A / C and the top end of walls B / D.",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
