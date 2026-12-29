package com.vk.interiornotes.ui.area

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.data.AreaEntity
import com.vk.interiornotes.data.BUDGET_PRESETS
import com.vk.interiornotes.data.MATERIAL_PRESETS
import com.vk.interiornotes.data.MaterialSpec
import com.vk.interiornotes.data.ProjectExecution
import com.vk.interiornotes.data.ROOM_TAG_PRESETS

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoomRequirementsDialog(initial: AreaEntity, onDismiss: () -> Unit, onSave: (AreaEntity) -> Unit) {
    val context = LocalContext.current
    val tags = remember { mutableStateListOf<String>().apply { addAll(initial.tagList) } }
    var customTag by remember { mutableStateOf("") }
    var material by remember { mutableStateOf(initial.material) }
    val initSpec = remember { ProjectExecution.materialSpec(initial.materialSpecs) }
    var plyBrand by remember { mutableStateOf(initSpec.plyBrand) }
    var laminateCode by remember { mutableStateOf(initSpec.laminateCode) }
    var innerLaminate by remember { mutableStateOf(initSpec.innerLaminate) }
    var edgeBand by remember { mutableStateOf(initSpec.edgeBand) }
    var hardwareBrand by remember { mutableStateOf(initSpec.hardwareBrand) }
    var budget by remember { mutableStateOf(initial.budget) }
    var notes by remember { mutableStateOf(initial.notes) }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
            if (!spoken.isNullOrBlank()) notes = if (notes.isBlank()) spoken else "$notes\n$spoken"
        }
    }
    val allTags = (ROOM_TAG_PRESETS + tags.filter { it !in ROOM_TAG_PRESETS }).distinct()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${initial.name} – requirements") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("What the client wants", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    allTags.forEach { t ->
                        FilterChip(selected = t in tags, onClick = { if (t in tags) tags.remove(t) else tags.add(t) }, label = { Text(t) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = customTag,
                        onValueChange = { customTag = it },
                        label = { Text("Add other") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(enabled = customTag.replace(",", "").isNotBlank(), onClick = {
                        val t = customTag.replace(",", " ").trim()
                        if (t !in tags) tags.add(t)
                        customTag = ""
                    }) { Text("Add") }
                }
                Text("Material / finish", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MATERIAL_PRESETS.forEach { m ->
                        FilterChip(selected = material == m, onClick = { material = if (material == m) "" else m }, label = { Text(m) })
                    }
                }
                Text("Material & laminate codes", style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value = plyBrand,
                    onValueChange = { plyBrand = it },
                    label = { Text("Ply / board brand & grade") },
                    placeholder = { Text("e.g. Century BWP 18mm, HDHMR") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = laminateCode,
                    onValueChange = { laminateCode = it },
                    label = { Text("Outer laminate / finish code") },
                    placeholder = { Text("e.g. Merino 10123 SF, Royale Touche 1245") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = innerLaminate,
                    onValueChange = { innerLaminate = it },
                    label = { Text("Inner laminate") },
                    placeholder = { Text("e.g. 0.8mm Off-White Frosty") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = edgeBand,
                    onValueChange = { edgeBand = it },
                    label = { Text("Edge banding") },
                    placeholder = { Text("e.g. 2mm Rehau matching") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = hardwareBrand,
                    onValueChange = { hardwareBrand = it },
                    label = { Text("Hardware brand") },
                    placeholder = { Text("e.g. Hettich soft-close, Ebco") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Budget", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BUDGET_PRESETS.forEach { b ->
                        FilterChip(selected = budget == b, onClick = { budget = if (budget == b) "" else b }, label = { Text(b) })
                    }
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes") },
                    placeholder = { Text("Colour preferences, likes / dislikes…") },
                    minLines = 2,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    trailingIcon = {
                        IconButton(onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak room requirements…")
                            }
                            runCatching { speech.launch(intent) }.onFailure {
                                Toast.makeText(context, "Voice input not available on this device", Toast.LENGTH_SHORT).show()
                            }
                        }) { Icon(Icons.Default.Mic, "Voice note") }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val spec = MaterialSpec(
                    plyBrand = plyBrand.trim(),
                    laminateCode = laminateCode.trim(),
                    innerLaminate = innerLaminate.trim(),
                    edgeBand = edgeBand.trim(),
                    hardwareBrand = hardwareBrand.trim(),
                )
                onSave(
                    initial.copy(
                        tags = tags.joinToString(", "),
                        material = material,
                        materialSpecs = ProjectExecution.encodeMaterialSpec(spec),
                        budget = budget,
                        notes = notes.trim(),
                    ),
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
