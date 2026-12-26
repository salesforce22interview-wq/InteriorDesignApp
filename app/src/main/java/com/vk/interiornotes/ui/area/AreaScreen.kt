package com.vk.interiornotes.ui.area

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.appContainer
import com.vk.interiornotes.data.RequirementEntity
import com.vk.interiornotes.sketch.Drawing
import com.vk.interiornotes.ui.common.ConfirmDialog
import com.vk.interiornotes.ui.common.EmptyState
import com.vk.interiornotes.ui.common.SketchThumbnail
import com.vk.interiornotes.ui.common.TextInputDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AreaScreen(areaId: Long, onBack: () -> Unit, onOpenItem: (Long) -> Unit) {
    val container = appContainer()
    val repo = container.repository
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val area by remember(areaId) { repo.observeArea(areaId) }.collectAsState(initial = null)
    val items by remember(areaId) { repo.observeRequirements(areaId) }.collectAsState(initial = null)
    var busy by remember { mutableStateOf(false) }
    var captureFile by rememberSaveable { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<RequirementEntity?>(null) }
    var deleting by remember { mutableStateOf<RequirementEntity?>(null) }

    fun createFromPhoto(uri: Uri, cleanup: File? = null) {
        busy = true
        scope.launch {
            val imported = withContext(Dispatchers.IO) { container.photos.import(uri) }
            cleanup?.delete()
            if (imported == null) {
                busy = false
                Toast.makeText(context, "Could not read that photo", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val drawing = Drawing(width = imported.width.toFloat(), height = imported.height.toFloat())
            val id = repo.createRequirement(areaId, imported.path, drawing)
            busy = false
            onOpenItem(id)
        }
    }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = captureFile?.let(::File)
        captureFile = null
        if (ok && file != null && file.length() > 0) createFromPhoto(Uri.fromFile(file), cleanup = file)
        else file?.delete()
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) createFromPhoto(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(area?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { if (busy) CircularProgressIndicator(Modifier.size(24.dp).padding(end = 4.dp)) },
            )
        },
        bottomBar = {
            BottomAppBar {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CaptureButton("Photo", Icons.Default.PhotoCamera, Modifier.weight(1f), enabled = !busy) {
                        runCatching {
                            val (file, uri) = container.photos.newCaptureTarget()
                            captureFile = file.absolutePath
                            takePicture.launch(uri)
                        }.onFailure { Toast.makeText(context, "No camera app found", Toast.LENGTH_SHORT).show() }
                    }
                    CaptureButton("Gallery", Icons.Default.PhotoLibrary, Modifier.weight(1f), enabled = !busy) {
                        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    CaptureButton("Sketch", Icons.Default.Gesture, Modifier.weight(1f), enabled = !busy) {
                        scope.launch { onOpenItem(repo.createRequirement(areaId, null, Drawing())) }
                    }
                }
            }
        },
    ) { padding ->
        val list = items
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                list == null -> Unit
                list.isEmpty() -> EmptyState(
                    "Capture the first wall",
                    "Take a photo of a wall and mark sizes on it, or start a blank sketch: tap the corners or draw " +
                        "roughly and the lines are straightened automatically.",
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(160.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(list, key = { it.id }) { item ->
                        ItemCard(
                            item,
                            onClick = { onOpenItem(item.id) },
                            onRename = { renaming = item },
                            onDelete = { deleting = item },
                        )
                    }
                }
            }
        }
    }

    renaming?.let { item ->
        TextInputDialog(title = "Rename", initial = item.title, label = "e.g. Wall A – Wardrobe",
            onDismiss = { renaming = null }, onConfirm = { name ->
                renaming = null
                scope.launch { repo.updateRequirement(item.copy(title = name)) }
            })
    }
    deleting?.let { item ->
        ConfirmDialog("Delete item?", "\"${item.title}\" with its photo and sketch will be deleted.",
            onDismiss = { deleting = null }, onConfirm = {
                deleting = null
                scope.launch { repo.deleteRequirement(item) }
            })
    }
}

@Composable
private fun CaptureButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    FilledTonalButton(onClick = onClick, enabled = enabled, modifier = modifier, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Icon(icon, null, Modifier.size(18.dp))
        Text(text, Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun ItemCard(item: RequirementEntity, onClick: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        SketchThumbnail(
            item.drawingJson, item.photoPath,
            Modifier.fillMaxWidth().aspectRatio(0.8f).background(Color(0xFFE9EEF4)),
        )
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.notes.isNotBlank()) Text(item.notes, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                        onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                        onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}
