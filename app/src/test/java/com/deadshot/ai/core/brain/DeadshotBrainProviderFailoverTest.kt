package com.deadshot.ai.core.brain

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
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
    fun autoFallsBackToGeminiAfterPublicQwenFailure() = runBlocking {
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
            ModelRequest("Hi", sensitivity = DataSensitivity.PUBLIC, providerMode = ProviderMode.AUTO)
        )

        assertTrue(result.isSuccess)
        assertEquals("Hello from fallback", result.getOrThrow().text)
        assertEquals(listOf(local.id, cloud.id), attempted)
    }

    @Test
    fun confidentialRequestNeverFallsBackToCloudAfterQwenFailure() = runBlocking {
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
                return Result.success(ModelResponse("Configured cloud fallback", id))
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

    @Test
    fun confidentialRequestDoesNotFallbackWhenSensitiveCloudPolicyIsDisabled() = runBlocking {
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
            override val supportsPersonalData = false
            override val isReady = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                attempted += id
                return Result.success(ModelResponse("Policy-disabled fallback must not run", id))
            }
        }
        val brain = DeadshotBrain(
            modelRouter = ModelRouter(listOf(local, cloud), networkAvailable = { true })
        )

        val result = brain.generateTextOnly(
            ModelRequest("private content", sensitivity = DataSensitivity.CONFIDENTIAL)
        )

        assertTrue(result.isFailure)
        assertEquals(listOf(local.id), attempted)
    }

    @Test
    fun aHangingQwenIsCancelledBeforePermittedCloudFallback() = runBlocking {
        val attempted = mutableListOf<String>()
        var localCancelled = false
        val local = object : ModelProvider {
            override val id = "local-qwen3-1.7b"
            override val isLocal = true
            override val supportsPersonalData = true
            override val isReady = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                attempted += id
                delay(5_000L)
                return Result.success(ModelResponse("late local result", id))
            }
            override fun cancelCurrentGeneration() { localCancelled = true }
        }
        val cloud = object : ModelProvider {
            override val id = "google-gemini-interactions"
            override val isLocal = false
            override val supportsPersonalData = false
            override val isReady = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                attempted += id
                return Result.success(ModelResponse("Fallback reply", id))
            }
        }
        val brain = DeadshotBrain(
            modelRouter = ModelRouter(listOf(local, cloud), networkAvailable = { true }),
            providerTimeoutMillis = { provider -> if (provider.isLocal) 30L else 1_000L }
        )

        val result = brain.generateTextOnly(
            ModelRequest("Hi", sensitivity = DataSensitivity.PUBLIC, providerMode = ProviderMode.AUTO)
        )

        assertTrue(result.isSuccess)
        assertEquals(listOf(local.id, cloud.id), attempted)
        assertTrue("The timed-out local provider must receive cancellation.", localCancelled)
    }


    @Test
    fun providerInternalInferenceTimeoutFallsBackToEligibleCloud() = runBlocking {
        val attempted = mutableListOf<String>()
        var localCancelled = false
        val local = object : ModelProvider {
            override val id = "local-qwen3-1.7b"
            override val isLocal = true
            override val supportsPersonalData = true
            override val isReady = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                attempted += id
                withTimeout(25L) { delay(5_000L) }
                return Result.success(ModelResponse("late local result", id))
            }
            override fun cancelCurrentGeneration() { localCancelled = true }
        }
        val cloud = object : ModelProvider {
            override val id = "google-gemini-interactions"
            override val isLocal = false
            override val supportsPersonalData = false
            override val isReady = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                attempted += id
                return Result.success(ModelResponse("Fallback reply", id))
            }
        }
        val brain = DeadshotBrain(
            modelRouter = ModelRouter(listOf(local, cloud), networkAvailable = { true }),
            providerTimeoutMillis = { 1_000L }
        )

        val result = brain.generateTextOnly(
            ModelRequest("Hi", sensitivity = DataSensitivity.PUBLIC, providerMode = ProviderMode.AUTO)
        )

        assertTrue(result.isSuccess)
        assertEquals(listOf(local.id, cloud.id), attempted)
        assertTrue("The internally timed-out local provider must receive cancellation.", localCancelled)
    }


    @Test
    fun complexResearchRequestKeepsQwenAsSingleMasterWhenLocalProviderIsReady() = runBlocking {
        val attempted = mutableListOf<String>()
        val local = object : ModelProvider {
            override val id = "local-qwen3-1.7b"
            override val isLocal = true
            override val supportsPersonalData = true
            override val isReady = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                attempted += id
                return Result.success(ModelResponse("Qwen Master Brain result", id))
            }
        }
        val cloud = object : ModelProvider {
            override val id = "google-gemini-interactions"
            override val isLocal = false
            override val supportsPersonalData = true
            override val isReady = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                attempted += id
                return Result.success(ModelResponse("Gemini must remain unused", id))
            }
        }
        val brain = DeadshotBrain(
            modelRouter = ModelRouter(listOf(cloud, local), networkAvailable = { true })
        )
        val prompt = "Please research, compare and analyze the following topic in depth. " +
            "Produce a structured report with assumptions, evidence gaps, risks and recommendations. ".repeat(6)
        val result = brain.generate(
            ModelRequest(prompt, sensitivity = DataSensitivity.PUBLIC, providerMode = ProviderMode.AUTO)
        )
        assertTrue(result.isSuccess)
        assertEquals(local.id, result.getOrThrow().providerId)
        assertEquals(listOf(local.id), attempted)
    }

    @Test
    fun deepSeekDocumentRequestsUseTheExtendedProviderTimeoutWindow() = runBlocking {
        val provider = object : ModelProvider {
            override val id = "deepseek-chat-completions"
            override val isLocal = false
            override val supportsPersonalData = true
            override val supportsFiles = true
            override val isReady = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                delay(25L)
                return Result.success(ModelResponse("Document parsed", id))
            }
        }
        val brain = DeadshotBrain(
            modelRouter = ModelRouter(listOf(provider)),
            providerTimeoutMillis = { 1L }
        )
        val request = ModelRequest(
            prompt = "Summarize the attached document.",
            sensitivity = DataSensitivity.PERSONAL,
            providerMode = ProviderMode.CLOUD_ONLY,
            requiredProviderId = provider.id,
            fileAttachments = listOf(
                ModelFileAttachment("report.pdf", "application/pdf", "rich_layout_recognition", byteArrayOf(1))
            )
        )

        val result = brain.generate(request)

        assertTrue(result.isSuccess)
        assertEquals("Document parsed", result.getOrThrow().text)
    }

}
