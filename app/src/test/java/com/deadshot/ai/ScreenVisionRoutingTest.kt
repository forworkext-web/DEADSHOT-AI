package com.deadshot.ai

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelImage
import com.deadshot.ai.core.brain.ModelFileAttachment
import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.brain.ModelRouter
import com.deadshot.ai.core.brain.ProviderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Qwen3-1.7B is text/function-calling only; image routing must never silently upload. */
class ScreenVisionRoutingTest {
    @Test
    fun automaticImageRequestsAreRejectedWhenOnlyQwen3_1_7BIsLocal() {
        val local = StubProvider("local-qwen3-1.7b", isLocal = true, supportsImages = false)
        val cloud = StubProvider("gemini-online", supportsImages = true)
        val router = ModelRouter(listOf(local, cloud))
        val request = ModelRequest(
            "Describe this screen",
            DataSensitivity.PERSONAL,
            ModelImage("image/jpeg", byteArrayOf(1, 2, 3)),
            ProviderMode.AUTO
        )

        assertTrue(router.candidates(request).isEmpty())
        assertTrue(router.route(request).let { it !is com.deadshot.ai.core.brain.ModelRouteResult.Available })
    }

    @Test
    fun localOnlyImageRequestNeverFallsBackToGemini() {
        val local = StubProvider("local-qwen3-1.7b", isLocal = true, supportsImages = false)
        val cloud = StubProvider("gemini-online", supportsImages = true)
        val router = ModelRouter(listOf(local, cloud))
        val request = ModelRequest(
            "Describe",
            DataSensitivity.PERSONAL,
            ModelImage("image/jpeg", byteArrayOf(1, 2, 3)),
            ProviderMode.LOCAL_ONLY
        )

        assertTrue(router.candidates(request).isEmpty())
    }

    @Test
    fun explicitCloudOnlyImageRequestCanUseImageCapableGeminiForPersonalData() {
        val local = StubProvider("local-qwen3-1.7b", isLocal = true, supportsImages = false)
        val cloud = StubProvider("gemini-online", supportsImages = true)
        val router = ModelRouter(listOf(local, cloud))
        val request = ModelRequest(
            "Describe",
            DataSensitivity.PERSONAL,
            ModelImage("image/jpeg", byteArrayOf(1, 2, 3)),
            ProviderMode.CLOUD_ONLY
        )

        assertEquals(listOf("gemini-online"), router.candidates(request).map { it.id })
    }

    @Test
    fun confidentialImageNeverRoutesToCloud() {
        val local = StubProvider("local-qwen3-1.7b", isLocal = true, supportsImages = false)
        val cloud = StubProvider("gemini-online", supportsImages = true)
        val router = ModelRouter(listOf(local, cloud))
        val request = ModelRequest(
            "Describe",
            DataSensitivity.CONFIDENTIAL,
            ModelImage("image/jpeg", byteArrayOf(1, 2, 3)),
            ProviderMode.CLOUD_ONLY
        )

        assertTrue(router.candidates(request).isEmpty())
    }

    @Test
    fun explicitDeepSeekVisionRequestPinsCloudRoutingToDeepSeek() {
        val local = StubProvider("local-qwen3-1.7b", isLocal = true)
        val gemini = StubProvider("gemini-online", supportsImages = true)
        val deepSeek = StubProvider("deepseek-chat-completions", supportsImages = true)
        val router = ModelRouter(listOf(local, gemini, deepSeek))
        val request = ModelRequest(
            prompt = "Describe this image",
            sensitivity = DataSensitivity.PERSONAL,
            image = ModelImage("image/jpeg", byteArrayOf(1, 2, 3)),
            providerMode = ProviderMode.CLOUD_ONLY,
            requiredProviderId = "deepseek-chat-completions"
        )

        assertEquals(listOf(deepSeek), router.candidates(request))
    }

    @Test
    fun explicitDeepSeekVisionRequestDoesNotSilentlyFallbackToGemini() {
        val gemini = StubProvider("gemini-online", supportsImages = true)
        val router = ModelRouter(listOf(gemini))
        val request = ModelRequest(
            prompt = "Describe this image",
            sensitivity = DataSensitivity.PERSONAL,
            image = ModelImage("image/jpeg", byteArrayOf(1, 2, 3)),
            providerMode = ProviderMode.CLOUD_ONLY,
            requiredProviderId = "deepseek-chat-completions"
        )

        assertTrue(router.candidates(request).isEmpty())
    }

    @Test
    fun deepSeekFileRequestsRouteOnlyToAFileCapablePinnedProvider() {
        val local = StubProvider("local-qwen3-1.7b", isLocal = true)
        val gemini = StubProvider("gemini-online")
        val deepSeek = StubProvider("deepseek-chat-completions", supportsFiles = true)
        val request = ModelRequest(
            prompt = "Summarize the attached PDF",
            sensitivity = DataSensitivity.PERSONAL,
            providerMode = ProviderMode.CLOUD_ONLY,
            requiredProviderId = "deepseek-chat-completions",
            fileAttachments = listOf(
                ModelFileAttachment("report.pdf", "application/pdf", "rich_layout_recognition", byteArrayOf(1, 2, 3))
            )
        )
        assertEquals(listOf(deepSeek), ModelRouter(listOf(local, gemini, deepSeek)).candidates(request))
        assertTrue(ModelRouter(listOf(local, gemini)).candidates(request).isEmpty())
        assertTrue(ModelRouter(listOf(local, gemini, deepSeek)).candidates(
            request.copy(providerMode = ProviderMode.AUTO, requiredProviderId = null)
        ).isEmpty())
        assertTrue(ModelRouter(listOf(local, gemini, deepSeek)).candidates(
            request.copy(requiredProviderId = null)
        ).isEmpty())
        assertTrue(ModelRouter(listOf(local, gemini, deepSeek)).candidates(
            request.copy(providerMode = ProviderMode.LOCAL_ONLY)
        ).isEmpty())
    }

    @Test
    fun activeScreenShareForcesLocalOnlyRoutingEvenWhenCloudIsReady() {
        assertEquals(ProviderMode.LOCAL_ONLY, requestProviderModeForScreenShare(true))
        assertEquals(ProviderMode.AUTO, requestProviderModeForScreenShare(false))
    }

    @Test
    fun ordinaryTextCanRouteToLocalQwen3_1_7B() {
        val local = StubProvider("local-qwen3-1.7b", isLocal = true)
        val cloud = StubProvider("gemini-online")
        val router = ModelRouter(listOf(local, cloud))
        val request = ModelRequest(
            "Hello DEADSHOT",
            DataSensitivity.PERSONAL,
            providerMode = ProviderMode.LOCAL_ONLY
        )

        assertEquals(listOf("local-qwen3-1.7b"), router.candidates(request).map { it.id })
    }

    private class StubProvider(
        override val id: String,
        override val isLocal: Boolean = false,
        override val supportsImages: Boolean = false,
        override val supportsFiles: Boolean = false
    ) : ModelProvider {
        override val supportsPersonalData: Boolean = true
        override val isReady: Boolean = true
        override suspend fun generate(request: ModelRequest): Result<ModelResponse> =
            Result.success(ModelResponse("test response", id))
    }
}
