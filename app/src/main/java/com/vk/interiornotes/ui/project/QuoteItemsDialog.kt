package com.vk.interiornotes.ui.project

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.data.EXTRA_PRESETS
import com.vk.interiornotes.data.EXTRA_UNITS
import com.vk.interiornotes.data.QuoteExtra
import com.vk.interiornotes.data.QuoteSetup
import com.vk.interiornotes.util.EstimateLine

/**
 * Per-project quotation setup: hardware / accessories and other work added by hand, and rates that differ from
 * the studio rate card for this project only (e.g. an acrylic kitchen priced higher than laminate bedrooms).
 */
@Composable
fun QuoteItemsDialog(
    initial: QuoteSetup,
    lines: List<EstimateLine>,
    roomNames: List<String>,
    currency: String,
    onDismiss: () -> Unit,
    onSave: (QuoteSetup) -> Unit,
) {
    val extras = remember { mutableStateListOf<QuoteExtra>().apply { addAll(initial.extras) } }
    val rateText = remember {
        mutableStateMapOf<String, String>().apply {
            initial.rates.forEach { (k, v) -> put(k, if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()) }
        }
    }
    var editingId by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("1") }
    var unit by remember { mutableStateOf("nos") }
    var rate by remember { mutableStateOf("") }
    var spec by remember { mutableStateOf("") }
    var section by remember { mutableStateOf(QuoteExtra.HARDWARE_SECTION) }
    val sections = remember(roomNames) { (listOf(QuoteExtra.HARDWARE_SECTION, QuoteExtra.OTHER_SECTION) + roomNames).distinct() }

    fun money(v: Double) = currency + "%,d".format(Math.round(v))
    fun num(s: String) = s.trim().replace(',', '.').toDoubleOrNull()
    fun clearForm() {
        editingId = null; name = ""; qty = "1"; unit = "nos"; rate = ""; spec = ""; section = QuoteExtra.HARDWARE_SECTION
    }

    val formOk = name.isNotBlank() && (num(rate) ?: -1.0) >= 0 && (unit == QuoteExtra.LUMP_SUM || (num(qty) ?: 0.0) > 0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Hardware, extras & rates") },
        text = {
            Column(Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Items added by hand", fontWeight = FontWeight.SemiBold)
                if (extras.isEmpty()) Text(
                    "Tandem drawers, bottle pull-outs, false ceiling, mouldings, transport… anything not drawn on a sketch.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                extras.forEach { x ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(x.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                (if (x.isLumpSum) "Lump sum" else "${x.qtyText} × ${money(x.rate)}") + " • ${x.section}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(money(x.amount), fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = {
                            editingId = x.id; name = x.name; unit = x.unit; spec = x.spec; section = x.section
                            qty = if (x.qty % 1.0 == 0.0) x.qty.toLong().toString() else x.qty.toString()
                            rate = if (x.rate % 1.0 == 0.0) x.rate.toLong().toString() else x.rate.toString()
                        }) { Text("Edit") }
                        TextButton(onClick = { extras.removeAll { it.id == x.id }; if (editingId == x.id) clearForm() }) { Text("✕") }
                    }
                }
                if (extras.isNotEmpty()) Text(
                    "Extras total: ${money(extras.sumOf { it.amount })}",
                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                )

                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text(if (editingId == null) "Add item" else "Edit item", fontWeight = FontWeight.SemiBold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EXTRA_PRESETS.forEach { p ->
                        FilterChip(selected = name == p.name, onClick = {
                            name = p.name; unit = p.unit; section = p.section
                            if (spec.isBlank()) spec = p.spec
                        }, label = { Text(p.name) })
                    }
                }
                OutlinedTextField(
                    name, { name = it }, label = { Text("Item name") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EXTRA_UNITS.forEach { u -> FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u) }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (unit != QuoteExtra.LUMP_SUM) OutlinedTextField(
                        qty, { qty = it }, label = { Text("Qty") }, singleLine = true,
                        isError = qty.isNotBlank() && num(qty) == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        rate, { rate = it },
                        label = { Text(if (unit == QuoteExtra.LUMP_SUM) "Amount" else "Rate / $unit") },
                        prefix = { Text(currency) }, singleLine = true,
                        isError = rate.isNotBlank() && num(rate) == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1.4f),
                    )
                }
                OutlinedTextField(
                    spec, { spec = it }, label = { Text("Brand / spec (optional)") }, singleLine = true,
                    placeholder = { Text("e.g. Hettich, 8mm toughened") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Show under", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    sections.forEach { s -> FilterChip(selected = section == s, onClick = { section = s }, label = { Text(s) }) }
                }
                Row {
                    TextButton(enabled = formOk, onClick = {
                        val item = QuoteExtra(
                            id = editingId ?: java.util.UUID.randomUUID().toString(),
                            section = section, name = name.trim(),
                            qty = if (unit == QuoteExtra.LUMP_SUM) 1.0 else num(qty) ?: 1.0,
                            unit = unit, rate = num(rate) ?: 0.0, spec = spec.trim(),
                        )
                        val i = extras.indexOfFirst { it.id == item.id }
                        if (i >= 0) extras[i] = item else extras += item
                        clearForm()
                    }) { Text(if (editingId == null) "Add item" else "Update item") }
                    if (editingId != null) TextButton(onClick = ::clearForm) { Text("Cancel edit") }
                }

                val uniqueLines = lines.distinctBy { QuoteSetup.key(it.room, it.label) }
                if (uniqueLines.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("Rates for this project", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Leave blank to use your rate card. Use this when one room has a costlier finish (e.g. acrylic kitchen).",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    uniqueLines.forEach { l ->
                        val k = QuoteSetup.key(l.room, l.label)
                        val v = rateText[k] ?: ""
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${l.room} – ${l.label}", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "Card rate ${money(l.cardRate)}" + if (l.perUnit) " / pc" else " / sq.ft",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedTextField(
                                value = v, onValueChange = { rateText[k] = it },
                                placeholder = { Text("%.0f".format(l.cardRate)) },
                                prefix = { Text(currency) }, singleLine = true,
                                isError = v.isNotBlank() && num(v) == null,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.width(130.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val rates = rateText.mapNotNull { (k, v) -> num(v)?.takeIf { it > 0 }?.let { k to it } }.toMap()
                onSave(QuoteSetup(extras = extras.toList(), rates = rates))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
