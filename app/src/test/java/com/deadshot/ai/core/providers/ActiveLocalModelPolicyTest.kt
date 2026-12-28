package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ActiveLocalModelPolicyTest {

    @Test
    fun qwen3IsAcceptedAsTheOnlyActiveLocalBrain() {
        val qwen = StubProvider(ActiveLocalModelPolicy.ACTIVE_LOCAL_PROVIDER_ID, isLocal = true)

        val accepted = ActiveLocalModelPolicy.validate(listOf(qwen))

        assertEquals(listOf(ActiveLocalModelPolicy.ACTIVE_LOCAL_PROVIDER_ID), accepted.map { it.id })
    }

    @Test
    fun functionGemmaCannotBeRegisteredAsTheActiveLocalBrain() {
        val functionGemma = StubProvider("local-functiongemma-270m", isLocal = true)

        assertThrows(IllegalArgumentException::class.java) {
            ActiveLocalModelPolicy.validate(listOf(functionGemma))
        }
    }

    @Test
    fun aSecondLocalModelIsRejectedEvenWhenQwenIsPresent() {
        val qwen = StubProvider(ActiveLocalModelPolicy.ACTIVE_LOCAL_PROVIDER_ID, isLocal = true)
        val otherLocal = StubProvider("local-secondary-model", isLocal = true)

        assertThrows(IllegalArgumentException::class.java) {
            ActiveLocalModelPolicy.validate(listOf(qwen, otherLocal))
        }
    }

    @Test
    fun anAbsentLocalMasterBrainIsRejected() {
        val cloud = StubProvider("google-gemini-interactions", isLocal = false)

        assertThrows(IllegalArgumentException::class.java) {
            ActiveLocalModelPolicy.validate(listOf(cloud))
        }
    }

    @Test
    fun optionalGeminiCloudProviderDoesNotViolateTheSingleLocalModelPolicy() {
        val qwen = StubProvider(ActiveLocalModelPolicy.ACTIVE_LOCAL_PROVIDER_ID, isLocal = true)
        val gemini = StubProvider("google-gemini-interactions", isLocal = false)

        val accepted = ActiveLocalModelPolicy.validate(listOf(qwen, gemini))

        assertEquals(
            listOf("local-qwen3-1.7b", "google-gemini-interactions"),
            accepted.map { it.id }
        )
    }

    private class StubProvider(
        override val id: String,
        override val isLocal: Boolean
    ) : ModelProvider {
        override val isReady: Boolean = true
        override val supportsPersonalData: Boolean = isLocal
        override val supportsImages: Boolean = false

        override suspend fun generate(request: ModelRequest): Result<ModelResponse> =
            Result.success(ModelResponse("test", id))
    }
}
