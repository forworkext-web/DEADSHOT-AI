package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.brain.ProviderMode
import com.deadshot.ai.core.device.LocalScreenOcrResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalScreenOcrMultimodalAnalyzerTest {
    @Test fun changedScreenAnalysisUsesOnlyLocalQwenAndWipesTheFrame() = kotlinx.coroutines.runBlocking {
        val frame = byteArrayOf(4, 5, 6)
        var capturedRequest: ModelRequest? = null
        var publishedText = ""
        val analyzer = LocalScreenOcrMultimodalAnalyzer(
            latestFrame = { frame },
            isSharing = { true },
            recognize = { LocalScreenOcrResult("বাংলা screen text", 92, "ben+eng") },
            generate = { request ->
                capturedRequest = request
                Result.success(ModelResponse("Local screen summary", LOCAL_PROVIDER))
            },
            publishOcr = { publishedText = it },
            frameCapturedAtEpochMillis = { System.currentTimeMillis() }
        )

        assertFalse(analyzer.remoteOnly)
        val result = analyzer.analyze(
            listOf(LocalScreenOcrMultimodalAnalyzer.LIVE_SCREEN_REFERENCE),
            "Summarize the current screen"
        )

        assertEquals("Local screen summary", result.summary)
        assertEquals("বাংলা screen text", publishedText)
        assertEquals(ProviderMode.LOCAL_ONLY, capturedRequest?.providerMode)
        assertEquals(DataSensitivity.PERSONAL, capturedRequest?.sensitivity)
        assertNull(capturedRequest?.image)
        assertArrayEquals(byteArrayOf(0, 0, 0), frame)
    }

    @Test fun nonTextScreenDoesNotSendAnEmptyRequestToAnyModel() = kotlinx.coroutines.runBlocking {
        var generated = false
        val analyzer = LocalScreenOcrMultimodalAnalyzer(
            latestFrame = { byteArrayOf(1, 2) },
            isSharing = { true },
            recognize = { LocalScreenOcrResult("", 0, "ben+eng") },
            generate = {
                generated = true
                Result.success(ModelResponse("should not run", LOCAL_PROVIDER))
            },
            frameCapturedAtEpochMillis = { System.currentTimeMillis() }
        )
        val result = analyzer.analyze(
            listOf(LocalScreenOcrMultimodalAnalyzer.LIVE_SCREEN_REFERENCE),
            "What is on screen?"
        )
        assertFalse(generated)
        assertTrue(result.summary.contains("does not infer non-text objects"))
    }

    private companion object {
        const val LOCAL_PROVIDER = "local-qwen3-1.7b"
    }
}
