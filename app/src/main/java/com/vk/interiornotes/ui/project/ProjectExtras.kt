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
import com.vk.interiornotes.data.Payment
import com.vk.interiornotes.data.ProjectMoney
import com.vk.interiornotes.data.QuoteVersion
import com.vk.interiornotes.data.SITE_CHECKLIST
import com.vk.interiornotes.util.CutList
import com.vk.interiornotes.util.Estimate
import com.vk.interiornotes.util.RATE_PRESETS
import com.vk.interiornotes.util.UNIT_RATE_PRESETS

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
                        estimate.extras.forEach { x ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${x.section} – ${x.name}", style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(if (x.isLumpSum) "Lump sum" else "${x.qtyText} × ${estimate.money(x.rate)}",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(estimate.money(x.amount), fontWeight = FontWeight.SemiBold)
                            }
                        }
                        estimate.lines.forEach { l ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${l.room} – ${l.label}", style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${l.qtyLong} × ${estimate.money(l.rate)}" + "  •  ${l.item}",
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
    initialUnitRates: Map<String, Double>,
    initialCurrency: String,
    onDismiss: () -> Unit,
    onSave: (Map<String, Double>, Map<String, Double>, String) -> Unit,
) {
    fun fmt(v: Double?) = v?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: ""
    val labels = remember { mutableStateListOf<String>().apply { addAll(RATE_PRESETS + initialRates.keys.filter { k -> RATE_PRESETS.none { it.equals(k, true) } }) } }
    val values = remember {
        mutableStateMapOf<String, String>().apply {
            labels.forEach { l -> put(l, fmt(initialRates.entries.firstOrNull { it.key.equals(l, true) }?.value)) }
        }
    }
    val unitLabels = remember {
        mutableStateListOf<String>().apply { addAll(UNIT_RATE_PRESETS + initialUnitRates.keys.filter { k -> UNIT_RATE_PRESETS.none { it.equals(k, true) } }) }
    }
    val unitValues = remember {
        mutableStateMapOf<String, String>().apply {
            unitLabels.forEach { l -> put(l, fmt(initialUnitRates.entries.firstOrNull { it.key.equals(l, true) }?.value)) }
        }
    }
    var currency by remember { mutableStateOf(initialCurrency) }
    var newName by remember { mutableStateOf("") }
    var newPerPiece by remember { mutableStateOf(false) }

    @Composable
    fun RateRow(l: String, v: String, suffix: String, onChange: (String) -> Unit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(l, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(
                value = v,
                onValueChange = { s -> if (isRateInput(s)) onChange(s) },
                isError = v.isNotBlank() && rateOrNull(v) == null,
                placeholder = { Text("0") },
                prefix = { Text(currency) },
                suffix = { Text(suffix, style = MaterialTheme.typography.labelSmall) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.width(150.dp),
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rate card") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(currency, { currency = it }, label = { Text("Currency") }, singleLine = true,
                    isError = currency.trim().length > 4, modifier = Modifier.width(120.dp))
                Text("Per sq.ft", fontWeight = FontWeight.SemiBold)
                Text("Shapes and 3D units with these names are priced by their measured sq.ft.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                labels.forEach { l -> RateRow(l, values[l] ?: "", "/sq.ft") { values[l] = it } }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Per piece", fontWeight = FontWeight.SemiBold)
                Text("Priced by count (e.g. 2 side tables). A per-piece rate with the exact same name wins over sq.ft.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                unitLabels.forEach { l -> RateRow(l, unitValues[l] ?: "", "/pc") { unitValues[l] = it } }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Add your own item", fontWeight = FontWeight.SemiBold)
                OutlinedTextField(newName, { newName = it }, label = { Text("Name, e.g. Bar unit") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.FilterChip(!newPerPiece, { newPerPiece = false }, label = { Text("Per sq.ft") })
                    androidx.compose.material3.FilterChip(newPerPiece, { newPerPiece = true }, label = { Text("Per piece") })
                    TextButton(enabled = newName.isNotBlank(), onClick = {
                        val n = newName.trim()
                        if (newPerPiece) { if (unitLabels.none { it.equals(n, true) }) { unitLabels += n; unitValues[n] = "" } }
                        else if (labels.none { it.equals(n, true) }) { labels += n; values[n] = "" }
                        newName = ""
                    }) { Text("Add") }
                }
            }
        },
        confirmButton = {
            val allValid = (values.values + unitValues.values).all { it.isBlank() || rateOrNull(it) != null } &&
                currency.isNotBlank() && currency.trim().length <= 4
            TextButton(enabled = allValid, onClick = {
                val rates = values.mapNotNull { (k, v) -> rateOrNull(v)?.takeIf { it > 0 }?.let { k to it } }.toMap()
                val units = unitValues.mapNotNull { (k, v) -> rateOrNull(v)?.takeIf { it > 0 }?.let { k to it } }.toMap()
                onSave(rates, units, currency.trim())
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private val payDateFmt = java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault())

/** Money received vs. the quotation total, with milestone-wise status. [total] is the latest quotation's grand total. */
@Composable
fun PaymentsDialog(
    payments: List<Payment>,
    total: Double,
    totalSource: String,
    terms: String,
    money: (Double) -> String,
    onDismiss: () -> Unit,
    onChange: (List<Payment>) -> Unit,
) {
    val list = remember { mutableStateListOf<Payment>().apply { addAll(payments.sortedBy { it.date }) } }
    var amount by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("UPI") }
    var note by remember { mutableStateOf("") }
    val received = list.sumOf { it.amount }
    val balance = total - received
    AlertDialog(
        onDismissRequest = { onChange(list.toList()); onDismiss() },
        title = { Text("Payments") },
        text = {
            Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Received", style = MaterialTheme.typography.labelMedium)
                        Text(money(received), fontWeight = FontWeight.Bold, color = Color(0xFF2B8A3E))
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Balance", style = MaterialTheme.typography.labelMedium)
                        Text(money(balance), fontWeight = FontWeight.Bold,
                            color = if (balance > 0.5) MaterialTheme.colorScheme.error else Color(0xFF2B8A3E))
                    }
                }
                Text("Total ${money(total)} • $totalSource", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val status = ProjectMoney.milestoneStatus(terms, total, received)
                if (status.isNotEmpty() && total > 0) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("Milestones", fontWeight = FontWeight.SemiBold)
                    status.forEach { (label, due, covered) ->
                        val mark = when { covered >= due - 0.5 -> "✓"; covered > 0 -> "◐"; else -> "○" }
                        Row(Modifier.fillMaxWidth()) {
                            Text("$mark  $label", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text(if (covered >= due - 0.5) money(due) else "${money(covered)} / ${money(due)}",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Add payment", fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    amount, { amount = it }, label = { Text("Amount") }, singleLine = true,
                    isError = amount.isNotBlank() && decimalOrNull(amount) == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("UPI", "Cash", "Bank", "Cheque").forEach { m ->
                        androidx.compose.material3.FilterChip(mode == m, { mode = m }, label = { Text(m) })
                    }
                }
                OutlinedTextField(note, { note = it }, label = { Text("Note (e.g. Booking advance)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                TextButton(
                    enabled = (decimalOrNull(amount) ?: 0.0) > 0,
                    onClick = {
                        list += Payment(amount = decimalOrNull(amount) ?: 0.0, mode = mode, note = note.trim())
                        amount = ""; note = ""
                    },
                ) { Text("Add payment") }
                if (list.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("History", fontWeight = FontWeight.SemiBold)
                    list.sortedByDescending { it.date }.forEach { p ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(money(p.amount), fontWeight = FontWeight.SemiBold)
                                Text(listOf(payDateFmt.format(java.util.Date(p.date)), p.mode, p.note).filter { it.isNotBlank() }.joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { list.removeAll { it.id == p.id } }) { Text("Remove") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onChange(list.toList()); onDismiss() }) { Text("Done") } },
    )
}

/** Every quotation generated for the project, newest first. */
@Composable
fun QuoteHistoryDialog(
    versions: List<QuoteVersion>,
    money: (Double) -> String,
    onOpen: (QuoteVersion) -> Unit,
    onShare: (QuoteVersion) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quotation history") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (versions.isEmpty()) Text("No quotations yet. Each time you generate a Quotation PDF, a copy is kept here.")
                val sorted = versions.sortedByDescending { it.number }
                sorted.forEachIndexed { idx, q ->
                    val prev = sorted.getOrNull(idx + 1)
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Version ${q.number}" + if (idx == 0) "  (latest)" else "", fontWeight = FontWeight.SemiBold)
                                Text(payDateFmt.format(java.util.Date(q.createdAt)), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(money(q.total), fontWeight = FontWeight.Bold)
                        }
                        val diff = prev?.let { q.total - it.total }
                        Text(
                            buildString {
                                append("Subtotal ${money(q.subtotal)}")
                                if (q.discountPct > 0) append(" • −${"%.1f".format(q.discountPct)}%")
                                if (q.gstPct > 0) append(" • GST ${"%.1f".format(q.gstPct)}%")
                                if (diff != null && prev != null && kotlin.math.abs(diff) >= 1) append(if (diff > 0) " • +${money(diff)} vs v${prev.number}" else " • −${money(-diff)} vs v${prev.number}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row {
                            TextButton(onClick = { onOpen(q) }) { Text("Open") }
                            TextButton(onClick = { onShare(q) }) { Text("Share") }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
fun CutListDialog(cut: CutList?, onShare: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Material & cut list") },
        text = {
            Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when {
                    cut == null -> Text("Calculating…")
                    cut.isEmpty -> Text("No carpentry units yet. Add wardrobes, lofts or custom units in a room's 3D design (or draw them on the wall sketches).")
                    else -> {
                        Text("Estimated from the 3D designs. 18 mm ply unless marked back (8 mm); sizes in mm.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("18 mm ply: ${cut.boardSheets} sheets (8×4)", fontWeight = FontWeight.SemiBold)
                        Text("8 mm back ply: ${cut.backSheets} sheets", fontWeight = FontWeight.SemiBold)
                        Text("Laminate: ${cut.laminateSheets} sheets • Edge band: ${cut.edgeBandM} m")
                        Text("Hinges: ${cut.hinges} • Handles: ${cut.handles}" + if (cut.channels > 0) " • Channels: ${cut.channels}" else "")
                        Text("Includes ~10% wastage.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        cut.panels.groupBy { it.room to it.unit }.forEach { (key, ps) ->
                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                            Text("${key.first} – ${key.second}", fontWeight = FontWeight.SemiBold)
                            ps.forEach { p ->
                                Row(Modifier.fillMaxWidth()) {
                                    Text(p.part + if (p.back) " (8 mm)" else "", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                    Text("${p.lengthMm} × ${p.widthMm}  ×${p.qty}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onShare, enabled = cut?.isEmpty == false) { Text("Share") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** "12.5", "12,5" or " 12 " as a number. Fields keep exactly what was typed (stripping characters while typing
 * confuses the keyboard so backspace stops working) and only clean up when the value is used. */
private fun decimalOrNull(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()

/** Digits with Indian grouping commas and at most one decimal point, e.g. "1,500" or "1250.50". */
internal fun isRateInput(s: String): Boolean =
    s.length <= 12 && s.all { it.isDigit() || it == ',' || it == '.' } && s.count { it == '.' } <= 1

/** A rate typed as "1,500" is fifteen hundred: commas are grouping, never decimals. */
internal fun rateOrNull(s: String): Double? = s.trim().replace(",", "").takeIf { it.isNotEmpty() && it != "." }?.toDoubleOrNull()

@Composable
fun QuotationDialog(
    initialDiscount: Double,
    initialGst: Double,
    initialPayment: String,
    initialTerms: String,
    estimate: Estimate?,
    onDismiss: () -> Unit,
    onEditItems: () -> Unit,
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
                val extrasCount = estimate?.extras?.size ?: 0
                androidx.compose.material3.OutlinedButton(onClick = onEditItems, modifier = Modifier.fillMaxWidth()) {
                    Text(if (extrasCount == 0) "Add items" else "Add items ($extrasCount added)")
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("One term per line; each is numbered on the PDF.", Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { terms = com.vk.interiornotes.data.STANDARD_QUOTE_TERMS }) { Text("Use standard terms") }
                }
                OutlinedTextField(
                    value = terms,
                    onValueChange = { terms = it },
                    label = { Text("Terms & conditions") },
                    minLines = 3,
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
