package com.vk.interiornotes.ui.design

import android.app.Activity
import android.content.Intent
import android.graphics.RectF
import android.net.Uri
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HideImage
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vk.interiornotes.appContainer
import com.vk.interiornotes.design.DesignCommand
import com.vk.interiornotes.design.DesignPhraseParser
import com.vk.interiornotes.design.DesignRenderer
import com.vk.interiornotes.design.Finish
import com.vk.interiornotes.design.FurnitureKind
import com.vk.interiornotes.design.OpeningKind
import com.vk.interiornotes.design.Wall
import com.vk.interiornotes.design.SketchSync
import com.vk.interiornotes.design.formatLen
import com.vk.interiornotes.design.parseColorInput
import com.vk.interiornotes.design.parseHexColor
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.verticalScroll
import kotlin.math.hypot
import kotlin.math.roundToInt

private val SUGGESTIONS = listOf(
    "Wardrobe with center bed and full wall loft",
    "Make the wardrobe 8 feet tall",
    "Add side tables",
    "Dresser on right wall",
    "White finish for wardrobe",
    "Move bed to left wall",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DesignScreen(areaId: Long, onBack: () -> Unit) {
    val container = appContainer()
    val vm: DesignViewModel = viewModel(
        key = "design-$areaId",
        factory = viewModelFactory { initializer { DesignViewModel(areaId, container) } },
    )
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val renderer = remember(density) { DesignRenderer(density) }
    var plan by rememberSaveable { mutableStateOf(false) }
    var yaw by remember { mutableFloatStateOf(-32f) }
    var pitch by remember { mutableFloatStateOf(32f) }
    var input by rememberSaveable { mutableStateOf("") }
    var attachedImage by remember { mutableStateOf<Uri?>(null) }
    var editing by remember { mutableStateOf(false) }
    var roomDialog by remember { mutableStateOf(false) }
    var resetDialog by remember { mutableStateOf(false) }
    val pickItemPhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.setSelectedImage(uri)
    }
    var addMenu by remember { mutableStateOf(false) }
    var showAllKinds by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val pickRef = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) attachedImage = uri
    }

    fun viewFrom(targetYaw: Float, targetPitch: Float) {
        scope.launch {
            val y0 = yaw
            val p0 = pitch
            // Turn the short way round.
            var dy = (targetYaw - y0) % 360f
            if (dy > 180f) dy -= 360f
            if (dy < -180f) dy += 360f
            val anim = Animatable(0f)
            anim.animateTo(1f, tween(450)) {
                yaw = y0 + dy * value
                pitch = p0 + (targetPitch - p0) * value
            }
        }
    }

    val speak = com.vk.interiornotes.ui.common.rememberVoiceInput("Describe the design…") { spoken ->
        vm.submit(spoken)
        input = ""
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("3D design", maxLines = 1)
                        Text(vm.area?.name ?: "", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = vm::undo, enabled = vm.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
                    IconButton(onClick = vm::redo, enabled = vm.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
                    IconButton(onClick = { roomDialog = true }) { Icon(Icons.Default.Straighten, "Room size") }
                    IconButton(onClick = { resetDialog = true }) { Icon(Icons.Default.RestartAlt, "Reset to wall sketches") }
                    if (vm.exporting) CircularProgressIndicator(Modifier.size(24.dp).padding(end = 4.dp))
                    else IconButton(onClick = vm::share, enabled = vm.design?.items?.isNotEmpty() == true) { Icon(Icons.Default.Share, "Share") }
                },
            )
        },
    ) { padding ->
        val design = vm.design
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = !plan, onClick = { plan = false }, label = { Text("3D view") })
                FilterChip(selected = plan, onClick = { plan = true }, label = { Text("Top view") })
                Box(Modifier.weight(1f))
                Text(
                    if (vm.aiEnabled) "AI on" else "Offline",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .background(if (vm.aiEnabled) Color(0xFF2B8A3E) else Color(0xFF868E96), RoundedCornerShape(6.dp))
                        .clickable {
                            Toast.makeText(
                                context,
                                if (vm.aiEnabled) "Gemini AI understands free-form requests"
                                else "Offline: simple furniture phrases only. Add a free Gemini key: tap the Inteqo logo (top-left) → AI design assistant.",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                design?.let {
                    Text("L ${formatLen(it.width, vm.feet)} × W ${formatLen(it.depth, vm.feet)}, ceiling ${formatLen(it.height, vm.feet)}",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFFF8F6F2))) {
                if (design != null) {
                    var dragId by remember { mutableStateOf<String?>(null) }
                    var dragOpeningId by remember { mutableStateOf<String?>(null) }
                    var dragHandle by remember { mutableStateOf<DesignRenderer.PlanHandle?>(null) }
                    var dragStartOffset by remember { mutableFloatStateOf(0f) }
                    var dragStartLen by remember { mutableFloatStateOf(0f) }
                    var dragStartDepth by remember { mutableFloatStateOf(0f) }
                    var dragStartWall by remember { mutableStateOf(Wall.BACK) }
                    // 3D resize: the handle being dragged, the unit's size when the drag began, and the finger movement so far.
                    var handle3D by remember { mutableStateOf<DesignRenderer.Handle3D?>(null) }
                    var handle3DId by remember { mutableStateOf<String?>(null) }
                    var handle3DStart by remember { mutableStateOf(FloatArray(4)) }
                    var handle3DTotal by remember { mutableStateOf(FloatArray(2)) }
                    val touchPx = with(LocalDensity.current) { 28.dp.toPx() }
                    Canvas(
                        Modifier.fillMaxSize()
                            .pointerInput(plan) {
                                detectTapGestures { pos ->
                                    val b = RectF(0f, 0f, size.width.toFloat(), size.height.toFloat())
                                    if (plan) {
                                        vm.selectedId = vm.design?.let {
                                            renderer.hitPlan(it, b, pos.x, pos.y)?.id ?: renderer.hitPlanOpening(it, b, pos.x, pos.y)?.id
                                        }
                                    } else {
                                        vm.selectedId = vm.design?.let { renderer.hit3D(it, b, yaw, pitch, pos.x, pos.y)?.id }
                                    }
                                }
                            }
                            .pointerInput(plan) {
                                detectDragGestures(
                                    onDragStart = start@{ pos ->
                                        if (!plan) {
                                            val d = vm.design ?: return@start
                                            val b = RectF(0f, 0f, size.width.toFloat(), size.height.toFloat())
                                            val sel = d.items.firstOrNull { it.id == vm.selectedId }
                                            val hit = sel?.let { s ->
                                                renderer.handles3D(d, s, b, yaw, pitch)
                                                    .minByOrNull { h -> hypot((h.at.x - pos.x).toDouble(), (h.at.y - pos.y).toDouble()) }
                                                    ?.takeIf { h -> hypot((h.at.x - pos.x).toDouble(), (h.at.y - pos.y).toDouble()) <= touchPx }
                                            }
                                            if (sel != null && hit != null) {
                                                handle3D = hit
                                                handle3DId = sel.id
                                                handle3DStart = floatArrayOf(sel.offset, sel.length, sel.depth, sel.height)
                                                handle3DTotal = FloatArray(2)
                                                vm.beginDrag()
                                            }
                                            return@start
                                        }
                                        if (plan) {
                                            val d = vm.design ?: return@start
                                            val b = RectF(0f, 0f, size.width.toFloat(), size.height.toFloat())
                                            val sel = d.items.firstOrNull { it.id == vm.selectedId }
                                            val handle = sel?.let { renderer.hitPlanHandle(d, b, it, pos.x, pos.y) }
                                            if (sel != null && handle != null) {
                                                dragId = sel.id
                                                dragHandle = handle
                                                dragStartOffset = sel.offset
                                                dragStartLen = sel.length
                                                dragStartDepth = sel.depth
                                                dragStartWall = sel.wall
                                                vm.beginDrag()
                                                return@start
                                            }
                                            val hit = renderer.hitPlan(d, b, pos.x, pos.y)
                                            if (hit != null) {
                                                vm.selectedId = hit.id
                                                dragId = hit.id
                                                dragHandle = null
                                                dragStartOffset = hit.offset
                                                dragStartLen = hit.length
                                                dragStartDepth = hit.depth
                                                dragStartWall = hit.wall
                                                vm.beginDrag()
                                                return@start
                                            }
                                            val door = renderer.hitPlanOpening(d, b, pos.x, pos.y)
                                            if (door != null) {
                                                vm.selectedId = door.id
                                                dragOpeningId = door.id
                                                dragStartLen = door.width
                                                vm.beginDrag()
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        if (handle3DId != null) { handle3DId = null; handle3D = null; vm.endDrag() }
                                        else if (dragId != null || dragOpeningId != null) { dragId = null; dragOpeningId = null; dragHandle = null; vm.endDrag() }
                                    },
                                    onDragCancel = {
                                        if (handle3DId != null) { handle3DId = null; handle3D = null; vm.endDrag() }
                                        else if (dragId != null || dragOpeningId != null) { dragId = null; dragOpeningId = null; dragHandle = null; vm.endDrag() }
                                    },
                                    onDrag = drag@{ change, amount ->
                                        change.consume()
                                        val d = vm.design ?: return@drag
                                        if (!plan) {
                                            val hd = handle3D
                                            val hid = handle3DId
                                            if (hd != null && hid != null) {
                                                // Finger movement projected onto the unit's world axis, in mm.
                                                val t = handle3DTotal
                                                handle3DTotal = floatArrayOf(t[0] + amount.x, t[1] + amount.y)
                                                val den = (hd.dx * hd.dx + hd.dy * hd.dy).coerceAtLeast(1e-6f)
                                                val mm = (handle3DTotal[0] * hd.dx + handle3DTotal[1] * hd.dy) / den
                                                fun snap25(v: Float) = (v / 25f).roundToInt() * 25f
                                                val s = handle3DStart
                                                when (hd.kind) {
                                                    DesignRenderer.Handle3DKind.LENGTH -> vm.dragResize(hid, s[0], snap25(s[1] + mm).coerceAtLeast(300f), s[2])
                                                    DesignRenderer.Handle3DKind.DEPTH -> vm.dragResize(hid, s[0], s[1], snap25(s[2] + mm).coerceAtLeast(25f))
                                                    DesignRenderer.Handle3DKind.HEIGHT -> vm.dragHeight(hid, snap25(s[3] + mm))
                                                }
                                            } else {
                                                yaw += amount.x * 0.35f
                                                pitch = (pitch - amount.y * 0.25f).coerceIn(0f, 88f)
                                            }
                                        } else {
                                            val b = RectF(0f, 0f, size.width.toFloat(), size.height.toFloat())
                                            val pv = renderer.planView(d, b)
                                            val wx = pv.wx(change.position.x).coerceIn(0f, d.width)
                                            val wy = pv.wy(change.position.y).coerceIn(0f, d.depth)
                                            fun snap(v: Float) = (v / 25f).roundToInt() * 25f
                                            dragOpeningId?.let { oid ->
                                                val wall = listOf(
                                                    Wall.BACK to wy, Wall.FRONT to (d.depth - wy), Wall.LEFT to wx, Wall.RIGHT to (d.width - wx),
                                                ).filter { it.first !in d.openWalls }.minByOrNull { it.second }?.first ?: return@drag
                                                val along = if (wall.alongX) wx else wy
                                                vm.dragOpening(oid, wall, snap(along - dragStartLen / 2f))
                                                return@drag
                                            }
                                            val id = dragId ?: return@drag
                                            val handle = dragHandle
                                            if (handle != null) {
                                                val w = dragStartWall
                                                val along = if (w.alongX) wx else wy
                                                val startEnd = dragStartOffset + dragStartLen
                                                when (handle) {
                                                    DesignRenderer.PlanHandle.START -> {
                                                        val newStart = snap(along).coerceIn(0f, startEnd - 300f)
                                                        vm.dragResize(id, newStart, startEnd - newStart, dragStartDepth)
                                                    }
                                                    DesignRenderer.PlanHandle.END -> {
                                                        val newEnd = snap(along).coerceIn(dragStartOffset + 300f, d.wallLength(w))
                                                        vm.dragResize(id, dragStartOffset, newEnd - dragStartOffset, dragStartDepth)
                                                    }
                                                    DesignRenderer.PlanHandle.DEPTH -> {
                                                        val dep = when (w) {
                                                            Wall.BACK -> wy
                                                            Wall.FRONT -> d.depth - wy
                                                            Wall.LEFT -> wx
                                                            Wall.RIGHT -> d.width - wx
                                                        }
                                                        vm.dragResize(id, dragStartOffset, dragStartLen, snap(dep))
                                                    }
                                                }
                                            } else {
                                                // Snap to whichever wall the finger is closest to.
                                                val dists = listOf(
                                                    Wall.BACK to wy,
                                                    Wall.FRONT to (d.depth - wy),
                                                    Wall.LEFT to wx,
                                                    Wall.RIGHT to (d.width - wx),
                                                )
                                                val wall = dists.minBy { it.second }.first
                                                val posAlong = if (wall.alongX) wx else wy
                                                val offset = snap(posAlong - dragStartLen / 2f)
                                                vm.dragMoveTo(id, wall, offset)
                                            }
                                        }
                                    },
                                )
                            },
                    ) {
                        drawIntoCanvas { c ->
                            val b = RectF(0f, 0f, size.width, size.height)
                            if (plan) renderer.drawPlan(c.nativeCanvas, design, b, vm.selectedId, vm.feet)
                            else renderer.draw3D(c.nativeCanvas, design, b, yaw, pitch, vm.selectedId, vm.feet)
                        }
                    }
                    if (design.items.isEmpty()) {
                        Text(
                            "Say or type what you want, e.g. \"wardrobe with center bed and full wall loft\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF495057),
                            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
                                .background(Color.White.copy(alpha = 0.9f), RoundedCornerShape(8.dp)).padding(10.dp),
                        )
                    }
                    Column(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalAlignment = Alignment.End) {
                        Text(
                            if (plan) "Drag furniture, doors or windows to move (any wall) • drag handles to resize"
                            else "Drag to orbit • drag a white dot on the selected unit to resize",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF6C757D),
                            modifier = Modifier.padding(top = if (plan) 0.dp else 40.dp),
                        )
                        if (vm.linkedWalls.isNotEmpty()) {
                            Text(
                                "Synced with sketches: " + vm.linkedWalls.joinToString(", ") { it.label.removeSuffix(" wall") },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF2B8A3E),
                                modifier = Modifier.padding(top = 2.dp)
                                    .background(Color.White.copy(alpha = 0.9f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (!plan) {
                        // One-tap straight views: standing in the room, looking square at a wall.
                        Row(
                            Modifier.align(Alignment.TopStart).padding(6.dp).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            ViewChip("Straight view") { viewFrom(0f, 6f) }
                            ViewChip("Left wall") { viewFrom(90f, 6f) }
                            ViewChip("Right wall") { viewFrom(-90f, 6f) }
                            ViewChip("Entrance wall") { viewFrom(180f, 6f) }
                            ViewChip("3D corner") { viewFrom(-32f, 32f) }
                        }
                    }
                } else {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
            }

            // Furniture list + actions on the selected one.
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    AssistChip(onClick = { addMenu = true }, label = { Text("Add") }, leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(18.dp)) })
                    DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false; showAllKinds = false }) {
                        val recommended = com.vk.interiornotes.design.kindsForRoom(vm.area?.name)
                        val others = FurnitureKind.entries.filterNot { it in recommended }
                        if (others.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text("For ${vm.area?.name ?: "this room"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) },
                                onClick = {},
                                enabled = false,
                            )
                        }
                        recommended.forEach { k ->
                            DropdownMenuItem(text = { Text(k.label) }, onClick = { addMenu = false; showAllKinds = false; vm.add(k) })
                        }
                        androidx.compose.material3.HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Doors, windows & arches", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                            onClick = {},
                            enabled = false,
                        )
                        OpeningKind.entries.forEach { k ->
                            DropdownMenuItem(text = { Text(k.label) }, onClick = { addMenu = false; showAllKinds = false; vm.addOpening(k) })
                        }
                        if (others.isNotEmpty()) {
                            androidx.compose.material3.HorizontalDivider()
                            if (!showAllKinds) {
                                DropdownMenuItem(
                                    text = { Text("Show more items (${others.size})", color = MaterialTheme.colorScheme.primary) },
                                    leadingIcon = { Icon(Icons.Default.ExpandMore, null, Modifier.size(18.dp)) },
                                    onClick = { showAllKinds = true },
                                )
                            } else {
                                DropdownMenuItem(
                                    text = { Text("Other items", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    leadingIcon = { Icon(Icons.Default.ExpandLess, null, Modifier.size(18.dp)) },
                                    onClick = { showAllKinds = false },
                                )
                                others.forEach { k ->
                                    DropdownMenuItem(text = { Text(k.label) }, onClick = { addMenu = false; showAllKinds = false; vm.add(k) })
                                }
                            }
                        }
                    }
                }
                DesignViewModel.clipboard?.let { clip ->
                    AssistChip(
                        onClick = vm::pasteCopied,
                        label = { Text("Paste ${clip.displayName}") },
                        leadingIcon = { Icon(Icons.Default.ContentPaste, null, Modifier.size(16.dp)) },
                    )
                }
                design?.items?.forEach { item ->
                    FilterChip(
                        selected = item.id == vm.selectedId,
                        onClick = { vm.selectedId = if (vm.selectedId == item.id) null else item.id },
                        label = { Text(item.displayName) },
                    )
                }
                design?.openings?.forEach { o ->
                    FilterChip(
                        selected = o.id == vm.selectedId,
                        onClick = { vm.selectedId = if (vm.selectedId == o.id) null else o.id },
                        label = { Text("${o.kind.label} (${o.wall.label.removeSuffix(" wall").lowercase()})") },
                    )
                }
            }
            vm.selectedOpening?.let { o ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${o.kind.label} ${formatLen(o.width, vm.feet)} wide on the ${o.wall.label.lowercase()}, " +
                            "${formatLen(o.offset, vm.feet)} from the corner. Drag it in Top view to move.",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = vm::deleteSelected) { Icon(Icons.Default.Delete, "Delete", tint = MaterialTheme.colorScheme.error) }
                }
            }
            vm.selected?.let { sel ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
                    Text(
                        com.vk.interiornotes.design.DesignPlanner.describe(sel, vm.feet).replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { editing = true }) { Icon(Icons.Default.Edit, null, Modifier.size(18.dp)); Text(" Edit") }
                        IconButton(onClick = { pickItemPhoto.launch("image/*") }) { Icon(Icons.Default.AddPhotoAlternate, "Set or replace photo") }
                        if (sel.imagePath != null) {
                            IconButton(onClick = { vm.setSelectedImage(null) }) { Icon(Icons.Default.HideImage, "Remove photo") }
                        }
                        IconButton(onClick = vm::rotateSelected) { Icon(Icons.Default.RotateRight, "Turn 90° to next wall") }
                        IconButton(onClick = vm::copySelected) { Icon(Icons.Default.ContentCopy, "Copy") }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = vm::deleteSelected) { Icon(Icons.Default.Delete, "Delete", tint = MaterialTheme.colorScheme.error) }
                    }
                }
            }

            // Assistant conversation.
            Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).navigationBarsPadding()) {
                    if (vm.log.isEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SUGGESTIONS.forEach { s -> AssistChip(onClick = { vm.submit(s) }, label = { Text(s, style = MaterialTheme.typography.labelSmall) }) }
                        }
                    } else {
                        val listState = rememberLazyListState()
                        LaunchedEffect(vm.log.size, vm.busy) {
                            listState.animateScrollToItem(maxOf(0, vm.log.size - 1 + if (vm.busy) 1 else 0))
                        }
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 110.dp), state = listState) {
                            items(vm.log) { e ->
                                Row(Modifier.padding(vertical = 2.dp)) {
                                    if (!e.fromUser) Icon(
                                        Icons.Default.AutoAwesome, null, Modifier.size(14.dp).padding(top = 2.dp),
                                        tint = if (e.ai) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    )
                                    Text(
                                        e.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (e.fromUser) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (e.fromUser) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 4.dp),
                                    )
                                }
                            }
                            if (vm.busy) item {
                                Text(
                                    if (vm.aiEnabled) "Thinking… (asking Gemini)" else "Working…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    if (attachedImage != null) {
                        AssistChip(
                            onClick = { attachedImage = null },
                            label = { Text("Reference photo attached", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = { Icon(Icons.Default.AddPhotoAlternate, null, Modifier.size(16.dp)) },
                            trailingIcon = { Icon(Icons.Default.Close, "Remove", Modifier.size(16.dp)) },
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            pickRef.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }) { Icon(Icons.Default.AddPhotoAlternate, "Attach reference photo") }
                        OutlinedTextField(
                            input, { input = it },
                            placeholder = { Text(if (attachedImage != null) "Where to place it? (optional)" else if (vm.aiEnabled) "Describe changes (AI)…" else "e.g. wardrobe on left wall 7 ft") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                vm.submit(input, attachedImage); input = ""; attachedImage = null
                            }),
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = speak) { Icon(Icons.Default.Mic, "Speak") }
                        if (vm.busy) CircularProgressIndicator(Modifier.size(24.dp))
                        else IconButton(
                            onClick = { vm.submit(input, attachedImage); input = ""; attachedImage = null },
                            enabled = input.isNotBlank() || attachedImage != null,
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, "Send")
                        }
                    }
                }
            }
        }
    }

    if (editing) vm.selected?.let { sel ->
        ItemDialog(sel, vm.feet, onDismiss = { editing = false }) { cmd ->
            editing = false
            vm.apply(cmd)
        }
    }
    if (resetDialog) vm.design?.let { d ->
        val added = d.items.count { !it.fromSketch }
        AlertDialog(
            onDismissRequest = { resetDialog = false },
            title = { Text("Reset to wall sketches?") },
            text = {
                Text(
                    "Sizes, positions, doors and windows go back to the wall sketches. " +
                        (if (added > 0) "$added unit(s) added only in 3D will be removed. " else "") +
                        "You can Undo this.",
                )
            },
            confirmButton = { TextButton(onClick = { resetDialog = false; vm.resetToSketches() }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { resetDialog = false }) { Text("Cancel") } },
        )
    }
    if (roomDialog) vm.design?.let { d ->
        RoomSizeDialog(d.width, d.depth, d.height, vm.feet, d.openWalls, d.wallColor, d.floorColor, onDismiss = { roomDialog = false },
            onUseMeasured = { roomDialog = false; vm.useSiteMeasurements() }) { w, dep, h, open, wallCol, floorCol ->
            roomDialog = false
            vm.setOpenWalls(open)
            vm.setRoomColors(wallCol, floorCol)
            vm.apply(DesignCommand(action = "room", roomWidthMm = w, roomDepthMm = dep, roomHeightMm = h))
        }
    }
}

@Composable
private fun ViewChip(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelMedium,
        color = Color(0xFF1F3A5F),
        modifier = Modifier
            .background(Color.White.copy(alpha = 0.92f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

private fun toField(mm: Float, feet: Boolean): String =
    if (feet) "%.2f".format(mm / 304.8f).trimEnd('0').trimEnd('.') else mm.roundToInt().toString()

private fun fromField(s: String, feet: Boolean): Float? =
    s.trim().replace(',', '.').toFloatOrNull()?.takeIf { it > 0 }?.let { DesignPhraseParser.toMm(it, if (feet) "ft" else "mm") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemDialog(
    item: com.vk.interiornotes.design.DesignItem,
    feet: Boolean,
    onDismiss: () -> Unit,
    onSave: (DesignCommand) -> Unit,
) {
    val l0 = remember { toField(item.length, feet) }
    val d0 = remember { toField(item.depth, feet) }
    val h0 = remember { toField(item.height, feet) }
    var length by remember { mutableStateOf(l0) }
    var depth by remember { mutableStateOf(d0) }
    var height by remember { mutableStateOf(h0) }
    var finish by remember { mutableStateOf(item.finish) }
    var customHex by remember { mutableStateOf(item.customColor.orEmpty()) }
    var wall by remember { mutableStateOf(item.wall) }
    var style by remember { mutableStateOf(item.style ?: "rect") }
    var customName by remember { mutableStateOf(item.name.orEmpty()) }
    val unit = if (feet) "ft" else "mm"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.displayName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val num = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                if (item.kind == FurnitureKind.CUSTOM) {
                    OutlinedTextField(
                        customName, { customName = it },
                        label = { Text("Name") },
                        placeholder = { Text("e.g. Pooja arch, CNC Jaali, Fridge") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(length, { length = it }, label = { Text(if (item.kind == FurnitureKind.BED) "Width ($unit)" else "Length ($unit)") },
                        singleLine = true, keyboardOptions = num, modifier = Modifier.weight(1f))
                    OutlinedTextField(depth, { depth = it }, label = { Text(if (item.kind == FurnitureKind.BED) "Length ($unit)" else "Depth ($unit)") },
                        singleLine = true, keyboardOptions = num, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(height, { height = it }, label = { Text("Height ($unit)") }, singleLine = true,
                    keyboardOptions = num, modifier = Modifier.fillMaxWidth())
                Text("Wall", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Wall.entries.forEach { w -> FilterChip(selected = wall == w, onClick = { wall = w }, label = { Text(w.label.removeSuffix(" wall")) }) }
                }
                if (item.kind == FurnitureKind.MIRROR) {
                    Text("Shape", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("rect" to "Rect", "round" to "Round", "arch" to "Arch", "oval" to "Oval").forEach { (id, label) ->
                            FilterChip(selected = style == id, onClick = { style = id }, label = { Text(label) })
                        }
                    }
                }
                Text("Finish", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Finish.entries.forEach { f ->
                        FilterChip(
                            selected = finish == f && customHex.isBlank(), onClick = { finish = f; customHex = "" },
                            label = { Text(f.label) },
                            leadingIcon = {
                                Box(Modifier.size(12.dp).background(Color(android.graphics.Color.parseColor(f.colorHex)), RoundedCornerShape(3.dp)))
                            },
                        )
                    }
                }
                HexColorField(customHex, { customHex = it })
            }
        },
        confirmButton = {
            val colorOk = customHex.isBlank() || parseColorInput(customHex) != null
            TextButton(enabled = colorOk, onClick = {
                onSave(
                    DesignCommand(
                        action = "update", item = item.kind.name.lowercase(),
                        wall = wall.name.lowercase().takeIf { wall != item.wall },
                        lengthMm = if (length != l0) fromField(length, feet) else null,
                        depthMm = if (depth != d0) fromField(depth, feet) else null,
                        heightMm = if (height != h0) fromField(height, feet) else null,
                        finish = parseColorInput(customHex) ?: finish.name.lowercase(),
                        style = if (item.kind == FurnitureKind.MIRROR) style else null,
                        name = if (item.kind == FurnitureKind.CUSTOM) customName.trim().takeIf { it.isNotEmpty() } else null,
                    ),
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Free-form colour name ("cream", "navy blue") or "#RRGGBB" hex code with a live swatch. */
@Composable
private fun HexColorField(value: String, onChange: (String) -> Unit, label: String = "Custom colour (name or code)", hint: String = "Optional. Overrides the finish above") {
    val hex = parseColorInput(value)
    val invalid = value.isNotBlank() && hex == null
    OutlinedTextField(
        value, onChange,
        label = { Text(label) },
        placeholder = { Text("e.g. cream, sage, navy or #A1B2C3") },
        singleLine = true,
        isError = invalid,
        supportingText = { Text(if (invalid) "Enter a valid colour name (e.g. cream, navy) or hex code (e.g. #8B5A2B)" else hint) },
        leadingIcon = {
            Box(
                Modifier.size(20.dp)
                    .background(hex?.let { Color(android.graphics.Color.parseColor(it)) } ?: Color.Transparent, RoundedCornerShape(4.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp)),
            )
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RoomSizeDialog(
    w: Float, d: Float, h: Float, feet: Boolean, openWalls: Set<Wall>,
    initialWallColor: String?, initialFloorColor: String?,
    onDismiss: () -> Unit,
    onUseMeasured: () -> Unit,
    onSave: (Float?, Float?, Float?, Set<Wall>, String?, String?) -> Unit,
) {
    var open by remember { mutableStateOf(openWalls) }
    var width by remember { mutableStateOf(toField(w, feet)) }
    var depth by remember { mutableStateOf(toField(d, feet)) }
    var height by remember { mutableStateOf(toField(h, feet)) }
    var wallColor by remember { mutableStateOf(initialWallColor.orEmpty()) }
    var floorColor by remember { mutableStateOf(initialFloorColor.orEmpty()) }
    val unit = if (feet) "ft" else "mm"
    val num = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Room size & colours") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The floor size from the plan or the walls measured in this room. Length runs along Wall A (and C), " +
                    "width along Wall B (and D).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onUseMeasured) { Text("Use site measurements") }
                OutlinedTextField(width, { width = it }, label = { Text("Length – Wall A / C ($unit)") }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(depth, { depth = it }, label = { Text("Width – Wall B / D ($unit)") }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(height, { height = it }, label = { Text("Ceiling height ($unit)") }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
                Text("Open sides (no wall, e.g. living open to dining):", style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    for (wall in listOf(Wall.BACK, Wall.RIGHT, Wall.FRONT, Wall.LEFT)) {
                        androidx.compose.material3.Checkbox(wall in open, { on -> open = if (on) open + wall else open - wall })
                        Text(SketchSync.titleFor(wall).removePrefix("Wall ").substringBefore(" ("), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                HexColorField(wallColor, { wallColor = it }, label = "Wall colour (name or code)", hint = "Optional. Leave blank for default cream")
                HexColorField(floorColor, { floorColor = it }, label = "Floor colour (name or code)", hint = "Optional. Leave blank for default wood")
            }
        },
        confirmButton = {
            val colorsOk = (wallColor.isBlank() || parseColorInput(wallColor) != null) &&
                (floorColor.isBlank() || parseColorInput(floorColor) != null)
            TextButton(enabled = colorsOk, onClick = {
                onSave(fromField(width, feet), fromField(depth, feet), fromField(height, feet), open, parseColorInput(wallColor), parseColorInput(floorColor))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
