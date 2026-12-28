package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.brain.ProviderMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveScreenShareGeminiAnalyzerTest {
    @Test
    fun rejectsAnyReferenceOtherThanTheHostLiveScreenHandle() = runBlocking {
        val analyzer = analyzer()
        try {
            analyzer.analyze(listOf("file:///private/photo.jpg"), "Describe this.")
            throw AssertionError("Expected an arbitrary reference to be rejected.")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains("Only the active owner-shared"))
        }
    }

    @Test
    fun refusesWhenScreenSharingHasStopped() = runBlocking {
        val analyzer = analyzer(isSharing = false)
        try {
            analyzer.analyze(listOf(LiveScreenShareGeminiAnalyzer.LIVE_SCREEN_REFERENCE), "Describe this.")
            throw AssertionError("Expected inactive sharing to be rejected.")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("not active"))
        }
    }

    @Test
    fun activeScreenShareStillRequiresExplicitCloudVisionConsent() = runBlocking {
        val analyzer = analyzer(cloudConsent = false)
        try {
            analyzer.analyze(
                listOf(LiveScreenShareGeminiAnalyzer.LIVE_SCREEN_REFERENCE),
                "Describe the shared screen."
            )
            throw AssertionError("Expected cloud vision without consent to be rejected.")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("has not enabled Gemini visual"))
        }
    }

    @Test
    fun ownerConsentAllowsOneFrameVisualAnalysis() = runBlocking {
        val result = analyzer(cloudConsent = true).analyze(
            listOf(LiveScreenShareGeminiAnalyzer.LIVE_SCREEN_REFERENCE),
            "Describe the shared screen."
        )
        assertEquals("visual result", result.summary)
    }

    @Test
    fun rejectsAStaleScreenFrameBeforeCallingGemini() = runBlocking {
        var invoked = false
        val analyzer = LiveScreenShareGeminiAnalyzer(
            latestFrame = { byteArrayOf(1, 2, 3) },
            isSharing = { true },
            cloudConsent = { true },
            generate = {
                invoked = true
                Result.success(ModelResponse("unexpected", LiveScreenShareGeminiAnalyzer.GEMINI_PROVIDER_ID))
            },
            frameCapturedAtEpochMillis = { System.currentTimeMillis() - 9_000L }
        )
        try {
            analyzer.analyze(
                listOf(LiveScreenShareGeminiAnalyzer.LIVE_SCREEN_REFERENCE),
                "Describe the screen."
            )
            throw AssertionError("Expected a stale frame to be rejected.")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("stale"))
        }
        assertFalse(invoked)
    }

    @Test
    fun sendsOneCurrentFrameToGeminiOnlyAndWipesTheCopiedFrame() = runBlocking {
        val sourceFrame = byteArrayOf(9, 8, 7, 6)
        var capturedRequest: ModelRequest? = null
        val analyzer = LiveScreenShareGeminiAnalyzer(
            latestFrame = { sourceFrame.copyOf() },
            isSharing = { true },
            cloudConsent = { true },
            generate = { request ->
                capturedRequest = request
                Result.success(
                    ModelResponse("The screen shows a settings panel.", LiveScreenShareGeminiAnalyzer.GEMINI_PROVIDER_ID)
                )
            }
        )

        val result = analyzer.analyze(
            listOf(LiveScreenShareGeminiAnalyzer.LIVE_SCREEN_REFERENCE),
            "Which control should I tap?"
        )

        assertEquals("The screen shows a settings panel.", result.summary)
        val request = requireNotNull(capturedRequest)
        assertEquals(DataSensitivity.PERSONAL, request.sensitivity)
        assertEquals(ProviderMode.CLOUD_ONLY, request.providerMode)
        assertEquals("image/jpeg", request.image?.mimeType)
        assertArrayEquals(byteArrayOf(9, 8, 7, 6), sourceFrame)
        assertEquals(0, requireNotNull(request.image).bytes.sumOf { it.toInt() })
        assertTrue(result.modalityNotes["capture"].orEmpty().contains("no continuous cloud video stream"))
    }

    private fun analyzer(
        isSharing: Boolean = true,
        cloudConsent: Boolean = true
    ) = LiveScreenShareGeminiAnalyzer(
        latestFrame = { byteArrayOf(1, 2, 3) },
        isSharing = { isSharing },
        cloudConsent = { cloudConsent },
        generate = {
            Result.success(ModelResponse("visual result", LiveScreenShareGeminiAnalyzer.GEMINI_PROVIDER_ID))
        }
    )
}
