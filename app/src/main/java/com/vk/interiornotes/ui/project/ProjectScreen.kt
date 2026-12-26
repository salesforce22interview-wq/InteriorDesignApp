package com.vk.interiornotes.ui.project

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.appContainer
import com.vk.interiornotes.data.AreaWithCount
import com.vk.interiornotes.data.ProjectEntity
import com.vk.interiornotes.ui.common.ConfirmDialog
import com.vk.interiornotes.ui.common.EmptyState
import com.vk.interiornotes.ui.common.TextInputDialog
import com.vk.interiornotes.ui.projects.ProjectDialog
import com.vk.interiornotes.util.MapLinks
import com.vk.interiornotes.util.MapPoint
import kotlinx.coroutines.launch

val AREA_PRESETS = listOf(
    "Master Bedroom (MBR)", "Children Bedroom (CBR)", "Guest Bedroom (GBR)", "Kitchen", "Living Room",
    "Dining", "Foyer", "Pooja Room", "Study", "Balcony", "Utility", "Bathroom",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectScreen(projectId: Long, onBack: () -> Unit, onOpenArea: (Long) -> Unit) {
    val container = appContainer()
    val repo = container.repository
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val project by remember(projectId) { repo.observeProject(projectId) }.collectAsState(initial = null)
    val areas by remember(projectId) { repo.observeAreas(projectId) }.collectAsState(initial = null)
    var adding by remember { mutableStateOf(false) }
    var editingProject by remember { mutableStateOf<ProjectEntity?>(null) }
    var renaming by remember { mutableStateOf<AreaWithCount?>(null) }
    var deleting by remember { mutableStateOf<AreaWithCount?>(null) }
    var exporting by remember { mutableStateOf(false) }

    fun exportPdf(areaId: Long? = null) {
        exporting = true
        scope.launch {
            val file = container.pdf.export(projectId, areaId)
            exporting = false
            if (file != null) container.pdf.share(file)
            else Toast.makeText(context, "Could not create PDF", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(project?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    if (exporting) CircularProgressIndicator(Modifier.size(24.dp).padding(2.dp))
                    else IconButton(onClick = { exportPdf() }) { Icon(Icons.Default.PictureAsPdf, "Share PDF") }
                    IconButton(onClick = { editingProject = project }) { Icon(Icons.Default.Edit, "Edit project") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Default.CreateNewFolder, null) },
                text = { Text("Add room") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            project?.let { p -> ProjectInfoCard(p, onEdit = { editingProject = p }) }
            val list = areas
            when {
                list == null -> Unit
                list.isEmpty() -> EmptyState("No rooms yet", "Tap \"Add room\" and pick MBR, Kitchen, Living Room or type your own name.")
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(list, key = { it.id }) { a ->
                        AreaCard(
                            a,
                            onClick = { onOpenArea(a.id) },
                            onRename = { renaming = a },
                            onDelete = { deleting = a },
                            onExport = { exportPdf(a.id) },
                        )
                    }
                }
            }
        }
    }

    if (adding) {
        AddAreaDialog(
            existing = areas.orEmpty().map { it.name }.toSet(),
            onDismiss = { adding = false },
            onAdd = { names ->
                adding = false
                scope.launch { names.forEach { repo.addArea(projectId, it) } }
            },
        )
    }
    editingProject?.let { p ->
        ProjectDialog(p, onDismiss = { editingProject = null }, onSave = {
            editingProject = null
            scope.launch { repo.saveProject(it) }
        })
    }
    renaming?.let { a ->
        TextInputDialog(title = "Rename room", initial = a.name, onDismiss = { renaming = null }, onConfirm = { name ->
            renaming = null
            scope.launch { repo.getArea(a.id)?.let { repo.renameArea(it, name) } }
        })
    }
    deleting?.let { a ->
        ConfirmDialog(
            title = "Delete room?",
            message = "\"${a.name}\" and its ${a.itemCount} captured item(s) will be deleted.",
            onDismiss = { deleting = null },
            onConfirm = { deleting = null; scope.launch { repo.deleteArea(a.id) } },
        )
    }
}

@Composable
private fun ProjectInfoCard(p: ProjectEntity, onEdit: () -> Unit) {
    val context = LocalContext.current
    val point = if (p.mapLat != null && p.mapLng != null) MapPoint(p.mapLat, p.mapLng) else null
    val empty = p.clientName.isBlank() && p.phone.isBlank() && p.email.isBlank() && p.site.isBlank() && !p.hasMapLocation
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(vertical = 6.dp)) {
            if (empty) {
                InfoRow(Icons.Default.Person, "Add flat owner, contact and map location", muted = true, onClick = onEdit)
            }
            if (p.clientName.isNotBlank()) InfoRow(Icons.Default.Person, p.clientName)
            if (p.phone.isNotBlank()) InfoRow(Icons.Default.Call, p.phone, onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${p.phone}"))) }
            })
            if (p.email.isNotBlank()) InfoRow(Icons.Default.Email, p.email, onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${p.email}"))) }
            })
            if (p.site.isNotBlank() || p.hasMapLocation) {
                InfoRow(
                    Icons.Default.Place,
                    p.site.ifBlank { point?.display() ?: "Map location" },
                    action = if (p.hasMapLocation) "Open map" else "Add map",
                    onClick = {
                        if (p.hasMapLocation) MapLinks.open(context, point, p.mapLink, p.site.ifBlank { p.name }) else onEdit()
                    },
                )
            }
            if (p.measuredBy.isNotBlank()) InfoRow(Icons.Default.Straighten, "Measured by ${p.measuredBy}")
            if (p.notes.isNotBlank()) Text(
                p.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun InfoRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    action: String? = null,
    muted: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Text(
            text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = if (muted || onClick == null) MaterialTheme.colorScheme.onSurface.copy(alpha = if (muted) 0.6f else 1f)
            else MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
        if (action != null) Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun AreaCard(a: AreaWithCount, onClick: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit, onExport: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(32.dp))
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(a.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("${a.itemCount} item${if (a.itemCount == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                        onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text("Share room PDF") }, leadingIcon = { Icon(Icons.Default.PictureAsPdf, null) },
                        onClick = { menu = false; onExport() })
                    DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                        onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddAreaDialog(existing: Set<String>, onDismiss: () -> Unit, onAdd: (List<String>) -> Unit) {
    var selected by remember { mutableStateOf(setOf<String>()) }
    var custom by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add rooms") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Pick one or more", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AREA_PRESETS.forEach { name ->
                        val already = name in existing
                        FilterChip(
                            selected = name in selected,
                            enabled = !already,
                            onClick = { selected = if (name in selected) selected - name else selected + name },
                            label = { Text(name) },
                        )
                    }
                }
                OutlinedTextField(
                    value = custom,
                    onValueChange = { custom = it },
                    label = { Text("Or custom name") },
                    placeholder = { Text("e.g. Parents Bedroom, Home Theatre") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            val names = AREA_PRESETS.filter { it in selected } + listOfNotNull(custom.trim().takeIf { it.isNotEmpty() })
            TextButton(enabled = names.isNotEmpty(), onClick = { onAdd(names) }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
