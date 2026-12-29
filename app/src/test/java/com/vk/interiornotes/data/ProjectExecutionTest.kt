package com.vk.interiornotes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectExecutionTest {

    @Test
    fun snagsAndTasksRoundTrip() {
        val snags = listOf(SnagItem(room = "MBR", note = "Wardrobe hinge loose"))
        assertEquals(snags, ProjectExecution.snags(ProjectExecution.encodeSnags(snags)))
        assertTrue(ProjectExecution.snags("bad json").isEmpty())

        val tasks = listOf(ProjectTask(title = "Factory dispatch", dueAt = 1_800_000_000_000L))
        assertEquals(tasks, ProjectExecution.tasks(ProjectExecution.encodeTasks(tasks)))
        assertTrue(ProjectExecution.tasks("bad json").isEmpty())
    }

    @Test
    fun materialSpecFormatsCleanSummary() {
        val spec = MaterialSpec(
            plyBrand = "Century BWP 18mm",
            laminateCode = "Merino 10123 SF",
            hardwareBrand = "Hettich",
        )
        val encoded = ProjectExecution.encodeMaterialSpec(spec)
        assertEquals(spec, ProjectExecution.materialSpec(encoded))
        assertEquals("Ply: Century BWP 18mm • Laminate: Merino 10123 SF • Hardware: Hettich", spec.summary())
        assertEquals("", ProjectExecution.encodeMaterialSpec(MaterialSpec()))
    }

    @Test
    fun snagSummaryGroupsOpenAndFixed() {
        val text = ProjectExecution.snagSummaryText(
            "Sayuk Flat",
            listOf(
                SnagItem(room = "MBR", note = "Loose hinge", done = false),
                SnagItem(room = "Kitchen", note = "Handle aligned", done = true),
            ),
        )
        assertTrue(text.contains("Open: 1"))
        assertTrue(text.contains("Fixed: 1"))
        assertTrue(text.contains("Loose hinge"))
        assertTrue(text.contains("Handle aligned"))
    }
}
