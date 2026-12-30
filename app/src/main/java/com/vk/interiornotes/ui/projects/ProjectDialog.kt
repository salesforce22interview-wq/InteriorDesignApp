package com.vk.interiornotes.ui.projects

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.HomeWork
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.appContainer
import com.vk.interiornotes.data.ProjectEntity
import com.vk.interiornotes.data.ProjectStatus
import com.vk.interiornotes.ui.common.EmailField
import androidx.compose.material3.FilterChip
import com.vk.interiornotes.util.DeviceLocation
import com.vk.interiornotes.util.MapLinks
import com.vk.interiornotes.util.MapPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ProjectDialog(initial: ProjectEntity, onDismiss: () -> Unit, onSave: (ProjectEntity) -> Unit) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf(initial.name) }
    var owner by remember { mutableStateOf(initial.clientName) }
    var phone by remember { mutableStateOf(initial.phone) }
    var email by remember { mutableStateOf(initial.email) }
    var locationName by remember { mutableStateOf(initial.site) }
    var notes by remember { mutableStateOf(initial.notes) }
    val speak = com.vk.interiornotes.ui.common.rememberVoiceInput("Speak project notes…") { spoken ->
        notes = if (notes.isBlank()) spoken else "$notes\n$spoken"
    }
    var status by remember { mutableStateOf(initial.projectStatus) }
    var measuredBy by remember {
        mutableStateOf(if (initial.id == 0L && initial.measuredBy.isBlank()) container.prefs.lastMeasuredBy else initial.measuredBy)
    }
    var point by remember {
        mutableStateOf(if (initial.mapLat != null && initial.mapLng != null) MapPoint(initial.mapLat, initial.mapLng) else null)
    }
    var link by remember { mutableStateOf(initial.mapLink) }
    var locating by remember { mutableStateOf(false) }
    var resolving by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        container.projectFormOpen = true
        onDispose { container.projectFormOpen = false }
    }

    // A place shared from Google Maps while this form is open fills the map location here.
    val shared = container.sharedPlace
    LaunchedEffect(shared) {
        if (shared == null) return@LaunchedEffect
        container.sharedPlace = null
        shared.point?.let { point = it }
        shared.link?.let { link = it }
        if (locationName.isBlank() && !shared.name.isNullOrBlank()) locationName = shared.name
    }

    // Pasted links: read coordinates directly or by expanding short links.
    LaunchedEffect(link) {
        val url = MapLinks.extractUrl(link) ?: return@LaunchedEffect
        MapLinks.parseCoords(url)?.let { point = it; return@LaunchedEffect }
        delay(500)
        resolving = true
        MapLinks.resolve(url)?.let { point = it }
        resolving = false
    }

    fun locateNow() {
        if (!DeviceLocation.isEnabled(context)) {
            Toast.makeText(context, "Turn on Location (GPS) in quick settings first", Toast.LENGTH_LONG).show()
            return
        }
        locating = true
        scope.launch {
            val p = DeviceLocation.current(context)
            locating = false
            if (p != null) point = p
            else Toast.makeText(context, "Couldn't get a GPS fix. Step near a window and try again.", Toast.LENGTH_LONG).show()
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) locateNow()
        else Toast.makeText(context, "Location permission is needed to use your current location", Toast.LENGTH_LONG).show()
    }

    val words = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
    val nameErr = if (name.isEmpty()) null else com.vk.interiornotes.util.Validators.requiredName(name, "Project name")
    val ownerErr = com.vk.interiornotes.util.Validators.optionalName(owner, "Owner name")
    val phoneErr = com.vk.interiornotes.util.Validators.phone(phone)
    val emailErr = com.vk.interiornotes.util.Validators.email(email)
    val canSave = com.vk.interiornotes.util.Validators.requiredName(name, "Project name") == null &&
        ownerErr == null && phoneErr == null && emailErr == null
    fun save() {
        if (measuredBy.isNotBlank()) container.prefs.lastMeasuredBy = measuredBy.trim()
        onSave(
            initial.copy(
                name = name.trim(), clientName = owner.trim(), phone = phone.trim(), email = email.trim(),
                site = locationName.trim(), mapLat = point?.lat, mapLng = point?.lng, mapLink = link.trim(),
                measuredBy = measuredBy.trim(), notes = notes.trim(), status = status.name,
            )
        )
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(if (initial.id == 0L) "New project" else "Edit project") },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Cancel") } },
                    actions = { TextButton(enabled = canSave, onClick = ::save) { Text("Save") } },
                )
            },
        ) { padding ->
            Column(
                Modifier.padding(padding).fillMaxSize().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    "Client, site and location details appear on the requirements PDF and quotation.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FormSection(Icons.Default.HomeWork, "Project") {
                    OutlinedTextField(name, { name = it }, label = { Text("Project name *") },
                        placeholder = { Text("Ram Sir's Flat – Sayuk") }, singleLine = true, keyboardOptions = words,
                        isError = nameErr != null, supportingText = nameErr?.let { e -> { Text(e) } },
                        modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(measuredBy, { measuredBy = it }, label = { Text("Measurements taken by") },
                        placeholder = { Text("Your name") }, singleLine = true, keyboardOptions = words,
                        leadingIcon = { Icon(Icons.Default.Straighten, null) }, modifier = Modifier.fillMaxWidth())
                    Text("Status", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ProjectStatus.entries.forEach { st ->
                            FilterChip(
                                selected = status == st,
                                onClick = { status = st },
                                label = { Text(st.label, maxLines = 1) },
                            )
                        }
                    }
                }

                FormSection(Icons.Default.Person, "Flat owner") {
                    OutlinedTextField(owner, { owner = it }, label = { Text("Owner name") }, singleLine = true,
                        isError = ownerErr != null, supportingText = ownerErr?.let { e -> { Text(e) } },
                        leadingIcon = { Icon(Icons.Default.Person, null) },
                        keyboardOptions = words, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(phone, { phone = it }, label = { Text("Contact number") }, singleLine = true,
                        isError = phoneErr != null, supportingText = phoneErr?.let { e -> { Text(e) } },
                        leadingIcon = { Icon(Icons.Default.Phone, null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
                    EmailField(email, { email = it }, label = "Email (optional)", errorText = emailErr, modifier = Modifier.fillMaxWidth())
                }

                FormSection(Icons.Default.Place, "Location") {
                    OutlinedTextField(locationName, { locationName = it }, label = { Text("Location name") },
                        placeholder = { Text("Sayuk, Gachibowli – Flat 502") }, singleLine = true, keyboardOptions = words,
                        modifier = Modifier.fillMaxWidth())
                    MapLocationCard(
                        point = point,
                        link = link,
                        busy = locating || resolving || container.resolvingSharedPlace,
                        busyText = if (locating) "Getting GPS location…" else "Reading map link…",
                        onOpen = { MapLinks.open(context, point, link, locationName.ifBlank { name }) },
                        onClear = { point = null; link = "" },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                            },
                            enabled = !locating,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.MyLocation, null, Modifier.size(18.dp))
                            Text("I'm here", Modifier.padding(start = 6.dp), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                Toast.makeText(context, "Find the flat, tap Share → Inteqo", Toast.LENGTH_LONG).show()
                                MapLinks.openForPicking(context, locationName, point)
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Map, null, Modifier.size(18.dp))
                            Text("Google Maps", Modifier.padding(start = 6.dp), maxLines = 1)
                        }
                    }
                    Text(
                        "\"I'm here\" saves your current GPS position. \"Google Maps\" opens Maps: pick the building, tap " +
                            "Share and choose Inteqo. You can also paste a maps link below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(link, { link = it }, label = { Text("Google Maps link (optional)") },
                        placeholder = { Text("https://maps.app.goo.gl/…") }, singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Link, null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
                }

                FormSection(Icons.Default.EditNote, "Notes") {
                    OutlinedTextField(notes, { notes = it }, label = { Text("Budget, style, timeline…") },
                        minLines = 3, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        trailingIcon = {
                            IconButton(onClick = speak) { Icon(Icons.Default.Mic, "Voice note") }
                        },
                        modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** A titled card that groups related form fields. */
@Composable
private fun FormSection(icon: ImageVector, title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            content()
        }
    }
}

@Composable
private fun MapLocationCard(
    point: MapPoint?,
    link: String,
    busy: Boolean,
    busyText: String,
    onOpen: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Icon(Icons.Default.Place, null, tint = MaterialTheme.colorScheme.secondary)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                val title = when {
                    busy -> busyText
                    point != null -> "Map location saved"
                    link.isNotBlank() -> "Map link saved"
                    else -> "No map location yet"
                }
                Text(title, style = MaterialTheme.typography.bodyMedium)
                val detail = point?.display() ?: link.takeIf { it.isNotBlank() }
                if (detail != null && !busy) Text(detail, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!busy && (point != null || link.isNotBlank())) {
                TextButton(onClick = onOpen) { Text("Open") }
                IconButton(onClick = onClear) { Icon(Icons.Default.Close, "Clear location") }
            }
        }
    }
}
