package com.deadshot.ai

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.DeadshotBrain
import com.deadshot.ai.core.brain.ModelImage
import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.brain.ModelRouteResult
import com.deadshot.ai.core.brain.ModelRouter
import com.deadshot.ai.core.brain.ProviderMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenVisionRoutingTest {
    @Test
    fun automaticImageRequestsNeverRouteToCloudWhenLocalModelIsTextOnly() {
        val local = StubProvider("qwen3-local", isLocal = true, supportsImages = false)
        val cloud = StubProvider("gemini-cloud", supportsImages = true)
        val router = ModelRouter(listOf(local, cloud))
        val request = ModelRequest(
            "Describe this screen",
            DataSensitivity.PERSONAL,
            ModelImage("image/jpeg", byteArrayOf(1, 2, 3))
        )

        assertTrue(router.candidates(request).isEmpty())
        assertTrue(router.route(request) is ModelRouteResult.Unavailable)
    }

    @Test
    fun localOnlyImageRequestsNeverFallBackToCloud() = runBlocking {
        val local = StubProvider("qwen3-local", isLocal = true, supportsImages = false)
        val cloud = StubProvider("gemini-cloud", supportsImages = true)
        val brain = DeadshotBrain(modelRouter = ModelRouter(listOf(local, cloud)))
        val request = ModelRequest(
            "Describe",
            DataSensitivity.PERSONAL,
            ModelImage("image/jpeg", byteArrayOf(1, 2, 3)),
            ProviderMode.LOCAL_ONLY
        )
        val result = brain.generate(request)

        assertTrue(result.isFailure)
        assertEquals(0, local.calls)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun confidentialScreenImagesNeverRouteToCloudEvenWithCloudOnlyMode() {
        val local = StubProvider("qwen3-local", isLocal = true, supportsImages = false)
        val cloud = StubProvider("gemini-cloud", supportsImages = true)
        val router = ModelRouter(listOf(local, cloud))
        val request = ModelRequest(
            "Describe",
            DataSensitivity.CONFIDENTIAL,
            ModelImage("image/jpeg", byteArrayOf(1, 2, 3)),
            ProviderMode.CLOUD_ONLY
        )

        assertTrue(router.candidates(request).isEmpty())
    }

    private class StubProvider(
        override val id: String,
        override val isLocal: Boolean = false,
        override val supportsImages: Boolean = false
    ) : ModelProvider {
        override val supportsPersonalData: Boolean = true
        var calls = 0
        override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
            calls++
            return Result.success(ModelResponse("screen description", id))
        }
    }
}
