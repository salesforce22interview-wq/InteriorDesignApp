package com.vk.interiornotes.ui.projects

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.appContainer
import com.vk.interiornotes.data.ProjectEntity
import com.vk.interiornotes.data.ProjectWithCount
import com.vk.interiornotes.ui.common.ConfirmDialog
import com.vk.interiornotes.ui.common.EmptyState
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsScreen(onOpen: (Long) -> Unit) {
    val repo = appContainer().repository
    val scope = rememberCoroutineScope()
    val projects by remember { repo.observeProjects() }.collectAsState(initial = null)
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<ProjectEntity?>(null) }
    var deleting by remember { mutableStateOf<ProjectWithCount?>(null) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Projects") }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { editing = ProjectEntity(name = "") },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("New project") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val list = projects
            if (list != null && list.isNotEmpty()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    placeholder = { Text("Search projects or clients") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            when {
                list == null -> Unit
                list.isEmpty() -> EmptyState(
                    "No projects yet",
                    "Create a project for each client site, e.g. \"Ram Sir's Flat – Sayuk\". " +
                        "Inside it add rooms like MBR, Kitchen, Living, then capture each wall.",
                )
                else -> {
                    val filtered = list.filter {
                        query.isBlank() || it.name.contains(query, true) ||
                            it.clientName.contains(query, true) || it.site.contains(query, true)
                    }
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(filtered, key = { it.id }) { p ->
                            ProjectCard(
                                p,
                                onClick = { onOpen(p.id) },
                                onEdit = { scope.launch { editing = repo.getProject(p.id) } },
                                onDelete = { deleting = p },
                            )
                        }
                    }
                }
            }
        }
    }

    editing?.let { p ->
        ProjectDialog(
            initial = p,
            onDismiss = { editing = null },
            onSave = { updated ->
                editing = null
                scope.launch {
                    val id = repo.saveProject(updated)
                    if (p.id == 0L) onOpen(id)
                }
            },
        )
    }
    deleting?.let { p ->
        ConfirmDialog(
            title = "Delete project?",
            message = "\"${p.name}\" and all its rooms, photos and sketches will be deleted.",
            onDismiss = { deleting = null },
            onConfirm = { deleting = null; scope.launch { repo.deleteProject(p.id) } },
        )
    }
}

@Composable
private fun ProjectCard(p: ProjectWithCount, onClick: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val sub = listOf(p.clientName, p.site).filter { it.isNotBlank() }.joinToString(" • ")
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${p.areaCount} room${if (p.areaCount == 1) "" else "s"} • updated ${dateFmt.format(Date(p.updatedAt))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Edit details") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                        onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                        onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

@Composable
fun ProjectDialog(initial: ProjectEntity, onDismiss: () -> Unit, onSave: (ProjectEntity) -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var client by remember { mutableStateOf(initial.clientName) }
    var site by remember { mutableStateOf(initial.site) }
    var phone by remember { mutableStateOf(initial.phone) }
    var notes by remember { mutableStateOf(initial.notes) }
    val words = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "New project" else "Edit project") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Project name *") },
                    placeholder = { Text("Ram Sir's Flat – Sayuk") }, singleLine = true, keyboardOptions = words)
                OutlinedTextField(client, { client = it }, label = { Text("Client name") }, singleLine = true, keyboardOptions = words)
                OutlinedTextField(site, { site = it }, label = { Text("Site / address") }, singleLine = true, keyboardOptions = words)
                OutlinedTextField(phone, { phone = it }, label = { Text("Phone") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                OutlinedTextField(notes, { notes = it }, label = { Text("Notes (budget, style, timeline…)") }, minLines = 2)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                onSave(initial.copy(name = name.trim(), clientName = client.trim(), site = site.trim(),
                    phone = phone.trim(), notes = notes.trim()))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private val dateFmt = SimpleDateFormat("dd MMM", Locale.getDefault())
