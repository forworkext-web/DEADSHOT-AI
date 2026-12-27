package com.deadshot.ai.core.brain

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadshotBrainProviderFailoverTest {
    private class TestProvider(
        override val id: String,
        override val isLocal: Boolean,
        private val response: Result<ModelResponse>,
        override val supportsPersonalData: Boolean = true
    ) : ModelProvider {
        override val isReady: Boolean = true
        override suspend fun generate(request: ModelRequest): Result<ModelResponse> = response
    }

    @Test
    fun autoRetriesGeminiAfterQwenFailureWithoutChangingMasterBrainPriority() = runBlocking {
        val attempted = mutableListOf<String>()
        val local = object : ModelProvider {
            override val id = "local-qwen3-1.7b"
            override val isLocal = true
            override val supportsPersonalData = true
            override val isReady = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                attempted += id
                return Result.failure(IllegalStateException("simulated Qwen inference failure"))
            }
        }
        val cloud = object : ModelProvider {
            override val id = "google-gemini-interactions"
            override val isLocal = false
            override val supportsPersonalData = true
            override val isReady = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                attempted += id
                return Result.success(ModelResponse("Hello from fallback", id))
            }
        }
        val brain = DeadshotBrain(
            modelRouter = ModelRouter(
                providers = listOf(cloud, local),
                networkAvailable = { true }
            )
        )

        val result = brain.generateTextOnly(
            ModelRequest("Hi", sensitivity = DataSensitivity.PERSONAL, providerMode = ProviderMode.AUTO)
        )

        assertTrue(result.isSuccess)
        assertEquals("Hello from fallback", result.getOrThrow().text)
        assertEquals(listOf(local.id, cloud.id), attempted)
    }

    @Test
    fun confidentialRequestNeverAttemptsCloudAfterQwenFailure() = runBlocking {
        val attempted = mutableListOf<String>()
        val local = object : ModelProvider {
            override val id = "local-qwen3-1.7b"
            override val isLocal = true
            override val supportsPersonalData = true
            override val isReady = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                attempted += id
                return Result.failure(IllegalStateException("simulated Qwen inference failure"))
            }
        }
        val cloud = object : ModelProvider {
            override val id = "google-gemini-interactions"
            override val isLocal = false
            override val supportsPersonalData = true
            override val isReady = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                attempted += id
                return Result.success(ModelResponse("must not run", id))
            }
        }
        val brain = DeadshotBrain(
            modelRouter = ModelRouter(listOf(local, cloud), networkAvailable = { true })
        )

        val result = brain.generateTextOnly(
            ModelRequest("password reset code", sensitivity = DataSensitivity.CONFIDENTIAL)
        )

        assertTrue(result.isFailure)
        assertEquals(listOf(local.id), attempted)
    }
}
