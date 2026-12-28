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
        val capturedAt = System.currentTimeMillis()
        val analyzer = LocalScreenOcrMultimodalAnalyzer(
            latestFrame = { frame },
            isSharing = { true },
            recognize = { LocalScreenOcrResult("বাংলা screen text", 92, "ben+eng") },
            generate = { request ->
                capturedRequest = request
                Result.success(ModelResponse("Local screen summary", LOCAL_PROVIDER))
            },
            publishOcr = { result, _ -> publishedText = result.text },
            frameCapturedAtEpochMillis = { capturedAt },
            lastChangedFrameCapturedAtEpochMillis = { capturedAt }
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

    @Test fun changedFrameWorkerOcrIsReusedWithoutDecodingTheFrameAgain() = kotlinx.coroutines.runBlocking {
        val capturedAt = System.currentTimeMillis()
        var recognizedAgain = false
        var frameRequested = false
        var capturedRequest: ModelRequest? = null
        val analyzer = LocalScreenOcrMultimodalAnalyzer(
            latestFrame = {
                frameRequested = true
                null
            },
            isSharing = { true },
            recognize = {
                recognizedAgain = true
                LocalScreenOcrResult("should not be used", 0, "ben+eng")
            },
            generate = { request ->
                capturedRequest = request
                Result.success(ModelResponse("Cached OCR summary", LOCAL_PROVIDER))
            },
            frameCapturedAtEpochMillis = { capturedAt },
            latestOcrResult = { LocalScreenOcrResult("cached changed-frame text", 91, "ben+eng") },
            latestOcrFrameCapturedAtEpochMillis = { capturedAt },
            lastChangedFrameCapturedAtEpochMillis = { capturedAt }
        )

        val result = analyzer.analyze(
            listOf(LocalScreenOcrMultimodalAnalyzer.LIVE_SCREEN_REFERENCE),
            "Summarize this screen"
        )

        assertEquals("Cached OCR summary", result.summary)
        assertTrue(result.modalityNotes["ocr_reuse"] == "changed-frame cache")
        assertTrue(capturedRequest?.prompt?.contains("cached changed-frame text") == true)
        assertFalse(recognizedAgain)
        assertFalse(frameRequested)
    }

    @Test fun screenChangeDuringQwenReasoningDiscardsTheStaleAnswer() = kotlinx.coroutines.runBlocking {
        val frame = byteArrayOf(7, 8, 9)
        val capturedAt = System.currentTimeMillis()
        var changedAt = capturedAt
        val analyzer = LocalScreenOcrMultimodalAnalyzer(
            latestFrame = { frame },
            isSharing = { true },
            recognize = { LocalScreenOcrResult("first screen", 90, "eng") },
            generate = {
                changedAt = capturedAt + 1
                Result.success(ModelResponse("stale answer", LOCAL_PROVIDER))
            },
            frameCapturedAtEpochMillis = { capturedAt },
            lastChangedFrameCapturedAtEpochMillis = { changedAt }
        )

        val result = runCatching {
            analyzer.analyze(
                listOf(LocalScreenOcrMultimodalAnalyzer.LIVE_SCREEN_REFERENCE),
                "Summarize"
            )
        }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("screen changed while local reasoning"))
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
