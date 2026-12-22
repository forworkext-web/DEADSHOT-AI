package com.deadshot.ai

import com.deadshot.ai.core.brain.DeadshotBrain
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.brain.ModelRouteResult
import com.deadshot.ai.core.brain.ModelRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking

class ModelRouterIntegrationTest {

    @Test
    fun providerCanBeConnectedAndDisconnectedAtRuntime() {
        val router = ModelRouter(onlineAvailable = { true })
        val request = ModelRequest("Explain an ordinary public topic", DataSensitivity.PUBLIC)

        assertTrue(router.route(request) is ModelRouteResult.Unavailable)

        val provider = StubProvider("test-online", supportsPersonalData = false)
        router.replaceProviders(listOf(provider))

        val connected = router.route(request)
        assertTrue(connected is ModelRouteResult.Available)
        assertEquals(provider.id, (connected as ModelRouteResult.Available).provider.id)

        router.replaceProviders(emptyList())
        assertTrue(router.route(request) is ModelRouteResult.Unavailable)
    }

    @Test
    fun confidentialDataNeverRoutesToAnyProvider() {
        val router = ModelRouter(listOf(StubProvider("test", supportsPersonalData = true)))

        val result = router.route(
            ModelRequest("confidential content", DataSensitivity.CONFIDENTIAL)
        )

        assertTrue(result is ModelRouteResult.Unavailable)
    }

    @Test
    fun personalDataRequiresExplicitProviderCapability() {
        val router = ModelRouter(listOf(StubProvider("public-only", supportsPersonalData = false)))

        val result = router.route(
            ModelRequest("personal content", DataSensitivity.PERSONAL)
        )

        assertTrue(result is ModelRouteResult.Unavailable)
        assertFalse(router.configuredProviderIds().isEmpty())
    }

    @Test
    fun confidentialRequestsSelectOnlyReadyLocalProvider() {
        val cloud = StubProvider("cloud", supportsPersonalData = true)
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true)
        val router = ModelRouter(listOf(cloud, local))

        val route = router.route(
            ModelRequest("private information", DataSensitivity.CONFIDENTIAL)
        )

        assertTrue(route is ModelRouteResult.Available)
        assertEquals("local", (route as ModelRouteResult.Available).provider.id)
    }

    @Test
    fun unreadyLocalProviderIsNotSelected() {
        val local = StubProvider("local", supportsPersonalData = true, isLocal = true, isReady = false)
        val cloud = StubProvider("cloud", supportsPersonalData = false)
        val router = ModelRouter(listOf(local, cloud), onlineAvailable = { true })

        val route = router.route(
            ModelRequest("a public fact", DataSensitivity.PUBLIC)
        )

        assertTrue(route is ModelRouteResult.Available)
        assertEquals("cloud", (route as ModelRouteResult.Available).provider.id)
    }

    @Test
    fun brainPrefersGeminiCloudWhenValidatedInternetIsAvailable() = runBlocking {
        val local = StubProvider("functiongemma", supportsPersonalData = true, isLocal = true)
        val cloud = StubProvider("gemini", supportsPersonalData = false)
        val brain = DeadshotBrain(
            modelRouter = ModelRouter(listOf(local, cloud), onlineAvailable = { true })
        )

        val response = brain.generate(ModelRequest("public request", DataSensitivity.PUBLIC)).getOrThrow()

        assertEquals("gemini", response.providerId)
    }

    @Test
    fun offlineAutoModeSelectsOnlyFunctionGemma() {
        val cloud = StubProvider("gemini", supportsPersonalData = false)
        val local = StubProvider("functiongemma", supportsPersonalData = true, isLocal = true)
        val router = ModelRouter(listOf(cloud, local), onlineAvailable = { false })

        val candidates = router.candidates(ModelRequest("offline command", DataSensitivity.PUBLIC))

        assertEquals(listOf("functiongemma"), candidates.map { it.id })
    }

    @Test
    fun brainFallsBackToFunctionGemmaWhenGeminiFails() = runBlocking {
        val local = StubProvider("functiongemma", supportsPersonalData = true, isLocal = true)
        val cloud = StubProvider("gemini", supportsPersonalData = false, failureMessage = "cloud unavailable")
        val brain = DeadshotBrain(
            modelRouter = ModelRouter(listOf(local, cloud), onlineAvailable = { true })
        )

        val response = brain.generate(ModelRequest("public command", DataSensitivity.PUBLIC)).getOrThrow()

        assertEquals("functiongemma", response.providerId)
    }

    @Test
    fun brainDoesNotWidenPersonalDataPermissionDuringFallback() = runBlocking {
        val local = StubProvider(
            "local", supportsPersonalData = true, isLocal = true, isReady = false
        )
        val cloud = StubProvider("cloud", supportsPersonalData = false)
        val brain = DeadshotBrain(modelRouter = ModelRouter(listOf(local, cloud)))

        val result = brain.generate(ModelRequest("personal request", DataSensitivity.PERSONAL))

        assertTrue(result.isFailure)
    }

    @Test
    fun failedLocalConfidentialRequestNeverFallsBackToCloud() = runBlocking {
        val local = StubProvider(
            "local", supportsPersonalData = true, isLocal = true, failureMessage = "local inference failed"
        )
        val cloud = StubProvider("cloud", supportsPersonalData = true)
        val brain = DeadshotBrain(modelRouter = ModelRouter(listOf(local, cloud)))

        val result = brain.generate(ModelRequest("confidential request", DataSensitivity.CONFIDENTIAL))

        assertTrue(result.isFailure)
        assertEquals(0, cloud.generateCalls)
    }

    @Test
    fun specialistReasoningUsesSelectedQwenInsteadOfFunctionGemmaToolRouter() = runBlocking {
        val functionGemma = StubProvider(
            "functiongemma", supportsPersonalData = true, isLocal = true,
            supportsGeneralReasoning = false
        )
        val qwen = StubProvider(
            "qwen-master", supportsPersonalData = true, isLocal = true,
            supportsGeneralReasoning = true
        )
        val brain = DeadshotBrain(modelRouter = ModelRouter(
            listOf(qwen, functionGemma), onlineAvailable = { false }
        ))

        val response = brain.generate(
            ModelRequest("Draft a research-backed story outline", DataSensitivity.PERSONAL),
            requireGeneralReasoning = true
        ).getOrThrow()

        assertEquals("qwen-master", response.providerId)
        assertEquals(1, qwen.generateCalls)
        assertEquals(0, functionGemma.generateCalls)
    }

    @Test
    fun specialistReasoningFailsClearlyWhenOnlyFunctionGemmaIsReady() = runBlocking {
        val functionGemma = StubProvider(
            "functiongemma", supportsPersonalData = true, isLocal = true,
            supportsGeneralReasoning = false
        )
        val brain = DeadshotBrain(modelRouter = ModelRouter(listOf(functionGemma)))

        val result = brain.generate(
            ModelRequest("Write a documentary script", DataSensitivity.PERSONAL),
            requireGeneralReasoning = true
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("general reasoning model"))
        assertEquals(0, functionGemma.generateCalls)
    }

    @Test
    fun duplicateProviderIdsAreRejected() {
        val router = ModelRouter()
        val first = StubProvider("duplicate", supportsPersonalData = false)
        val second = StubProvider("duplicate", supportsPersonalData = true)

        try {
            router.replaceProviders(listOf(first, second))
            throw AssertionError("Duplicate provider IDs should be rejected.")
        } catch (_: IllegalArgumentException) {
            // Expected fail-closed behavior.
        }
    }

    private class StubProvider(
        override val id: String,
        override val supportsPersonalData: Boolean,
        override val isLocal: Boolean = false,
        override val isReady: Boolean = true,
        override val supportsGeneralReasoning: Boolean = true,
        private val failureMessage: String? = null
    ) : ModelProvider {
        var generateCalls: Int = 0
            private set

        override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
            generateCalls += 1
            return failureMessage?.let { Result.failure(IllegalStateException(it)) }
                ?: Result.success(ModelResponse("stub response", id))
        }
    }
}
