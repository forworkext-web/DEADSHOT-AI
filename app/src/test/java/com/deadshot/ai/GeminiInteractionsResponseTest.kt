package com.deadshot.ai

import com.deadshot.ai.core.brain.ModelImage
import com.deadshot.ai.core.providers.GEMINI_INTERACTIONS_ENDPOINT
import com.deadshot.ai.core.providers.extractGeminiOutputText
import com.deadshot.ai.core.providers.extractGeminiStreamTextDelta
import com.deadshot.ai.core.providers.buildGeminiInteractionsPayload
import com.deadshot.ai.core.providers.GeminiHttpException
import com.deadshot.ai.core.providers.withGeminiTransientRetry
import org.json.JSONObject
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class GeminiInteractionsResponseTest {

    @Test
    fun usesCurrentOfficialGeminiInteractionsEndpoint() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1/interactions",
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
    fun enablesSseStreamingWithoutEnablingServerSideRetention() {
        val payload = buildGeminiInteractionsPayload(
            model = "gemini-3.8-flash",
            prompt = "Stream this reply",
            stream = true
        )
        assertEquals(true, payload.getBoolean("stream"))
        assertEquals(false, payload.getBoolean("store"))
    }

    @Test
    fun extractsOnlyUserVisibleTextDeltasFromGeminiSseEvents() {
        val textEvent = JSONObject(
            """{"event_type":"step.delta","delta":{"type":"text","text":"Hello"}}"""
        )
        val thoughtEvent = JSONObject(
            """{"event_type":"step.delta","delta":{"type":"thought_summary","text":"private"}}"""
        )
        val lifecycleEvent = JSONObject(
            """{"event_type":"interaction.completed","interaction":{"status":"completed"}}"""
        )
        assertEquals("Hello", extractGeminiStreamTextDelta(textEvent))
        assertEquals(null, extractGeminiStreamTextDelta(thoughtEvent))
        assertEquals(null, extractGeminiStreamTextDelta(lifecycleEvent))
    }

    @Test
    fun buildsOwnerApprovedImageAndTextInOneStatelessGeminiInput() {
        val payload = buildGeminiInteractionsPayload(
            model = "gemini-3.8-flash",
            prompt = "Describe the current screen.",
            image = ModelImage("image/jpeg", byteArrayOf(1, 2, 3))
        )

        val userInput = payload.getJSONArray("input").getJSONObject(0)
        val content = userInput.getJSONArray("content")
        assertEquals(2, content.length())
        assertEquals("image", content.getJSONObject(0).getString("type"))
        assertEquals("image/jpeg", content.getJSONObject(0).getString("mime_type"))
        assertEquals("AQID", content.getJSONObject(0).getString("data"))
        assertEquals("text", content.getJSONObject(1).getString("type"))
        assertEquals("Describe the current screen.", content.getJSONObject(1).getString("text"))
        assertEquals(false, payload.getBoolean("store"))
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
    fun retriesTransientNetworkFailureAndResetsPartialStream() = runBlocking {
        var attempts = 0
        var resets = 0

        val result = withGeminiTransientRetry(
            maxRetries = 1,
            retryDelayMillis = { _, _ -> 0L },
            onRetry = { resets += 1 }
        ) {
            attempts += 1
            if (attempts == 1) throw IOException("socket timeout")
            "Recovered stream"
        }

        assertEquals("Recovered stream", result)
        assertEquals(2, attempts)
        assertEquals(1, resets)
    }

    @Test
    fun doesNotRetryFreeTierQuotaExhaustionResponse() = runBlocking {
        var attempts = 0
        try {
            withGeminiTransientRetry(
                maxRetries = 1,
                retryDelayMillis = { _, _ -> 0L }
            ) {
                attempts += 1
                throw GeminiHttpException(429, 60_000L, "RESOURCE_EXHAUSTED: daily quota exceeded")
            }
            fail("Expected quota exhaustion to be propagated without retry.")
        } catch (error: GeminiHttpException) {
            assertEquals(429, error.statusCode)
        }
        assertEquals(1, attempts)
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
