package com.vk.interiornotes.ui.project

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.vk.interiornotes.appContainer
import com.vk.interiornotes.design.FloorPlan
import com.vk.interiornotes.design.PlanImage
import com.vk.interiornotes.design.PlanVision
import com.vk.interiornotes.sketch.LengthUnit
import com.vk.interiornotes.util.GeminiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

private class PlanRead(val path: String, val w: Int, val h: Int, val rooms: List<FloorPlan.Room>)

/**
 * Pick a floor plan image → clean it up (black bands, sideways plans) → Gemini finds the rooms → each room is read
 * again zoomed in (walls, doors, windows) and checked against the image → the user checks / fixes everything on
 * the plan → rooms are created with exact sizes for the 3D design.
 */
@Composable
fun FloorPlanImport(projectId: Long, open: Boolean, onClose: () -> Unit) {
    val container = appContainer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val unit = container.prefs.lastUnit
    val feet = unit in setOf(LengthUnit.FT, LengthUnit.FT_IN, LengthUnit.IN)
    var status by remember { mutableStateOf<String?>(null) }
    var read by remember { mutableStateOf<PlanRead?>(null) }

    fun fail(msg: String) {
        status = null
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        onClose()
    }

    suspend fun say(s: String) = withContext(Dispatchers.Main) { status = s }

    /** Gemini call that waits and retries when the free quota per minute is used up. */
    suspend fun ask(prompt: String, jpeg: ByteArray): String {
        var attempt = 0
        while (true) {
            try {
                return container.gemini.generate(prompt, image = jpeg, fast = false, timeoutMs = 120_000)
            } catch (e: GeminiClient.AiException) {
                val retry = e.message.orEmpty().let { it.contains("quota", true) || it.contains("busy", true) || it.contains("too long", true) }
                if (!retry || ++attempt > 3) throw e
                delay(8_000L * attempt)
            }
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) { onClose(); return@rememberLauncherForActivityResult }
        status = "Preparing the plan…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val imported = container.photos.import(uri, maxSide = 2400) ?: error("Could not read that image")
                    val path = imported.path
                    var (w, h) = PlanImage.trimDarkBorders(path) ?: (imported.width to imported.height)

                    say("Finding the rooms…")
                    val jpeg = GeminiClient.jpegForUpload(path, maxSide = 2000) ?: error("Could not read that image")
                    var plan = FloorPlan.parse(ask(FloorPlan.PROMPT, jpeg))
                    if (plan.rooms.isEmpty()) error("No rooms found on that image. Try a clearer floor plan.")
                    if (plan.rotation != 0) {
                        PlanImage.rotate(path, plan.rotation)?.let { (rw, rh) ->
                            w = rw; h = rh
                            plan = FloorPlan.rotate(plan, plan.rotation)
                        }
                    }
                    val mask = PlanVision.load(path)
                    plan = runCatching { FloorPlan.refine(plan, mask, w.toFloat(), h.toFloat()) }.getOrDefault(plan)

                    val boxes = plan.rooms.map { r ->
                        r.box.takeIf { it.size >= 4 }?.let { b ->
                            floatArrayOf(minOf(b[1], b[3]) / 1000f * w, minOf(b[0], b[2]) / 1000f * h, maxOf(b[1], b[3]) / 1000f * w, maxOf(b[0], b[2]) / 1000f * h)
                        }
                    }
                    val crops = PlanImage.roomCrops(path, boxes)
                    val done = AtomicInteger(0)
                    val total = plan.rooms.size
                    say("Reading each room up close… 0 of $total")
                    val gate = Semaphore(2)
                    val rooms = coroutineScope {
                        plan.rooms.mapIndexed { i, r ->
                            async {
                                val crop = crops[i]
                                val merged = if (crop == null) r else gate.withPermit {
                                    runCatching {
                                        FloorPlan.parseRoomRead(ask(FloorPlan.roomPrompt(r), crop.jpeg))
                                            ?.let { FloorPlan.mergeRoomRead(r, it, crop.rect, w.toFloat(), h.toFloat(), mask) }
                                    }.getOrNull() ?: r
                                }
                                say("Reading each room up close… ${done.incrementAndGet()} of $total")
                                merged
                            }
                        }.awaitAll()
                    }
                    PlanRead(path, w, h, rooms)
                }
            }
            result.onSuccess { status = null; read = it }
                .onFailure { fail("Floor plan: ${it.message}") }
        }
    }

    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        if (!container.gemini.enabled) {
            fail("Reading floor plans needs a free Gemini API key: My business → AI design assistant")
            return@LaunchedEffect
        }
        pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    status?.let { s ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Reading floor plan") },
            text = {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(28.dp))
                        Text(s, Modifier.padding(start = 12.dp))
                    }
                    Text(
                        "Every room is read twice (whole plan, then zoomed in) so walls, doors and windows are placed accurately. " +
                            "This can take 1–2 minutes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            },
            confirmButton = {},
        )
    }

    read?.let { r ->
        FloorPlanReview(
            imagePath = r.path, imageW = r.w, imageH = r.h, rooms = r.rooms, feet = feet,
            onCancel = { read = null; onClose() },
            onConfirm = { chosen ->
                read = null
                scope.launch {
                    val valid = chosen.filter { it.name.isNotBlank() && it.widthMm > 0f && it.depthMm > 0f }
                    val (created, updated) = FloorPlan.apply(container.repository, projectId, valid, r.path, r.w.toFloat(), r.h.toFloat(), unit)
                    Toast.makeText(
                        context,
                        "$created room(s) added, $updated updated with plan sizes, doors and windows. Each room has wall sketches linked to its 3D design.",
                        Toast.LENGTH_LONG,
                    ).show()
                    onClose()
                }
            },
        )
    }
}
