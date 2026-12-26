package com.deadshot.ai.core.providers

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiInteractionsProviderTest {
    @Test
    fun defaultModelUsesCurrentInteractionsCompatibleFlashLite() {
        assertEquals("gemini-3.8-flash", GeminiConfigurationStore.DEFAULT_MODEL)
    }

    @Test
    fun interactionsEndpointUsesCurrentV1BetaRestRoute() {
        assertEquals("https://generativelanguage.googleapis.com/v1beta/interactions", GEMINI_INTERACTIONS_ENDPOINT)
    }

    @Test
    fun extractsConvenienceOutputText() {
        val response = JSONObject("""{"output_text":"DEADSHOT GEMINI CONNECTION OK"}""")
        assertEquals("DEADSHOT GEMINI CONNECTION OK", extractGeminiOutputText(response))
    }

    @Test
    fun extractsTextFromModelOutputSteps() {
        val response = JSONObject(
            """{"steps":[{"type":"model_output","content":[{"type":"text","text":"Hello from Gemini"}]}]}"""
        )
        assertEquals("Hello from Gemini", extractGeminiOutputText(response))
    }

    @Test
    fun ignoresNonModelOutputSteps() {
        val response = JSONObject(
            """{"steps":[{"type":"tool_call","text":"must not be shown"},{"type":"model_output","text":"Final answer"}]}"""
        )
        assertEquals("Final answer", extractGeminiOutputText(response))
    }

    @Test
    fun emptyResponseIsEmptyRatherThanInvented() {
        assertTrue(extractGeminiOutputText(JSONObject("""{"steps":[]}""")).isEmpty())
    }
}
