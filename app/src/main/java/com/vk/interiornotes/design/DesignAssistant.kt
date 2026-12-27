package com.vk.interiornotes.design

import com.vk.interiornotes.util.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt

/** Hybrid: Gemini understands free-form requests when online; the offline phrase parser is the fallback. */
class DesignAssistant(private val prefs: Prefs) {

    data class Reply(val design: RoomDesign, val messages: List<String>, val usedAi: Boolean, val note: String?)

    @Serializable
    private data class AiResponse(val commands: List<DesignCommand> = emptyList(), val reply: String = "")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true; explicitNulls = false }

    suspend fun interpret(text: String, design: RoomDesign, feet: Boolean, selectedId: String?): Reply {
        val key = prefs.aiKey.trim()
        var note: String? = null
        if (key.isNotEmpty()) {
            val ai = runCatching { withContext(Dispatchers.IO) { askGemini(key, prefs.aiModel, text, design, selectedId) } }
            val res = ai.getOrNull()
            if (res != null && res.commands.isNotEmpty()) {
                val result = DesignPlanner.apply(design, res.commands, feet, selectedId)
                return Reply(result.design, result.messages, usedAi = true, note = res.reply.takeIf { it.isNotBlank() })
            }
            note = if (res != null) res.reply.ifBlank { null } else "AI unavailable (${ai.exceptionOrNull()?.message?.take(80)}), used offline mode"
        }
        val commands = DesignPhraseParser.parse(text, design)
        if (commands.isEmpty()) {
            return Reply(design, emptyList(), usedAi = false, note = note ?: "Didn't catch that. Try \"wardrobe on left wall with full wall loft and center bed\".")
        }
        val result = DesignPlanner.apply(design, commands, feet, selectedId)
        return Reply(result.design, result.messages, usedAi = false, note = note)
    }

    private fun askGemini(key: String, model: String, request: String, design: RoomDesign, selectedId: String?): AiResponse {
        val items = buildJsonArray {
            for (i in design.items) add(buildJsonObject {
                put("id", i.id); put("item", i.kind.name.lowercase()); put("wall", i.wall.name.lowercase())
                put("offsetMm", i.offset.roundToInt()); put("lengthMm", i.length.roundToInt()); put("depthMm", i.depth.roundToInt())
                put("heightMm", i.height.roundToInt()); put("elevationMm", i.elevation.roundToInt()); put("finish", i.finish.name.lowercase())
            })
        }
        val prompt = """
You are the layout assistant inside an interior design app used by Indian interior designers.
Convert the designer's request into JSON commands that edit a bedroom design.

Room in mm: width ${design.width.roundToInt()} (back and front walls), depth ${design.depth.roundToInt()} (left and right walls), height ${design.height.roundToInt()}.
Current items: $items
Selected item id: ${selectedId ?: "none"}

Items: wardrobe, loft, bed, side_table, dresser. Walls: back, front, left, right.
position: center, left, right (as seen standing in the room facing that wall), or both (side tables).
Actions: add, update (resize, recolour or move an existing item), remove, clear (all furniture), room (set room size).
Use update, not add, when that item already exists unless the designer clearly wants another one.
Sizes are millimetres (1 ft = 304.8 mm, 1 in = 25.4 mm). lengthMm runs along the wall, depthMm into the room.
fullWall true for full wall / wall to wall. toCeiling true for floor to ceiling. bedSize: single, double, queen or king.
finish: oak, walnut, teak, white, grey, beige, black, blue, green or pink.
Leave out any size the designer did not say; the app applies standard sizes and keeps a loft on top of its wardrobe.
The request may be English, Hindi, Telugu or mixed.

Command fields: action, item, wall, position, fullWall, toCeiling, lengthMm, heightMm, depthMm, bedSize, finish, roomWidthMm, roomDepthMm, roomHeightMm.
Reply only with JSON: {"commands":[...],"reply":"one short sentence for the designer"}

Request: "$request"
""".trimIndent()

        val body = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray { add(buildJsonObject { put("text", prompt) }) })
                })
            })
            put("generationConfig", buildJsonObject {
                put("responseMimeType", "application/json")
                put("temperature", 0.2)
            })
        }
        val m = URLEncoder.encode(model.ifBlank { DEFAULT_AI_MODEL }, "UTF-8")
        val conn = URL("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("x-goog-api-key", key)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val msg = runCatching {
                    json.parseToJsonElement(text).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                }.getOrNull()
                error(msg ?: "HTTP $code")
            }
            val root = json.parseToJsonElement(text).jsonObject
            val answer = (root["candidates"] as? JsonArray)?.firstOrNull()?.jsonObject
                ?.get("content")?.jsonObject?.get("parts")?.jsonArray
                ?.joinToString("") { (it as? JsonObject)?.get("text")?.let { t -> (t as? JsonPrimitive)?.content }.orEmpty() }
                ?: error("Empty AI answer")
            val cleaned = answer.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            return json.decodeFromString(AiResponse.serializer(), cleaned)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val DEFAULT_AI_MODEL = "gemini-2.5-flash"
    }
}
