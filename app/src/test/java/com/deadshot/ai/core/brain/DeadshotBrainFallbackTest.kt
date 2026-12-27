package com.deadshot.ai.core.brain

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadshotBrainFallbackTest {
    private class RecordingProvider(
        override val id: String,
        override val isLocal: Boolean,
        private val result: Result<ModelResponse>,
        private val calls: MutableList<String>
    ) : ModelProvider {
        override val supportsPersonalData: Boolean = true
        override val supportsImages: Boolean = false
        override val isReady: Boolean = true

        override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
            calls += id
            return result
        }
    }

    @Test
    fun autoDoesNotSilentlyFallbackToGeminiWhenQwenFails() = runBlocking {
        val calls = mutableListOf<String>()
        val qwen = RecordingProvider(
            id = "local-qwen3-1.7b",
            isLocal = true,
            result = Result.failure(IllegalStateException("simulated Qwen load failure")),
            calls = calls
        )
        val gemini = RecordingProvider(
            id = "google-gemini-interactions",
            isLocal = false,
            result = Result.success(ModelResponse("Cloud response", "google-gemini-interactions")),
            calls = calls
        )
        val brain = DeadshotBrain(modelRouter = ModelRouter(listOf(gemini, qwen), networkAvailable = { true }))

        val result = brain.generateTextOnly(
            ModelRequest("Hi", sensitivity = DataSensitivity.PUBLIC, providerMode = ProviderMode.AUTO)
        )

        assertTrue(result.isFailure)
        assertEquals(listOf(qwen.id), calls)
    }

    @Test
    fun explicitCloudOnlyUsesGeminiWithoutCallingQwen() = runBlocking {
        val calls = mutableListOf<String>()
        val qwen = RecordingProvider(
            id = "local-qwen3-1.7b",
            isLocal = true,
            result = Result.success(ModelResponse("Local response", "local-qwen3-1.7b")),
            calls = calls
        )
        val gemini = RecordingProvider(
            id = "google-gemini-interactions",
            isLocal = false,
            result = Result.success(ModelResponse("Cloud response", "google-gemini-interactions")),
            calls = calls
        )
        val brain = DeadshotBrain(modelRouter = ModelRouter(listOf(qwen, gemini), networkAvailable = { true }))

        val response = brain.generateTextOnly(
            ModelRequest("Public research", sensitivity = DataSensitivity.PUBLIC, providerMode = ProviderMode.CLOUD_ONLY)
        ).getOrThrow()

        assertEquals(listOf(gemini.id), calls)
        assertEquals(gemini.id, response.providerId)
    }
}
