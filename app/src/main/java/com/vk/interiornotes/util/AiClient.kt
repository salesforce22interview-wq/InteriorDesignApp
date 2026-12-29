package com.vk.interiornotes.util

/**
 * Every AI feature goes through here: Gemini first (free tier), Grok when Gemini is not set up, busy, out of free
 * requests or failing. Callers fall back to the offline features when this throws or [enabled] is false.
 */
class AiClient(private val gemini: GeminiClient, private val grok: GrokClient) {

    val enabled: Boolean get() = gemini.enabled || grok.enabled
    val geminiEnabled: Boolean get() = gemini.enabled
    val grokEnabled: Boolean get() = grok.enabled

    fun generate(
        prompt: String,
        image: ByteArray? = null,
        jsonAnswer: Boolean = true,
        fast: Boolean = true,
        timeoutMs: Int = 45_000,
        images: List<ByteArray> = emptyList(),
    ): String {
        var geminiError: GeminiClient.AiException? = null
        if (gemini.enabled) {
            try {
                return gemini.generate(prompt, image, jsonAnswer, fast, timeoutMs, images)
            } catch (e: GeminiClient.AiException) {
                if (!grok.enabled) throw e
                geminiError = e
            }
        }
        if (!grok.enabled) throw GeminiClient.AiException("AI is off: add a Gemini or Grok API key in My business")
        return try {
            grok.generate(prompt, listOfNotNull(image) + images, jsonAnswer, maxOf(timeoutMs, 60_000))
        } catch (e: GeminiClient.AiException) {
            throw if (geminiError != null) GeminiClient.AiException("${geminiError.message}. Grok backup: ${e.message}", e.code) else e
        }
    }

    /** Grok only, for callers that already ran their own Gemini retries. */
    fun grok(prompt: String, images: List<ByteArray>, timeoutMs: Int): String = grok.generate(prompt, images, true, timeoutMs)
}
