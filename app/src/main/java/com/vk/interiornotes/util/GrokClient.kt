package com.vk.interiornotes.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.Base64

/** Thin REST client for xAI Grok (Responses API; text and image prompts). Call from a background thread. */
class GrokClient(private val prefs: Prefs) {

    val enabled: Boolean get() = prefs.grokKey.isNotBlank()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun generate(prompt: String, images: List<ByteArray> = emptyList(), jsonAnswer: Boolean = true, timeoutMs: Int = 60_000): String {
        val key = prefs.grokKey.trim()
        if (key.isEmpty()) throw GeminiClient.AiException("Grok is off: add a Grok API key in My business")
        val body = buildJsonObject {
            put("model", MODEL)
            put("store", false)
            put("temperature", 0.2)
            put("input", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", buildJsonArray {
                        for (img in images) add(buildJsonObject {
                            put("type", "input_image")
                            put("image_url", "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(img))
                            put("detail", "high")
                        })
                        add(buildJsonObject {
                            put("type", "input_text")
                            put("text", if (jsonAnswer) "$prompt\n\nReply with JSON only, no markdown." else prompt)
                        })
                    })
                })
            })
        }
        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = timeoutMs
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Authorization", "Bearer $key")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val apiMsg = runCatching {
                    val err = json.parseToJsonElement(text).jsonObject["error"]
                    (err as? JsonObject)?.get("message")?.jsonPrimitive?.content ?: (err as? JsonPrimitive)?.content
                }.getOrNull().orEmpty()
                throw GeminiClient.AiException(
                    when {
                        code == 400 && apiMsg.contains("key", true) -> "Grok API key is not valid. Check it in My business"
                        code == 401 || code == 403 -> "Grok key not allowed: ${apiMsg.ifBlank { "HTTP $code" }}"
                        code == 429 -> "Grok rate limit or credits used up. Try again later"
                        code >= 500 -> "Grok is busy (HTTP $code). Try again"
                        else -> "Grok: ${apiMsg.ifBlank { "HTTP $code" }}"
                    },
                    code,
                )
            }
            val answer = outputText(json.parseToJsonElement(text).jsonObject)
            if (answer.isBlank()) throw GeminiClient.AiException("Grok returned an empty answer")
            return if (jsonAnswer) extractJson(answer) else answer.trim()
        } catch (e: UnknownHostException) {
            throw GeminiClient.AiException("No internet connection")
        } catch (e: SocketTimeoutException) {
            throw GeminiClient.AiException("Grok took too long to answer. Try again")
        } finally {
            conn.disconnect()
        }
    }

    fun test(): String = generate("Reply with the single word OK.", jsonAnswer = false)

    companion object {
        const val MODEL = "grok-4.7"
        private const val ENDPOINT = "https://api.grok.com/v1/responses"

        /** The text of every `output_text` part in the Responses API `output` list. */
        fun outputText(root: JsonObject): String = (root["output"] as? JsonArray).orEmpty()
            .filter { (it as? JsonObject)?.get("type")?.jsonPrimitive?.content == "message" }
            .flatMap { ((it as JsonObject)["content"] as? JsonArray).orEmpty() }
            .mapNotNull { part ->
                val p = part as? JsonObject ?: return@mapNotNull null
                if (p["type"]?.jsonPrimitive?.content == "output_text") p["text"]?.jsonPrimitive?.content else null
            }
            .joinToString("")

        /** The JSON object or array in [answer], without markdown fences or surrounding prose. */
        fun extractJson(answer: String): String {
            val t = answer.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val start = t.indexOfFirst { it == '{' || it == '[' }
            val end = t.indexOfLast { it == '}' || it == ']' }
            return if (start >= 0 && end > start) t.substring(start, end + 1) else t
        }
    }
}
