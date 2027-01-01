package com.vk.interiornotes.ui.project

import com.vk.interiornotes.FeatureFlags

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Payments
import com.vk.interiornotes.data.ProjectExecution
import com.vk.interiornotes.data.ProjectMoney
import com.vk.interiornotes.data.QuoteSetup
import com.vk.interiornotes.data.QuoteVersion
import com.vk.interiornotes.data.SITE_CHECKLIST
import com.vk.interiornotes.design.RoomDesign
import com.vk.interiornotes.design.isPlanArea
import com.vk.interiornotes.util.CutList
import com.vk.interiornotes.util.Estimate
import com.vk.interiornotes.util.Estimator
import com.vk.interiornotes.util.QuoteStore
import com.vk.interiornotes.util.TaskReminder
import com.vk.interiornotes.util.ProjectSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.text.input.KeyboardType
import com.vk.interiornotes.design.SketchSync
import com.vk.interiornotes.sketch.LengthUnit
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.appContainer
import com.vk.interiornotes.data.AreaWithCount
import com.vk.interiornotes.data.ProjectEntity
import com.vk.interiornotes.data.ProjectStatus
import com.vk.interiornotes.ui.common.ConfirmDialog
import com.vk.interiornotes.ui.common.EmptyState
import com.vk.interiornotes.ui.common.StatusBadge
import com.vk.interiornotes.ui.common.TextInputDialog
import com.vk.interiornotes.ui.projects.ProjectDialog
import com.vk.interiornotes.util.MapLinks
import com.vk.interiornotes.util.MapPoint
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

val AREA_PRESETS = listOf(
    "Master Bedroom (MBR)", "Children Bedroom (CBR)", "Guest Bedroom (GBR)", "Kitchen", "Living Room",
    "Dining", "Foyer", "Pooja Room", "Study", "Balcony", "Utility", "Bathroom",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectScreen(projectId: Long, onBack: () -> Unit, onOpenArea: (Long) -> Unit) {
    val container = appContainer()
    val repo = container.repository
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val project by remember(projectId) { repo.observeProject(projectId) }.collectAsState(initial = null)
    val areas by remember(projectId) {
        repo.observeAreas(projectId).map { list -> list.filterNot { isPlanArea(it.name) } }
    }.collectAsState(initial = null)
    var adding by remember { mutableStateOf(false) }
    var editingProject by remember { mutableStateOf<ProjectEntity?>(null) }
    var renaming by remember { mutableStateOf<AreaWithCount?>(null) }
    var deleting by remember { mutableStateOf<AreaWithCount?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var showChecklist by remember { mutableStateOf(false) }
    var showSignature by remember { mutableStateOf(false) }
    var showEstimate by remember { mutableStateOf(false) }
    var showRates by remember { mutableStateOf(false) }
    var showQuotation by remember { mutableStateOf(false) }
    var showMissingRates by remember { mutableStateOf(false) }
    var reopenQuotationAfterRates by remember { mutableStateOf(false) }
    var showStage by remember { mutableStateOf(false) }
    var importPlan by remember { mutableStateOf(false) }
    var showPayments by remember { mutableStateOf(false) }
    var showQuotes by remember { mutableStateOf(false) }
    var showCutList by remember { mutableStateOf(false) }
    var showSnags by remember { mutableStateOf(false) }
    var showQuoteItems by remember { mutableStateOf(false) }
    var showTasks by remember { mutableStateOf(false) }
    var ratesVersion by remember { mutableIntStateOf(0) }
    val estimate by produceState<Estimate?>(null, project?.updatedAt, ratesVersion) {
        value = withContext(Dispatchers.IO) { Estimator.forProject(repo, container.prefs, projectId) }
    }

    fun shareSummary() {
        scope.launch {
            val text = withContext(Dispatchers.IO) { ProjectSummary.build(repo, container.prefs, projectId) }
            if (text != null) ProjectSummary.shareText(context, text)
        }
    }

    fun exportPdf(areaId: Long? = null) {
        exporting = true
        scope.launch {
            val file = container.pdf.export(projectId, areaId)
            exporting = false
            if (file != null) container.pdf.share(file)
            else Toast.makeText(context, "Could not create PDF", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(project?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    if (exporting) CircularProgressIndicator(Modifier.size(24.dp).padding(2.dp))
                    else IconButton(onClick = { exportPdf() }) { Icon(Icons.Default.PictureAsPdf, "Share PDF") }
                    IconButton(onClick = ::shareSummary) { Icon(Icons.Default.Share, "Send summary (WhatsApp)") }
                    IconButton(onClick = { editingProject = project }) { Icon(Icons.Default.Edit, "Edit project") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Default.CreateNewFolder, null) },
                text = { Text("Add room") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            project?.let { p ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    StatusBadge(p.projectStatus, onClick = {
                        val all = ProjectStatus.entries
                        val next = all[(all.indexOf(p.projectStatus) + 1) % all.size]
                        scope.launch { repo.saveProject(p.copy(status = next.name)) }
                    })
                    TextButton(onClick = { exportPdf() }, enabled = !exporting) {
                        Icon(Icons.Default.PictureAsPdf, null, Modifier.size(18.dp))
                        Text("Send copy to customer", Modifier.padding(start = 6.dp))
                    }
                }
                ProjectInfoCard(p, onEdit = { editingProject = p })
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val est = estimate

                    // Step 1 – plan & measure
                    if (FeatureFlags.FLOOR_PLAN || FeatureFlags.SITE_CHECKLIST) {
                        StepLabel("1", "Plan")
                        if (FeatureFlags.FLOOR_PLAN) {
                            ToolCard(Icons.Default.Dashboard, "Floor plan", "Rooms from plan (AI)") { importPlan = true }
                        }
                        if (FeatureFlags.SITE_CHECKLIST) {
                            val done = SITE_CHECKLIST.count { it in p.checkedItems }
                            ToolCard(Icons.Default.Checklist, "Site checklist", "$done / ${SITE_CHECKLIST.size} checked") { showChecklist = true }
                        }
                    }

                    // Step 2 – price, quote & approve
                    if (FeatureFlags.ESTIMATE || FeatureFlags.ADD_QUOTE_ITEMS || FeatureFlags.QUOTATION_PDF ||
                        FeatureFlags.QUOTE_HISTORY || FeatureFlags.CLIENT_SIGN_OFF || FeatureFlags.PAYMENTS
                    ) {
                        StepLabel("2", "Quote")
                        if (FeatureFlags.ESTIMATE) {
                            ToolCard(
                                Icons.Default.Calculate, "Estimate",
                                when {
                                    est == null -> "…"
                                    est.isEmpty -> "Set rates"
                                    else -> est.money(est.total)
                                },
                            ) { showEstimate = true }
                        }
                        if (FeatureFlags.ADD_QUOTE_ITEMS) {
                            val extraCount = QuoteSetup.parse(p.quoteSetup).extras.size
                            ToolCard(
                                Icons.Default.Add, "Add items",
                                if (extraCount == 0) "Hardware, ceiling…" else "$extraCount item${if (extraCount == 1) "" else "s"} added",
                            ) { showQuoteItems = true }
                        }
                        if (FeatureFlags.QUOTATION_PDF) {
                            ToolCard(Icons.Default.PictureAsPdf, "Quotation", "Room-wise table + 3D") {
                                if (estimate?.unpriced.orEmpty().isNotEmpty()) showMissingRates = true else showQuotation = true
                            }
                        }
                        if (FeatureFlags.QUOTE_HISTORY) {
                            val versions = ProjectMoney.quotes(p.quoteVersions)
                            ToolCard(
                                Icons.Default.History, "Quote history",
                                if (versions.isEmpty()) "No versions yet" else "${versions.size} version${if (versions.size == 1) "" else "s"}",
                            ) { showQuotes = true }
                        }
                        if (FeatureFlags.CLIENT_SIGN_OFF) {
                            ToolCard(
                                Icons.Default.Draw, "Client sign-off",
                                if (p.isSigned) "Signed ✓" else "Not signed",
                                highlight = p.isSigned,
                            ) { showSignature = true }
                        }
                        if (FeatureFlags.PAYMENTS) {
                            val paid = ProjectMoney.payments(p.payments).sumOf { it.amount }
                            val bill = billTotal(p, est)
                            ToolCard(
                                Icons.Default.Payments, "Payments",
                                when {
                                    est == null -> "…"
                                    paid == 0.0 -> "None received"
                                    else -> "Bal ${est.money(bill - paid)}"
                                },
                                highlight = paid > 0 && bill - paid <= 0.5,
                            ) { showPayments = true }
                        }
                    }

                    // Step 3 – execute & hand over
                    if (FeatureFlags.EXECUTION_STAGE || FeatureFlags.TASKS || FeatureFlags.CUT_LIST || FeatureFlags.SNAG_LIST) {
                        StepLabel("3", "Execute")
                        if (FeatureFlags.EXECUTION_STAGE) {
                            ToolCard(Icons.Default.Checklist, "Execution stage", p.executionStage.label) { showStage = true }
                        }
                        if (FeatureFlags.TASKS) {
                            val tasks = ProjectExecution.tasks(p.tasks)
                            val pendingTasks = tasks.count { !it.done }
                            ToolCard(
                                Icons.Default.EventNote, "Tasks & due",
                                when {
                                    tasks.isEmpty() -> "Add reminders"
                                    pendingTasks == 0 -> "All done ✓"
                                    else -> "$pendingTasks pending"
                                },
                                highlight = tasks.isNotEmpty() && pendingTasks == 0,
                            ) { showTasks = true }
                        }
                        if (FeatureFlags.CUT_LIST) {
                            ToolCard(Icons.Default.ContentCut, "Cut list", "Ply, laminate, hardware") { showCutList = true }
                        }
                        if (FeatureFlags.SNAG_LIST) {
                            val snags = ProjectExecution.snags(p.snags)
                            val openSnags = snags.count { !it.done }
                            ToolCard(
                                Icons.Default.Build, "Snag list",
                                when {
                                    snags.isEmpty() -> "None logged"
                                    openSnags == 0 -> "All fixed ✓"
                                    else -> "$openSnags open"
                                },
                                highlight = snags.isNotEmpty() && openSnags == 0,
                            ) { showSnags = true }
                        }
                    }
                }
            }
            val list = areas
            when {
                list == null -> Unit
                list.isEmpty() -> EmptyState("No rooms yet", "Tap \"Add room\" and pick MBR, Kitchen, Living Room or type your own name.")
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(list, key = { it.id }) { a ->
                        AreaCard(
                            a,
                            onClick = { onOpenArea(a.id) },
                            onRename = { renaming = a },
                            onDelete = { deleting = a },
                            onExport = { exportPdf(a.id) },
                        )
                    }
                }
            }
        }
    }

    FloorPlanImport(projectId, importPlan) { importPlan = false }

    if (adding) {
        AddAreaDialog(
            existing = areas.orEmpty().map { it.name }.toSet(),
            feet = container.prefs.lastUnit in setOf(LengthUnit.FT, LengthUnit.FT_IN, LengthUnit.IN),
            onDismiss = { adding = false },
            onAdd = { rooms ->
                adding = false
                scope.launch {
                    for (r in rooms) {
                        if (r.lengthMm != null && r.widthMm != null) {
                            SketchSync.createRoom(repo, projectId, r.name, r.lengthMm, r.widthMm, r.heightMm, container.prefs.lastUnit)
                        } else {
                            repo.addArea(projectId, r.name)
                        }
                    }
                }
            },
        )
    }
    val current = project
    if (showChecklist && current != null) {
        ChecklistDialog(
            initialChecked = current.checkedItems,
            initialNotes = current.checklistNotes,
            onDismiss = { showChecklist = false },
            onSave = { checked, notes ->
                showChecklist = false
                scope.launch {
                    repo.saveProject(current.copy(checklist = SITE_CHECKLIST.filter { it in checked }.joinToString("\n"), checklistNotes = notes))
                }
            },
        )
    }
    if (showSignature && current != null) {
        SignatureDialog(
            initialName = current.signedBy.ifBlank { current.clientName },
            alreadySigned = current.isSigned,
            onDismiss = { showSignature = false },
            onClear = {
                showSignature = false
                scope.launch {
                    current.signaturePath?.let { withContext(Dispatchers.IO) { File(it).delete() } }
                    repo.saveProject(current.copy(signedBy = "", signedAt = null, signaturePath = null))
                }
            },
            onSave = { name, bmp ->
                showSignature = false
                scope.launch {
                    val path = withContext(Dispatchers.IO) {
                        val dir = File(context.filesDir, "signatures").apply { mkdirs() }
                        val file = File(dir, "project_${current.id}_${System.currentTimeMillis()}.png")
                        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        bmp.recycle()
                        current.signaturePath?.let { File(it).delete() }
                        file.absolutePath
                    }
                    repo.saveProject(current.copy(signedBy = name, signedAt = System.currentTimeMillis(), signaturePath = path))
                    Toast.makeText(context, "Client sign-off saved", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
    if (showEstimate) {
        EstimateDialog(estimate, onDismiss = { showEstimate = false }, onEditRates = { showEstimate = false; showRates = true })
    }
    if (showRates) {
        RateCardDialog(
            initialRates = container.prefs.rates,
            initialUnitRates = container.prefs.unitRates,
            initialCurrency = container.prefs.currency,
            onDismiss = { showRates = false; reopenQuotationAfterRates = false },
            onSave = { rates, units, currency ->
                container.prefs.rates = rates
                container.prefs.unitRates = units
                container.prefs.currency = currency
                showRates = false
                ratesVersion++
                if (reopenQuotationAfterRates) {
                    reopenQuotationAfterRates = false
                    showQuotation = true
                }
            },
        )
    }
    if (showMissingRates) {
        val missing = estimate?.unpriced.orEmpty()
        AlertDialog(
            onDismissRequest = { showMissingRates = false },
            title = { Text("Price configuration missing") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "The following items are in your designs but have no price configured yet:",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    missing.forEach { (room, items) ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("$room:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            items.forEach { item ->
                                Text("• $item", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                    Text(
                        "Do you want to configure rates first, or proceed without them?",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showMissingRates = false
                    reopenQuotationAfterRates = true
                    showRates = true
                }) { Text("Configure rates") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showMissingRates = false
                    showQuotation = true
                }) { Text("Proceed anyway") }
            },
        )
    }
    if (showQuotation && current != null) {
        QuotationDialog(
            initialDiscount = current.discountPct,
            initialGst = current.gstPct,
            initialPayment = current.paymentTerms,
            initialTerms = current.quoteTerms,
            estimate = estimate,
            onDismiss = { showQuotation = false },
            onEditItems = { showQuoteItems = true },
            onExport = { disc, gst, pay, terms ->
                showQuotation = false
                exporting = true
                scope.launch {
                    repo.saveProject(current.copy(discountPct = disc, gstPct = gst, paymentTerms = pay, quoteTerms = terms))
                    val file = withContext(Dispatchers.IO) { container.pdf.exportQuotation(projectId) }
                    exporting = false
                    if (file != null) container.pdf.share(file)
                    else Toast.makeText(context, "Could not create quotation PDF", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
    if (showPayments && current != null) {
        val est = estimate
        val hasQuote = ProjectMoney.quotes(current.quoteVersions).isNotEmpty()
        PaymentsDialog(
            payments = ProjectMoney.payments(current.payments),
            total = billTotal(current, est),
            totalSource = if (hasQuote) "from latest quotation" else "from current estimate incl. GST",
            terms = current.paymentTerms,
            money = { est?.money(it) ?: "${container.prefs.currency}${Math.round(it)}" },
            onDismiss = { showPayments = false },
            onChange = { list ->
                if (list != ProjectMoney.payments(current.payments)) scope.launch {
                    repo.getProject(projectId)?.let { repo.saveProject(it.copy(payments = ProjectMoney.encodePayments(list))) }
                }
            },
        )
    }
    if (showQuotes && current != null) {
        fun fileOf(q: QuoteVersion) = File(QuoteStore.dir(context, projectId), q.fileName)
        QuoteHistoryDialog(
            versions = ProjectMoney.quotes(current.quoteVersions),
            money = { estimate?.money(it) ?: "${container.prefs.currency}${Math.round(it)}" },
            onOpen = { q ->
                val f = fileOf(q)
                if (f.exists()) runCatching { container.pdf.open(f) }.onFailure {
                    Toast.makeText(context, "No PDF viewer found; use Share instead", Toast.LENGTH_SHORT).show()
                } else Toast.makeText(context, "That PDF is missing", Toast.LENGTH_SHORT).show()
            },
            onShare = { q ->
                val f = fileOf(q)
                if (f.exists()) container.pdf.share(f) else Toast.makeText(context, "That PDF is missing", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showQuotes = false },
        )
    }
    if (showCutList && current != null) {
        val cut by produceState<CutList?>(null) {
            value = withContext(Dispatchers.IO) {
                CutList.from(repo.listAreas(projectId).filterNot { isPlanArea(it.name) }.mapNotNull { a -> RoomDesign.fromJson(a.design)?.let { a.name to it } })
            }
        }
        CutListDialog(
            cut = cut,
            onShare = { cut?.let { ProjectSummary.shareText(context, it.toText(current.name)) } },
            onDismiss = { showCutList = false },
        )
    }
    if (showQuoteItems && current != null) {
        QuoteItemsDialog(
            initial = QuoteSetup.parse(current.quoteSetup),
            lines = estimate?.lines.orEmpty(),
            roomNames = areas.orEmpty().map { it.name },
            currency = container.prefs.currency,
            onDismiss = { showQuoteItems = false },
            onSave = { setup ->
                showQuoteItems = false
                scope.launch {
                    repo.getProject(projectId)?.let { repo.saveProject(it.copy(quoteSetup = QuoteSetup.encode(setup))) }
                }
            },
        )
    }
    if (showSnags && current != null) {
        SnagListDialog(
            initial = ProjectExecution.snags(current.snags),
            roomNames = areas.orEmpty().map { it.name },
            photos = container.photos,
            onShare = { list -> ProjectSummary.shareText(context, ProjectExecution.snagSummaryText(current.name, list)) },
            onDismiss = { showSnags = false },
            onChange = { list ->
                if (list != ProjectExecution.snags(current.snags)) scope.launch {
                    repo.getProject(projectId)?.let { repo.saveProject(it.copy(snags = ProjectExecution.encodeSnags(list))) }
                }
            },
        )
    }
    if (showTasks && current != null) {
        TasksDialog(
            initial = ProjectExecution.tasks(current.tasks),
            onDismiss = { showTasks = false },
            onChange = { list ->
                val old = ProjectExecution.tasks(current.tasks)
                if (list != old) {
                    val removedIds = old.map { it.id }.toSet() - list.map { it.id }.toSet()
                    removedIds.forEach { TaskReminder.cancel(context, it) }
                    TaskReminder.sync(context, current.name, list)
                    scope.launch {
                        repo.getProject(projectId)?.let { repo.saveProject(it.copy(tasks = ProjectExecution.encodeTasks(list))) }
                    }
                }
            },
        )
    }
    if (showStage && current != null) {
        ExecutionStageDialog(
            current = current.executionStage,
            onDismiss = { showStage = false },
            onSelect = { st ->
                showStage = false
                scope.launch { repo.saveProject(current.copy(stage = st.name)) }
            },
        )
    }
    editingProject?.let { p ->
        ProjectDialog(p, onDismiss = { editingProject = null }, onSave = {
            editingProject = null
            scope.launch { repo.saveProject(it) }
        })
    }
    renaming?.let { a ->
        TextInputDialog(title = "Rename room", initial = a.name, onDismiss = { renaming = null }, onConfirm = { name ->
            renaming = null
            scope.launch { repo.getArea(a.id)?.let { repo.renameArea(it, name) } }
        })
    }
    deleting?.let { a ->
        ConfirmDialog(
            title = "Delete room?",
            message = "\"${a.name}\" and its ${a.itemCount} captured item(s) will be deleted.",
            onDismiss = { deleting = null },
            onConfirm = { deleting = null; scope.launch { repo.deleteArea(a.id) } },
        )
    }
}

/** What the client owes: the latest quotation's grand total, or the live estimate with discount and GST. */
private fun billTotal(p: ProjectEntity, est: Estimate?): Double =
    ProjectMoney.quotes(p.quoteVersions).maxByOrNull { it.number }?.total
        ?: est?.grandTotal(p.discountPct, p.gstPct) ?: 0.0

@Composable
private fun ProjectInfoCard(p: ProjectEntity, onEdit: () -> Unit) {
    val context = LocalContext.current
    val point = if (p.mapLat != null && p.mapLng != null) MapPoint(p.mapLat, p.mapLng) else null
    val empty = p.clientName.isBlank() && p.phone.isBlank() && p.email.isBlank() && p.site.isBlank() && !p.hasMapLocation
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(vertical = 6.dp)) {
            if (empty) {
                InfoRow(Icons.Default.Person, "Add flat owner, contact and map location", muted = true, onClick = onEdit)
            }
            if (p.clientName.isNotBlank()) InfoRow(Icons.Default.Person, p.clientName)
            if (p.phone.isNotBlank()) InfoRow(Icons.Default.Call, p.phone, onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${p.phone}"))) }
            })
            if (p.email.isNotBlank()) InfoRow(Icons.Default.Email, p.email, onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${p.email}"))) }
            })
            if (p.site.isNotBlank() || p.hasMapLocation) {
                InfoRow(
                    Icons.Default.Place,
                    p.site.ifBlank { point?.display() ?: "Map location" },
                    action = if (p.hasMapLocation) "Open map" else "Add map",
                    onClick = {
                        if (p.hasMapLocation) MapLinks.open(context, point, p.mapLink, p.site.ifBlank { p.name }) else onEdit()
                    },
                )
            }
            if (p.measuredBy.isNotBlank()) InfoRow(Icons.Default.Straighten, "Measured by ${p.measuredBy}")
            if (p.notes.isNotBlank()) Text(
                p.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
}

/** Small "Step 1 · Plan" marker that separates the groups of project tools in workflow order. */
@Composable
private fun StepLabel(number: String, title: String) {
    Column(
        Modifier.width(52.dp).padding(top = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("STEP $number", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ToolCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    value: String,
    highlight: Boolean = false,
    onClick: () -> Unit,
) {
    Card(
        Modifier.width(150.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (highlight) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun InfoRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    action: String? = null,
    muted: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Text(
            text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = if (muted || onClick == null) MaterialTheme.colorScheme.onSurface.copy(alpha = if (muted) 0.6f else 1f)
            else MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
        if (action != null) Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun AreaCard(a: AreaWithCount, onClick: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit, onExport: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(32.dp))
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(a.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("${a.itemCount} item${if (a.itemCount == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                        onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text("Share room PDF") }, leadingIcon = { Icon(Icons.Default.PictureAsPdf, null) },
                        onClick = { menu = false; onExport() })
                    DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                        onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

private class NewRoom(val name: String, val lengthMm: Float?, val widthMm: Float?, val heightMm: Float?)

private fun mmFromField(s: String, feet: Boolean): Float? =
    s.trim().replace(',', '.').toFloatOrNull()?.takeIf { it > 0 }?.let { if (feet) it * 304.8f else it }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddAreaDialog(existing: Set<String>, feet: Boolean, onDismiss: () -> Unit, onAdd: (List<NewRoom>) -> Unit) {
    var selected by remember { mutableStateOf(setOf<String>()) }
    var custom by remember { mutableStateOf("") }
    val sizes = remember { mutableStateMapOf<String, Triple<String, String, String>>() }
    val unit = if (feet) "ft" else "mm"
    val names = AREA_PRESETS.filter { it in selected } + listOfNotNull(custom.trim().takeIf { it.isNotEmpty() })
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add rooms") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Pick one or more", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AREA_PRESETS.forEach { name ->
                        val already = name in existing
                        FilterChip(
                            selected = name in selected,
                            enabled = !already,
                            onClick = { selected = if (name in selected) selected - name else selected + name },
                            label = { Text(name) },
                        )
                    }
                }
                OutlinedTextField(
                    value = custom,
                    onValueChange = { custom = it },
                    label = { Text("Or custom name") },
                    placeholder = { Text("e.g. Parents Bedroom, Home Theatre") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (names.isNotEmpty()) {
                    Text(
                        "Room size in $unit (optional): L length, W width, H height. With L and W the room gets its 3D design and a measured sketch for each wall.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val num = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                names.forEach { name ->
                    val (l, w, h) = sizes[name] ?: Triple("", "", "")
                    Text(name, style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        @Composable
                        fun SizeField(label: String, value: String, hint: String, onChange: (String) -> Unit) = OutlinedTextField(
                            value, onChange,
                            label = { Text(label, maxLines = 1, softWrap = false) },
                            placeholder = { Text(hint, maxLines = 1) },
                            isError = value.isNotBlank() && mmFromField(value, feet) == null,
                            singleLine = true, keyboardOptions = num,
                            textStyle = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        SizeField("L", l, if (feet) "12" else "3600") { sizes[name] = Triple(it, w, h) }
                        SizeField("W", w, if (feet) "10" else "3000") { sizes[name] = Triple(l, it, h) }
                        SizeField("H", h, if (feet) "9.5" else "2900") { sizes[name] = Triple(l, w, it) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = names.isNotEmpty(), onClick = {
                onAdd(names.map { n ->
                    val (l, w, h) = sizes[n] ?: Triple("", "", "")
                    NewRoom(n, mmFromField(l, feet), mmFromField(w, feet), mmFromField(h, feet))
                })
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
