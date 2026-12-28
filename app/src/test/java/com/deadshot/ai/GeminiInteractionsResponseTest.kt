package com.deadshot.ai

import com.deadshot.ai.core.providers.extractGeminiOutputText
import com.deadshot.ai.core.providers.selectLowCostGeminiModels
import com.deadshot.ai.core.providers.shouldFallbackGeminiModel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class GeminiInteractionsResponseTest {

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
    fun discoversOnlyAllowedLowCostFlashModelsInPreferredOrder() {
        val catalogue = JSONObject(
            """
            {
              "models": [
                {"name":"models/gemini-3.8-flash-001","baseModelId":"gemini-3.8-flash","supportedGenerationMethods":["generateContent"]},
                {"name":"models/gemini-4-carbon-001","baseModelId":"gemini-4-carbon","supportedGenerationMethods":["generateContent"]},
                {"name":"models/gemini-3.1-flash-lite-001","baseModelId":"gemini-3.1-flash-lite","supportedGenerationMethods":["generateContent"]},
                {"name":"models/gemini-3.5-flash-lite-001","baseModelId":"gemini-3.5-flash-lite","supportedGenerationMethods":["generateContent"]},
                {"name":"models/gemini-3.5-flash-lite-image-001","baseModelId":"gemini-3.5-flash-lite-image","supportedGenerationMethods":["generateContent"]},
                {"name":"models/gemini-3.5-flash-001","baseModelId":"gemini-3.5-flash","supportedGenerationMethods":["countTokens"]}
              ]
            }
            """.trimIndent()
        )

        assertEquals(
            listOf("gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-3.1-flash-lite"),
            selectLowCostGeminiModels(catalogue)
        )
    }

    @Test
    fun modelFallbackIsLimitedToModelAvailabilityAndTransientServerErrors() {
        assertEquals(true, shouldFallbackGeminiModel(404, "model not found"))
        assertEquals(true, shouldFallbackGeminiModel(429, "quota exceeded"))
        assertEquals(true, shouldFallbackGeminiModel(503, "temporarily unavailable"))
        assertEquals(true, shouldFallbackGeminiModel(400, "unsupported model"))
        assertEquals(false, shouldFallbackGeminiModel(401, "invalid API key"))
        assertEquals(false, shouldFallbackGeminiModel(403, "permission denied"))
        assertEquals(false, shouldFallbackGeminiModel(400, "invalid prompt payload"))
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
