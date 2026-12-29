package com.vk.interiornotes.ui.project

import android.Manifest
import android.app.DatePickerDialog
import android.graphics.BitmapFactory
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.data.ProjectTask
import com.vk.interiornotes.data.SnagItem
import com.vk.interiornotes.data.TASK_PRESETS
import com.vk.interiornotes.util.PhotoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val shortDateFmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())

/** Handover snag / punch list: log defects per room with optional photo, mark fixed, and share. */
@Composable
fun SnagListDialog(
    initial: List<SnagItem>,
    roomNames: List<String>,
    photos: PhotoStore,
    onShare: (List<SnagItem>) -> Unit,
    onDismiss: () -> Unit,
    onChange: (List<SnagItem>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val list = remember { mutableStateListOf<SnagItem>().apply { addAll(initial) } }
    val rooms = remember(roomNames) { (roomNames + "General").distinct() }
    var selectedRoom by remember { mutableStateOf(rooms.first()) }
    var note by remember { mutableStateOf("") }
    var pendingPhoto by remember { mutableStateOf<String?>(null) }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val imported = withContext(Dispatchers.IO) { photos.import(uri, maxSide = 1400) }
            if (imported != null) pendingPhoto = imported.path
            else Toast.makeText(context, "Could not read that photo", Toast.LENGTH_SHORT).show()
        }
    }

    val openCount = list.count { !it.done }
    val fixedCount = list.count { it.done }

    AlertDialog(
        onDismissRequest = { onChange(list.toList()); onDismiss() },
        title = { Text("Snag / punch list") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "$openCount open  •  $fixedCount fixed",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("Add snag", fontWeight = FontWeight.SemiBold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rooms.forEach { r ->
                        FilterChip(selected = selectedRoom == r, onClick = { selectedRoom = r }, label = { Text(r) })
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Defect / touch-up needed") },
                    placeholder = { Text("e.g. Wardrobe hinge loose, laminate chip") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Icon(Icons.Default.PhotoLibrary, null, Modifier.size(16.dp))
                        Text(if (pendingPhoto != null) "Photo attached ✓" else "Add photo", Modifier.padding(start = 6.dp))
                    }
                    TextButton(
                        enabled = note.isNotBlank(),
                        onClick = {
                            list.add(0, SnagItem(room = selectedRoom, note = note.trim(), photoPath = pendingPhoto))
                            note = ""
                            pendingPhoto = null
                        },
                    ) { Text("Add") }
                }

                if (list.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    val ordered = list.sortedWith(compareBy<SnagItem> { it.done }.thenByDescending { it.createdAt })
                    ordered.forEach { s ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = s.done,
                                onCheckedChange = { checked ->
                                    val i = list.indexOfFirst { it.id == s.id }
                                    if (i >= 0) list[i] = s.copy(done = checked, fixedAt = if (checked) System.currentTimeMillis() else null)
                                },
                            )
                            s.photoPath?.let { path ->
                                SnagThumb(path)
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                                Text(
                                    s.note,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textDecoration = if (s.done) TextDecoration.LineThrough else TextDecoration.None,
                                )
                                Text(
                                    s.room + if (s.done && s.fixedAt != null) " • Fixed ${shortDateFmt.format(Date(s.fixedAt))}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = {
                                s.photoPath?.let { File(it).delete() }
                                list.removeAll { it.id == s.id }
                            }) { Text("Remove") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val snap = list.toList()
                onChange(snap)
                onDismiss()
            }) { Text("Done") }
        },
        dismissButton = {
            if (list.isNotEmpty()) TextButton(onClick = {
                val snap = list.toList()
                onChange(snap)
                onShare(snap)
            }) { Text("Share") }
        },
    )
}

@Composable
private fun SnagThumb(path: String) {
    val bmp by produceState<android.graphics.Bitmap?>(null, path) {
        value = withContext(Dispatchers.IO) {
            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
            runCatching { BitmapFactory.decodeFile(path, opts) }.getOrNull()
        }
    }
    bmp?.let {
        Image(
            bitmap = it.asImageBitmap(),
            contentDescription = "Snag photo",
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)),
        )
    }
}

/** Project tasks & deadline reminders with local 9:00 AM notifications. */
@Composable
fun TasksDialog(
    initial: List<ProjectTask>,
    onDismiss: () -> Unit,
    onChange: (List<ProjectTask>) -> Unit,
) {
    val context = LocalContext.current
    val list = remember { mutableStateListOf<ProjectTask>().apply { addAll(initial) } }
    var title by remember { mutableStateOf("") }
    var dueAt by remember { mutableStateOf<Long?>(null) }

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    fun daysFromNowAt9Am(days: Int): Long = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, days)
        set(Calendar.HOUR_OF_DAY, 9)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun openDatePicker() {
        val cal = Calendar.getInstance().apply { dueAt?.let { timeInMillis = it } }
        DatePickerDialog(
            context,
            { _, y, m, d ->
                dueAt = Calendar.getInstance().apply {
                    set(y, m, d, 9, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH),
        ).show()
    }

    AlertDialog(
        onDismissRequest = { onChange(list.toList()); onDismiss() },
        title = { Text("Tasks & reminders") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Add task", fontWeight = FontWeight.SemiBold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TASK_PRESETS.forEach { preset ->
                        FilterChip(selected = title == preset, onClick = { title = preset }, label = { Text(preset) })
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Task / milestone") },
                    placeholder = { Text("e.g. Factory dispatch, Handover") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = dueAt == null, onClick = { dueAt = null }, label = { Text("No date") })
                    val tom = daysFromNowAt9Am(1)
                    val d3 = daysFromNowAt9Am(3)
                    val d7 = daysFromNowAt9Am(7)
                    FilterChip(selected = dueAt == tom, onClick = { dueAt = tom }, label = { Text("Tomorrow") })
                    FilterChip(selected = dueAt == d3, onClick = { dueAt = d3 }, label = { Text("+3 days") })
                    FilterChip(selected = dueAt == d7, onClick = { dueAt = d7 }, label = { Text("+7 days") })
                    FilterChip(
                        selected = dueAt != null && dueAt !in setOf(tom, d3, d7),
                        onClick = ::openDatePicker,
                        label = { Text(dueAt?.let { shortDateFmt.format(Date(it)) } ?: "Pick date") },
                    )
                }
                TextButton(
                    enabled = title.isNotBlank(),
                    onClick = {
                        if (dueAt != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        list.add(0, ProjectTask(title = title.trim(), dueAt = dueAt))
                        title = ""
                        dueAt = null
                    },
                ) { Text("Add task") }

                if (list.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    val ordered = list.sortedWith(compareBy<ProjectTask> { it.done }.thenBy { it.dueAt ?: Long.MAX_VALUE })
                    ordered.forEach { t ->
                        val overdue = !t.done && t.dueAt != null && t.dueAt < System.currentTimeMillis()
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                val i = list.indexOfFirst { it.id == t.id }
                                if (i >= 0) list[i] = t.copy(done = !t.done)
                            }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = t.done,
                                onCheckedChange = { checked ->
                                    val i = list.indexOfFirst { it.id == t.id }
                                    if (i >= 0) list[i] = t.copy(done = checked)
                                },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    t.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textDecoration = if (t.done) TextDecoration.LineThrough else TextDecoration.None,
                                )
                                t.dueAt?.let { due ->
                                    Text(
                                        (if (overdue) "Overdue • " else "Due ") + shortDateFmt.format(Date(due)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            TextButton(onClick = { list.removeAll { it.id == t.id } }) { Text("Remove") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onChange(list.toList())
                onDismiss()
            }) { Text("Done") }
        },
    )
}
