package com.vk.interiornotes.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class GrokClientTest {

    @Test
    fun readsTheAnswerTextFromTheResponsesOutput() {
        val body = """
            {"id":"r1","output":[
              {"type":"reasoning","summary":[]},
              {"type":"message","role":"assistant","content":[
                {"type":"output_text","text":"{\"rooms\":"},
                {"type":"output_text","text":"[]}"}
              ]}
            ]}
        """.trimIndent()
        assertEquals("{\"rooms\":[]}", GrokClient.outputText(Json.parseToJsonElement(body).jsonObject))
    }

    @Test
    fun stripsFencesAndProseAroundJson() {
        assertEquals("{\"a\":1}", GrokClient.extractJson("```json\n{\"a\":1}\n```"))
        assertEquals("{\"a\":{\"b\":2}}", GrokClient.extractJson("Here is the plan: {\"a\":{\"b\":2}} Hope it helps"))
        assertEquals("[1,2]", GrokClient.extractJson("[1,2]"))
    }
}
