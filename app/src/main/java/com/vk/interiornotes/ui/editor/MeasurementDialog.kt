package com.vk.interiornotes.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.sketch.LengthUnit
import com.vk.interiornotes.sketch.Measurement

/**
 * Size entry: a value box with the unit dropdown right next to it. Accepts decimals and fractions
 * (2.5, 2½, 2 1/2). "Feet + Inch" shows a second box for inches.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeasurementDialog(
    title: String,
    initial: Measurement?,
    defaultUnit: LengthUnit,
    onDismiss: () -> Unit,
    onRemove: (() -> Unit)?,
    onSave: (Measurement) -> Unit,
) {
    var value by remember { mutableStateOf(initial?.value ?: "") }
    var inches by remember { mutableStateOf(initial?.inches ?: "") }
    var unit by remember { mutableStateOf(initial?.unit ?: defaultUnit) }
    var unitMenu by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val candidate = Measurement(value.trim(), unit, if (unit == LengthUnit.FT_IN) inches.trim() else "")
    val valid = value.isNotBlank() && candidate.isValid()

    LaunchedEffect(Unit) { focus.requestFocus() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = { Text(if (unit == LengthUnit.FT_IN) "Feet" else "Size") },
                        singleLine = true,
                        isError = value.isNotBlank() && Measurement.parseNumber(value) == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).focusRequester(focus),
                    )
                    ExposedDropdownMenuBox(
                        expanded = unitMenu,
                        onExpandedChange = { unitMenu = it },
                        modifier = Modifier.width(132.dp),
                    ) {
                        OutlinedTextField(
                            value = unit.short,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Unit") },
                            singleLine = true,
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = unitMenu) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable),
                        )
                        ExposedDropdownMenu(expanded = unitMenu, onDismissRequest = { unitMenu = false }) {
                            LengthUnit.entries.forEach { u ->
                                DropdownMenuItem(
                                    text = { Text("${u.label} (${u.short})") },
                                    onClick = { unit = u; unitMenu = false },
                                )
                            }
                        }
                    }
                }
                if (unit == LengthUnit.FT_IN) {
                    OutlinedTextField(
                        value = inches,
                        onValueChange = { inches = it },
                        label = { Text("Inches") },
                        singleLine = true,
                        isError = inches.isNotBlank() && Measurement.parseNumber(inches) == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Add fraction:", style = MaterialTheme.typography.labelMedium)
                    listOf("¼", "½", "¾").forEach { f ->
                        AssistChip(onClick = {
                            if (unit == LengthUnit.FT_IN && inches.isNotEmpty()) inches = stripFraction(inches) + f
                            else value = stripFraction(value) + f
                        }, label = { Text(f) })
                    }
                }
                if (valid && unit != LengthUnit.MM) {
                    val mm = candidate.toMillimetres()!!
                    Text("= ${Measurement.formatNumber(mm)} mm", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSave(candidate) }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (onRemove != null) TextButton(onClick = onRemove) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

private fun stripFraction(s: String) = s.trimEnd('¼', '½', '¾', ' ')
