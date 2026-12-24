package com.deadshot.ai

import com.deadshot.ai.core.providers.GEMINI_INTERACTIONS_ENDPOINT
import com.deadshot.ai.core.providers.extractGeminiOutputText
import com.deadshot.ai.core.providers.buildGeminiInteractionsPayload
import com.deadshot.ai.core.providers.GeminiHttpException
import com.deadshot.ai.core.providers.withGeminiTransientRetry
import org.json.JSONObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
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
        assertEquals("Hello DEADSHOT", userInput.getString("content"))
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
    fun retriesOneTransient503ThenReturnsSuccessfulResponse() = runBlocking {
        var attempts = 0

        val result = withGeminiTransientRetry(
            maxRetries = 1,
            retryDelayMillis = { _, _ -> 0L }
        ) {
            attempts += 1
            if (attempts == 1) throw GeminiHttpException(503, null, "temporary overload")
            "DEADSHOT GEMINI READY"
        }

        assertEquals("DEADSHOT GEMINI READY", result)
        assertEquals(2, attempts)
    }

    @Test
    fun doesNotRetryPermanentUnauthorizedResponse() = runBlocking {
        var attempts = 0

        try {
            withGeminiTransientRetry(
                maxRetries = 1,
                retryDelayMillis = { _, _ -> 0L }
            ) {
                attempts += 1
                throw GeminiHttpException(401, null, "invalid API key")
            }
            fail("Expected the permanent HTTP error to be propagated.")
        } catch (error: GeminiHttpException) {
            assertEquals(401, error.statusCode)
        }

        assertEquals(1, attempts)
    }

    @Test
    fun stopsAfterOneRetryWhenProviderRemainsUnavailable() = runBlocking {
        var attempts = 0

        try {
            withGeminiTransientRetry(
                maxRetries = 1,
                retryDelayMillis = { _, _ -> 0L }
            ) {
                attempts += 1
                throw GeminiHttpException(503, null, "still overloaded")
            }
            fail("Expected the final transient error to be propagated.")
        } catch (error: GeminiHttpException) {
            assertEquals(503, error.statusCode)
        }

        assertEquals(2, attempts)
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
