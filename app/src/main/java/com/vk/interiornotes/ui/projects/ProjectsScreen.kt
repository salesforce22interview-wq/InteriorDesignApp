package com.vk.interiornotes.ui.projects

import com.vk.interiornotes.FeatureFlags
import com.vk.interiornotes.ui.settings.AiSettingsDialog
import com.vk.interiornotes.ui.settings.BusinessCardDialog

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vk.interiornotes.R
import com.vk.interiornotes.appContainer
import com.vk.interiornotes.data.ProjectEntity
import com.vk.interiornotes.data.ProjectWithCount
import com.vk.interiornotes.ui.common.ConfirmDialog
import com.vk.interiornotes.ui.common.EmptyState
import com.vk.interiornotes.ui.common.StatusBadge
import com.vk.interiornotes.util.AppUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsScreen(onOpen: (Long) -> Unit, onBranding: () -> Unit) {
    val container = appContainer()
    val repo = container.repository
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val projects by remember { repo.observeProjects() }.collectAsState(initial = null)
    val deletedProjects by remember { repo.observeDeletedProjects() }.collectAsState(initial = emptyList())
    LaunchedEffect(Unit) { repo.purgeExpiredProjects(30) }
    val branding = remember { container.prefs.branding }
    val logoBmp by produceState<Bitmap?>(null, branding.logoPath) {
        value = branding.logoPath?.let { path ->
            withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
        }
    }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<ProjectEntity?>(null) }
    var deleting by remember { mutableStateOf<ProjectWithCount?>(null) }
    var showBin by remember { mutableStateOf(false) }
    var appMenu by remember { mutableStateOf(false) }
    var businessMenu by remember { mutableStateOf(false) }
    var showAi by remember { mutableStateOf(false) }
    var showCard by remember { mutableStateOf(false) }
    var purging by remember { mutableStateOf<ProjectEntity?>(null) }
    var showBackup by remember { mutableStateOf(false) }
    var backupBusy by remember { mutableStateOf(false) }

    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        backupBusy = true
        scope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { container.backup.exportTo(uri) } }
            backupBusy = false
            res.onSuccess { n ->
                Toast.makeText(context, "Backed up $n project${if (n == 1) "" else "s"}", Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(context, "Backup failed: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val restoreBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        backupBusy = true
        scope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { container.backup.restoreFrom(uri) } }
            backupBusy = false
            res.onSuccess { s ->
                val msg = buildString {
                    append("Restored ${s.projects} project${if (s.projects == 1) "" else "s"}")
                    if (s.skipped > 0) append(" (${s.skipped} already existed)")
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(context, "Restore failed: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    var autoTree by remember { mutableStateOf(container.prefs.autoBackupTree) }
    val pickAutoFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
        container.prefs.autoBackupTree = uri.toString()
        autoTree = uri.toString()
        backupBusy = true
        container.runAutoBackup(force = true) { ok, err ->
            backupBusy = false
            Toast.makeText(
                context,
                if (ok) "Daily backup on. First copy saved." else "Couldn't save to that folder: ${err ?: "unknown error"}",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Box {
                        Row(
                            Modifier.clip(RoundedCornerShape(10.dp)).clickable { appMenu = true }.padding(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Image(
                                painter = painterResource(R.drawable.inteqo_logo),
                                contentDescription = "Inteqo menu",
                                modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)),
                            )
                            Text(branding.title.ifBlank { "Inteqo" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(expanded = appMenu, onDismissRequest = { appMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(if (AppUpdater.running) "Checking for updates…" else "Check for updates") },
                                leadingIcon = { Icon(Icons.Default.CloudDownload, null) },
                                enabled = !AppUpdater.running,
                                onClick = {
                                    appMenu = false
                                    Toast.makeText(context, "Checking for updates… keep working, it runs in the background", Toast.LENGTH_SHORT).show()
                                    val app = context.applicationContext
                                    AppUpdater.start(context) { msg -> Toast.makeText(app, msg, Toast.LENGTH_LONG).show() }
                                },
                            )
                            if (FeatureFlags.BACKUP_RESTORE) DropdownMenuItem(
                                text = { Text(if (backupBusy) "Backing up…" else "Backup & restore") },
                                leadingIcon = { Icon(Icons.Default.CloudSync, null) },
                                enabled = !backupBusy,
                                onClick = { appMenu = false; showBackup = true },
                            )
                            if (FeatureFlags.RECYCLE_BIN) DropdownMenuItem(
                                text = { Text(if (deletedProjects.isEmpty()) "Recycle Bin" else "Recycle Bin (${deletedProjects.size})") },
                                leadingIcon = {
                                    Icon(if (deletedProjects.isNotEmpty()) Icons.Default.RestoreFromTrash else Icons.Default.DeleteOutline, null)
                                },
                                onClick = { appMenu = false; showBin = true },
                            )
                            DropdownMenuItem(
                                text = { Text("AI design assistant") },
                                leadingIcon = { Icon(Icons.Default.AutoAwesome, null) },
                                onClick = { appMenu = false; showAi = true },
                            )
                        }
                    }
                },
                actions = {
                    if (backupBusy) CircularProgressIndicator(Modifier.size(24.dp).padding(2.dp))
                    Box {
                    IconButton(onClick = { businessMenu = true }) {
                        val bmp = logoBmp
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "My business",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(Color.White, CircleShape)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                            )
                        } else {
                            Icon(Icons.Default.Storefront, "My business")
                        }
                    }
                    DropdownMenu(expanded = businessMenu, onDismissRequest = { businessMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Edit business profile") },
                            leadingIcon = { Icon(Icons.Default.Edit, null) },
                            onClick = { businessMenu = false; onBranding() },
                        )
                        DropdownMenuItem(
                            text = { Text("Business card") },
                            leadingIcon = { Icon(Icons.Default.Badge, null) },
                            onClick = {
                                businessMenu = false
                                if (branding.isEmpty) {
                                    Toast.makeText(context, "Add your business details first", Toast.LENGTH_SHORT).show()
                                    onBranding()
                                } else showCard = true
                            },
                        )
                    }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { editing = ProjectEntity(name = "") },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("New project") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (branding.isEmpty) {
                Card(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clickable(onClick = onBranding),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Storefront, null)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text("Add your business details", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Your name, phone, address and logo will appear on every PDF and image you share.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Text("Set up", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            val list = projects
            when {
                list == null -> Unit
                list.isEmpty() -> Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    BrandHeader(logoSize = 150.dp)
                    EmptyState(
                        "No projects yet",
                        "Create a project for each client site, e.g. \"Ram Sir's Flat – Sayuk\". " +
                            "Inside it add rooms like MBR, Kitchen, Living, then capture each wall.",
                        Modifier.weight(1f, fill = false),
                    )
                }
                else -> {
                    val filtered = list.filter {
                        query.isBlank() || it.name.contains(query, true) ||
                            it.clientName.contains(query, true) || it.site.contains(query, true)
                    }
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "brand") { BrandHeader(logoSize = 96.dp) }
                        item(key = "search") {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                leadingIcon = { Icon(Icons.Default.Search, null) },
                                placeholder = { Text("Search projects or clients") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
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

    if (showBackup) {
        val last = container.prefs.lastBackupAt?.let {
            SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(it))
        }
        AlertDialog(
            onDismissRequest = { showBackup = false },
            title = { Text("Backup & Restore") },
            text = {
                Column(
                    Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "Save all projects, sketches, photos, signatures, branding and rate card as one ZIP file directly to Google Drive or phone storage.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        if (last != null) "Last backup: $last" else "Not backed up yet",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            showBackup = false
                            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                            createBackup.launch("Inteqo_backup_$stamp.zip")
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.CloudUpload, null, Modifier.size(18.dp))
                        Text("Back up to Google Drive / Files", Modifier.padding(start = 8.dp))
                    }
                    OutlinedButton(
                        onClick = {
                            showBackup = false
                            restoreBackup.launch(arrayOf("application/zip", "application/octet-stream"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.CloudDownload, null, Modifier.size(18.dp))
                        Text("Restore from backup ZIP", Modifier.padding(start = 8.dp))
                    }
                    androidx.compose.material3.HorizontalDivider()
                    Text("Daily automatic backup", fontWeight = FontWeight.SemiBold)
                    val err = container.prefs.lastAutoBackupError
                    Text(
                        when {
                            autoTree == null -> "Off. Pick a folder once (phone storage or a Drive folder) and Inteqo saves a copy there every day, keeping the last 7."
                            err != null -> "On, but the last attempt failed: $err"
                            else -> "On. A copy is saved every day when you open the app (last 7 kept)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (err != null && autoTree != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (autoTree == null) {
                        OutlinedButton(onClick = { showBackup = false; pickAutoFolder.launch(null) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Turn on daily backup")
                        }
                    } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = {
                            showBackup = false
                            backupBusy = true
                            container.runAutoBackup(force = true) { ok, e ->
                                backupBusy = false
                                Toast.makeText(context, if (ok) "Backup saved" else "Backup failed: ${e ?: "unknown"}", Toast.LENGTH_LONG).show()
                            }
                        }, modifier = Modifier.weight(1f)) { Text("Back up now") }
                        TextButton(onClick = {
                            container.prefs.autoBackupTree = null
                            container.prefs.lastAutoBackupError = null
                            autoTree = null
                        }) { Text("Turn off") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBackup = false }) { Text("Close") } },
        )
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
            title = "Move project to Recycle Bin?",
            message = "\"${p.name}\" will be kept in the Recycle Bin for 30 days with all its rooms, sketches, 3D designs and photos intact.",
            onDismiss = { deleting = null },
            onConfirm = {
                deleting = null
                scope.launch {
                    repo.moveProjectToBin(p.id)
                    Toast.makeText(context, "Moved \"${p.name}\" to Recycle Bin (30 days)", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
    if (showBin) {
        AlertDialog(
            onDismissRequest = { showBin = false },
            title = { Text("Recycle Bin (${deletedProjects.size})") },
            text = {
                if (deletedProjects.isEmpty()) {
                    Text("No deleted projects. Deleted projects stay here for 30 days before being removed permanently.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Deleted projects are kept with all their rooms, sketches, 3D designs and photos for 30 days.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val now = System.currentTimeMillis()
                        deletedProjects.forEach { p ->
                            val daysLeft = (30 - ((now - (p.deletedAt ?: now)) / 86_400_000L)).coerceIn(1L, 30L)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "$daysLeft day${if (daysLeft == 1L) "" else "s"} left",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = {
                                    scope.launch {
                                        repo.restoreProject(p.id)
                                        Toast.makeText(context, "Restored \"${p.name}\"", Toast.LENGTH_SHORT).show()
                                    }
                                }) { Text("Restore") }
                                IconButton(onClick = { purging = p }) {
                                    Icon(Icons.Default.Delete, "Delete permanently", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBin = false }) { Text("Close") } },
        )
    }
    if (showAi) AiSettingsDialog(onDismiss = { showAi = false })
    if (showCard) BusinessCardDialog(onDismiss = { showCard = false })
    purging?.let { p ->
        ConfirmDialog(
            title = "Delete permanently?",
            message = "\"${p.name}\" and all its rooms, photos and sketches will be permanently erased. This cannot be undone.",
            onDismiss = { purging = null },
            onConfirm = { purging = null; scope.launch { repo.deleteProject(p.id) } },
        )
    }
}

/** The Inteqo logo and name, centred at the top of the home screen. */
@Composable
private fun BrandHeader(logoSize: Dp) {
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(R.drawable.inteqo_logo),
            contentDescription = "Inteqo logo",
            modifier = Modifier
                .size(logoSize)
                .shadow(6.dp, RoundedCornerShape(logoSize * 0.24f))
                .clip(RoundedCornerShape(logoSize * 0.24f)),
        )
        Text(
            "INTEQO",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            letterSpacing = 6.sp,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            "Measure Design Quote",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ProjectCard(p: ProjectWithCount, onClick: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    StatusBadge(p.projectStatus)
                }
                val sub = listOf(p.clientName, p.site).filter { it.isNotBlank() }.joinToString(" • ")
                val hasMap = p.mapLat != null || p.mapLink.isNotBlank()
                if (sub.isNotEmpty() || hasMap) Row(verticalAlignment = Alignment.CenterVertically) {
                    if (hasMap) Icon(
                        Icons.Default.Place, "Map location saved",
                        tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(16.dp),
                    )
                    Text(sub, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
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

private val dateFmt = SimpleDateFormat("dd MMM", Locale.getDefault())
