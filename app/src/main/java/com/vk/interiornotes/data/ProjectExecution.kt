package com.vk.interiornotes.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/** A handover defect / punch-list item logged on site. */
@Serializable
data class SnagItem(
    val id: String = UUID.randomUUID().toString(),
    val room: String = "General",
    val note: String,
    val photoPath: String? = null,
    val done: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val fixedAt: Long? = null,
)

/** A project milestone / follow-up task with an optional due date reminder. */
@Serializable
data class ProjectTask(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    /** Epoch ms (9:00 AM on the due date), or null if no deadline is set. */
    val dueAt: Long? = null,
    val done: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Detailed material & laminate codes for a room before factory production. */
@Serializable
data class MaterialSpec(
    val plyBrand: String = "",
    val laminateCode: String = "",
    val innerLaminate: String = "",
    val edgeBand: String = "",
    val hardwareBrand: String = "",
) {
    val isEmpty: Boolean
        get() = plyBrand.isBlank() && laminateCode.isBlank() && innerLaminate.isBlank() &&
            edgeBand.isBlank() && hardwareBrand.isBlank()

    fun summary(): String = listOfNotNull(
        plyBrand.takeIf { it.isNotBlank() }?.let { "Ply: $it" },
        laminateCode.takeIf { it.isNotBlank() }?.let { "Laminate: $it" },
        innerLaminate.takeIf { it.isNotBlank() }?.let { "Inner: $it" },
        edgeBand.takeIf { it.isNotBlank() }?.let { "Edge: $it" },
        hardwareBrand.takeIf { it.isNotBlank() }?.let { "Hardware: $it" },
    ).joinToString(" • ")
}

val TASK_PRESETS = listOf(
    "Site visit",
    "3D presentation",
    "Material selection",
    "Factory dispatch",
    "Installation start",
    "Snag check",
    "Handover",
)

object ProjectExecution {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun snags(raw: String): List<SnagItem> =
        if (raw.isBlank()) emptyList()
        else runCatching { json.decodeFromString(ListSerializer(SnagItem.serializer()), raw) }.getOrDefault(emptyList())

    fun encodeSnags(list: List<SnagItem>): String =
        json.encodeToString(ListSerializer(SnagItem.serializer()), list)

    fun tasks(raw: String): List<ProjectTask> =
        if (raw.isBlank()) emptyList()
        else runCatching { json.decodeFromString(ListSerializer(ProjectTask.serializer()), raw) }.getOrDefault(emptyList())

    fun encodeTasks(list: List<ProjectTask>): String =
        json.encodeToString(ListSerializer(ProjectTask.serializer()), list)

    fun materialSpec(raw: String): MaterialSpec =
        if (raw.isBlank()) MaterialSpec()
        else runCatching { json.decodeFromString(MaterialSpec.serializer(), raw) }.getOrDefault(MaterialSpec())

    fun encodeMaterialSpec(spec: MaterialSpec): String =
        if (spec.isEmpty) "" else json.encodeToString(MaterialSpec.serializer(), spec)

    fun snagSummaryText(projectName: String, snags: List<SnagItem>): String = buildString {
        append("*Snag / Punch List – ").append(projectName).append("*\n")
        val open = snags.filterNot { it.done }
        val fixed = snags.filter { it.done }
        append("Open: ").append(open.size).append("  •  Fixed: ").append(fixed.size).append('\n')
        if (open.isNotEmpty()) {
            append("\n*Open items*\n")
            open.groupBy { it.room }.forEach { (room, items) ->
                append("• *").append(room).append("*\n")
                items.forEach { append("   ☐ ").append(it.note).append('\n') }
            }
        }
        if (fixed.isNotEmpty()) {
            append("\n*Fixed*\n")
            fixed.forEach { append("   ☑ [").append(it.room).append("] ").append(it.note).append('\n') }
        }
    }
}
