package com.vk.interiornotes.data

import com.vk.interiornotes.sketch.Drawing
import java.io.File

class Repository(private val db: AppDatabase) {

    fun observeProjects() = db.projects().observeAll()
    fun observeDeletedProjects() = db.projects().observeDeleted()
    suspend fun listAllProjects() = db.projects().listAll()
    fun observeProject(id: Long) = db.projects().observe(id)
    suspend fun getProject(id: Long) = db.projects().get(id)

    suspend fun saveProject(p: ProjectEntity): Long =
        if (p.id == 0L) db.projects().insert(p)
        else { db.projects().update(p.copy(updatedAt = System.currentTimeMillis())); p.id }

    suspend fun moveProjectToBin(id: Long) {
        db.projects().setDeletedAt(id, System.currentTimeMillis())
    }

    suspend fun restoreProject(id: Long) {
        db.projects().setDeletedAt(id, null)
    }

    suspend fun purgeExpiredProjects(days: Int = 30) {
        val cutoff = System.currentTimeMillis() - days * 86_400_000L
        db.projects().listExpiredIds(cutoff).forEach { deleteProject(it) }
    }

    suspend fun deleteProject(id: Long) {
        val photos = db.requirements().photoPathsForProject(id)
        val signature = db.projects().get(id)?.signaturePath
        db.projects().delete(id)
        photos.forEach { File(it).delete() }
        signature?.let { File(it).delete() }
    }

    fun observeAreas(projectId: Long) = db.areas().observeForProject(projectId)
    fun observeArea(id: Long) = db.areas().observe(id)
    suspend fun getArea(id: Long) = db.areas().get(id)
    suspend fun listAreas(projectId: Long) = db.areas().listForProject(projectId)

    suspend fun addArea(projectId: Long, name: String): Long {
        val id = db.areas().insert(AreaEntity(projectId = projectId, name = name))
        db.projects().touch(projectId)
        return id
    }

    suspend fun insertArea(area: AreaEntity): Long = db.areas().insert(area)
    suspend fun insertRequirement(req: RequirementEntity): Long = db.requirements().insert(req)

    suspend fun renameArea(area: AreaEntity, name: String) = db.areas().update(area.copy(name = name))

    suspend fun updateArea(area: AreaEntity) {
        db.areas().update(area)
        db.projects().touch(area.projectId)
    }

    suspend fun deleteArea(id: Long) {
        val photos = db.requirements().photoPathsForArea(id)
        db.areas().delete(id)
        photos.forEach { File(it).delete() }
    }

    fun observeRequirements(areaId: Long) = db.requirements().observeForArea(areaId)
    suspend fun listRequirements(areaId: Long) = db.requirements().listForArea(areaId)
    suspend fun getRequirement(id: Long) = db.requirements().get(id)

    /** Creates an item titled "Wall A", "Wall B"... so captures follow the usual wall-by-wall routine. */
    suspend fun createRequirement(areaId: Long, photoPath: String?, drawing: Drawing, isReference: Boolean = false): Long {
        val existing = db.requirements().listForArea(areaId)
        val title = if (isReference) "Reference ${existing.count { it.isReference } + 1}"
        else "Wall " + wallLetter(existing.count { !it.isReference })
        val id = db.requirements().insert(
            RequirementEntity(
                areaId = areaId, title = title, photoPath = photoPath, drawingJson = drawing.toJson(),
                isReference = isReference,
            )
        )
        db.areas().get(areaId)?.let { db.projects().touch(it.projectId) }
        return id
    }

    suspend fun updateRequirement(r: RequirementEntity) {
        db.requirements().update(r.copy(updatedAt = System.currentTimeMillis()))
        db.areas().get(r.areaId)?.let { db.projects().touch(it.projectId) }
    }

    suspend fun deleteRequirement(r: RequirementEntity) {
        db.requirements().delete(r.id)
        r.photoPath?.let { File(it).delete() }
        r.audioPath?.let { File(it).delete() }
    }

    private fun wallLetter(index: Int): String {
        var n = index
        val sb = StringBuilder()
        do {
            sb.insert(0, ('A' + n % 26))
            n = n / 26 - 1
        } while (n >= 0)
        return sb.toString()
    }
}
