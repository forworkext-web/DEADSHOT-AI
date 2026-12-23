package com.deadshot.ai

import com.deadshot.ai.core.providers.GEMINI_INTERACTIONS_ENDPOINT
import com.deadshot.ai.core.providers.extractGeminiOutputText
import com.deadshot.ai.core.providers.buildGeminiInteractionsPayload
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class GeminiInteractionsResponseTest {

    @Test
    fun usesCurrentOfficialGeminiInteractionsEndpoint() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/interactions",
            GEMINI_INTERACTIONS_ENDPOINT
        )
    }

    @Test
    fun buildsDocumentedTypedUserInputArrayForGeminiInteractions() {
        val payload = buildGeminiInteractionsPayload(
            model = "gemini-3.8-flash",
            prompt = "Hello DEADSHOT"
        )

        assertEquals("gemini-3.8-flash", payload.getString("model"))
        assertEquals(false, payload.getBoolean("store"))
        val input = payload.getJSONArray("input")
        assertEquals(1, input.length())
        val userInput = input.getJSONObject(0)
        assertEquals("user_input", userInput.getString("type"))
        val content = userInput.getJSONArray("content")
        assertEquals(1, content.length())
        assertEquals("text", content.getJSONObject(0).getString("type"))
        assertEquals("Hello DEADSHOT", content.getJSONObject(0).getString("text"))
    }

    @Test
    fun extractsModelOutputFromOfficialStepsTimelineShape() {
        val response = JSONObject(
            """
            {
              "id": "interaction_test",
              "status": "completed",
              "steps": [
                { "type": "thought", "signature": "not-user-visible" },
                {
                  "type": "model_output",
                  "content": [
                    { "type": "text", "text": "Hello from Gemini." }
                  ]
                }
              ]
            }
            """.trimIndent()
        )

        assertEquals("Hello from Gemini.", extractGeminiOutputText(response))
    }

    @Test
    fun prefersOutputTextConvenienceFieldWhenPresent() {
        val response = JSONObject(
            """
            {
              "output_text": "Preferred answer",
              "steps": [
                { "type": "model_output", "content": [{ "type": "text", "text": "Other answer" }] }
              ]
            }
            """.trimIndent()
        )

        assertEquals("Preferred answer", extractGeminiOutputText(response))
    }
}
