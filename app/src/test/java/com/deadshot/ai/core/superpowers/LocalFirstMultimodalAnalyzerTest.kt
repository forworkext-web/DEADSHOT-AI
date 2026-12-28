package com.deadshot.ai.core.superpowers

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalFirstMultimodalAnalyzerTest {
    private class FakeAnalyzer(
        override val remoteOnly: Boolean,
        private val action: suspend (List<String>, String) -> MultimodalAnalysis
    ) : MultimodalAnalyzer {
        var calls = 0
        override suspend fun analyze(references: List<String>, prompt: String): MultimodalAnalysis {
            calls++
            return action(references, prompt)
        }
    }

    private val refs = listOf(LocalScreenOcrMultimodalAnalyzer.LIVE_SCREEN_REFERENCE)

    @Test
    fun textQuestionUsesLocalAnalyzerWithoutCallingGemini() = runBlocking {
        val local = FakeAnalyzer(false) { _, _ -> MultimodalAnalysis("OCR says Settings", mapOf("vision" to "local")) }
        val remote = FakeAnalyzer(true) { _, _ -> MultimodalAnalysis("Gemini visual answer", emptyMap()) }
        val analyzer = LocalFirstMultimodalAnalyzer(local, remote) { true }

        val result = analyzer.analyze(refs, "Read the text on the screen.")

        assertEquals("OCR says Settings", result.summary)
        assertEquals(1, local.calls)
        assertEquals(0, remote.calls)
    }

    @Test
    fun visualQuestionRunsLocalFirstThenAddsGeminiAnalysis() = runBlocking {
        val order = mutableListOf<String>()
        val local = FakeAnalyzer(false) { _, _ ->
            order += "local"
            MultimodalAnalysis("OCR text: Settings", mapOf("vision" to "Tesseract"))
        }
        val remote = FakeAnalyzer(true) { _, _ ->
            order += "remote"
            MultimodalAnalysis("The blue button is at the top right.", mapOf("provider" to "Gemini"))
        }
        val analyzer = LocalFirstMultimodalAnalyzer(local, remote) { true }

        val result = analyzer.analyze(refs, "What color is the button and where should I tap?")

        assertEquals(listOf("local", "remote"), order)
        assertTrue(result.summary.contains("OCR text: Settings"))
        assertTrue(result.summary.contains("blue button"))
        assertTrue(result.modalityNotes["routing"].orEmpty().contains("Local analysis ran first"))
    }

    @Test
    fun localFailureFallsBackToVerifiedOnlineProvider() = runBlocking {
        val local = FakeAnalyzer(false) { _, _ -> throw IllegalStateException("Qwen is not ready") }
        val remote = FakeAnalyzer(true) { _, _ -> MultimodalAnalysis("Cloud visual result", emptyMap()) }
        val analyzer = LocalFirstMultimodalAnalyzer(local, remote) { true }

        val result = analyzer.analyze(refs, "Summarize this screen.")

        assertEquals("Cloud visual result", result.summary)
        assertTrue(result.modalityNotes["routing"].orEmpty().contains("Local-first execution failed"))
    }

    @Test
    fun unavailableRemoteProviderKeepsTheLocalResult() = runBlocking {
        val local = FakeAnalyzer(false) { _, _ -> MultimodalAnalysis("Local OCR result", emptyMap()) }
        val remote = FakeAnalyzer(true) { _, _ -> error("must not run") }
        val analyzer = LocalFirstMultimodalAnalyzer(local, remote) { false }

        val result = analyzer.analyze(refs, "Describe the button layout.")

        assertEquals("Local OCR result", result.summary)
        assertEquals(0, remote.calls)
    }

    @Test
    fun remoteFailureDoesNotDiscardSuccessfulLocalAnalysis() = runBlocking {
        val local = FakeAnalyzer(false) { _, _ -> MultimodalAnalysis("Local OCR result", emptyMap()) }
        val remote = FakeAnalyzer(true) { _, _ -> throw IllegalStateException("Gemini timeout") }
        val analyzer = LocalFirstMultimodalAnalyzer(local, remote) { true }

        val result = analyzer.analyze(refs, "Describe the button layout.")

        assertEquals("Local OCR result", result.summary)
        assertTrue(result.modalityNotes["remote_fallback"].orEmpty().contains("local result was retained"))
    }

    @Test
    fun blankOcrResultTriggersOnlineVisualFallback() = runBlocking {
        val local = FakeAnalyzer(false) { _, _ ->
            MultimodalAnalysis("No readable Bengali or English text was detected.", emptyMap())
        }
        val remote = FakeAnalyzer(true) { _, _ -> MultimodalAnalysis("A settings screen with three icons is visible.", emptyMap()) }
        val analyzer = LocalFirstMultimodalAnalyzer(local, remote) { true }

        val result = analyzer.analyze(refs, "Read the visible text.")

        assertTrue(result.summary.contains("settings screen"))
        assertEquals(1, remote.calls)
    }

    @Test
    fun localFailureAndUnavailableRemotePreserveLocalFailure() = runBlocking {
        val local = FakeAnalyzer(false) { _, _ -> throw IllegalStateException("Local OCR failed") }
        val remote = FakeAnalyzer(true) { _, _ -> error("must not run") }
        val analyzer = LocalFirstMultimodalAnalyzer(local, remote) { false }

        try {
            analyzer.analyze(refs, "Describe the screen.")
            throw AssertionError("Expected the local failure.")
        } catch (error: IllegalStateException) {
            assertEquals("Local OCR failed", error.message)
        }
        assertFalse(remote.calls > 0)
    }
}
