package com.vk.interiornotes.ui.editor

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vk.interiornotes.AppContainer
import com.vk.interiornotes.data.RequirementEntity
import com.vk.interiornotes.design.SketchSync
import com.vk.interiornotes.sketch.AutoSketch
import com.vk.interiornotes.sketch.DimensionEl
import com.vk.interiornotes.util.GeminiClient
import com.vk.interiornotes.sketch.Drawing
import com.vk.interiornotes.sketch.Element
import com.vk.interiornotes.sketch.Geometry
import com.vk.interiornotes.sketch.InkEl
import com.vk.interiornotes.sketch.LengthUnit
import com.vk.interiornotes.sketch.MarkerEl
import com.vk.interiornotes.sketch.MarkerType
import com.vk.interiornotes.sketch.Measurement
import com.vk.interiornotes.sketch.Pt
import com.vk.interiornotes.sketch.ShapeEl
import com.vk.interiornotes.sketch.TextEl
import com.vk.interiornotes.sketch.mmPerUnit
import com.vk.interiornotes.util.PhotoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs

enum class Tool(val title: String, val hint: String) {
    SELECT("Select", "Tap a line to add its size. Drag corners to adjust. One finger pans, two fingers zoom."),
    CORNERS("Corners", "Tap each corner of the wall. Tap the green first point to close the shape."),
    DRAW("Draw", "Draw the shape roughly with one finger; it is straightened automatically."),
    RECT("Shapes", "Pick a shape, then drag to draw it at the size you want. Drag its square corner handles to resize."),
    DIMENSION("Size line", "Drag between two points (e.g. window top to ceiling) to add an offset size."),
    MARKER("Markers", "Tap to place switchboard, AC, plumbing, beam or column markers."),
    TEXT("Text", "Tap where the note should go."),
    PEN("Pen", "Free marks on the photo; these are not straightened."),
}

sealed interface EditorDialog {
    data class EdgeSize(val shapeId: String, val edge: Int) : EditorDialog
    data class DimSize(val dimId: String) : EditorDialog
    data class EditText(val textId: String?, val at: Pt) : EditorDialog
    data class EditMarker(val markerId: String) : EditorDialog
    data class ShapeLabel(val shapeId: String) : EditorDialog
    data object Details : EditorDialog
}

class EditorViewModel(private val requirementId: Long, private val container: AppContainer) : ViewModel() {

    private val repo = container.repository
    private val saveLock = Mutex()

    var item by mutableStateOf<RequirementEntity?>(null); private set
    var drawing by mutableStateOf(Drawing()); private set
    var photo by mutableStateOf<Bitmap?>(null); private set
    var tool by mutableStateOf(Tool.DRAW); private set
    var selectedId by mutableStateOf<String?>(null); private set
    var dialog by mutableStateOf<EditorDialog?>(null)
    /** Name of the room this sketch belongs to, for room-specific label suggestions. */
    var roomName by mutableStateOf<String?>(null); private set

    /** Off for walls photographed at an angle, where lines should follow the photo, not the screen axes. */
    var autoStraighten by mutableStateOf(true)
    var activeMarkerType by mutableStateOf(MarkerType.SWITCH)
    var activeShape by mutableStateOf(com.vk.interiornotes.sketch.ShapeKind.BOX)
    val hasPhoto: Boolean get() = item?.photoPath != null

    // In-progress gestures (page coordinates)
    val corners = mutableStateListOf<Pt>()
    var cornerPreview by mutableStateOf<Pt?>(null); private set
    val stroke = mutableStateListOf<Pt>()
    var dragA by mutableStateOf<Pt?>(null); private set
    var dragB by mutableStateOf<Pt?>(null); private set

    private val undoStack = ArrayDeque<Drawing>()
    private val redoStack = ArrayDeque<Drawing>()
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set

    private var drag: Drag? = null
    private var dragStartDrawing: Drawing? = null

    val lastUnit: LengthUnit get() = container.prefs.lastUnit

    init {
        viewModelScope.launch {
            val r = repo.getRequirement(requirementId) ?: return@launch
            item = r
            drawing = Drawing.fromJson(r.drawingJson)
            roomName = repo.getArea(r.areaId)?.name
            if (r.photoPath != null) {
                photo = withContext(Dispatchers.IO) { PhotoStore.load(r.photoPath, 2400) }
            }
        }
    }

    // ---------------- Tools & history ----------------

    fun selectTool(t: Tool) {
        cancelInProgress()
        corners.clear()
        tool = t
        if (t != Tool.SELECT) selectedId = null
    }

    val selected: Element? get() = selectedId?.let { id -> drawing.elements.firstOrNull { it.id == id } }

    private fun commit(newDrawing: Drawing, before: Drawing = drawing) {
        if (newDrawing == before) return
        undoStack.addLast(before)
        if (undoStack.size > 100) undoStack.removeFirst()
        redoStack.clear()
        drawing = newDrawing
        refreshHistoryFlags()
        save()
    }

    fun undo() {
        if (tool == Tool.CORNERS && corners.isNotEmpty()) { corners.removeAt(corners.lastIndex); return }
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(drawing)
        drawing = prev
        if (selected == null) selectedId = null
        refreshHistoryFlags()
        save()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(drawing)
        drawing = next
        refreshHistoryFlags()
        save()
    }

    private fun refreshHistoryFlags() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    private fun save() {
        val current = item ?: return
        item = current.copy(drawingJson = drawing.toJson())
        persist()
    }

    private fun persist() {
        container.appScope.launch {
            saveLock.withLock {
                val r = item ?: return@withLock
                repo.updateRequirement(r)
                if (!r.isReference) runCatching { SketchSync.pullFromSketches(repo, r.areaId, container.prefs.lastUnit) }
            }
        }
    }

    var exporting by mutableStateOf(false); private set

    /** Saves pending edits, then shares this item as a branded image. */
    fun shareAsImage() {
        if (exporting) return
        exporting = true
        container.appScope.launch {
            try {
                saveLock.withLock { item?.let { repo.updateRequirement(it) } }
                val file = withContext(Dispatchers.IO) { container.pdf.exportItemImage(requirementId) }
                if (file != null) container.pdf.share(file)
            } finally {
                exporting = false
            }
        }
    }

    /** One-shot message for the screen to show as a toast. */
    var message by mutableStateOf<String?>(null)

    /** Saves pending edits, then shares this sketch as DXF (CAD) or SVG in millimetres. */
    fun exportCad(dxf: Boolean) {
        if (exporting) return
        exporting = true
        container.appScope.launch {
            try {
                saveLock.withLock { item?.let { repo.updateRequirement(it) } }
                val result = withContext(Dispatchers.IO) { container.pdf.exportCad(requirementId, dxf) }
                if (result != null) {
                    if (!result.second) message = "No sizes entered yet, so the drawing is not to scale"
                    container.pdf.share(result.first)
                }
            } finally {
                exporting = false
            }
        }
    }

    /**
     * Redraws the selected shape so its line lengths match the typed sizes. The scale is taken from the shape's
     * own measured lines, so it stays about the same size on screen.
     */
    fun redrawSelectedToScale() {
        val s = selected as? ShapeEl ?: return
        val measured = s.edgeSizes.mapNotNull { (i, m) ->
            if (i >= s.edgeCount) null else m.toMillimetres()?.takeIf { it > 0 }?.let { i to it }
        }
        if (measured.isEmpty()) {
            message = "Enter at least one size on this shape first"
            return
        }
        val k = measured.map { (i, mm) ->
            val (a, b) = s.edge(i)
            Geometry.dist(a, b) / mm
        }.average().toFloat()
        if (k <= 0f) return
        fun mmLen(i: Int): Float? = s.edgeSizes[i]?.toMillimetres()?.takeIf { it > 0 }?.toFloat()?.times(k)
        fun dir(i: Int): Pt {
            val (a, b) = s.edge(i)
            val len = Geometry.dist(a, b)
            return if (len < 1e-3f) Pt(1f, 0f) else (b - a) * (1f / len)
        }
        val pts = s.points
        val newPts: List<Pt> = if (s.closed && pts.size == 4) {
            val w = mmLen(0) ?: mmLen(2) ?: Geometry.dist(pts[0], pts[1])
            val h = mmLen(1) ?: mmLen(3) ?: Geometry.dist(pts[1], pts[2])
            val p0 = pts[0]
            val p1 = p0 + dir(0) * w
            val p2 = p1 + dir(1) * h
            val p3 = p0 + dir(1) * h
            listOf(p0, p1, p2, p3)
        } else {
            val out = mutableListOf(pts[0])
            for (i in 0 until pts.size - 1) {
                val len = mmLen(i) ?: Geometry.dist(pts[i], pts[i + 1])
                out += out.last() + dir(i) * len
            }
            out
        }
        commit(replace(s.copy(points = newPts)))
        message = "Redrawn to scale"
    }

    fun setAudioPath(path: String?) {
        val current = item ?: return
        if (current.audioPath != null && current.audioPath != path) {
            java.io.File(current.audioPath).delete()
        }
        item = current.copy(audioPath = path)
        persist()
    }

    /** Straightens a tilted wall photo using the 4 corners of the currently selected closed shape. */
    fun flattenPhotoFromSelected() {
        val current = item ?: return
        val srcPath = current.photoPath ?: return
        val s = selected as? ShapeEl ?: return
        if (!s.closed || s.points.size != 4) {
            message = "Select a 4-corner shape outlining the wall first"
            return
        }
        // Order points as TL, TR, BR, BL by sorting top-2 by x and bottom-2 by x.
        val byY = s.points.sortedBy { it.y }
        val top = byY.take(2).sortedBy { it.x }
        val bot = byY.takeLast(2).sortedBy { it.x }
        val ordered = listOf(top[0], top[1], bot[1], bot[0]).map { it.x to it.y }
        exporting = true
        container.appScope.launch {
            try {
                val imported = withContext(Dispatchers.IO) { container.photos.flattenPerspective(srcPath, ordered) }
                if (imported == null) {
                    message = "Could not flatten photo from those corners"
                    return@launch
                }
                val newBmp = withContext(Dispatchers.IO) { PhotoStore.load(imported.path, 2400) }
                val newDrawing = drawing.copy(width = imported.width.toFloat(), height = imported.height.toFloat(), elements = emptyList())
                withContext(Dispatchers.Main) {
                    photo = newBmp
                    drawing = newDrawing
                    selectedId = null
                    item = current.copy(photoPath = imported.path, drawingJson = newDrawing.toJson())
                    message = "Photo straightened"
                }
                saveLock.withLock { item?.let { repo.updateRequirement(it) } }
                java.io.File(srcPath).delete()
            } finally {
                exporting = false
            }
        }
    }

    // ---------------- AI auto-sketch ----------------

    var autoSketching by mutableStateOf(false); private set
    var autoResult by mutableStateOf<AutoSketch.Detection?>(null)

    /** Sends the wall photo to Gemini and keeps what it found for the user to apply. */
    fun autoSketch() {
        val path = item?.photoPath ?: return
        if (!container.gemini.enabled) {
            message = "Auto-sketch needs a free Gemini API key: tap the Inteqo logo (top-left) → AI design assistant"
            return
        }
        if (autoSketching) return
        autoSketching = true
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val jpeg = GeminiClient.jpegForUpload(path) ?: error("Could not read the photo")
                        AutoSketch.parse(container.gemini.generate(AutoSketch.PROMPT, image = jpeg, fast = false, timeoutMs = 90_000))
                    }
                }
                result.onSuccess { det ->
                    if (det.wall == null && det.elements.isEmpty()) message = "Couldn't find wall edges in this photo"
                    else autoResult = det
                }.onFailure { message = "Auto-sketch: ${it.message}" }
            } finally {
                autoSketching = false
            }
        }
    }

    fun applyAutoOnPhoto() {
        val det = autoResult ?: return
        autoResult = null
        val els = AutoSketch.overPhoto(det, drawing.width, drawing.height)
        commit(drawing.copy(elements = drawing.elements + els, photoFade = maxOf(drawing.photoFade, 0.35f)))
        selectedId = null
        tool = Tool.SELECT
        message = "Traced ${els.size} element(s). Tap lines to add sizes."
    }

    /** Adds a straight-on line sketch of this wall to the room, like one drawn by hand on a blank sheet. */
    fun createCleanSketch() {
        val det = autoResult ?: return
        val current = item ?: return
        autoResult = null
        val sketch = AutoSketch.cleanSketch(det, drawing.width, drawing.height)
        container.appScope.launch {
            val id = repo.createRequirement(current.areaId, null, sketch)
            repo.getRequirement(id)?.let { repo.updateRequirement(it.copy(title = "${current.title} – sketch")) }
            withContext(Dispatchers.Main) { message = "Clean sketch \"${current.title} – sketch\" added to this room" }
        }
    }

    /** The wall this sketch drives in 3D, read from its title. */
    val linkedWall: com.vk.interiornotes.design.Wall? get() = item?.let { SketchSync.wallFor(it.title) }

    /** Retitles the sketch so it drives [wall] in 3D, keeping the old name after the wall when it doesn't clash. */
    fun linkToWall(wall: com.vk.interiornotes.design.Wall) {
        val current = item ?: return
        val base = SketchSync.titleFor(wall)
        val old = current.title.trim()
        val combined = "$base – $old"
        val title = if (old.isNotEmpty() && SketchSync.wallFor(old) == null && SketchSync.wallFor(combined) == wall) combined else base
        updateDetails(title, current.notes)
        message = "Linked to ${base}; this sketch now drives that wall in 3D"
    }

    fun updateDetails(title: String, notes: String) {
        val current = item ?: return
        item = current.copy(title = title.ifBlank { current.title }, notes = notes)
        persist()
    }

    private fun replace(el: Element) = drawing.copy(elements = drawing.elements.map { if (it.id == el.id) el else it })

    private fun add(el: Element) {
        commit(drawing.copy(elements = drawing.elements + el))
        selectedId = el.id
    }

    fun deleteSelected() {
        val id = selectedId ?: return
        commit(drawing.copy(elements = drawing.elements.filterNot { it.id == id || (it is DimensionEl && it.ownerShapeId == id) }))
        selectedId = null
    }

    fun clearSelection() { selectedId = null }

    fun togglePhotoFade() {
        commit(drawing.copy(photoFade = if (drawing.photoFade > 0f) 0f else 0.45f))
    }

    // ---------------- Sizes, labels, text ----------------

    fun setEdgeSize(shapeId: String, edge: Int, m: Measurement?) {
        val s = drawing.elements.firstOrNull { it.id == shapeId } as? ShapeEl ?: return
        val sizes = if (m == null) s.edgeSizes - edge else s.edgeSizes + (edge to m)
        m?.let { container.prefs.lastUnit = it.unit }
        commit(replace(s.copy(edgeSizes = sizes)))
    }

    fun setDimSize(dimId: String, m: Measurement?) {
        val d = drawing.elements.firstOrNull { it.id == dimId } as? DimensionEl ?: return
        m?.let { container.prefs.lastUnit = it.unit }
        commit(replace(d.copy(size = m)))
    }

    fun setLabel(shapeId: String, label: String) {
        val s = drawing.elements.firstOrNull { it.id == shapeId } as? ShapeEl ?: return
        commit(replace(s.copy(label = label)))
    }

    fun setText(textId: String?, at: Pt, text: String) {
        if (textId == null) {
            if (text.isNotBlank()) add(TextEl(at = at, text = text))
            return
        }
        val t = drawing.elements.firstOrNull { it.id == textId } as? TextEl ?: return
        if (text.isBlank()) commit(drawing.copy(elements = drawing.elements - t))
        else commit(replace(t.copy(text = text)))
    }

    fun setMarkerNote(markerId: String, type: MarkerType, note: String) {
        val m = drawing.elements.firstOrNull { it.id == markerId } as? MarkerEl ?: return
        commit(replace(m.copy(kind = type, note = note.trim())))
    }

    fun shapeById(id: String) = drawing.elements.firstOrNull { it.id == id } as? ShapeEl
    fun dimById(id: String) = drawing.elements.firstOrNull { it.id == id } as? DimensionEl
    fun textById(id: String) = drawing.elements.firstOrNull { it.id == id } as? TextEl
    fun markerById(id: String) = drawing.elements.firstOrNull { it.id == id } as? MarkerEl

    // ---------------- Corner tool ----------------

    fun finishCorners(closed: Boolean) {
        val pts = corners.toList()
        corners.clear()
        cornerPreview = null
        val minPts = if (closed) 3 else 2
        if (pts.size < minPts) return
        add(ShapeEl(points = if (autoStraighten) Geometry.straighten(pts, closed) else pts, closed = closed))
    }

    // ---------------- Gestures (page coordinates; tol = touch radius in page units) ----------------

    private sealed interface Drag {
        data class Vertex(val shapeId: String, val index: Int) : Drag
        data class DimEnd(val dimId: String, val endA: Boolean) : Drag
        data class Move(val id: String, val start: Pt, val original: Element) : Drag
        /** Resizing a non-box shape by a corner of its bounding box; [anchor] is the opposite corner, which stays put. */
        data class Scale(val shapeId: String, val anchor: Pt, val corner: Pt) : Drag
    }

    /** Shapes other than plain boxes get bounding-box resize handles; many-cornered ones (circles) hide corner handles. */
    private fun hasVertexHandles(s: ShapeEl) = Geometry.isAxisBox(s.points) || s.points.size <= 10

    /** Returns false when the touch is not used by the tool, so the canvas pans instead. */
    /** Keeps touches, corners and drag targets inside the sheet / photo so nothing ends up off-page. */
    private fun clampToPage(p: Pt) = Pt(p.x.coerceIn(0f, drawing.width.toFloat()), p.y.coerceIn(0f, drawing.height.toFloat()))

    private fun anchorPoints(el: Element): List<Pt> = when (el) {
        is ShapeEl -> el.points
        is DimensionEl -> listOf(el.a, el.b)
        is TextEl -> listOf(el.at)
        is InkEl -> el.points
        is MarkerEl -> listOf(el.at)
    }

    fun onDown(raw: Pt, tol: Float): Boolean {
        val p = clampToPage(raw)
        // Handles and edges of the selected element can be dragged right after drawing, without switching tools.
        val canGrabSelected = tool != Tool.TEXT && !(tool == Tool.CORNERS && corners.isNotEmpty())
        if (canGrabSelected && startSelectedDrag(p, tol)) return true
        when (tool) {
            Tool.SELECT -> {
                val hit = hitTest(p, tol)
                if (hit != null) {
                    selectedId = hit.id
                    startDrag(Drag.Move(hit.id, p, hit))
                    return true
                }
                return false
            }
            Tool.CORNERS -> { cornerPreview = snapCorner(p, tol); return true }
            Tool.DRAW, Tool.PEN -> { stroke.clear(); stroke.add(p); return true }
            Tool.RECT -> { dragA = snapForDimension(p, tol); dragB = dragA; return true }
            Tool.DIMENSION -> { dragA = snapForDimension(p, tol); dragB = dragA; return true }
            Tool.MARKER, Tool.TEXT -> return true
        }
    }

    private fun startSelectedDrag(p: Pt, tol: Float): Boolean {
        val sel = selected ?: return false
        val handleRadius = tol * 1.3f
        when (sel) {
            is ShapeEl -> {
                if (sel.closed && !Geometry.isAxisBox(sel.points)) {
                    val b = Geometry.bounds(sel.points)
                    val corners = listOf(Pt(b[0], b[1]), Pt(b[2], b[1]), Pt(b[2], b[3]), Pt(b[0], b[3]))
                    val ci = corners.indices.minBy { Geometry.dist(corners[it], p) }
                    if (Geometry.dist(corners[ci], p) <= handleRadius) {
                        startDrag(Drag.Scale(sel.id, anchor = corners[(ci + 2) % 4], corner = corners[ci])); return true
                    }
                }
                val idx = sel.points.indices.minByOrNull { Geometry.dist(sel.points[it], p) }
                if (hasVertexHandles(sel) && idx != null && Geometry.dist(sel.points[idx], p) <= handleRadius) {
                    startDrag(Drag.Vertex(sel.id, idx)); return true
                }
                if (tool != Tool.DIMENSION) {
                    val onEdge = (0 until sel.edgeCount).any { i ->
                        val (a, b) = sel.edge(i)
                        Geometry.distToSegment(p, a, b) <= tol
                    }
                    if (onEdge) { startDrag(Drag.Move(sel.id, p, sel)); return true }
                }
            }
            is DimensionEl -> {
                if (Geometry.dist(sel.a, p) <= handleRadius) { startDrag(Drag.DimEnd(sel.id, true)); return true }
                if (Geometry.dist(sel.b, p) <= handleRadius) { startDrag(Drag.DimEnd(sel.id, false)); return true }
                if (Geometry.distToSegment(p, sel.a, sel.b) <= tol) { startDrag(Drag.Move(sel.id, p, sel)); return true }
            }
            is TextEl -> {
                if (Geometry.dist(sel.at, p) <= tol * 1.5f) { startDrag(Drag.Move(sel.id, p, sel)); return true }
            }
            is InkEl -> {
                if (tool != Tool.DIMENSION && sel.points.zipWithNext().any { (a, b) -> Geometry.distToSegment(p, a, b) <= tol }) {
                    startDrag(Drag.Move(sel.id, p, sel)); return true
                }
            }
            is MarkerEl -> {
                if (Geometry.dist(sel.at, p) <= tol * 1.5f) { startDrag(Drag.Move(sel.id, p, sel)); return true }
            }
        }
        return false
    }

    fun onMove(raw: Pt, tol: Float) {
        val p = clampToPage(raw)
        if (drag != null) { dragTo(p, tol); return }
        when (tool) {
            Tool.SELECT -> Unit
            Tool.CORNERS -> cornerPreview = snapCorner(p, tol)
            Tool.DRAW, Tool.PEN -> stroke.add(p)
            Tool.RECT -> dragB = snapRectCorner(dragA, p, tol)
            Tool.DIMENSION -> dragA?.let { a ->
                val b = snapForDimension(p, tol)
                dragB = if (autoStraighten) Geometry.axisSnap(a, b) else b
            }
            Tool.MARKER, Tool.TEXT -> Unit
        }
    }

    fun onUp(raw: Pt, tol: Float, tap: Boolean) {
        val p = clampToPage(raw)
        if (drag != null) {
            if (tap) { cancelDrag(); handleTap(p, tol) } else endDrag()
            return
        }
        when (tool) {
            Tool.SELECT -> if (tap) handleTap(p, tol)
            Tool.CORNERS -> {
                val pt = cornerPreview ?: snapCorner(p, tol)
                cornerPreview = null
                if (corners.size >= 3 && Geometry.dist(pt, corners.first()) <= tol) finishCorners(closed = true)
                else if (corners.isEmpty() || Geometry.dist(pt, corners.last()) > tol / 2) corners.add(pt)
            }
            Tool.DRAW -> {
                val pts = stroke.toList()
                stroke.clear()
                if (tap) { handleTap(p, tol); return }
                Geometry.strokeToShape(pts, autoStraighten)?.let {
                    addShapeWithAutoGaps(ShapeEl(points = snapShapeToBorders(it.points, tol), closed = it.closed))
                }
            }
            Tool.PEN -> {
                val pts = stroke.toList()
                stroke.clear()
                if (tap) { handleTap(p, tol); return }
                if (pts.size >= 2) add(InkEl(points = pts))
            }
            Tool.RECT -> {
                val a = dragA; val b = dragB
                dragA = null; dragB = null
                if (tap || a == null || b == null) { handleTap(p, tol); return }
                if (abs(a.x - b.x) > tol / 2 && abs(a.y - b.y) > tol / 2) {
                    val pts = if (activeShape == com.vk.interiornotes.sketch.ShapeKind.BOX) {
                        snapShapeToBorders(Geometry.rect(a, b), tol, anchor = a)
                    } else {
                        activeShape.fit(a, b).map(::clampToPage)
                    }
                    addShapeWithAutoGaps(ShapeEl(points = pts, closed = true))
                }
            }
            Tool.DIMENSION -> {
                val a = dragA; val b = dragB
                dragA = null; dragB = null
                if (tap || a == null || b == null) { handleTap(p, tol); return }
                if (Geometry.dist(a, b) > tol) {
                    val autoSize = drawing.mmPerUnit()?.let { measurementFromMm(Geometry.dist(a, b) * it, lastUnit) }
                    val d = DimensionEl(a = a, b = b, size = autoSize)
                    add(d)
                    dialog = EditorDialog.DimSize(d.id)
                }
            }
            Tool.MARKER -> {
                val hit = hitTest(p, tol)
                if (hit is MarkerEl) {
                    selectedId = hit.id
                    dialog = EditorDialog.EditMarker(hit.id)
                } else {
                    val m = MarkerEl(at = p, kind = activeMarkerType)
                    add(m)
                }
            }
            Tool.TEXT -> {
                val hit = hitTest(p, tol)
                dialog = if (hit is TextEl) { selectedId = hit.id; EditorDialog.EditText(hit.id, hit.at) }
                else EditorDialog.EditText(null, p)
            }
        }
    }

    /** A second finger landed: abandon the single-finger action. */
    fun cancelInProgress() {
        stroke.clear()
        cornerPreview = null
        dragA = null
        dragB = null
        cancelDrag()
    }

    private fun startDrag(d: Drag) {
        drag = d
        dragStartDrawing = drawing
    }

    private fun cancelDrag() {
        dragStartDrawing?.let { if (drawing != it) drawing = it }
        drag = null
        dragStartDrawing = null
    }

    private fun endDrag() {
        val before = dragStartDrawing
        drag = null
        dragStartDrawing = null
        if (before != null && before != drawing) {
            val after = drawing
            drawing = before
            commit(after, before)
        }
    }

    private fun dragTo(p: Pt, tol: Float) {
        val base = dragStartDrawing ?: return
        when (val d = drag) {
            is Drag.Vertex -> {
                val s = base.elements.firstOrNull { it.id == d.shapeId } as? ShapeEl ?: return
                val target = clampToPage(snapToVertex(p, tol, excludeId = s.id) ?: p)
                val moved = moveVertex(s, d.index, target)
                val inPage = moved.copy(points = moved.points.map(::clampToPage))
                drawing = syncInnerShape(base, inPage, updateSizes = true)
            }
            is Drag.Scale -> {
                val s = base.elements.firstOrNull { it.id == d.shapeId } as? ShapeEl ?: return
                val target = clampToPage(p)
                fun factor(t: Float, a: Float, c: Float): Float {
                    val span = c - a
                    if (abs(span) < 1e-3f) return 1f
                    return ((t - a) / span).coerceAtLeast(tol / abs(span))
                }
                val fx = factor(target.x, d.anchor.x, d.corner.x)
                val fy = factor(target.y, d.anchor.y, d.corner.y)
                val scaled = s.copy(points = s.points.map { q ->
                    clampToPage(Pt(d.anchor.x + (q.x - d.anchor.x) * fx, d.anchor.y + (q.y - d.anchor.y) * fy))
                })
                drawing = syncInnerShape(base, scaled, updateSizes = true)
            }
            is Drag.DimEnd -> {
                val dim = base.elements.firstOrNull { it.id == d.dimId } as? DimensionEl ?: return
                val fixed = if (d.endA) dim.b else dim.a
                val moved = clampToPage(Geometry.axisSnap(fixed, snapForDimension(p, tol, excludeId = dim.id)))
                val updated = if (d.endA) dim.copy(a = moved) else dim.copy(b = moved)
                drawing = base.copy(elements = base.elements.map { if (it.id == dim.id) updated else it })
            }
            is Drag.Move -> {
                // Clamp the shift so the whole element stays on the page instead of sliding off an edge.
                val pts = anchorPoints(d.original)
                val raw = p - d.start
                fun limit(v: Float, lo: Float, hi: Float) = if (lo <= hi) v.coerceIn(lo, hi) else v.coerceIn(hi, lo)
                val dx = limit(raw.x, -pts.minOf { it.x }, drawing.width - pts.maxOf { it.x })
                val dy = limit(raw.y, -pts.minOf { it.y }, drawing.height - pts.maxOf { it.y })
                val moved = translate(d.original, Pt(dx, dy))
                drawing = if (moved is ShapeEl) syncInnerShape(base, moved, updateSizes = false)
                else base.copy(elements = base.elements.map { if (it.id == moved.id) moved else it })
            }
            null -> Unit
        }
    }

    /**
     * Moves one corner. With auto-straighten on, horizontal / vertical neighbouring edges stay horizontal /
     * vertical (a rectangle is resized); with it off the corner moves freely.
     */
    private fun moveVertex(s: ShapeEl, i: Int, target: Pt): ShapeEl {
        val pts = s.points.toMutableList()
        if (!autoStraighten) {
            pts[i] = target
            return s.copy(points = pts)
        }
        val n = pts.size
        val old = pts[i]
        val eps = 0.5f
        val neighbours = buildList {
            if (s.closed || i > 0) add((i - 1 + n) % n)
            if (s.closed || i < n - 1) add((i + 1) % n)
        }.distinct().filter { it != i }
        for (j in neighbours) {
            val q = pts[j]
            when {
                abs(q.y - old.y) < eps && abs(q.x - old.x) >= eps -> pts[j] = Pt(q.x, target.y)
                abs(q.x - old.x) < eps && abs(q.y - old.y) >= eps -> pts[j] = Pt(target.x, q.y)
            }
        }
        pts[i] = target
        return s.copy(points = pts)
    }

    private fun translate(el: Element, d: Pt): Element = when (el) {
        is ShapeEl -> el.copy(points = el.points.map { it + d })
        is DimensionEl -> el.copy(a = el.a + d, b = el.b + d)
        is TextEl -> el.copy(at = el.at + d)
        is InkEl -> el.copy(points = el.points.map { it + d })
        is MarkerEl -> el.copy(at = el.at + d)
    }

    private fun handleTap(p: Pt, tol: Float) {
        // Markers, texts and size lines sit on top, then shape edges (open the size dialog), then shape interiors.
        drawing.elements.asReversed().firstOrNull { it is MarkerEl && Geometry.dist(it.at, p) <= tol * 1.5f }?.let {
            selectedId = it.id
            dialog = EditorDialog.EditMarker(it.id)
            return
        }
        drawing.elements.asReversed().firstOrNull { it is TextEl && Geometry.dist(it.at, p) <= tol * 1.5f }?.let {
            selectedId = it.id
            dialog = EditorDialog.EditText(it.id, (it as TextEl).at)
            return
        }
        drawing.elements.asReversed().firstOrNull { it is DimensionEl && Geometry.distToSegment(p, it.a, it.b) <= tol }?.let {
            selectedId = it.id
            dialog = EditorDialog.DimSize(it.id)
            return
        }
        nearestEdge(p, tol)?.let { (shape, edge) ->
            selectedId = shape.id
            dialog = EditorDialog.EdgeSize(shape.id, edge)
            return
        }
        selectedId = hitTest(p, tol)?.id
    }

    private fun nearestEdge(p: Pt, tol: Float): Pair<ShapeEl, Int>? {
        var best: Pair<ShapeEl, Int>? = null
        var bestD = tol
        // Prefer the selected shape when edges overlap (e.g. window sharing a wall line).
        val shapes = drawing.elements.filterIsInstance<ShapeEl>().sortedBy { if (it.id == selectedId) 0 else 1 }
        for (s in shapes) {
            for (i in 0 until s.edgeCount) {
                val (a, b) = s.edge(i)
                val d = Geometry.distToSegment(p, a, b)
                if (d < bestD - 0.01f) { bestD = d; best = s to i }
            }
        }
        return best
    }

    private fun hitTest(p: Pt, tol: Float): Element? {
        val els = drawing.elements.asReversed()
        els.firstOrNull { it is MarkerEl && Geometry.dist(it.at, p) <= tol * 1.5f }?.let { return it }
        els.firstOrNull { it is TextEl && Geometry.dist(it.at, p) <= tol * 1.5f }?.let { return it }
        els.firstOrNull { it is DimensionEl && Geometry.distToSegment(p, it.a, it.b) <= tol }?.let { return it }
        els.firstOrNull { it is InkEl && it.points.zipWithNext().any { (a, b) -> Geometry.distToSegment(p, a, b) <= tol } }
            ?.let { return it }
        nearestEdge(p, tol)?.let { return it.first }
        return els.filterIsInstance<ShapeEl>()
            .filter { it.closed && Geometry.pointInPolygon(p, it.points) }
            .minByOrNull { abs(Geometry.signedArea(it.points)) }
    }

    // ---------------- Snapping ----------------

    private fun allVertices(excludeId: String? = null): Sequence<Pt> = drawing.elements.asSequence()
        .filter { it.id != excludeId }
        .flatMap {
            when (it) {
                is ShapeEl -> it.points.asSequence()
                is DimensionEl -> sequenceOf(it.a, it.b)
                else -> emptySequence()
            }
        }

    private fun snapToVertex(p: Pt, tol: Float, excludeId: String? = null): Pt? =
        allVertices(excludeId).filter { Geometry.dist(it, p) <= tol }.minByOrNull { Geometry.dist(it, p) }

    private fun snapCorner(p: Pt, tol: Float): Pt {
        if (corners.size >= 3 && Geometry.dist(p, corners.first()) <= tol) return corners.first()
        snapToVertex(p, tol)?.let { return it }
        corners.forEach { if (Geometry.dist(it, p) <= tol) return it }
        val last = corners.lastOrNull() ?: return p
        return if (autoStraighten) Geometry.axisSnap(last, p) else p
    }

    /** Dimension ends stick to corners first, then to the nearest point on a wall / window line. */
    private fun snapForDimension(p: Pt, tol: Float, excludeId: String? = null): Pt {
        snapToVertex(p, tol, excludeId)?.let { return it }
        var best: Pt? = null
        var bestD = tol
        for (s in drawing.elements.filterIsInstance<ShapeEl>()) {
            if (s.id == excludeId) continue
            for (i in 0 until s.edgeCount) {
                val (a, b) = s.edge(i)
                val q = Geometry.projectOnSegment(p, a, b)
                val d = Geometry.dist(p, q)
                if (d < bestD) { bestD = d; best = q }
            }
        }
        return best ?: p
    }

    /** Finds the smallest closed shape enclosing [p]. */
    private fun enclosingShape(p: Pt): ShapeEl? = drawing.elements
        .filterIsInstance<ShapeEl>()
        .filter { it.closed && it.points.size >= 3 && Geometry.pointInPolygon(p, it.points) }
        .minByOrNull { abs(Geometry.signedArea(it.points)) }

    /** While dragging a box inside a wall, clamp/snap near its 4 borders so the box doesn't cross them. */
    private fun snapRectCorner(start: Pt?, p: Pt, tol: Float): Pt {
        val snapped = snapForDimension(p, tol)
        val host = start?.let { enclosingShape(it) } ?: return snapped
        val bb = Geometry.bounds(host.points)
        val x = if (snapped.x < bb[0] + tol && snapped.x > bb[0] - tol * 2f) bb[0]
        else if (snapped.x > bb[2] - tol && snapped.x < bb[2] + tol * 2f) bb[2]
        else snapped.x.coerceIn(bb[0], bb[2])
        val y = if (snapped.y < bb[1] + tol && snapped.y > bb[1] - tol * 2f) bb[1]
        else if (snapped.y > bb[3] - tol && snapped.y < bb[3] + tol * 2f) bb[3]
        else snapped.y.coerceIn(bb[1], bb[3])
        return Pt(x, y)
    }

    /** Snaps a newly drawn shape's corners to nearby existing borders and keeps it inside an enclosing wall. */
    private fun snapShapeToBorders(pts: List<Pt>, tol: Float, anchor: Pt? = null): List<Pt> {
        if (pts.isEmpty()) return pts
        val center = anchor ?: Pt(pts.map { it.x }.average().toFloat(), pts.map { it.y }.average().toFloat())
        val host = enclosingShape(center)
        val hostBb = host?.let { Geometry.bounds(it.points) }
        return pts.map { pt ->
            val s = snapForDimension(pt, tol)
            if (hostBb != null) {
                val x = when {
                    abs(s.x - hostBb[0]) <= tol || s.x < hostBb[0] -> hostBb[0]
                    abs(s.x - hostBb[2]) <= tol || s.x > hostBb[2] -> hostBb[2]
                    else -> s.x
                }
                val y = when {
                    abs(s.y - hostBb[1]) <= tol || s.y < hostBb[1] -> hostBb[1]
                    abs(s.y - hostBb[3]) <= tol || s.y > hostBb[3] -> hostBb[3]
                    else -> s.y
                }
                Pt(x, y)
            } else s
        }
    }

    /**
     * Adds [shape]; if it sits inside an enclosing 4-sided wall and the drawing already has a scale,
     * auto-fills its width/height and adds the top/bottom/left/right gap dimensions to the 4 borders.
     */
    private fun addShapeWithAutoGaps(shape: ShapeEl) {
        val scale = drawing.mmPerUnit()
        val center = if (shape.points.isNotEmpty())
            Pt(shape.points.map { it.x }.average().toFloat(), shape.points.map { it.y }.average().toFloat())
        else null
        val host = center?.let { enclosingShape(it) }
        if (scale == null || host == null || !shape.closed) {
            add(shape)
            return
        }
        val unit = lastUnit
        val sb = Geometry.bounds(shape.points)
        val hb = Geometry.bounds(host.points)
        val wMm = (sb[2] - sb[0]) * scale
        val hMm = (sb[3] - sb[1]) * scale
        // Width / height go on edges 0 / 1 of a plain box only; on other shapes those edges are slanted or partial.
        val autoSizes = if (!Geometry.isAxisBox(shape.points)) emptyMap() else buildMap {
            if (wMm > 1) put(0, measurementFromMm(wMm, unit))
            if (hMm > 1) put(1, measurementFromMm(hMm, unit))
        }
        val enriched = shape.copy(edgeSizes = shape.edgeSizes + autoSizes)
        // Off-centre so gap lines don't run through the inner shape's own width/height labels.
        val cx = sb[0] + (sb[2] - sb[0]) * 0.25f
        val cy = sb[1] + (sb[3] - sb[1]) * 0.25f
        val minGap = 6f
        val gaps = buildList<Element> {
            if (sb[1] - hb[1] > minGap) add(DimensionEl(a = Pt(cx, hb[1]), b = Pt(cx, sb[1]), size = measurementFromMm((sb[1] - hb[1]) * scale, unit), ownerShapeId = shape.id))
            if (hb[3] - sb[3] > minGap) add(DimensionEl(a = Pt(cx, sb[3]), b = Pt(cx, hb[3]), size = measurementFromMm((hb[3] - sb[3]) * scale, unit), ownerShapeId = shape.id))
            if (sb[0] - hb[0] > minGap) add(DimensionEl(a = Pt(hb[0], cy), b = Pt(sb[0], cy), size = measurementFromMm((sb[0] - hb[0]) * scale, unit), ownerShapeId = shape.id))
            if (hb[2] - sb[2] > minGap) add(DimensionEl(a = Pt(sb[2], cy), b = Pt(hb[2], cy), size = measurementFromMm((hb[2] - sb[2]) * scale, unit), ownerShapeId = shape.id))
        }
        commit(drawing.copy(elements = drawing.elements + enriched + gaps))
        selectedId = enriched.id
    }

    /** Recomputes an inner shape's auto-gap lines (and optionally its width/height) live while dragging or resizing. */
    private fun syncInnerShape(base: Drawing, updated: ShapeEl, updateSizes: Boolean): Drawing {
        val withoutGaps = base.elements.filterNot { it is DimensionEl && it.ownerShapeId == updated.id }
        val othersOnly = withoutGaps.filterNot { it.id == updated.id }
        val scale = base.copy(elements = othersOnly).mmPerUnit()
        val center = if (updated.points.isNotEmpty())
            Pt(updated.points.map { it.x }.average().toFloat(), updated.points.map { it.y }.average().toFloat())
        else null
        val host = center?.let { c ->
            othersOnly.filterIsInstance<ShapeEl>()
                .filter { it.closed && it.points.size >= 3 && Geometry.pointInPolygon(c, it.points) }
                .minByOrNull { abs(Geometry.signedArea(it.points)) }
        }
        if (scale == null || host == null || !updated.closed) {
            return base.copy(elements = withoutGaps.map { if (it.id == updated.id) updated else it })
        }
        val unit = lastUnit
        val sb = Geometry.bounds(updated.points)
        val hb = Geometry.bounds(host.points)
        val finalShape = if (updateSizes && Geometry.isAxisBox(updated.points)) {
            val wMm = (sb[2] - sb[0]) * scale
            val hMm = (sb[3] - sb[1]) * scale
            val newSizes = updated.edgeSizes.toMutableMap()
            if (wMm > 1) newSizes[0] = measurementFromMm(wMm, unit)
            if (hMm > 1) newSizes[1] = measurementFromMm(hMm, unit)
            updated.copy(edgeSizes = newSizes)
        } else updated
        val cx = sb[0] + (sb[2] - sb[0]) * 0.25f
        val cy = sb[1] + (sb[3] - sb[1]) * 0.25f
        val minGap = 6f
        val gaps = buildList<Element> {
            if (sb[1] - hb[1] > minGap) add(DimensionEl(a = Pt(cx, hb[1]), b = Pt(cx, sb[1]), size = measurementFromMm((sb[1] - hb[1]) * scale, unit), ownerShapeId = updated.id))
            if (hb[3] - sb[3] > minGap) add(DimensionEl(a = Pt(cx, sb[3]), b = Pt(cx, hb[3]), size = measurementFromMm((hb[3] - sb[3]) * scale, unit), ownerShapeId = updated.id))
            if (sb[0] - hb[0] > minGap) add(DimensionEl(a = Pt(hb[0], cy), b = Pt(sb[0], cy), size = measurementFromMm((sb[0] - hb[0]) * scale, unit), ownerShapeId = updated.id))
            if (hb[2] - sb[2] > minGap) add(DimensionEl(a = Pt(sb[2], cy), b = Pt(hb[2], cy), size = measurementFromMm((hb[2] - sb[2]) * scale, unit), ownerShapeId = updated.id))
        }
        return base.copy(elements = withoutGaps.map { if (it.id == updated.id) finalShape else it } + gaps)
    }

    private fun measurementFromMm(mm: Double, unit: LengthUnit): Measurement {
        if (unit == LengthUnit.FT_IN) {
            val totalInches = mm / 25.4
            val ft = (totalInches / 12.0).toInt()
            val remIn = totalInches - ft * 12.0
            val inStr = if (remIn < 0.05) "" else Measurement.formatNumber(remIn)
            return Measurement(ft.toString(), LengthUnit.FT_IN, inStr)
        }
        val v = mm / unit.mmPerUnit
        val rounded = when (unit) {
            LengthUnit.MM -> kotlin.math.round(v)
            else -> kotlin.math.round(v * 10.0) / 10.0
        }
        return Measurement(Measurement.formatNumber(rounded), unit)
    }
}
