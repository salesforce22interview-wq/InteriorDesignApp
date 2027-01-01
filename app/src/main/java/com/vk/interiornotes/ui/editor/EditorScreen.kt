package com.vk.interiornotes.ui.editor

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Architecture
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Polyline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.foundation.layout.size
import com.vk.interiornotes.sketch.AutoSketch
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vk.interiornotes.appContainer
import com.vk.interiornotes.sketch.DimensionEl
import com.vk.interiornotes.sketch.InkEl
import com.vk.interiornotes.sketch.MarkerEl
import com.vk.interiornotes.sketch.MarkerType
import com.vk.interiornotes.sketch.SHAPE_LABEL_PRESETS
import com.vk.interiornotes.sketch.Selection
import com.vk.interiornotes.sketch.ShapeEl
import com.vk.interiornotes.sketch.SketchRenderer
import com.vk.interiornotes.sketch.TextEl
import com.vk.interiornotes.sketch.ViewTransform
import com.vk.interiornotes.sketch.mmPerUnit
import com.vk.interiornotes.ui.common.TextInputDialog

private val toolIcons: Map<Tool, ImageVector> = mapOf(
    Tool.SELECT to Icons.Default.TouchApp,
    Tool.DRAW to Icons.Default.Gesture,
    Tool.CORNERS to Icons.Default.Timeline,
    Tool.RECT to Icons.Default.CropSquare,
    Tool.DIMENSION to Icons.Default.Straighten,
    Tool.MARKER to Icons.Default.Place,
    Tool.TEXT to Icons.Default.TextFields,
    Tool.PEN to Icons.Default.Brush,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(requirementId: Long, onBack: () -> Unit) {
    val container = appContainer()
    val vm: EditorViewModel = viewModel(
        key = "editor-$requirementId",
        factory = viewModelFactory { initializer { EditorViewModel(requirementId, container) } },
    )
    val item = vm.item
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(vm.message) {
        vm.message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.message = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column(Modifier.clickable { vm.dialog = EditorDialog.Details }) {
                        Text(item?.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            item?.notes?.takeIf { it.isNotBlank() } ?: "Tap to add notes",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = vm::undo, enabled = vm.canUndo || vm.corners.isNotEmpty()) {
                        Icon(Icons.AutoMirrored.Filled.Undo, "Undo")
                    }
                    IconButton(onClick = vm::redo, enabled = vm.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
                    if (vm.hasPhoto) {
                        if (vm.autoSketching) CircularProgressIndicator(Modifier.size(24.dp).padding(2.dp))
                        else IconButton(onClick = vm::autoSketch) { Icon(Icons.Default.AutoAwesome, "Auto-sketch from photo (AI)") }
                    }
                    var showAudio by remember { mutableStateOf(false) }
                    IconButton(onClick = { showAudio = true }) {
                        Icon(
                            Icons.Default.Mic,
                            "Offline voice memo",
                            tint = if (item?.audioPath != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (showAudio && item != null) {
                        AudioMemoDialog(
                            itemId = item.id,
                            audioPath = item.audioPath,
                            onSaved = { vm.setAudioPath(it) },
                            onDismiss = { showAudio = false },
                        )
                    }
                    if (item?.isReference == false) Box {
                        var shareMenu by remember { mutableStateOf(false) }
                        IconButton(onClick = { shareMenu = true }) { Icon(Icons.Default.ViewInAr, "Link to 3D wall") }
                        DropdownMenu(expanded = shareMenu, onDismissRequest = { shareMenu = false }) {
                            run {
                                Text(
                                    "3D wall: " + (vm.linkedWall?.let { com.vk.interiornotes.design.SketchSync.titleFor(it) } ?: "not linked"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                                com.vk.interiornotes.design.Wall.entries.filter { it != vm.linkedWall }.forEach { w ->
                                    DropdownMenuItem(
                                        text = { Text("Use as ${com.vk.interiornotes.design.SketchSync.titleFor(w)}") },
                                        leadingIcon = { Icon(Icons.Default.ViewInAr, null) },
                                        onClick = { shareMenu = false; vm.linkToWall(w) },
                                    )
                                }
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                SketchCanvas(vm)
                HintBanner(vm, Modifier.align(Alignment.TopCenter).padding(8.dp))
            }
            BottomPanel(vm)
        }
    }

    EditorDialogs(vm)

    vm.autoResult?.let { det ->
        AlertDialog(
            onDismissRequest = { vm.autoResult = null },
            icon = { Icon(Icons.Default.AutoAwesome, null) },
            title = { Text("Auto-sketch") },
            text = {
                Text(
                    "Found: ${AutoSketch.summary(det)}.\n\n" +
                        "Trace on photo draws these outlines over the photo.\n" +
                        "Clean sketch adds a new straight-on sketch of this wall to the room, like one drawn by hand. " +
                        "Then tap the lines to enter the measured sizes.",
                )
            },
            confirmButton = { TextButton(onClick = vm::createCleanSketch) { Text("Clean sketch") } },
            dismissButton = { TextButton(onClick = vm::applyAutoOnPhoto) { Text("Trace on photo") } },
        )
    }
    if (vm.autoSketching) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Surface(shape = RoundedCornerShape(12.dp), color = Color(0xE61F3A5F), contentColor = Color.White) {
                Text("Reading the wall photo… (10-30 s)", Modifier.padding(16.dp))
            }
        }
    }
}

@Composable
private fun HintBanner(vm: EditorViewModel, modifier: Modifier) {
    val sel = vm.selected
    val text = when {
        vm.tool == Tool.CORNERS && vm.corners.size >= 3 -> "Tap the green point or \"Close shape\" to finish."
        sel is ShapeEl -> "Drag the round corner handles to adjust. Tap a line (orange +) to enter its size."
        vm.hasPhoto && vm.tool == Tool.DRAW && vm.drawing.elements.isEmpty() ->
            "Sketch on the photo: trace the wall, window or wardrobe with one finger, then tap lines to add sizes."
        else -> vm.tool.hint
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color(0xE61F3A5F),
        contentColor = Color.White,
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

@Composable
private fun SketchCanvas(vm: EditorViewModel) {
    val density = LocalDensity.current
    val renderer = remember(density.density) { SketchRenderer(density.density) }
    val pagePadding = with(density) { 28.dp.toPx() }
    val touchRadius = with(density) { 22.dp.toPx() }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    val drawing = vm.drawing
    val base = ViewTransform.fit(drawing.width, drawing.height, viewSize.width.toFloat(), viewSize.height.toFloat(), pagePadding)
    val transform = ViewTransform(base.scale * zoom, base.dx * zoom + pan.x, base.dy * zoom + pan.y)
    val currentTransform by rememberUpdatedState(transform)

    Box(Modifier.fillMaxSize().background(Color(0xFFDDE3EA)).onSizeChanged { viewSize = it }) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(vm) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val slop = viewConfiguration.touchSlop
                    val start = down.position
                    var last = start
                    var multi = false
                    var moved = false
                    fun page(o: Offset) = currentTransform.toPage(o.x, o.y)
                    fun tol() = touchRadius / currentTransform.scale
                    val handled = vm.onDown(page(start), tol())
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            if (!multi) { multi = true; vm.cancelInProgress() }
                            val z = event.calculateZoom()
                            val c = event.calculateCentroid(useCurrent = true)
                            val newZoom = (zoom * z).coerceIn(0.5f, 10f)
                            val applied = newZoom / zoom
                            pan = c - (c - pan) * applied + event.calculatePan()
                            zoom = newZoom
                        } else if (!multi) {
                            val pos = pressed[0].position
                            if (!moved && (pos - start).getDistance() > slop) moved = true
                            if (moved) {
                                if (handled) vm.onMove(page(pos), tol()) else pan += pos - last
                            }
                            last = pos
                        }
                        event.changes.forEach { it.consume() }
                    }
                    if (!multi && (handled || !moved)) vm.onUp(page(last), tol(), tap = !moved)
                }
            },
        ) {
            drawIntoCanvas { c ->
                val nc = c.nativeCanvas
                renderer.draw(nc, drawing, vm.photo, transform, Selection(vm.selectedId), showEditHints = true)
                when (vm.tool) {
                    Tool.CORNERS -> {
                        val pts = vm.corners.toList()
                        renderer.drawPreviewPolyline(nc, pts, false, transform, dashed = false)
                        vm.cornerPreview?.let { p ->
                            pts.lastOrNull()?.let { renderer.drawPreviewPolyline(nc, listOf(it, p), false, transform, dashed = true) }
                            renderer.drawPreviewPoints(nc, listOf(p), transform)
                        }
                        renderer.drawPreviewPoints(nc, pts, transform)
                    }
                    Tool.DRAW -> renderer.drawPreviewInk(nc, vm.stroke.toList(), transform, color = android.graphics.Color.parseColor("#E8590C"))
                    Tool.PEN -> renderer.drawPreviewInk(nc, vm.stroke.toList(), transform)
                    Tool.RECT -> {
                        val a = vm.dragA; val b = vm.dragB
                        if (a != null && b != null) {
                            renderer.drawPreviewPolyline(nc, vm.activeShape.fit(a, b), true, transform, dashed = true)
                        }
                    }
                    Tool.DIMENSION -> {
                        val a = vm.dragA; val b = vm.dragB
                        if (a != null && b != null) renderer.drawPreviewDimension(nc, a, b, transform)
                    }
                    else -> Unit
                }
            }
        }
        IconButton(
            onClick = { zoom = 1f; pan = Offset.Zero },
            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                .background(Color.White.copy(alpha = 0.85f), RoundedCornerShape(50)),
        ) { Icon(Icons.Default.ZoomOutMap, "Fit to screen", tint = Color(0xFF1F3A5F)) }
    }
}

@Composable
private fun BottomPanel(vm: EditorViewModel) {
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 6.dp)) {
            val sel = vm.selected
            when {
                vm.tool == Tool.CORNERS && vm.corners.isNotEmpty() -> Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(onClick = vm::undo) { Text("Undo point") }
                    OutlinedButton(enabled = vm.corners.size >= 2, onClick = { vm.finishCorners(closed = false) }) { Text("Finish open") }
                    FilledTonalButton(enabled = vm.corners.size >= 3, onClick = { vm.finishCorners(closed = true) }) { Text("Close shape") }
                }
                sel != null -> Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val name = when (sel) {
                        is ShapeEl -> {
                            val base = sel.label.ifBlank { if (sel.closed) "Shape" else "Line" }
                            val area = sel.areaSqFt()?.let { " • %.1f sq.ft".format(it) } ?: ""
                            // Non-box shapes carry no edge sizes, so show their overall size from the sketch scale.
                            val overall = if (area.isEmpty() && sel.closed) vm.drawing.mmPerUnit()?.let { k ->
                                val bb = com.vk.interiornotes.sketch.Geometry.bounds(sel.points)
                                " • %.1f × %.1f ft".format((bb[2] - bb[0]) * k / 304.8, (bb[3] - bb[1]) * k / 304.8)
                            } ?: "" else ""
                            base + area + overall
                        }
                        is DimensionEl -> "Size line" + (sel.size?.let { ": ${it.display()}" } ?: "")
                        is TextEl -> "Text"
                        is InkEl -> "Pen mark"
                        is MarkerEl -> "${sel.kind.label} (${sel.kind.code})"
                    }
                    Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (sel is ShapeEl) AssistChip(onClick = { vm.dialog = EditorDialog.ShapeLabel(sel.id) },
                        label = { Text("Label") }, leadingIcon = { Icon(Icons.Default.LocalOffer, null) })
                    if (sel is ShapeEl && sel.edgeSizes.isNotEmpty()) AssistChip(onClick = vm::redrawSelectedToScale,
                        label = { Text("To scale") }, leadingIcon = { Icon(Icons.Default.AspectRatio, null) })
                    if (sel is ShapeEl && sel.closed && sel.points.size == 4 && vm.hasPhoto) AssistChip(
                        onClick = vm::flattenPhotoFromSelected,
                        label = { Text("Flatten photo") },
                        leadingIcon = { Icon(Icons.Default.CropSquare, null) },
                    )
                    if (sel is DimensionEl) AssistChip(onClick = { vm.dialog = EditorDialog.DimSize(sel.id) },
                        label = { Text("Size") }, leadingIcon = { Icon(Icons.Default.Straighten, null) })
                    if (sel is TextEl) AssistChip(onClick = { vm.dialog = EditorDialog.EditText(sel.id, sel.at) },
                        label = { Text("Edit") }, leadingIcon = { Icon(Icons.Default.Edit, null) })
                    if (sel is MarkerEl) AssistChip(onClick = { vm.dialog = EditorDialog.EditMarker(sel.id) },
                        label = { Text("Note") }, leadingIcon = { Icon(Icons.Default.Edit, null) })
                    IconButton(onClick = vm::deleteSelected) { Icon(Icons.Default.Delete, "Delete", tint = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = vm::clearSelection) { Text("Done") }
                }
            }
            if (vm.tool == Tool.RECT) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    com.vk.interiornotes.sketch.ShapeKind.entries.forEach { k ->
                        val selected = vm.activeShape == k
                        val strokeColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        val fillColor = strokeColor.copy(alpha = if (selected) 0.22f else 0.10f)
                        FilterChip(
                            selected = selected,
                            onClick = { vm.activeShape = k },
                            label = {
                                Canvas(Modifier.size(22.dp)) {
                                    val pad = 2.dp.toPx()
                                    val w = size.width - pad * 2
                                    val h = size.height - pad * 2
                                    val path = androidx.compose.ui.graphics.Path().apply {
                                        k.unit.forEachIndexed { idx, pt ->
                                            val x = pad + pt.x * w
                                            val y = pad + pt.y * h
                                            if (idx == 0) moveTo(x, y) else lineTo(x, y)
                                        }
                                        close()
                                    }
                                    drawPath(path, color = fillColor)
                                    drawPath(path, color = strokeColor, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.6.dp.toPx()))
                                }
                            },
                        )
                    }
                }
            }
            if (vm.tool == Tool.MARKER) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MarkerType.entries.forEach { mt ->
                        FilterChip(
                            selected = vm.activeMarkerType == mt,
                            onClick = { vm.activeMarkerType = mt },
                            label = { Text("${mt.code} · ${mt.label}") },
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Options:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilterChip(
                    selected = vm.autoStraighten,
                    onClick = { vm.autoStraighten = !vm.autoStraighten },
                    label = { Text("Auto-straighten") },
                    leadingIcon = { Icon(Icons.Default.Straighten, null) },
                )
                if (vm.hasPhoto) FilterChip(
                    selected = vm.drawing.photoFade > 0f,
                    onClick = vm::togglePhotoFade,
                    label = { Text("Fade photo") },
                    leadingIcon = { Icon(Icons.Default.Opacity, null) },
                )
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(Tool.SELECT, Tool.DRAW, Tool.CORNERS, Tool.RECT, Tool.DIMENSION, Tool.MARKER, Tool.TEXT, Tool.PEN).forEach { t ->
                    FilterChip(
                        selected = vm.tool == t,
                        onClick = { vm.selectTool(t) },
                        label = { Text(t.title) },
                        leadingIcon = { Icon(toolIcons.getValue(t), null) },
                    )
                }
            }
        }
    }
}

@Composable
private fun EditorDialogs(vm: EditorViewModel) {
    when (val d = vm.dialog) {
        null -> Unit
        is EditorDialog.EdgeSize -> {
            val shape = vm.shapeById(d.shapeId)
            if (shape == null) vm.dialog = null else {
                val (a, b) = shape.edge(d.edge)
                val orientation = when {
                    kotlin.math.abs(a.y - b.y) < 0.5f -> "Width"
                    kotlin.math.abs(a.x - b.x) < 0.5f -> "Height"
                    else -> "Length"
                }
                val existing = shape.edgeSizes[d.edge]
                MeasurementDialog(
                    title = "$orientation" + (shape.label.takeIf { it.isNotBlank() }?.let { " – $it" } ?: ""),
                    initial = existing,
                    defaultUnit = vm.lastUnit,
                    onDismiss = { vm.dialog = null },
                    onRemove = existing?.let { { vm.setEdgeSize(d.shapeId, d.edge, null); vm.dialog = null } },
                    onSave = { vm.setEdgeSize(d.shapeId, d.edge, it); vm.dialog = null },
                )
            }
        }
        is EditorDialog.DimSize -> {
            val dim = vm.dimById(d.dimId)
            if (dim == null) vm.dialog = null else MeasurementDialog(
                title = "Size / offset",
                initial = dim.size,
                defaultUnit = vm.lastUnit,
                onDismiss = { vm.dialog = null },
                onRemove = dim.size?.let { { vm.setDimSize(d.dimId, null); vm.dialog = null } },
                onSave = { vm.setDimSize(d.dimId, it); vm.dialog = null },
            )
        }
        is EditorDialog.EditText -> {
            val existing = d.textId?.let { vm.textById(it) }
            TextInputDialog(
                title = if (existing == null) "Add note" else "Edit note",
                initial = existing?.text ?: "",
                label = "e.g. Wardrobe up to ceiling, loft above",
                onDismiss = { vm.dialog = null },
                onConfirm = { vm.setText(d.textId, d.at, it); vm.dialog = null },
            )
        }
        is EditorDialog.EditMarker -> {
            val marker = vm.markerById(d.markerId)
            if (marker == null) vm.dialog = null else MarkerDialog(
                initial = marker,
                onDismiss = { vm.dialog = null },
                onSave = { type, note -> vm.setMarkerNote(d.markerId, type, note); vm.dialog = null },
            )
        }
        is EditorDialog.ShapeLabel -> {
            val shape = vm.shapeById(d.shapeId)
            if (shape == null) vm.dialog = null else LabelDialog(
                initial = shape.label,
                roomName = vm.roomName,
                onDismiss = { vm.dialog = null },
                onSave = { vm.setLabel(d.shapeId, it); vm.dialog = null },
            )
        }
        EditorDialog.Details -> {
            val item = vm.item
            if (item == null) vm.dialog = null else DetailsDialog(
                title = item.title,
                notes = item.notes,
                onDismiss = { vm.dialog = null },
                onSave = { t, n -> vm.updateDetails(t, n); vm.dialog = null },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LabelDialog(initial: String, roomName: String?, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var label by remember { mutableStateOf(initial) }
    val (first, more) = remember(roomName) { com.vk.interiornotes.design.shapeLabelsForRoom(roomName) }
    var showMore by remember { mutableStateOf(initial.isNotBlank() && initial in more) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What is this shape?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (if (showMore) first + more else first).forEach { p ->
                        FilterChip(selected = label == p, onClick = { label = p }, label = { Text(p) })
                    }
                }
                if (more.isNotEmpty()) {
                    TextButton(onClick = { showMore = !showMore }) {
                        Text(if (showMore) "Show fewer" else "Show more (${more.size})")
                    }
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(label.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarkerDialog(initial: MarkerEl, onDismiss: () -> Unit, onSave: (MarkerType, String) -> Unit) {
    var type by remember { mutableStateOf(initial.kind) }
    var note by remember { mutableStateOf(initial.note) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Marker details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MarkerType.entries.forEach { mt ->
                        FilterChip(selected = type == mt, onClick = { type = mt }, label = { Text("${mt.code} · ${mt.label}") })
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Offset / note") },
                    placeholder = { Text("e.g. 4 ft from floor, 2 ft from left") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(type, note) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun DetailsDialog(title: String, notes: String, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var t by remember { mutableStateOf(title) }
    var n by remember { mutableStateOf(notes) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val speak = com.vk.interiornotes.ui.common.rememberVoiceInput("Speak requirement notes…") { spoken ->
        n = if (n.isBlank()) spoken else "$n\n$spoken"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Item details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(t, { t = it }, label = { Text("Title") }, placeholder = { Text("Wall A – Wardrobe") },
                    singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = n,
                    onValueChange = { n = it },
                    label = { Text("Requirement notes") },
                    placeholder = { Text("Sliding wardrobe, loft till ceiling, mirror on one shutter…") },
                    minLines = 4,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    trailingIcon = {
                        IconButton(onClick = speak) { Icon(Icons.Default.Mic, "Voice note") }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(enabled = t.isNotBlank(), onClick = { onSave(t.trim(), n.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AudioMemoDialog(
    itemId: Long,
    audioPath: String?,
    onSaved: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val memo = remember { com.vk.interiornotes.util.AudioMemo(context) }
    var recording by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var currentPath by remember(audioPath) { mutableStateOf(audioPath) }

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { memo.release() }
    }

    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            if (memo.startRecording(itemId) != null) recording = true
            else Toast.makeText(context, "Could not start recording", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Microphone permission is needed to record voice memos", Toast.LENGTH_SHORT).show()
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (recording) {
                val f = memo.stopRecording()
                recording = false
                if (f != null) { currentPath = f.absolutePath; onSaved(f.absolutePath) }
            }
            memo.stopPlayback()
            onDismiss()
        },
        title = { Text("Offline voice memo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    when {
                        recording -> "Recording… tap Stop when finished."
                        playing -> "Playing saved voice memo…"
                        currentPath != null -> "Voice memo saved offline on this wall."
                        else -> "Record a quick voice note for this wall — works completely offline."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = {
                        if (recording) {
                            val f = memo.stopRecording()
                            recording = false
                            if (f != null) {
                                currentPath = f.absolutePath
                                onSaved(f.absolutePath)
                                Toast.makeText(context, "Voice memo saved", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                                context, android.Manifest.permission.RECORD_AUDIO
                            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                if (memo.startRecording(itemId) != null) recording = true
                                else Toast.makeText(context, "Could not start recording", Toast.LENGTH_SHORT).show()
                            } else {
                                askMic.launch(android.Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    }) {
                        Text(if (recording) "Stop" else if (currentPath != null) "Re-record" else "Record")
                    }
                    val path = currentPath
                    if (path != null && !recording) {
                        OutlinedButton(onClick = {
                            if (playing) {
                                memo.stopPlayback()
                                playing = false
                            } else {
                                playing = true
                                memo.play(path) { playing = false }
                            }
                        }) { Text(if (playing) "Stop" else "Play") }
                    }
                }
                if (currentPath != null && !recording) {
                    TextButton(onClick = {
                        memo.stopPlayback()
                        playing = false
                        currentPath = null
                        onSaved(null)
                    }) { Text("Delete memo", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (recording) {
                    val f = memo.stopRecording()
                    recording = false
                    if (f != null) { currentPath = f.absolutePath; onSaved(f.absolutePath) }
                }
                memo.stopPlayback()
                onDismiss()
            }) { Text("Done") }
        },
    )
}
