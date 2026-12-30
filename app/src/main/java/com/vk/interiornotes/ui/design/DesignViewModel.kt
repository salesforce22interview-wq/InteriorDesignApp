package com.vk.interiornotes.ui.design

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vk.interiornotes.AppContainer
import com.vk.interiornotes.data.AreaEntity
import com.vk.interiornotes.design.DesignAssistant
import com.vk.interiornotes.design.DesignCommand
import com.vk.interiornotes.design.DesignItem
import com.vk.interiornotes.design.DesignPlanner
import com.vk.interiornotes.design.FurnitureKind
import com.vk.interiornotes.design.Opening
import com.vk.interiornotes.design.OpeningKind
import com.vk.interiornotes.data.RequirementEntity
import com.vk.interiornotes.design.RoomDesign
import com.vk.interiornotes.design.SketchSync
import com.vk.interiornotes.design.Wall
import com.vk.interiornotes.design.roomFromMeasurements
import com.vk.interiornotes.sketch.Drawing
import com.vk.interiornotes.sketch.LengthUnit
import com.vk.interiornotes.util.GeminiClient
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class DesignViewModel(private val areaId: Long, private val container: AppContainer) : ViewModel() {

    data class LogEntry(val text: String, val fromUser: Boolean, val ai: Boolean = false)

    private val repo = container.repository
    private val assistant = DesignAssistant(container.gemini)

    var area by mutableStateOf<AreaEntity?>(null)
        private set
    var design by mutableStateOf<RoomDesign?>(null)
        private set
    var selectedId by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set
    var exporting by mutableStateOf(false)
        private set
    val log = mutableStateListOf<LogEntry>()
    private val undoStack = ArrayDeque<RoomDesign>()
    private val redoStack = ArrayDeque<RoomDesign>()
    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)
        private set

    val feet: Boolean = container.prefs.lastUnit in setOf(LengthUnit.FT, LengthUnit.FT_IN, LengthUnit.IN)
    val aiEnabled: Boolean get() = container.gemini.enabled

    val selected: DesignItem? get() = design?.items?.firstOrNull { it.id == selectedId }
    val selectedOpening: Opening? get() = design?.openings?.firstOrNull { it.id == selectedId }

    /** Walls whose sketch drives this design (sizes, doors, windows and labelled furniture). */
    var linkedWalls by mutableStateOf<List<Wall>>(emptyList())
        private set
    private val syncLock = Mutex()
    private var savedDesign: RoomDesign? = null

    init {
        viewModelScope.launch {
            val a = repo.getArea(areaId) ?: return@launch
            area = a
            design = RoomDesign.fromJson(a.design) ?: withContext(Dispatchers.Default) {
                roomFromMeasurements(repo.listRequirements(areaId).filterNot { it.isReference }.map { Drawing.fromJson(it.drawingJson) })
            }
            savedDesign = design
            // Any change to a wall sketch (size, position or a new labelled box) shows up here straight away.
            repo.observeRequirements(areaId).collect { reqs -> syncFromSketches(reqs) }
        }
    }

    private suspend fun syncFromSketches(reqs: List<RequirementEntity>) = syncLock.withLock {
        if (dragStart != null) return@withLock
        val current = design ?: return@withLock
        val walls = withContext(Dispatchers.Default) { SketchSync.pickWalls(reqs, current) }
        linkedWalls = walls.map { it.wall }.sortedBy { it.ordinal }
        val next = withContext(Dispatchers.Default) { SketchSync.derive(walls, current) }
        if (next != current) {
            design = next
            if (selected == null && selectedOpening == null) selectedId = null
            savedDesign = next
            repo.getArea(areaId)?.let { repo.updateArea(it.copy(design = next.toJson())) }
        }
    }

    private fun pushUndo() {
        design?.let { undoStack.addLast(it); if (undoStack.size > 50) undoStack.removeFirst() }
        redoStack.clear(); canRedo = false
        canUndo = undoStack.isNotEmpty()
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        design?.let { redoStack.addLast(it) }
        canUndo = undoStack.isNotEmpty(); canRedo = redoStack.isNotEmpty()
        design = prev
        if (selected == null && selectedOpening == null) selectedId = null
        save()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        design?.let { undoStack.addLast(it) }
        canUndo = undoStack.isNotEmpty(); canRedo = redoStack.isNotEmpty()
        design = next
        if (selected == null && selectedOpening == null) selectedId = null
        save()
    }

    /** Saves a change made in 3D and mirrors it onto the wall sketches. */
    private fun save() {
        val d = design ?: return
        val before = savedDesign
        savedDesign = d
        val removed = before?.let { b ->
            (b.items.map { it.id } + b.openings.map { it.id }).toSet() - (d.items.map { it.id } + d.openings.map { it.id }).toSet()
        }.orEmpty()
        val unit = container.prefs.lastUnit
        container.appScope.launch {
            syncLock.withLock {
                val a = repo.getArea(areaId) ?: return@withLock
                repo.updateArea(a.copy(design = d.toJson()))
                val walls = SketchSync.pushToSketches(repo, areaId, d, removed, unit)
                if (d.items.any { it.wall in walls && !it.fromSketch }) {
                    val linked = d.copy(items = d.items.map { if (it.wall in walls) it.copy(fromSketch = true) else it })
                    withContext(Dispatchers.Main) {
                        if (design == d) { design = linked; savedDesign = linked }
                    }
                    repo.updateArea(a.copy(design = linked.toJson()))
                }
            }
        }
    }

    fun submit(text: String, imageUri: Uri? = null) {
        val d = design ?: return
        if ((text.isBlank() && imageUri == null) || busy) return
        val cleanText = text.trim()
        val label = when {
            imageUri != null && cleanText.isNotEmpty() -> "[Ref photo] $cleanText"
            imageUri != null -> "[Ref photo] Place this in the room"
            else -> cleanText
        }
        log += LogEntry(label, fromUser = true)
        busy = true
        viewModelScope.launch {
            val jpeg = if (imageUri != null) {
                withContext(Dispatchers.IO) {
                    val imported = container.photos.import(imageUri, maxSide = 1400)
                    val bytes = imported?.let { GeminiClient.jpegForUpload(it.path, maxSide = 1400) }
                    imported?.let { File(it.path).delete() }
                    bytes
                }
            } else null
            val reply = assistant.interpret(cleanText, d, feet, selectedId, imageBytes = jpeg)
            busy = false
            if (reply.design != d) {
                pushUndo()
                design = reply.design
                if (selected == null && selectedOpening == null) selectedId = null
                save()
            }
            val summary = buildList {
                reply.note?.let { add(it) }
                addAll(reply.messages)
            }.joinToString("\n").ifBlank { "No changes" }
            log += LogEntry(summary, fromUser = false, ai = reply.usedAi)
            while (log.size > 30) log.removeAt(0)
        }
    }

    fun apply(command: DesignCommand) {
        val d = design ?: return
        val result = DesignPlanner.apply(d, listOf(command), feet, selectedId)
        if (result.design == d) return
        pushUndo()
        design = result.design
        if (command.action == "add") selectedId = result.design.items.lastOrNull()?.id
        result.messages.lastOrNull()?.let { log += LogEntry(it, fromUser = false) }
        save()
    }

    /** Room size from the walls measured on this room's sketches (overrides floor-plan sizes). */
    fun useSiteMeasurements() {
        viewModelScope.launch {
            val m = withContext(Dispatchers.Default) {
                roomFromMeasurements(repo.listRequirements(areaId).filterNot { it.isReference }.map { Drawing.fromJson(it.drawingJson) })
            }
            if (m == RoomDesign()) {
                log += LogEntry("No measured walls in this room yet. Measure a wall on a photo or sketch first.", fromUser = false)
                return@launch
            }
            apply(DesignCommand(action = "room", roomWidthMm = m.width, roomDepthMm = m.depth, roomHeightMm = m.height))
        }
    }

    fun setOpenWalls(open: Set<com.vk.interiornotes.design.Wall>) {
        val d = design ?: return
        if (d.openWalls == open) return
        pushUndo()
        design = d.copy(openWalls = open, openings = d.openings.filter { it.wall !in open })
        save()
    }

    fun setRoomColors(wallColor: String?, floorColor: String?) {
        val d = design ?: return
        if (d.wallColor == wallColor && d.floorColor == floorColor) return
        pushUndo()
        design = d.copy(wallColor = wallColor, floorColor = floorColor)
        save()
    }

    fun add(kind: FurnitureKind) = apply(DesignCommand(action = "add", item = kind.name.lowercase()))

    fun addOpening(kind: OpeningKind) {
        val d = design ?: return
        val (next, added) = DesignPlanner.addOpening(d, kind)
        if (added == null) {
            log += LogEntry("No free wall space for another ${kind.label.lowercase()}.", fromUser = false)
            return
        }
        pushUndo()
        design = next
        selectedId = added.id
        save()
    }

    fun copySelected() {
        val sel = selected ?: return
        clipboard = sel.copy(fromSketch = false)
        log += LogEntry("Copied ${sel.displayName}. Tap Paste to place a copy.", fromUser = false)
    }

    fun pasteCopied() {
        val d = design ?: return
        val src = clipboard ?: return
        val wl = d.wallLength(src.wall)
        val len = src.length.coerceAtMost(wl)
        val shift = (len + 100f).coerceAtMost(wl)
        val nextOffset = if (src.offset + shift + len <= wl) src.offset + shift
        else (src.offset - shift).coerceAtLeast(0f)
        val copy = src.copy(
            id = java.util.UUID.randomUUID().toString(),
            offset = nextOffset.coerceIn(0f, (wl - len).coerceAtLeast(0f)),
            length = len,
            fromSketch = false,
        )
        pushUndo()
        design = DesignPlanner.clampToRoom(d.copy(items = d.items + copy))
        selectedId = copy.id
        log += LogEntry("Pasted ${copy.displayName} on ${copy.wall.label.lowercase()}.", fromUser = false)
        save()
    }

    companion object {
        /** Shared across rooms so a 3D unit copied in one room can be pasted into another. */
        var clipboard by mutableStateOf<com.vk.interiornotes.design.DesignItem?>(null)
    }

    fun deleteSelected() {
        val d = design ?: return
        val id = selectedId ?: return
        pushUndo()
        design = d.copy(items = d.items.filterNot { it.id == id }, openings = d.openings.filterNot { it.id == id })
        selectedId = null
        save()
    }

    // Plan-view dragging: one undo step per drag.
    private var dragStart: RoomDesign? = null

    fun beginDrag() { dragStart = design }

    fun dragTo(id: String, offset: Float) {
        val d = design ?: return
        design = DesignPlanner.slide(d, id, offset)
    }

    fun dragMoveTo(id: String, wall: com.vk.interiornotes.design.Wall, offset: Float) {
        val d = design ?: return
        design = DesignPlanner.moveTo(d, id, wall, offset)
    }

    fun dragOpening(id: String, wall: com.vk.interiornotes.design.Wall, offset: Float) {
        val d = design ?: return
        design = DesignPlanner.moveOpening(d, id, wall, offset)
    }

    fun dragResize(id: String, offset: Float, length: Float, depth: Float) {
        val d = design ?: return
        design = DesignPlanner.resize(d, id, offset, length, depth)
    }

    fun dragHeight(id: String, height: Float) {
        val d = design ?: return
        design = DesignPlanner.resizeHeight(d, id, height)
    }

    /** Attaches a gallery photo (e.g. custom wallpaper / mural) to the selected unit's front face. */
    fun setSelectedImage(uri: Uri?) {
        val d = design ?: return
        val id = selectedId ?: return
        if (uri == null) {
            pushUndo()
            design = d.copy(items = d.items.map { if (it.id == id) it.copy(imagePath = null) else it })
            save()
            return
        }
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) {
                runCatching { container.photos.import(uri, maxSide = 1024)?.path }.getOrNull()
            } ?: return@launch
            val cur = design ?: return@launch
            pushUndo()
            design = cur.copy(items = cur.items.map { if (it.id == id) it.copy(imagePath = path) else it })
            log += LogEntry("Applied custom photo to selected unit.", fromUser = false)
            save()
        }
    }

    /** Turns the selected unit to the next wall clockwise (one undo step). */
    fun rotateSelected() {
        val d = design ?: return
        val id = selectedId ?: return
        val next = DesignPlanner.rotate(d, id)
        if (next == d) {
            log += LogEntry("No room to turn this unit on the next wall.", fromUser = false)
            return
        }
        pushUndo()
        design = next
        save()
    }

    /**
     * Rebuilds the room from the wall sketches: sizes, positions, doors and windows go back to the sketches, and
     * units that were added only in 3D are removed. One undo step, so it can be reverted.
     */
    fun resetToSketches() {
        val d = design ?: return
        viewModelScope.launch {
            val reqs = repo.listRequirements(areaId)
            val walls = withContext(Dispatchers.Default) { SketchSync.pickWalls(reqs, d) }
            if (walls.isEmpty()) {
                log += LogEntry("There are no wall sketches to rebuild from.", fromUser = false)
                return@launch
            }
            val base = d.copy(items = emptyList(), openings = emptyList())
            val next = withContext(Dispatchers.Default) { SketchSync.derive(walls, base) }
            pushUndo()
            design = next
            selectedId = null
            log += LogEntry("Rebuilt from the wall sketches. Undo brings back the previous layout.", fromUser = false)
            save()
        }
    }

    fun endDrag() {
        val start = dragStart ?: return
        dragStart = null
        if (start != design) {
            undoStack.addLast(start); canUndo = true
            redoStack.clear(); canRedo = false
            save()
        }
    }

    fun share() {
        if (exporting) return
        exporting = true
        container.appScope.launch {
            try {
                val d = design ?: return@launch
                val a = repo.getArea(areaId) ?: return@launch
                repo.updateArea(a.copy(design = d.toJson()))
                val file = withContext(Dispatchers.IO) { container.pdf.exportDesignImage(areaId) }
                if (file != null) container.pdf.share(file)
            } finally {
                exporting = false
            }
        }
    }
}
