package com.deadshot.ai.core.providers

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiInteractionsProviderSecurityTest {
    @Test
    fun confidentialRequestIsRejectedBeforeAnyNetworkCallEvenWhenPersonalCloudIsEnabled() = runBlocking {
        val provider = GeminiInteractionsProvider(
            apiKey = { "test-api-key-never-used" },
            allowPersonalData = { true },
            modelId = { GeminiConfigurationStore.DEFAULT_MODEL }
        )

        val result = provider.generate(
            ModelRequest(
                prompt = "password reset code 123456",
                sensitivity = DataSensitivity.CONFIDENTIAL
            )
        )

        assertTrue(result.isFailure)
        assertEquals(
            "Confidential requests must remain on-device and cannot be sent to Gemini.",
            result.exceptionOrNull()?.message
        )
    }
}
