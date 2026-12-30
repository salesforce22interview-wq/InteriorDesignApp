package com.vk.interiornotes.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query(
        """SELECT p.id, p.name, p.clientName, p.site, p.mapLat, p.mapLink, p.status, p.updatedAt,
           (SELECT COUNT(*) FROM areas a WHERE a.projectId = p.id AND LOWER(TRIM(a.name)) != 'floor plan') AS areaCount
           FROM projects p WHERE p.deletedAt IS NULL ORDER BY p.updatedAt DESC"""
    )
    fun observeAll(): Flow<List<ProjectWithCount>>

    @Query("SELECT * FROM projects WHERE deletedAt IS NULL ORDER BY updatedAt DESC")
    suspend fun listAll(): List<ProjectEntity>

    @Query("SELECT * FROM projects WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeDeleted(): Flow<List<ProjectEntity>>

    @Query("SELECT id FROM projects WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun listExpiredIds(cutoff: Long): List<Long>

    @Query("UPDATE projects SET deletedAt = :time WHERE id = :id")
    suspend fun setDeletedAt(id: Long, time: Long?)

    @Query("SELECT * FROM projects WHERE id = :id")
    fun observe(id: Long): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun get(id: Long): ProjectEntity?

    @Insert
    suspend fun insert(p: ProjectEntity): Long

    @Update
    suspend fun update(p: ProjectEntity)

    @Query("UPDATE projects SET updatedAt = :time WHERE id = :id")
    suspend fun touch(id: Long, time: Long = System.currentTimeMillis())

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface AreaDao {
    @Query(
        """SELECT a.id, a.projectId, a.name,
           (SELECT COUNT(*) FROM requirements r WHERE r.areaId = a.id) AS itemCount
           FROM areas a WHERE a.projectId = :projectId ORDER BY a.createdAt"""
    )
    fun observeForProject(projectId: Long): Flow<List<AreaWithCount>>

    @Query("SELECT * FROM areas WHERE projectId = :projectId ORDER BY createdAt")
    suspend fun listForProject(projectId: Long): List<AreaEntity>

    @Query("SELECT * FROM areas WHERE id = :id")
    fun observe(id: Long): Flow<AreaEntity?>

    @Query("SELECT * FROM areas WHERE id = :id")
    suspend fun get(id: Long): AreaEntity?

    @Insert
    suspend fun insert(a: AreaEntity): Long

    @Update
    suspend fun update(a: AreaEntity)

    @Query("DELETE FROM areas WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface RequirementDao {
    @Query("SELECT * FROM requirements WHERE areaId = :areaId ORDER BY createdAt")
    fun observeForArea(areaId: Long): Flow<List<RequirementEntity>>

    @Query("SELECT * FROM requirements WHERE areaId = :areaId ORDER BY createdAt")
    suspend fun listForArea(areaId: Long): List<RequirementEntity>

    @Query("SELECT COUNT(*) FROM requirements WHERE areaId = :areaId")
    suspend fun countForArea(areaId: Long): Int

    @Query("SELECT * FROM requirements WHERE id = :id")
    suspend fun get(id: Long): RequirementEntity?

    @Query(
        """SELECT r.photoPath FROM requirements r JOIN areas a ON r.areaId = a.id
           WHERE a.projectId = :projectId AND r.photoPath IS NOT NULL"""
    )
    suspend fun photoPathsForProject(projectId: Long): List<String>

    @Query("SELECT photoPath FROM requirements WHERE areaId = :areaId AND photoPath IS NOT NULL")
    suspend fun photoPathsForArea(areaId: Long): List<String>

    @Insert
    suspend fun insert(r: RequirementEntity): Long

    @Update
    suspend fun update(r: RequirementEntity)

    @Query("DELETE FROM requirements WHERE id = :id")
    suspend fun delete(id: Long)
}
