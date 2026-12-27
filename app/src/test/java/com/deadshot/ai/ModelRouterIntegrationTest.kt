package com.deadshot.ai

import com.deadshot.ai.core.brain.DeadshotBrain
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelImage
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.brain.ModelRouteResult
import com.deadshot.ai.core.brain.ModelRouter
import com.deadshot.ai.core.brain.ProviderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking

class ModelRouterIntegrationTest {
    @Test fun providerCanBeConnectedAndDisconnectedAtRuntimeForExplicitCloudOnlyTasks() {
        val router = ModelRouter()
        val request = ModelRequest("Explain an ordinary public topic", DataSensitivity.PUBLIC, providerMode = ProviderMode.CLOUD_ONLY)
        assertTrue(router.route(request) is ModelRouteResult.Unavailable)
        val provider = StubProvider("test-online", supportsPersonalData = false)
        router.replaceProviders(listOf(provider))
        val connected = router.route(request)
        assertTrue(connected is ModelRouteResult.Available)
        assertEquals(provider.id, (connected as ModelRouteResult.Available).provider.id)
        router.replaceProviders(emptyList())
        assertTrue(router.route(request) is ModelRouteResult.Unavailable)
    }
    @Test fun confidentialDataNeverRoutesToAnyCloudProvider() {
        val router = ModelRouter(listOf(StubProvider("cloud", supportsPersonalData = true)))
        val result = router.route(ModelRequest("confidential content", DataSensitivity.CONFIDENTIAL, providerMode = ProviderMode.CLOUD_ONLY))
        assertTrue(result is ModelRouteResult.Unavailable)
    }
    @Test fun personalCloudTasksRequireExplicitProviderCapability() {
        val router = ModelRouter(listOf(StubProvider("public-only", supportsPersonalData = false)))
        val result = router.route(ModelRequest("personal content", DataSensitivity.PERSONAL, providerMode = ProviderMode.CLOUD_ONLY))
        assertTrue(result is ModelRouteResult.Unavailable)
        assertFalse(router.configuredProviderIds().isEmpty())
    }
    @Test fun confidentialRequestsSelectOnlyReadyLocalProvider() {
        val cloud = StubProvider("cloud", supportsPersonalData = true)
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true)
        val route = ModelRouter(listOf(cloud, local)).route(ModelRequest("private information", DataSensitivity.CONFIDENTIAL))
        assertTrue(route is ModelRouteResult.Available)
        assertEquals("local", (route as ModelRouteResult.Available).provider.id)
    }
    @Test fun autoChatNeverFallsBackToCloudWhenLocalMasterBrainIsNotReady() {
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true, isReady = false)
        val cloud = StubProvider("cloud", supportsPersonalData = false)
        val router = ModelRouter(listOf(local, cloud))
        assertTrue(router.route(ModelRequest("a public fact", DataSensitivity.PUBLIC)) is ModelRouteResult.Unavailable)
        val explicitCloud = router.route(ModelRequest("a public research task", DataSensitivity.PUBLIC, providerMode = ProviderMode.CLOUD_ONLY))
        assertTrue(explicitCloud is ModelRouteResult.Available)
        assertEquals("cloud", (explicitCloud as ModelRouteResult.Available).provider.id)
    }
    @Test fun personalChatRemainsOnLocalMasterBrainWhenGeminiIsConnected() {
        val cloud = StubProvider("cloud", supportsPersonalData = true)
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true)
        val route = ModelRouter(listOf(cloud, local)).route(ModelRequest("personal conversation", DataSensitivity.PERSONAL))
        assertTrue(route is ModelRouteResult.Available)
        assertEquals("local", (route as ModelRouteResult.Available).provider.id)
    }
    @Test fun autoRoutingNeverIncludesCloudEvenWhenCloudLatencyIsLower() {
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true)
        val cloud = StubProvider("cloud", supportsPersonalData = true)
        val router = ModelRouter(listOf(local, cloud)) { providerId -> if (providerId == "cloud") 10L else 1_800L }
        assertEquals(listOf("local"), router.candidates(ModelRequest("public task", DataSensitivity.PUBLIC)).map { it.id })
    }
    @Test fun explicitCloudOnlyRequestUsesOnlineProviderForSupplementaryPublicWork() {
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true)
        val cloud = StubProvider("cloud", supportsPersonalData = false)
        val candidates = ModelRouter(listOf(local, cloud)).candidates(ModelRequest("public supplementary research", DataSensitivity.PUBLIC, providerMode = ProviderMode.CLOUD_ONLY))
        assertEquals(listOf("cloud"), candidates.map { it.id })
    }
    @Test fun brainUsesLocalMasterBrainForDefaultPublicChat() = runBlocking {
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true)
        val cloud = StubProvider("cloud", supportsPersonalData = false)
        val response = DeadshotBrain(modelRouter = ModelRouter(listOf(local, cloud))).generate(ModelRequest("public request", DataSensitivity.PUBLIC)).getOrThrow()
        assertEquals("local", response.providerId)
        assertEquals(0, cloud.generateCalls)
    }
    @Test fun autoRoutesImageUnderstandingToGeminiBecauseLocalQwenIsTextOnly() = runBlocking {
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true)
        val cloud = StubProvider("cloud", supportsPersonalData = true, supportsImages = true)
        val response = DeadshotBrain(
            modelRouter = ModelRouter(listOf(local, cloud))
        ).generate(
            ModelRequest(
                prompt = "Describe this image accurately.",
                sensitivity = DataSensitivity.PUBLIC,
                image = ModelImage("image/jpeg", byteArrayOf(1, 2, 3))
            )
        ).getOrThrow()

        assertEquals("cloud", response.providerId)
        assertEquals(0, local.generateCalls)
        assertEquals(1, cloud.generateCalls)
    }

    @Test fun confidentialImageNeverRoutesToGemini() = runBlocking {
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true)
        val cloud = StubProvider("cloud", supportsPersonalData = true, supportsImages = true)
        val result = DeadshotBrain(
            modelRouter = ModelRouter(listOf(local, cloud))
        ).generate(
            ModelRequest(
                prompt = "Describe this confidential image.",
                sensitivity = DataSensitivity.CONFIDENTIAL,
                image = ModelImage("image/jpeg", byteArrayOf(1, 2, 3))
            )
        )

        assertTrue(result.isFailure)
        assertEquals(0, cloud.generateCalls)
    }

    @Test fun complexPublicResearchUsesBothLocalQwenAndConnectedGeminiInAutoMode() = runBlocking {
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true)
        val cloud = StubProvider("cloud", supportsPersonalData = false)
        val prompt = """
            Please research, analyze, compare and investigate the evidence for this complex topic.
            Prepare a detailed report with alternative explanations, practical implications,
            source quality, uncertainty and a structured plan for the next steps.
            Include enough analysis to distinguish established facts from assumptions.
        """.trimIndent()
        val response = DeadshotBrain(
            modelRouter = ModelRouter(listOf(local, cloud))
        ).generate(ModelRequest(prompt, DataSensitivity.PUBLIC)).getOrThrow()

        assertEquals("dual-brain", response.providerId)
        assertTrue(response.text.contains("Gemini · Research and Analysis"))
        assertTrue(response.text.contains("Qwen 3 1.7B · Feasibility and Execution Structure"))
        assertEquals(1, local.generateCalls)
        assertEquals(1, cloud.generateCalls)
    }

    @Test fun brainDoesNotFallbackToGeminiWhenLocalInferenceFailsForPublicData() = runBlocking {
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true, failureMessage = "local inference failed")
        val cloud = StubProvider("cloud", supportsPersonalData = false)
        val result = DeadshotBrain(modelRouter = ModelRouter(listOf(local, cloud))).generate(ModelRequest("public request", DataSensitivity.PUBLIC))
        assertTrue(result.isFailure)
        assertEquals(1, local.generateCalls)
        assertEquals(0, cloud.generateCalls)
    }
    @Test fun brainUsesCloudOnlyWhenExplicitlyRequested() = runBlocking {
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true)
        val cloud = StubProvider("cloud", supportsPersonalData = false)
        val response = DeadshotBrain(modelRouter = ModelRouter(listOf(local, cloud))).generate(ModelRequest("public supplementary task", DataSensitivity.PUBLIC, providerMode = ProviderMode.CLOUD_ONLY)).getOrThrow()
        assertEquals("cloud", response.providerId)
        assertEquals(0, local.generateCalls)
        assertEquals(1, cloud.generateCalls)
    }
    @Test fun personalDataPermissionIsNotWidenedByCloudOnlyRouting() = runBlocking {
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true, isReady = false)
        val cloud = StubProvider("cloud", supportsPersonalData = false)
        val result = DeadshotBrain(modelRouter = ModelRouter(listOf(local, cloud))).generate(ModelRequest("personal request", DataSensitivity.PERSONAL, providerMode = ProviderMode.CLOUD_ONLY))
        assertTrue(result.isFailure)
        assertEquals(0, cloud.generateCalls)
    }
    @Test fun failedLocalConfidentialRequestNeverFallsBackToCloud() = runBlocking {
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true, failureMessage = "local inference failed")
        val cloud = StubProvider("cloud", supportsPersonalData = true)
        val result = DeadshotBrain(modelRouter = ModelRouter(listOf(local, cloud))).generate(ModelRequest("confidential request", DataSensitivity.CONFIDENTIAL))
        assertTrue(result.isFailure)
        assertEquals(0, cloud.generateCalls)
    }
    @Test fun duplicateProviderIdsAreRejected() {
        val router = ModelRouter()
        val first = StubProvider("duplicate", supportsPersonalData = false)
        val second = StubProvider("duplicate", supportsPersonalData = true)
        try { router.replaceProviders(listOf(first, second)); throw AssertionError("Duplicate provider IDs should be rejected.") }
        catch (_: IllegalArgumentException) { /* Expected fail-closed behavior. */ }
    }
    private class StubProvider(
        override val id: String,
        override val supportsPersonalData: Boolean,
        override val isLocal: Boolean = false,
        override val isReady: Boolean = true,
        private val failureMessage: String? = null,
        override val supportsImages: Boolean = false
    ) : ModelProvider {
        var generateCalls: Int = 0
            private set
        override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
            generateCalls += 1
            return failureMessage?.let { Result.failure(IllegalStateException(it)) } ?: Result.success(ModelResponse("stub response", id))
        }
    }
}
