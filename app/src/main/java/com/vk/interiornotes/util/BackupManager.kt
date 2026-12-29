package com.vk.interiornotes.util

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.vk.interiornotes.data.AreaEntity
import com.vk.interiornotes.data.ProjectEntity
import com.vk.interiornotes.data.ProjectExecution
import com.vk.interiornotes.data.ProjectMoney
import com.vk.interiornotes.data.Repository
import com.vk.interiornotes.data.RequirementEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Exports and restores a portable ZIP containing all projects, rooms, sketches, photos, signatures, quotations,
 * branding and rate card. Works with Android's system picker so users can save directly to Google Drive, and can
 * write a daily automatic copy into a folder the user picked once.
 */
class BackupManager(
    private val context: Context,
    private val repo: Repository,
    private val prefs: Prefs,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    private data class BackupData(
        val version: Int = 2,
        val createdAt: Long = System.currentTimeMillis(),
        val studioName: String = "",
        val designerName: String = "",
        val phone: String = "",
        val email: String = "",
        val address: String = "",
        val website: String = "",
        val hasLogo: Boolean = false,
        val currency: String = "₹",
        val rates: Map<String, Double> = emptyMap(),
        val unitRates: Map<String, Double> = emptyMap(),
        val projects: List<ProjectDto> = emptyList(),
    )

    @Serializable
    private data class ProjectDto(
        val name: String,
        val clientName: String = "",
        val site: String = "",
        val phone: String = "",
        val email: String = "",
        val mapLat: Double? = null,
        val mapLng: Double? = null,
        val mapLink: String = "",
        val measuredBy: String = "",
        val notes: String = "",
        val checklist: String = "",
        val checklistNotes: String = "",
        val signedBy: String = "",
        val signedAt: Long? = null,
        val signatureFile: String? = null,
        val status: String = "DRAFT",
        val stage: String = "SITE_VISIT",
        val discountPct: Double = 0.0,
        val gstPct: Double = 18.0,
        val paymentTerms: String? = null,
        val quoteTerms: String? = null,
        val payments: String = "",
        val quoteVersions: String = "",
        val snags: String = "",
        val tasks: String = "",
        val quoteSetup: String = "",
        val createdAt: Long = System.currentTimeMillis(),
        val updatedAt: Long = System.currentTimeMillis(),
        val areas: List<AreaDto> = emptyList(),
    )

    @Serializable
    private data class AreaDto(
        val name: String,
        val notes: String = "",
        val tags: String = "",
        val material: String = "",
        val materialSpecs: String = "",
        val budget: String = "",
        val createdAt: Long = System.currentTimeMillis(),
        val design: String? = null,
        val items: List<ItemDto> = emptyList(),
    )

    @Serializable
    private data class ItemDto(
        val title: String,
        val notes: String = "",
        val photoFile: String? = null,
        val audioFile: String? = null,
        val drawingJson: String = "",
        val isReference: Boolean = false,
        val createdAt: Long = System.currentTimeMillis(),
        val updatedAt: Long = System.currentTimeMillis(),
    )

    data class Summary(val projects: Int, val skipped: Int)

    suspend fun exportTo(uri: Uri): Int {
        val out = context.contentResolver.openOutputStream(uri) ?: error("Could not open destination")
        return writeZip(out)
    }

    private suspend fun writeZip(out: OutputStream): Int {
        val brand = prefs.branding
        val filesToPack = linkedMapOf<String, File>()
        if (prefs.logoFile.exists()) filesToPack["branding/logo.png"] = prefs.logoFile

        val allProjects = repo.listAllProjects()
        val projectDtos = allProjects.map { p ->
            val sigName = p.signaturePath?.let { File(it) }?.takeIf { it.exists() }?.let { f ->
                filesToPack["signatures/${f.name}"] = f
                f.name
            }
            for (q in ProjectMoney.quotes(p.quoteVersions)) {
                val f = File(QuoteStore.dir(context, p.id), q.fileName)
                if (f.exists()) filesToPack["quotes/${p.createdAt}_${q.fileName}"] = f
            }
            for (snag in ProjectExecution.snags(p.snags)) {
                snag.photoPath?.let { File(it) }?.takeIf { it.exists() }?.let { f ->
                    filesToPack["photos/${f.name}"] = f
                }
            }
            val areas = repo.listAreas(p.id).map { a ->
                val items = repo.listRequirements(a.id).map { r ->
                    val photoName = r.photoPath?.let { File(it) }?.takeIf { it.exists() }?.let { f ->
                        filesToPack["photos/${f.name}"] = f
                        f.name
                    }
                    val audioName = r.audioPath?.let { File(it) }?.takeIf { it.exists() }?.let { f ->
                        filesToPack["audio/${f.name}"] = f
                        f.name
                    }
                    ItemDto(
                        title = r.title, notes = r.notes, photoFile = photoName, audioFile = audioName,
                        drawingJson = r.drawingJson, isReference = r.isReference,
                        createdAt = r.createdAt, updatedAt = r.updatedAt,
                    )
                }
                AreaDto(
                    name = a.name, notes = a.notes, tags = a.tags, material = a.material,
                    materialSpecs = a.materialSpecs, budget = a.budget, createdAt = a.createdAt, design = a.design, items = items,
                )
            }
            ProjectDto(
                name = p.name, clientName = p.clientName, site = p.site, phone = p.phone, email = p.email,
                mapLat = p.mapLat, mapLng = p.mapLng, mapLink = p.mapLink, measuredBy = p.measuredBy,
                notes = p.notes, checklist = p.checklist, checklistNotes = p.checklistNotes,
                signedBy = p.signedBy, signedAt = p.signedAt, signatureFile = sigName,
                status = p.status, stage = p.stage, discountPct = p.discountPct, gstPct = p.gstPct,
                paymentTerms = p.paymentTerms, quoteTerms = p.quoteTerms,
                payments = p.payments, quoteVersions = p.quoteVersions,
                snags = p.snags, tasks = p.tasks, quoteSetup = p.quoteSetup,
                createdAt = p.createdAt, updatedAt = p.updatedAt, areas = areas,
            )
        }

        val data = BackupData(
            studioName = brand.studioName, designerName = brand.designerName, phone = brand.phone,
            email = brand.email, address = brand.address, website = brand.website,
            hasLogo = prefs.logoFile.exists(), currency = prefs.currency, rates = prefs.rates,
            unitRates = prefs.unitRates, projects = projectDtos,
        )

        ZipOutputStream(out.buffered()).use { zos ->
            zos.putNextEntry(ZipEntry("backup.json"))
            zos.write(json.encodeToString(data).toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            for ((entryName, file) in filesToPack) {
                zos.putNextEntry(ZipEntry(entryName))
                file.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
        prefs.lastBackupAt = System.currentTimeMillis()
        return projectDtos.size
    }

    /**
     * Writes a fresh backup into the folder picked for automatic backups when the last one is more than a day old,
     * keeping the newest [KEEP] automatic copies. Returns true when a backup was written.
     */
    suspend fun autoBackupIfDue(force: Boolean = false): Boolean {
        val treeRaw = prefs.autoBackupTree ?: return false
        val last = prefs.lastBackupAt ?: 0L
        if (!force && System.currentTimeMillis() - last < DAY_MS) return false
        val resolver = context.contentResolver
        val tree = Uri.parse(treeRaw)
        val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val file = DocumentsContract.createDocument(resolver, dir, "application/zip", "$AUTO_PREFIX$stamp.zip")
            ?: error("Could not create a file in the backup folder")
        resolver.openOutputStream(file)?.use { writeZip(it) } ?: error("Could not write to the backup folder")
        prefs.lastAutoBackupError = null
        runCatching { pruneAutoBackups(tree) }
        return true
    }

    private fun pruneAutoBackups(tree: Uri) {
        val resolver = context.contentResolver
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val found = mutableListOf<Pair<String, String>>()
        resolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                if (name.startsWith(AUTO_PREFIX)) found += c.getString(0) to name
            }
        }
        found.sortedByDescending { it.second }.drop(KEEP).forEach { (docId, _) ->
            DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, docId))
        }
    }

    suspend fun restoreFrom(uri: Uri): Summary {
        val photosDir = File(context.filesDir, "photos").apply { mkdirs() }
        val sigDir = File(context.filesDir, "signatures").apply { mkdirs() }
        val audioDir = File(context.filesDir, "audio").apply { mkdirs() }
        val quotesTmp = File(context.cacheDir, "restore_quotes").apply { deleteRecursively(); mkdirs() }
        var backupJson: String? = null

        val input = context.contentResolver.openInputStream(uri) ?: error("Could not open backup file")
        ZipInputStream(input.buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name
                if (!name.contains("..")) when {
                    name == "backup.json" -> backupJson = zis.readBytes().toString(Charsets.UTF_8)
                    name == "branding/logo.png" -> {
                        prefs.logoFile.parentFile?.mkdirs()
                        FileOutputStream(prefs.logoFile).use { zis.copyTo(it) }
                    }
                    name.startsWith("photos/") -> FileOutputStream(File(photosDir, File(name).name)).use { zis.copyTo(it) }
                    name.startsWith("signatures/") -> FileOutputStream(File(sigDir, File(name).name)).use { zis.copyTo(it) }
                    name.startsWith("audio/") -> FileOutputStream(File(audioDir, File(name).name)).use { zis.copyTo(it) }
                    name.startsWith("quotes/") -> FileOutputStream(File(quotesTmp, File(name).name)).use { zis.copyTo(it) }
                }
                zis.closeEntry()
            }
        }

        val raw = backupJson ?: error("Not a valid Inteqo backup")
        val data = json.decodeFromString<BackupData>(raw)

        if (data.studioName.isNotBlank() || data.designerName.isNotBlank() || data.phone.isNotBlank()) {
            prefs.branding = Branding(
                studioName = data.studioName, designerName = data.designerName, phone = data.phone,
                email = data.email, address = data.address, website = data.website,
            )
        }
        if (data.rates.isNotEmpty()) {
            prefs.rates = data.rates
            prefs.currency = data.currency
        }
        if (data.unitRates.isNotEmpty()) prefs.unitRates = data.unitRates

        val existingKeys = repo.listAllProjects().map { it.name to it.createdAt }.toSet()
        var added = 0
        var skipped = 0
        for (p in data.projects) {
            if ((p.name to p.createdAt) in existingKeys) { skipped++; continue }
            val sigPath = p.signatureFile?.let { File(sigDir, it).takeIf { f -> f.exists() }?.absolutePath }
            val base = ProjectEntity(name = p.name)
            val pid = repo.saveProject(
                base.copy(
                    clientName = p.clientName, site = p.site, phone = p.phone, email = p.email,
                    mapLat = p.mapLat, mapLng = p.mapLng, mapLink = p.mapLink, measuredBy = p.measuredBy,
                    notes = p.notes, checklist = p.checklist, checklistNotes = p.checklistNotes,
                    signedBy = p.signedBy, signedAt = p.signedAt, signaturePath = sigPath,
                    status = p.status, stage = p.stage, discountPct = p.discountPct, gstPct = p.gstPct,
                    paymentTerms = p.paymentTerms ?: base.paymentTerms, quoteTerms = p.quoteTerms ?: base.quoteTerms,
                    payments = p.payments, quoteVersions = p.quoteVersions,
                    snags = if (p.snags.isBlank()) "" else ProjectExecution.encodeSnags(
                        ProjectExecution.snags(p.snags).map { s ->
                            s.copy(photoPath = s.photoPath?.let { File(photosDir, File(it).name).takeIf { f -> f.exists() }?.absolutePath })
                        },
                    ),
                    tasks = p.tasks, quoteSetup = p.quoteSetup,
                    createdAt = p.createdAt, updatedAt = p.updatedAt,
                )
            )
            for (q in ProjectMoney.quotes(p.quoteVersions)) {
                File(quotesTmp, "${p.createdAt}_${q.fileName}").takeIf { it.exists() }
                    ?.copyTo(File(QuoteStore.dir(context, pid), q.fileName), overwrite = true)
            }
            for (a in p.areas) {
                val aid = repo.insertArea(
                    AreaEntity(
                        projectId = pid, name = a.name, notes = a.notes, tags = a.tags,
                        material = a.material, materialSpecs = a.materialSpecs, budget = a.budget, createdAt = a.createdAt, design = a.design,
                    )
                )
                for (r in a.items) {
                    val photoPath = r.photoFile?.let { File(photosDir, it).takeIf { f -> f.exists() }?.absolutePath }
                    val audioPath = r.audioFile?.let { File(audioDir, it).takeIf { f -> f.exists() }?.absolutePath }
                    repo.insertRequirement(
                        RequirementEntity(
                            areaId = aid, title = r.title, notes = r.notes, photoPath = photoPath, audioPath = audioPath,
                            drawingJson = r.drawingJson, isReference = r.isReference,
                            createdAt = r.createdAt, updatedAt = r.updatedAt,
                        )
                    )
                }
            }
            added++
        }
        quotesTmp.deleteRecursively()
        return Summary(projects = added, skipped = skipped)
    }

    companion object {
        private const val AUTO_PREFIX = "Inteqo_auto_"
        private const val KEEP = 7
        private const val DAY_MS = 24L * 60 * 60 * 1000
    }
}

/** Where each project's generated quotation PDFs are kept (app-private, included in backups). */
object QuoteStore {
    fun dir(context: Context, projectId: Long): File = File(context.filesDir, "quotes/p$projectId").apply { mkdirs() }
}
