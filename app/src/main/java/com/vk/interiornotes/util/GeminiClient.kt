package com.vk.interiornotes.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Base64

/** Thin REST client for Google Gemini (text and image prompts, JSON answers). Call from a background thread. */
class GeminiClient(private val prefs: Prefs) {

    /** [code]: HTTP status (0 = network / answer problem); [daily]: the free requests-per-day limit is used up. */
    class AiException(message: String, val code: Int = 0, val daily: Boolean = false) : Exception(message)

    val enabled: Boolean get() = prefs.aiKey.isNotBlank()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * @param fast skips Gemini 2.5 "thinking" (much quicker for short commands); image analysis leaves it on.
     * @return the model's text answer (JSON when [jsonAnswer]).
     */
    fun generate(
        prompt: String,
        image: ByteArray? = null,
        jsonAnswer: Boolean = true,
        fast: Boolean = true,
        timeoutMs: Int = 45_000,
        images: List<ByteArray> = emptyList(),
        model: String = prefs.aiModel,
    ): String {
        val key = prefs.aiKey.trim()
        if (key.isEmpty()) throw AiException("AI is off: add a Gemini API key in Inteqo menu → AI design assistant")
        val body = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        for (img in listOfNotNull(image) + images) add(buildJsonObject {
                            put("inlineData", buildJsonObject {
                                put("mimeType", "image/jpeg")
                                put("data", Base64.getEncoder().encodeToString(img))
                            })
                        })
                        add(buildJsonObject { put("text", prompt) })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                if (jsonAnswer) put("responseMimeType", "application/json")
                put("temperature", 0.2)
                // Only the 2.5 family takes a zero thinking budget; newer models reject it.
                if (fast && model.startsWith("gemini-2.5")) put("thinkingConfig", buildJsonObject { put("thinkingBudget", 0) })
            })
        }
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/${URLEncoder.encode(model, "UTF-8")}:generateContent")
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = timeoutMs
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("x-goog-api-key", key)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val apiMsg = runCatching {
                    json.parseToJsonElement(text).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                }.getOrNull().orEmpty()
                val daily = code == 429 && (text.contains("PerDay", true) || apiMsg.contains("per day", true))
                throw AiException(
                    when {
                        code == 400 && apiMsg.contains("API key", true) -> "Gemini API key is not valid. Check it in Inteqo menu → AI design assistant"
                        code == 403 -> "Gemini key not allowed: $apiMsg"
                        code == 404 -> "Model \"$model\" isn't available for this key. Set the model to $DEFAULT_AI_MODEL in Inteqo menu → AI design assistant"
                        daily -> "Gemini's free daily limit for $model is used up (resets at 1:30 PM India time)"
                        code == 429 -> "Gemini free quota used up for now. Try again in a minute"
                        code >= 500 -> "Gemini is busy (HTTP $code). Try again"
                        else -> apiMsg.ifBlank { "HTTP $code" }
                    },
                    code, daily,
                )
            }
            val root = json.parseToJsonElement(text).jsonObject
            val candidate = (root["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject
                ?: throw AiException("Gemini returned no answer (blocked or empty)")
            val parts = (candidate["content"] as? JsonObject)?.get("parts") as? JsonArray
            val answer = parts?.joinToString("") { p ->
                ((p as? JsonObject)?.get("text") as? JsonPrimitive)?.content.orEmpty()
            }.orEmpty()
            if (answer.isBlank()) throw AiException("Gemini returned an empty answer")
            return answer.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        } catch (e: UnknownHostException) {
            throw AiException("No internet connection")
        } catch (e: SocketTimeoutException) {
            throw AiException("Gemini took too long to answer. Try again")
        } finally {
            conn.disconnect()
        }
    }

    /** Quick check used by the settings screen. */
    fun test(): String = generate("Reply with the single word OK.", jsonAnswer = false)

    companion object {
        /** Downscaled JPEG of a photo for upload (keeps the aspect ratio, so normalized boxes map back exactly). */
        fun jpegForUpload(path: String, maxSide: Int = 1600): ByteArray? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val scale = maxSide.toFloat() / maxOf(bmp.width, bmp.height)
            val out = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
            val bytes = ByteArrayOutputStream().use { s -> out.compress(Bitmap.CompressFormat.JPEG, 85, s); s.toByteArray() }
            if (out !== bmp) out.recycle()
            bmp.recycle()
            return bytes
        }
    }
}
