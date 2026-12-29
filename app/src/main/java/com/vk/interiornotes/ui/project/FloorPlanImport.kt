package com.vk.interiornotes.ui.project

import android.graphics.BitmapFactory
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
import androidx.compose.material3.TextButton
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
import com.vk.interiornotes.design.PlanOcr
import com.vk.interiornotes.design.PlanVision
import com.vk.interiornotes.sketch.LengthUnit
import com.vk.interiornotes.util.GeminiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Vision model for floor plans: reads drawings far better than the light default model (free tier: 20 requests a day). */
private const val PLAN_MODEL = "gemini-3.8-flash"

private class PlanRead(
    val path: String, val w: Int, val h: Int, val rooms: List<FloorPlan.Room>,
    val mask: PlanVision.Mask?, val texts: List<PlanOcr.TextBox>,
)

/**
 * Pick a floor plan image (or reuse the one saved in the project) → with a Gemini or Grok key, AI reads every room at
 * once and the user just reviews them; without a key (or when AI fails) the user drags a box around each room
 * (snapped to the walls; doors, windows, name and size found inside) → rooms are created with exact sizes for 3D.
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

    /**
     * Gemini call for the plan: the stronger vision model first, then the user's own model when that one is busy,
     * missing or out of free requests for today. Short waits and retries cover the per-minute limit.
     */
    suspend fun ask(prompt: String, images: List<ByteArray>): String {
        var last: Exception? = null
        if (container.ai.geminiEnabled) {
            for (model in listOf(PLAN_MODEL, container.prefs.aiModel).distinct()) {
                var attempt = 0
                while (true) {
                    try {
                        return container.gemini.generate(prompt, images = images, fast = false, timeoutMs = 150_000, model = model)
                    } catch (e: GeminiClient.AiException) {
                        last = e
                        val nextModel = e.daily || e.code == 404 || e.code == 400 || e.code == 403
                        if (nextModel || ++attempt > 2) break
                        say("Gemini is busy, trying again…")
                        delay(if (e.code == 429) 15_000L else 4_000L)
                    }
                }
            }
        }
        if (container.ai.grokEnabled) {
            if (last != null) say("Gemini unavailable, asking Grok…")
            try {
                return container.ai.grok(prompt, images, timeoutMs = 150_000)
            } catch (e: GeminiClient.AiException) {
                throw if (last != null) GeminiClient.AiException("${last.message}. Grok backup: ${e.message}", e.code) else e
            }
        }
        throw last ?: IllegalStateException("AI did not answer")
    }

    /** Reads every room at once with AI; when that fails and [offline] is given, opens the manual review on it instead. */
    fun runAiRead(path: String, initialW: Int, initialH: Int, offline: PlanRead? = null) {
        if (!container.ai.enabled) {
            Toast.makeText(context, "Add a Gemini or Grok API key in My business → AI design assistant to use AI reading.", Toast.LENGTH_LONG).show()
            offline?.let { read = it }
            return
        }
        status = "Reading with AI…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    var w = initialW; var h = initialH
                    say("Finding the rooms with AI…")
                    val jpeg = GeminiClient.jpegForUpload(path, maxSide = 2000) ?: error("Could not read that image")
                    var plan = FloorPlan.parse(ask(FloorPlan.PROMPT, listOf(jpeg)))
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
                    val crops = PlanImage.roomCrops(path, boxes, side = 768)
                    say("Reading the rooms up close…")
                    val rooms = plan.rooms.toMutableList()
                    val batches = rooms.indices.filter { crops[it] != null }.chunked(8)
                    for ((n, batch) in batches.withIndex()) {
                        if (batches.size > 1) say("Reading the rooms up close… part ${n + 1} of ${batches.size}")
                        val reads = runCatching {
                            FloorPlan.parseRoomReads(ask(FloorPlan.roomsPrompt(batch.map { rooms[it] }), batch.map { crops[it]!!.jpeg }), batch.size)
                        }.getOrElse { List(batch.size) { null } }
                        batch.forEachIndexed { k, i ->
                            val rr = reads[k] ?: return@forEachIndexed
                            rooms[i] = runCatching { FloorPlan.mergeRoomRead(rooms[i], rr, crops[i]!!.rect, w.toFloat(), h.toFloat(), mask) }.getOrDefault(rooms[i])
                        }
                    }
                    val texts = runCatching { PlanOcr.read(path) }.getOrDefault(emptyList())
                    PlanRead(path, w, h, runCatching { FloorPlan.shareDoors(rooms, w.toFloat(), h.toFloat()) }.getOrDefault(rooms), mask, texts)
                }
            }
            result.onSuccess { status = null; read = it }
                .onFailure {
                    status = null
                    if (offline != null) {
                        read = offline
                        Toast.makeText(context, "AI read failed (${it.message}). Drag a box around each room instead.", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(context, "AI read failed: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                }
        }
    }

    /** Loads the plan for the offline review, then reads all rooms with AI when a key is set. */
    fun loadPlan(source: suspend () -> Triple<String, Int, Int>) {
        status = "Preparing the plan…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val (path, w, h) = source()
                    val mask = PlanVision.load(path)
                    val texts = runCatching { PlanOcr.read(path) }.getOrDefault(emptyList())
                    PlanRead(path, w, h, emptyList(), mask, texts)
                }
            }
            result.onSuccess { base ->
                status = null
                if (container.ai.enabled) runAiRead(base.path, base.w, base.h, offline = base) else read = base
            }.onFailure { fail("Floor plan: ${it.message}") }
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) { onClose(); return@rememberLauncherForActivityResult }
        loadPlan {
            val imported = container.photos.import(uri, maxSide = 2400) ?: error("Could not read that image")
            val (w, h) = PlanImage.trimDarkBorders(imported.path) ?: (imported.width to imported.height)
            Triple(imported.path, w, h)
        }
    }

    var savedPlan by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        val saved = withContext(Dispatchers.IO) { FloorPlan.savedPlanPhoto(container.repository, projectId) }
        if (saved != null) savedPlan = saved
        else pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    savedPlan?.let { saved ->
        AlertDialog(
            onDismissRequest = { savedPlan = null; onClose() },
            title = { Text("Floor plan") },
            text = { Text("Use the floor plan already saved in this project, or upload a different one?") },
            confirmButton = {
                TextButton(onClick = {
                    savedPlan = null
                    loadPlan {
                        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(saved, o)
                        if (o.outWidth <= 0) error("The saved plan image is missing")
                        Triple(saved, o.outWidth, o.outHeight)
                    }
                }) { Text("Use saved plan") }
            },
            dismissButton = {
                TextButton(onClick = {
                    savedPlan = null
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) { Text("Upload new") }
            },
        )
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
                        if (container.ai.enabled) "AI reads every room at once (Gemini, Grok as backup). If it can't, you can drag a box around each room."
                        else "Runs on your device with no internet or API key. Next, drag a box around each room on the plan.",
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
            imagePath = r.path, imageW = r.w, imageH = r.h, rooms = r.rooms, feet = feet, mask = r.mask, texts = r.texts,
            onCancel = { read = null; onClose() },
            onRetryWithAi = { runAiRead(r.path, r.w, r.h) },
            onRotate = { current ->
                status = "Rotating plan…"
                scope.launch {
                    val rotated = withContext(Dispatchers.IO) {
                        runCatching {
                            val (rw, rh) = PlanImage.rotate(r.path, 90) ?: (r.w to r.h)
                            val mask = PlanVision.load(r.path)
                            val texts = runCatching { PlanOcr.read(r.path) }.getOrDefault(emptyList())
                            val rooms = FloorPlan.rotate(FloorPlan.Result(current), 90).rooms
                            PlanRead(r.path, rw, rh, rooms, mask, texts)
                        }
                    }
                    status = null
                    rotated.onSuccess { read = it }
                        .onFailure { Toast.makeText(context, "Rotate failed: ${it.message}", Toast.LENGTH_SHORT).show() }
                }
            },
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
