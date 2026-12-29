package com.vk.interiornotes.ui.project

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.data.SITE_CHECKLIST
import com.vk.interiornotes.util.Estimate
import com.vk.interiornotes.util.RATE_PRESETS

@Composable
fun ChecklistDialog(
    initialChecked: Set<String>,
    initialNotes: String,
    onDismiss: () -> Unit,
    onSave: (Set<String>, String) -> Unit,
) {
    val checked = remember { mutableStateListOf<String>().apply { addAll(initialChecked) } }
    var notes by remember { mutableStateOf(initialNotes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Site readiness checklist") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SITE_CHECKLIST.forEach { item ->
                    Row(
                        Modifier.fillMaxWidth().clickable { if (item in checked) checked.remove(item) else checked.add(item) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = item in checked, onCheckedChange = { if (it) checked.add(item) else checked.remove(item) })
                        Text(item, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Site issues / notes") },
                    placeholder = { Text("Seepage on MBR east wall, lift fits 7 ft boards…") },
                    minLines = 2,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(checked.toSet(), notes.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Finger signature pad; returns the signer's name and the signature as a transparent-free white PNG bitmap. */
@Composable
fun SignatureDialog(
    initialName: String,
    alreadySigned: Boolean,
    onDismiss: () -> Unit,
    onClear: () -> Unit,
    onSave: (String, Bitmap) -> Unit,
) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var padSize by remember { mutableStateOf(IntSize.Zero) }
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Client sign-off") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Client confirms the measurements and requirements captured today.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Client name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                Box(
                    Modifier.fillMaxWidth().height(180.dp)
                        .background(Color.White, RoundedCornerShape(8.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                        .onSizeChanged { padSize = it }
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { current = listOf(it) },
                                onDrag = { change, _ -> change.consume(); current = current + change.position },
                                onDragEnd = { if (current.size > 1) strokes.add(current); current = emptyList() },
                                onDragCancel = { current = emptyList() },
                            )
                        },
                ) {
                    if (strokes.isEmpty() && current.isEmpty()) {
                        Text("Sign here", color = Color.LightGray, modifier = Modifier.align(Alignment.Center))
                    }
                    Canvas(Modifier.fillMaxSize()) {
                        (strokes + listOf(current)).forEach { pts ->
                            if (pts.size < 2) return@forEach
                            val path = Path().apply {
                                moveTo(pts[0].x, pts[0].y)
                                pts.drop(1).forEach { lineTo(it.x, it.y) }
                            }
                            drawPath(path, Color(0xFF0B2A5B), style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                }
                Row {
                    TextButton(onClick = { strokes.clear(); current = emptyList() }) { Text("Clear pad") }
                    if (alreadySigned) TextButton(onClick = onClear) {
                        Text("Remove saved signature", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = strokes.isNotEmpty() && padSize.width > 0, onClick = {
                onSave(name.trim(), renderSignature(strokes, padSize))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun renderSignature(strokes: List<List<Offset>>, size: IntSize): Bitmap {
    val bmp = Bitmap.createBitmap(size.width.coerceAtLeast(1), size.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    c.drawColor(android.graphics.Color.WHITE)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(11, 42, 91)
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
    }
    for (pts in strokes) {
        if (pts.size < 2) continue
        val path = android.graphics.Path()
        path.moveTo(pts[0].x, pts[0].y)
        for (i in 1 until pts.size) path.lineTo(pts[i].x, pts[i].y)
        c.drawPath(path, paint)
    }
    return bmp
}

@Composable
fun EstimateDialog(estimate: Estimate?, onDismiss: () -> Unit, onEditRates: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rough estimate") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                when {
                    estimate == null -> Text("Calculating…")
                    estimate.isEmpty -> Text(
                        "No priced items yet.\n\n1. Set your rates per sq.ft (Edit rates).\n2. In a sketch, label a shape " +
                            "(e.g. Wardrobe) and enter its width and height.\n\nThe sq.ft and amount are worked out automatically.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    else -> {
                        estimate.lines.forEach { l ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${l.room} – ${l.label}", style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("%.1f sq.ft × %s".format(l.sqft, estimate.money(l.rate)) + "  •  ${l.item}",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(estimate.money(l.amount), fontWeight = FontWeight.SemiBold)
                            }
                        }
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        Row(Modifier.fillMaxWidth()) {
                            Text("Total (%.1f sq.ft)".format(estimate.totalSqft), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            Text(estimate.money(estimate.total), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                        Text("Approximate, excluding taxes and hardware.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = { TextButton(onClick = onEditRates) { Text("Edit rates") } },
    )
}

@Composable
fun RateCardDialog(
    initialRates: Map<String, Double>,
    initialCurrency: String,
    onDismiss: () -> Unit,
    onSave: (Map<String, Double>, String) -> Unit,
) {
    val labels = remember { (RATE_PRESETS + initialRates.keys.filter { k -> RATE_PRESETS.none { it.equals(k, true) } }) }
    val values = remember {
        mutableStateMapOf<String, String>().apply {
            labels.forEach { l ->
                val v = initialRates.entries.firstOrNull { it.key.equals(l, true) }?.value
                put(l, v?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: "")
            }
        }
    }
    var currency by remember { mutableStateOf(initialCurrency) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rate card (per sq.ft)") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Shapes labelled with these names are priced by their measured sq.ft.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(currency, { currency = it }, label = { Text("Currency") }, singleLine = true,
                    isError = currency.trim().length > 4, modifier = Modifier.width(120.dp))
                labels.forEach { l ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(l, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        val v = values[l] ?: ""
                        OutlinedTextField(
                            value = v,
                            onValueChange = { values[l] = it },
                            isError = v.isNotBlank() && decimalOrNull(v) == null,
                            placeholder = { Text("0") },
                            prefix = { Text(currency) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.width(140.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val rates = values.mapNotNull { (k, v) -> decimalOrNull(v)?.takeIf { it > 0 }?.let { k to it } }.toMap()
                onSave(rates, currency.trim().take(4))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** "12.5", "12,5" or " 12 " as a number. Fields keep exactly what was typed (stripping characters while typing
 * confuses the keyboard so backspace stops working) and only clean up when the value is used. */
private fun decimalOrNull(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()

@Composable
fun QuotationDialog(
    initialDiscount: Double,
    initialGst: Double,
    initialPayment: String,
    initialTerms: String,
    estimate: Estimate?,
    onDismiss: () -> Unit,
    onExport: (Double, Double, String, String) -> Unit,
) {
    var discount by remember { mutableStateOf(if (initialDiscount == 0.0) "" else initialDiscount.toString()) }
    var gst by remember { mutableStateOf(initialGst.toString()) }
    var payment by remember { mutableStateOf(initialPayment) }
    var terms by remember { mutableStateOf(initialTerms) }

    val dPct = decimalOrNull(discount)?.coerceIn(0.0, 100.0) ?: 0.0
    val gPct = decimalOrNull(gst)?.coerceIn(0.0, 100.0) ?: 0.0
    val sub = estimate?.total ?: 0.0
    val afterDisc = sub * (1.0 - dPct / 100.0)
    val grand = afterDisc * (1.0 + gPct / 100.0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Formal Quotation PDF") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (estimate != null && !estimate.isEmpty) {
                    Text(
                        "Subtotal: ${estimate.money(sub)}  →  Grand Total: ${estimate.money(grand)}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Text("Set rates and measure labelled shapes to populate line items.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = discount,
                        onValueChange = { discount = it },
                        isError = discount.isNotBlank() && decimalOrNull(discount) == null,
                        label = { Text("Discount %") },
                        placeholder = { Text("0") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = gst,
                        onValueChange = { gst = it },
                        isError = gst.isNotBlank() && decimalOrNull(gst) == null,
                        label = { Text("GST %") },
                        placeholder = { Text("18") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = payment,
                    onValueChange = { payment = it },
                    label = { Text("Payment milestones") },
                    minLines = 2,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = terms,
                    onValueChange = { terms = it },
                    label = { Text("Terms & conditions") },
                    minLines = 2,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onExport(dPct, gPct, payment.trim(), terms.trim()) }) { Text("Generate & Share PDF") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ExecutionStageDialog(
    current: com.vk.interiornotes.data.ExecutionStage,
    onDismiss: () -> Unit,
    onSelect: (com.vk.interiornotes.data.ExecutionStage) -> Unit,
) {
    val stages = com.vk.interiornotes.data.ExecutionStage.entries
    val currentIdx = stages.indexOf(current)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Execution Stage") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                stages.forEachIndexed { idx, st ->
                    val done = idx <= currentIdx
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(st) }.padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (idx == currentIdx) "●  ${idx + 1}. ${st.label}" else if (done) "✓  ${idx + 1}. ${st.label}" else "○  ${idx + 1}. ${st.label}",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (idx == currentIdx) FontWeight.Bold else FontWeight.Normal,
                            color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
