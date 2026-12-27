package com.deadshot.ai.core.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRouterAdaptiveRoutingTest {
    private class FakeProvider(
        override val id: String,
        override val isLocal: Boolean,
        override val supportsPersonalData: Boolean = true,
        override val supportsImages: Boolean = false,
        override val isReady: Boolean = true
    ) : ModelProvider {
        override suspend fun generate(request: ModelRequest): Result<ModelResponse> =
            Result.success(ModelResponse("ok", id))
    }

    private val local = FakeProvider("local-qwen3-1.7b", isLocal = true)
    private val cloud = FakeProvider("google-gemini-interactions", isLocal = false)

    @Test
    fun autoKeepsQwenPrimaryEvenWhenGeminiHasLowerMeasuredLatency() {
        val router = ModelRouter(
            providers = listOf(local, cloud),
            networkAvailable = { true },
            latencyMillis = { id -> if (id == local.id) 1_400L else 320L }
        )

        assertEquals(
            listOf(local, cloud),
            router.candidates(ModelRequest("hello", sensitivity = DataSensitivity.PERSONAL))
        )
    }

    @Test
    fun offlineModeExcludesEveryCloudProvider() {
        val router = ModelRouter(
            providers = listOf(local, cloud),
            networkAvailable = { false }
        )

        val candidates = router.candidates(ModelRequest("hello", providerMode = ProviderMode.AUTO))

        assertEquals(listOf(local), candidates)
        assertTrue(candidates.all { it.isLocal })
    }

    @Test
    fun confidentialRequestsNeverRouteToCloud() {
        val router = ModelRouter(
            providers = listOf(local, cloud),
            networkAvailable = { true }
        )

        val candidates = router.candidates(
            ModelRequest("credential-like content", sensitivity = DataSensitivity.CONFIDENTIAL)
        )

        assertEquals(listOf(local), candidates)
        assertFalse(candidates.any { !it.isLocal })
    }

    @Test
    fun unmeasuredAutoRoutingTriesLocalMasterBeforeGeminiFallback() {
        val router = ModelRouter(
            providers = listOf(local, cloud),
            networkAvailable = { true }
        )

        assertEquals(
            listOf(local, cloud),
            router.candidates(ModelRequest("short chat", sensitivity = DataSensitivity.PERSONAL))
        )
    }
}


    @Test
    fun autoUsesGeminiOnlyWhenQwenIsNotReady() {
        val unavailableLocal = FakeProvider(
            "local-qwen3-1.7b",
            isLocal = true,
            isReady = false
        )
        val router = ModelRouter(
            providers = listOf(unavailableLocal, cloud),
            networkAvailable = { true }
        )

        assertEquals(
            listOf(cloud),
            router.candidates(ModelRequest("hello", sensitivity = DataSensitivity.PUBLIC))
        )
    
    @Test
    fun autoUsesGeminiOnlyWhenQwenIsNotReady() {
        val unavailableLocal = FakeProvider(
            "local-qwen3-1.7b",
            isLocal = true,
            isReady = false
        )
        val router = ModelRouter(
            providers = listOf(unavailableLocal, cloud),
            networkAvailable = { true }
        )

        assertEquals(
            listOf(cloud),
            router.candidates(ModelRequest("hello", sensitivity = DataSensitivity.PUBLIC))
        )
    }
}
