package com.deadshot.ai.core.superpowers

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalScreenAndFileMultimodalAnalyzerTest {
    private class FakeAnalyzer(private val label: String) : MultimodalAnalyzer {
        var calls = 0
        override val remoteOnly: Boolean = false
        override suspend fun analyze(references: List<String>, prompt: String): MultimodalAnalysis {
            calls++
            return MultimodalAnalysis(label, mapOf("route" to label))
        }
    }

    @Test fun liveScreenReferenceUsesExistingScreenAnalyzer() = runBlocking {
        val screen = FakeAnalyzer("screen")
        val files = FakeAnalyzer("files")
        val router = LocalScreenAndFileMultimodalAnalyzer(screen, files)

        val result = router.analyze(listOf(LocalScreenOcrMultimodalAnalyzer.LIVE_SCREEN_REFERENCE), "What is on screen?")

        assertEquals("screen", result.summary)
        assertEquals(1, screen.calls)
        assertEquals(0, files.calls)
    }

    @Test fun selectedContentUrisUseFileAnalyzer() = runBlocking {
        val screen = FakeAnalyzer("screen")
        val files = FakeAnalyzer("files")
        val router = LocalScreenAndFileMultimodalAnalyzer(screen, files)

        val result = router.analyze(
            listOf("content://com.android.providers.downloads.documents/document/42"),
            "Summarize this file"
        )

        assertEquals("files", result.summary)
        assertEquals(0, screen.calls)
        assertEquals(1, files.calls)
    }
}
