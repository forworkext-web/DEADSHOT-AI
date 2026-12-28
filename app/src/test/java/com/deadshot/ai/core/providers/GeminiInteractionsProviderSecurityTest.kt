package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiInteractionsProviderSecurityTest {
    @Test
    fun confidentialRequestPassesCloudPolicyBeforeInvalidModelConfigurationStopsIt() = runBlocking {
        val provider = GeminiInteractionsProvider(
            apiKey = { "test-api-key-never-used" },
            allowPersonalData = { true },
            modelId = { "invalid model id" }
        )

        val result = provider.generate(
            ModelRequest(
                prompt = "password reset code 123456",
                sensitivity = DataSensitivity.CONFIDENTIAL
            )
        )

        assertTrue(result.isFailure)
        assertEquals(
            "Gemini model ID is invalid.",
            result.exceptionOrNull()?.message
        )
    }

    @Test
    fun confidentialRequestIsRejectedWhenSensitiveCloudPolicyIsDisabled() = runBlocking {
        val provider = GeminiInteractionsProvider(
            apiKey = { "test-api-key-never-used" },
            allowPersonalData = { false },
            modelId = { "invalid model id" }
        )

        val result = provider.generate(
            ModelRequest(
                prompt = "private user content",
                sensitivity = DataSensitivity.CONFIDENTIAL
            )
        )

        assertTrue(result.isFailure)
        assertEquals(
            "A configured Gemini API key is required for sensitive cloud requests.",
            result.exceptionOrNull()?.message
        )
    }

}
