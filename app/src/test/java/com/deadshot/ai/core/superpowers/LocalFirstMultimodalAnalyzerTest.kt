package com.deadshot.ai.core.superpowers

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalFirstMultimodalAnalyzerTest {
    private class FakeAnalyzer(
        override val remoteOnly: Boolean = false,
        private val action: suspend (List<String>, String) -> MultimodalAnalysis
    ) : MultimodalAnalyzer {
        var calls = 0
        override suspend fun analyze(references: List<String>, prompt: String): MultimodalAnalysis {
            calls++
            return action(references, prompt)
        }
    }

    @Test fun delegatesScreenAnalysisOnlyToLocalAnalyzer() = runBlocking {
        val local = FakeAnalyzer { refs, prompt ->
            assertEquals(listOf(LocalScreenOcrMultimodalAnalyzer.LIVE_SCREEN_REFERENCE), refs)
            assertEquals("Read screen text", prompt)
            MultimodalAnalysis("Local OCR result", mapOf("network" to "Local only"))
        }
        val analyzer = LocalFirstMultimodalAnalyzer(local)
        val result = analyzer.analyze(listOf(LocalScreenOcrMultimodalAnalyzer.LIVE_SCREEN_REFERENCE), "Read screen text")
        assertEquals("Local OCR result", result.summary)
        assertEquals(1, local.calls)
    }

    @Test fun propagatesLocalFailureWithoutRemoteFallback() = runBlocking {
        val local = FakeAnalyzer { _, _ -> throw IllegalStateException("Local OCR failed") }
        val analyzer = LocalFirstMultimodalAnalyzer(local)
        try {
            analyzer.analyze(listOf(LocalScreenOcrMultimodalAnalyzer.LIVE_SCREEN_REFERENCE), "Describe screen")
            throw AssertionError("Expected local analysis failure.")
        } catch (error: IllegalStateException) {
            assertEquals("Local OCR failed", error.message)
        }
    }
}
