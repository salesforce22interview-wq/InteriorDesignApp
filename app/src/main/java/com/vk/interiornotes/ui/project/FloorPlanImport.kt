package com.vk.interiornotes.ui.project

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.appContainer
import com.vk.interiornotes.design.FloorPlan
import com.vk.interiornotes.design.PlanVision
import com.vk.interiornotes.sketch.LengthUnit
import com.vk.interiornotes.util.GeminiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private class RoomRow(room: FloorPlan.Room, feet: Boolean) {
    val original = room
    var include by mutableStateOf(true)
    var name by mutableStateOf(room.name)
    var width by mutableStateOf(fmt(room.widthMm, feet))
    var depth by mutableStateOf(fmt(room.depthMm, feet))

    companion object {
        fun fmt(mm: Float, feet: Boolean) =
            if (mm <= 0f) "" else if (feet) "%.2f".format(mm / 304.8f).trimEnd('0').trimEnd('.') else mm.roundToInt().toString()
    }
}

/** Pick a floor plan image → Gemini reads rooms & sizes → review → rooms created with exact sizes for 3D design. */
@Composable
fun FloorPlanImport(projectId: Long, open: Boolean, onClose: () -> Unit) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val unit = container.prefs.lastUnit
    val feet = unit in setOf(LengthUnit.FT, LengthUnit.FT_IN, LengthUnit.IN)
    var reading by remember { mutableStateOf(false) }
    var photo by remember { mutableStateOf<Triple<String, Int, Int>?>(null) }
    val rows = remember { mutableStateListOf<RoomRow>() }

    fun fail(msg: String) {
        reading = false
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        onClose()
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) { onClose(); return@rememberLauncherForActivityResult }
        reading = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val imported = container.photos.import(uri, maxSide = 2400) ?: error("Could not read that image")
                    val jpeg = GeminiClient.jpegForUpload(imported.path, maxSide = 2000) ?: error("Could not read that image")
                    val read = FloorPlan.parse(container.gemini.generate(FloorPlan.PROMPT, image = jpeg, fast = false, timeoutMs = 120_000))
                    val plan = runCatching { FloorPlan.refine(read, PlanVision.load(imported.path), imported.width.toFloat(), imported.height.toFloat()) }.getOrDefault(read)
                    Triple(imported.path, imported.width, imported.height) to plan
                }
            }
            result.onSuccess { (img, plan) ->
                reading = false
                if (plan.rooms.isEmpty()) { fail("No rooms found on that image. Try a clearer floor plan."); return@onSuccess }
                photo = img
                rows.clear()
                plan.rooms.forEach { rows += RoomRow(it, feet) }
            }.onFailure { fail("Floor plan: ${it.message}") }
        }
    }

    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        if (!container.gemini.enabled) {
            fail("Reading floor plans needs a free Gemini API key: My business → AI design assistant")
            return@LaunchedEffect
        }
        pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    if (reading) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Reading floor plan…") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(28.dp))
                    Text("Finding rooms and their printed sizes. This can take up to a minute.", Modifier.padding(start = 12.dp))
                }
            },
            confirmButton = {},
        )
    }

    val img = photo
    if (img != null && rows.isNotEmpty()) {
        val unitLabel = if (feet) "ft" else "mm"
        AlertDialog(
            onDismissRequest = { photo = null; rows.clear(); onClose() },
            title = { Text("Rooms on the plan") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Check the names and floor sizes in $unitLabel. Length runs left to right on the plan (walls A and C), " +
                            "width runs top to bottom (walls B and D). Rooms with the same name are updated; " +
                            "the others are added. Sizes marked \"est.\" were not printed on the plan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyColumn(Modifier.heightIn(max = 380.dp)) {
                        itemsIndexed(rows) { _, r ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                                Checkbox(r.include, { r.include = it })
                                Column(Modifier.weight(1f)) {
                                    OutlinedTextField(r.name, { r.name = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                                        textStyle = MaterialTheme.typography.bodyMedium)
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        val num = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                        OutlinedTextField(r.width, { r.width = it }, singleLine = true, keyboardOptions = num,
                                            label = { Text("L ↔") }, modifier = Modifier.width(90.dp), textStyle = MaterialTheme.typography.bodyMedium)
                                        OutlinedTextField(r.depth, { r.depth = it }, singleLine = true, keyboardOptions = num,
                                            label = { Text("W ↕") }, modifier = Modifier.width(90.dp), textStyle = MaterialTheme.typography.bodyMedium)
                                        val doors = r.original.openings.count { it.type.contains("door", true) }
                                        val windows = r.original.openings.size - doors
                                        val openings = listOfNotNull(
                                            doors.takeIf { it > 0 }?.let { "$it door${if (it > 1) "s" else ""}" },
                                            windows.takeIf { it > 0 }?.let { "$it window${if (it > 1) "s" else ""}" },
                                        ).joinToString(", ")
                                        val open = FloorPlan.openWalls(r.original).joinToString(", ") {
                                            com.vk.interiornotes.design.SketchSync.titleFor(it).substringBefore(" (")
                                        }.let { if (it.isEmpty()) "" else "open: $it" }
                                        Text(
                                            listOf(if (r.original.estimated) "est." else r.original.printed, openings, open)
                                                .filter { it.isNotBlank() }.joinToString("\n"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 4,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    fun mm(s: String) = s.trim().replace(',', '.').toFloatOrNull()?.let { if (feet) it * 304.8f else it } ?: 0f
                    val chosen = rows.filter { it.include }.map {
                        it.original.copy(name = it.name.trim(), widthMm = mm(it.width), depthMm = mm(it.depth))
                    }
                    photo = null
                    rows.clear()
                    scope.launch {
                        val (created, updated) = FloorPlan.apply(
                            container.repository, projectId, chosen, img.first, img.second.toFloat(), img.third.toFloat(), unit,
                        )
                        Toast.makeText(
                            context,
                            "$created room(s) added, $updated updated with plan sizes, doors and windows. Each room has Wall A–D sketches linked to its 3D design.",
                            Toast.LENGTH_LONG,
                        ).show()
                        onClose()
                    }
                }) { Text("Create rooms") }
            },
            dismissButton = { TextButton(onClick = { photo = null; rows.clear(); onClose() }) { Text("Cancel") } },
        )
    }
}
