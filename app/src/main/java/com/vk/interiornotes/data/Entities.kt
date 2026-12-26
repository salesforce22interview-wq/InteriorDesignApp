package com.vk.interiornotes.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * [clientName] is the flat owner, [site] the location name (e.g. "Sayuk, Gachibowli"). [mapLat]/[mapLng] come
 * from GPS or a Google Maps link; [mapLink] keeps the shared link when coordinates could not be read from it.
 */
@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val clientName: String = "",
    val site: String = "",
    val phone: String = "",
    val email: String = "",
    val mapLat: Double? = null,
    val mapLng: Double? = null,
    val mapLink: String = "",
    /** Team member who took the measurements on site. */
    val measuredBy: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val hasMapLocation: Boolean get() = (mapLat != null && mapLng != null) || mapLink.isNotBlank()
}

/** A room / area folder inside a project, e.g. "Master Bedroom (MBR)". */
@Entity(
    tableName = "areas",
    foreignKeys = [ForeignKey(
        entity = ProjectEntity::class,
        parentColumns = ["id"],
        childColumns = ["projectId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("projectId")],
)
data class AreaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val name: String,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

/** One captured requirement: an optional photo plus a measured sketch drawn on it (or on a blank sheet). */
@Entity(
    tableName = "requirements",
    foreignKeys = [ForeignKey(
        entity = AreaEntity::class,
        parentColumns = ["id"],
        childColumns = ["areaId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("areaId")],
)
data class RequirementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val areaId: Long,
    val title: String,
    val notes: String = "",
    val photoPath: String? = null,
    val drawingJson: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

data class ProjectWithCount(
    val id: Long,
    val name: String,
    val clientName: String,
    val site: String,
    val mapLat: Double?,
    val mapLink: String,
    val updatedAt: Long,
    val areaCount: Int,
)

data class AreaWithCount(
    val id: Long,
    val projectId: Long,
    val name: String,
    val itemCount: Int,
)
