package com.deadshot.ai

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelImage
import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.brain.ModelRouter
import com.deadshot.ai.core.brain.ProviderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** FunctionGemma is text/function-calling only; image routing must never silently upload. */
class ScreenVisionRoutingTest {
    @Test
    fun automaticImageRequestsAreRejectedWhenOnlyFunctionGemmaIsLocal() {
        val local = StubProvider("local-functiongemma-270m", isLocal = true, supportsImages = false)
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
        val local = StubProvider("local-functiongemma-270m", isLocal = true, supportsImages = false)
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
        val local = StubProvider("local-functiongemma-270m", isLocal = true, supportsImages = false)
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
        val local = StubProvider("local-functiongemma-270m", isLocal = true, supportsImages = false)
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
    fun ordinaryTextCanRouteToLocalFunctionGemma() {
        val local = StubProvider("local-functiongemma-270m", isLocal = true)
        val cloud = StubProvider("gemini-online")
        val router = ModelRouter(listOf(local, cloud))
        val request = ModelRequest("Hello DEADSHOT", DataSensitivity.PERSONAL, providerMode = ProviderMode.LOCAL_ONLY)

        assertEquals(listOf("local-functiongemma-270m"), router.candidates(request).map { it.id })
    }

    private class StubProvider(
        override val id: String,
        override val isLocal: Boolean = false,
        override val supportsImages: Boolean = false
    ) : ModelProvider {
        override val supportsPersonalData: Boolean = true
        override val isReady: Boolean = true
        override suspend fun generate(request: ModelRequest): Result<ModelResponse> =
            Result.success(ModelResponse("test response", id))
    }
}
