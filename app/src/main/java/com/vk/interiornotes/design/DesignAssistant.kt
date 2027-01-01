package com.vk.interiornotes.design

import com.vk.interiornotes.util.GeminiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/** Hybrid: Gemini understands free-form requests when online; the offline phrase parser is the fallback. */
class DesignAssistant(private val gemini: GeminiClient) {

    data class Reply(val design: RoomDesign, val messages: List<String>, val usedAi: Boolean, val note: String?)

    @Serializable
    private data class AiResponse(val commands: List<DesignCommand> = emptyList(), val reply: String = "")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true; explicitNulls = false }

    suspend fun interpret(
        text: String,
        design: RoomDesign,
        feet: Boolean,
        selectedId: String?,
        imageBytes: ByteArray? = null,
    ): Reply {
        var note: String? = null
        if (gemini.enabled) {
            val ai = runCatching { withContext(Dispatchers.IO) { ask(text, design, selectedId, imageBytes) } }
            val res = ai.getOrNull()
            if (res != null && res.commands.isNotEmpty()) {
                val result = DesignPlanner.apply(design, res.commands, feet, selectedId)
                val replyNote = if (result.design != design) res.reply.takeIf { it.isNotBlank() } else null
                return Reply(result.design, result.messages, usedAi = true, note = replyNote)
            }
            note = if (res != null) res.reply.ifBlank { null }
            else "AI: ${ai.exceptionOrNull()?.message ?: "failed"}. Used offline mode."
        } else if (imageBytes != null) {
            return Reply(design, emptyList(), usedAi = false, note = "Reference photos need a Gemini API key: tap the Inteqo logo (top-left) → AI design assistant.")
        }
        val commands = DesignPhraseParser.parse(text, design)
        if (commands.isEmpty()) {
            val hint = if (gemini.enabled) "" else
                " Offline mode only knows furniture words (wardrobe, bed, loft, side table, dresser). Add a Gemini key (Inteqo logo → AI design assistant) for free-form requests."
            return Reply(design, emptyList(), usedAi = false,
                note = (note?.let { "$it " } ?: "") + "Didn't understand \"$text\"." + hint)
        }
        val result = DesignPlanner.apply(design, commands, feet, selectedId)
        return Reply(result.design, result.messages, usedAi = false, note = note)
    }

    private fun ask(request: String, design: RoomDesign, selectedId: String?, imageBytes: ByteArray?): AiResponse {
        val items = buildJsonArray {
            for (i in design.items) add(buildJsonObject {
                put("id", i.id); put("item", i.kind.name.lowercase()); put("wall", i.wall.name.lowercase())
                put("offsetMm", i.offset.roundToInt()); put("lengthMm", i.length.roundToInt()); put("depthMm", i.depth.roundToInt())
                put("heightMm", i.height.roundToInt()); put("elevationMm", i.elevation.roundToInt()); put("finish", i.finish.name.lowercase())
                i.style?.let { put("style", it) }
            })
        }
        val refNote = if (imageBytes != null) {
            "\nA reference photo is attached. Inspect the photo carefully: identify the furniture/architectural item(s) shown " +
                "(e.g. arch/round mirror, fluted wall panel, window seating, wardrobe + loft, TV unit, crockery unit, dresser, study table), " +
                "their closest finish colour, shape/style, and proportions, and emit commands to place them into this room as requested."
        } else ""
        val prompt = """
You are the layout assistant inside an interior design app used by Indian interior designers.
Convert the designer's request into JSON commands that edit a room design.

Room in mm: width ${design.width.roundToInt()} (back and front walls), depth ${design.depth.roundToInt()} (left and right walls), height ${design.height.roundToInt()}.
Current items: $items
Selected item id: ${selectedId ?: "none"}

Items: wardrobe, loft, bed, side_table, dresser, study_table, tv_unit, mirror, window_seating, crockery, sofa, shoe_rack, pooja_unit, bookshelf, kitchen_counter, kitchen_tall_unit, roller_shutter, profile_glass_storage, wall_panel, wallpaper.
Walls: back, front, left, right.
position: center, left, right (as seen standing in the room facing that wall), or both (side tables).
Actions: add, update (resize, recolour or move an existing item), remove, clear (all furniture), room (set room size).
Use update, not add, when that item already exists unless the designer clearly wants another one.
Sizes are millimetres (1 ft = 304.8 mm, 1 in = 25.4 mm). lengthMm runs along the wall, depthMm into the room, elevationMm is height off the floor, offsetMm is distance from the wall's 0 end.
fullWall true for full wall / wall to wall. toCeiling true for floor to ceiling. bedSize: single, double, queen or king.
finish: oak, walnut, teak, white, grey, beige, black, blue, green or pink.
style: for mirror use "rect", "round", "arch", or "oval".
For wallpaper, murals, mirrors or panels placed in a specific gap (e.g. behind a bed, above a bed headboard ~1050 mm up to under a loft's elevationMm), calculate exact wall, offsetMm, lengthMm, elevationMm, and heightMm from Current items, and set name (e.g. "Lord Krishna Wallpaper").
Leave out any size the designer did not say; the app applies standard sizes and keeps a loft on top of its wardrobe.
If the request is a question or a suggestion request, still propose a sensible layout as commands and explain it in reply.
The request may be English, Hindi, Telugu or mixed.$refNote

Command fields: action, item, wall, position, fullWall, toCeiling, offsetMm, elevationMm, lengthMm, heightMm, depthMm, bedSize, finish, style, name, roomWidthMm, roomDepthMm, roomHeightMm.
Reply only with JSON: {"commands":[...],"reply":"one short sentence for the designer"}

Request: "${request.ifBlank { "Add the furniture shown in the attached reference photo to this room" }}"
""".trimIndent()
        val raw = gemini.generate(prompt, image = imageBytes, fast = imageBytes == null, timeoutMs = if (imageBytes != null) 60_000 else 30_000)
        return json.decodeFromString(AiResponse.serializer(), raw)
    }
}
