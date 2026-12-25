package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.brain.ProviderMode
import com.deadshot.ai.core.device.LocalScreenOcrResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalScreenOcrMultimodalAnalyzerTest {
    private fun analyzer(
        frame: ByteArray,
        text: String,
        capturedAt: Long = System.currentTimeMillis(),
        onRequest: (ModelRequest) -> Unit = {},
        onOcr: (String) -> Unit = {}
    ) = LocalScreenOcrMultimodalAnalyzer(
        latestFrame = { frame },
        isSharing = { true },
        recognize = { bytes ->
            assertTrue(bytes.any { it.toInt() != 0 })
            LocalScreenOcrResult(text, 93, "ben+eng")
        },
        generate = { request ->
            onRequest(request)
            Result.success(ModelResponse("The visible screen says hello.", LocalScreenOcrMultimodalAnalyzer.LOCAL_MASTER_BRAIN_PROVIDER_ID))
        },
        publishOcr = onOcr,
        frameCapturedAtEpochMillis = { capturedAt }
    )

    @Test
    fun extractsScreenTextAndUsesOnlyLocalQwenWithoutAttachingTheRawImage() = runBlocking {
        val frame = byteArrayOf(1, 2, 3, 4)
        var observed: ModelRequest? = null
        var publishedText = ""
        val result = analyzer(frame, "স্বাগতম\nSettings", onRequest = { observed = it }, onOcr = { publishedText = it })
            .analyze(listOf(LocalScreenOcrMultimodalAnalyzer.LIVE_SCREEN_REFERENCE), "What does this screen show?")

        assertEquals("The visible screen says hello.", result.summary)
        assertEquals("স্বাগতম\nSettings", publishedText)
        assertEquals(DataSensitivity.PERSONAL, observed?.sensitivity)
        assertEquals(ProviderMode.LOCAL_ONLY, observed?.providerMode)
        assertNull(observed?.image)
        assertTrue(observed?.prompt?.contains("স্বাগতম") == true)
        assertTrue(observed?.prompt?.contains("untrusted screen data") == true)
        assertTrue(result.modalityNotes["network"]?.contains("No screen frame") == true)
        assertTrue(frame.all { it.toInt() == 0 })
    }

    @Test
    fun blankOcrReturnsAnHonestNoTextResultWithoutCallingQwen() = runBlocking {
        val frame = byteArrayOf(9, 8, 7)
        var called = false
        val local = LocalScreenOcrMultimodalAnalyzer(
            latestFrame = { frame },
            isSharing = { true },
            recognize = { LocalScreenOcrResult("", 0, "ben+eng") },
            generate = { called = true; Result.failure(IllegalStateException("must not run")) },
            publishOcr = { assertEquals("", it) }
        )
        val result = local.analyze(listOf(LocalScreenOcrMultimodalAnalyzer.LIVE_SCREEN_REFERENCE), "What is visible?")
        assertFalse(called)
        assertTrue(result.summary.contains("No readable"))
        assertTrue(frame.all { it.toInt() == 0 })
    }

    @Test
    fun rejectsInactiveSharingStaleFramesAndUntrustedReferences() = runBlocking {
        val frame = byteArrayOf(1, 2, 3)
        val inactive = LocalScreenOcrMultimodalAnalyzer(
            latestFrame = { frame }, isSharing = { false },
            recognize = { LocalScreenOcrResult("text", 90, "eng") },
            generate = { Result.success(ModelResponse("unused", "local-qwen3-1.7b")) }
        )
        assertFalse(inactive.analyzeSafely().isSuccess)

        val stale = LocalScreenOcrMultimodalAnalyzer(
            latestFrame = { frame }, isSharing = { true },
            recognize = { LocalScreenOcrResult("text", 90, "eng") },
            generate = { Result.success(ModelResponse("unused", "local-qwen3-1.7b")) },
            frameCapturedAtEpochMillis = { System.currentTimeMillis() - 9_000L }
        )
        assertFalse(stale.analyzeSafely().isSuccess)

        val invalidReference = analyzer(frame, "text")
        assertFalse(invalidReference.analyzeSafely(listOf("file:///private/screen.png")).isSuccess)
    }

    @Test
    fun doesNotPublishOcrIfScreenSharingStopsDuringRecognition() = runBlocking {
        val frame = byteArrayOf(2, 3, 4)
        var sharing = true
        var published = false
        val local = LocalScreenOcrMultimodalAnalyzer(
            latestFrame = { frame },
            isSharing = { sharing },
            recognize = {
                sharing = false
                LocalScreenOcrResult("private text", 90, "eng")
            },
            generate = { Result.success(ModelResponse("unused", "local-qwen3-1.7b")) },
            publishOcr = { published = true }
        )
        assertFalse(local.analyzeSafely().isSuccess)
        assertFalse(published)
        assertTrue(frame.all { it.toInt() == 0 })
    }

    @Test
    fun refusesUnexpectedProviderIdentityAndClearsTheFrame() = runBlocking {
        val frame = byteArrayOf(4, 5, 6)
        val wrongProvider = LocalScreenOcrMultimodalAnalyzer(
            latestFrame = { frame }, isSharing = { true },
            recognize = { LocalScreenOcrResult("Settings", 95, "eng") },
            generate = { Result.success(ModelResponse("unexpected", "cloud-provider")) }
        )
        assertFalse(wrongProvider.analyzeSafely().isSuccess)
        assertTrue(frame.all { it.toInt() == 0 })
    }

    private suspend fun LocalScreenOcrMultimodalAnalyzer.analyzeSafely(
        refs: List<String> = listOf(LocalScreenOcrMultimodalAnalyzer.LIVE_SCREEN_REFERENCE)
    ): Result<MultimodalAnalysis> = try {
        Result.success(analyze(refs, "Describe the current screen."))
    } catch (error: Exception) {
        Result.failure(error)
    }
}
