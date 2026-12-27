package com.deadshot.ai.core.brain

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class DeadshotBrainFallbackTest {
    private class RecordingProvider(
        override val id: String,
        override val isLocal: Boolean,
        private val result: Result<ModelResponse>,
        private val order: MutableList<String>
    ) : ModelProvider {
        override val supportsPersonalData: Boolean = true
        override val supportsImages: Boolean = false
        override val isReady: Boolean = true

        override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
            order += id
            return result
        }
    }

    @Test
    fun qwenIsTriedFirstAndGeminiIsUsedOnlyAfterLocalFailure() = runBlocking {
        val order = mutableListOf<String>()
        val qwen = RecordingProvider(
            id = "local-qwen3-1.7b",
            isLocal = true,
            result = Result.failure(IllegalStateException("simulated Qwen load failure")),
            order = order
        )
        val gemini = RecordingProvider(
            id = "google-gemini-interactions",
            isLocal = false,
            result = Result.success(ModelResponse("Fallback response", "google-gemini-interactions")),
            order = order
        )
        val brain = DeadshotBrain(
            modelRouter = ModelRouter(
                providers = listOf(gemini, qwen),
                networkAvailable = { true }
            )
        )

        val response = brain.generateTextOnly(
            ModelRequest(
                prompt = "Hi",
                sensitivity = DataSensitivity.PUBLIC,
                providerMode = ProviderMode.AUTO
            )
        ).getOrThrow()

        assertEquals(listOf(qwen.id, gemini.id), order)
        assertEquals(gemini.id, response.providerId)
        assertEquals("Fallback response", response.text)
    }
}
