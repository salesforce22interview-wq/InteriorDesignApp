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
    /** Ticked site-readiness items, one per line (see SITE_CHECKLIST). */
    val checklist: String = "",
    val checklistNotes: String = "",
    /** Client sign-off: who signed, when, and the stored signature PNG. */
    val signedBy: String = "",
    val signedAt: Long? = null,
    val signaturePath: String? = null,
    /** Project progress: DRAFT, IN_PROGRESS, or COMPLETED. */
    val status: String = ProjectStatus.DRAFT.name,
    /** Execution stage: SITE_VISIT -> DESIGN -> APPROVAL -> PRODUCTION -> INSTALLATION -> HANDOVER. */
    val stage: String = ExecutionStage.SITE_VISIT.name,
    /** Formal quotation settings: discount %, GST %, payment milestones, and terms. */
    val discountPct: Double = 0.0,
    val gstPct: Double = 18.0,
    val paymentTerms: String = DEFAULT_PAYMENT_TERMS,
    val quoteTerms: String = DEFAULT_QUOTE_TERMS,
    /** Payments received, as JSON (see [ProjectMoney.payments]). */
    val payments: String = "",
    /** Every quotation generated, as JSON (see [ProjectMoney.quotes]). */
    val quoteVersions: String = "",
    /** Handover snag / punch list, as JSON (see [ProjectExecution.snags]). */
    val snags: String = "",
    /** Project tasks & deadline reminders, as JSON (see [ProjectExecution.tasks]). */
    val tasks: String = "",
    /** Manual hardware / other quotation items and project-specific rates, as JSON (see [QuoteSetup]). */
    val quoteSetup: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Non-null while the project is in the 30-day Recycle Bin. */
    val deletedAt: Long? = null,
) {
    val hasMapLocation: Boolean get() = (mapLat != null && mapLng != null) || mapLink.isNotBlank()
    val checkedItems: Set<String> get() = checklist.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    val isSigned: Boolean get() = signedAt != null
    val projectStatus: ProjectStatus get() = ProjectStatus.from(status)
    val executionStage: ExecutionStage get() = ExecutionStage.from(stage)
}

enum class ExecutionStage(val label: String) {
    SITE_VISIT("Site Visit"),
    DESIGN("3D Design"),
    APPROVAL("Client Approval"),
    PRODUCTION("Production"),
    INSTALLATION("Installation"),
    HANDOVER("Handover");

    companion object {
        fun from(raw: String?): ExecutionStage =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SITE_VISIT
    }
}

const val DEFAULT_PAYMENT_TERMS = "10% Booking • 40% Production • 40% Delivery • 10% Handover"
const val DEFAULT_QUOTE_TERMS = "Valid for 15 days. Prices are based on site measurements; final billing as per actuals."

enum class ProjectStatus(val label: String, val bgColor: Long, val textColor: Long) {
    DRAFT("Draft", 0xFFE9ECEF, 0xFF495057),
    IN_PROGRESS("In progress", 0xFFFFF3BF, 0xFFD9480F),
    COMPLETED("Completed", 0xFFD3F9D8, 0xFF2B8A3E);

    companion object {
        fun from(raw: String?): ProjectStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DRAFT
    }
}

val SITE_CHECKLIST = listOf(
    "Seepage / dampness checked",
    "Wall cracks noted",
    "Floor level / tiles checked",
    "Ceiling height noted",
    "Electrical points & DB checked",
    "Plumbing points checked",
    "Windows / doors condition checked",
    "Lift size noted (plywood / slabs entry)",
    "Power & water available",
    "Society working hours noted",
)

val ROOM_TAG_PRESETS = listOf(
    "King bed", "Queen bed", "Sliding wardrobe", "Hinged wardrobe", "Loft", "Study table", "TV unit",
    "Dressing unit", "False ceiling", "Curtains", "Wallpaper", "Crockery unit", "Shoe rack", "Pooja unit",
    "Modular kitchen", "Tall unit", "Breakfast counter", "Bar unit", "Kids storage", "Mirror",
)

val MATERIAL_PRESETS = listOf("Laminate", "Acrylic", "Veneer", "PU / Lacquer", "Membrane", "Glass", "Fluted")

val BUDGET_PRESETS = listOf("Economy", "Standard", "Premium", "Luxury")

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
    /** Client requirements for the room: comma-separated tags, material and budget tier. */
    val tags: String = "",
    val material: String = "",
    /** Detailed ply, laminate shade code, edge band & hardware specs as JSON. */
    val materialSpecs: String = "",
    val budget: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    /** Voice / AI room design (furniture layout) as JSON; null until the designer opens 3D design. */
    val design: String? = null,
) {
    val tagList: List<String> get() = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    val hasRequirements: Boolean get() = tags.isNotBlank() || material.isNotBlank() || materialSpecs.isNotBlank() || budget.isNotBlank() || notes.isNotBlank()
    fun requirementSummary(): String = listOfNotNull(
        tagList.takeIf { it.isNotEmpty() }?.joinToString(", "),
        material.takeIf { it.isNotBlank() }?.let { "Material: $it" },
        ProjectExecution.materialSpec(materialSpecs).summary().takeIf { it.isNotBlank() },
        budget.takeIf { it.isNotBlank() }?.let { "Budget: $it" },
        notes.takeIf { it.isNotBlank() },
    ).joinToString(" • ")
}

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
    /** Client's inspiration / reference photo rather than a measured wall. */
    val isReference: Boolean = false,
    /** Offline voice memo (.m4a) recorded on site for this wall/item. */
    val audioPath: String? = null,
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
    val status: String,
    val updatedAt: Long,
    val areaCount: Int,
) {
    val projectStatus: ProjectStatus get() = ProjectStatus.from(status)
}

data class AreaWithCount(
    val id: Long,
    val projectId: Long,
    val name: String,
    val itemCount: Int,
)
