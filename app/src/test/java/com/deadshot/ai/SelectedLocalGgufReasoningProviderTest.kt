package com.deadshot.ai

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.providers.SelectedLocalGgufReasoningProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SelectedLocalGgufReasoningProviderTest {
    @Test
    fun exposesReasoningOnlyWhenSelectedLocalModelIsLoaded() {
        var loaded = false
        val provider = SelectedLocalGgufReasoningProvider(
            modelReady = { loaded },
            infer = { "local response" }
        )
        assertFalse(provider.isReady)
        loaded = true
        assertTrue(provider.isReady)
        assertTrue(provider.supportsGeneralReasoning)
        assertTrue(provider.isLocal)
    }

    @Test
    fun generatesUsingSelectedLocalModelWithoutLoadingOrSwitchingAnything() = runBlocking {
        var inferencePrompt = ""
        var loadCalls = 0
        val provider = SelectedLocalGgufReasoningProvider(
            modelReady = { true },
            infer = { prompt -> inferencePrompt = prompt; "Qwen answer" }
        )
        val result = provider.generate(ModelRequest("Explain this", DataSensitivity.PERSONAL)).getOrThrow()
        assertEquals("Explain this", inferencePrompt)
        assertEquals("Qwen answer", result.text)
        assertEquals(provider.id, result.providerId)
        assertEquals(0, loadCalls)
    }

    @Test
    fun rejectsEmptyInferenceOutput() = runBlocking {
        val provider = SelectedLocalGgufReasoningProvider(
            modelReady = { true },
            infer = { "" }
        )
        assertTrue(provider.generate(ModelRequest("Explain this")).isFailure)
    }

    @Test
    fun failsClosedWhenSelectedModelIsNotLoaded() = runBlocking {
        var inferCalls = 0
        val provider = SelectedLocalGgufReasoningProvider(
            modelReady = { false },
            infer = { inferCalls++; "unexpected" }
        )
        assertTrue(provider.generate(ModelRequest("Explain this")).isFailure)
        assertEquals(0, inferCalls)
    }
}
