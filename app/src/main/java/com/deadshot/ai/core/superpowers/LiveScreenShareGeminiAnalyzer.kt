package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelImage
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.brain.ProviderMode

/**
 * Narrow, explicit bridge from the active Android screen-share session to Gemini.
 *
 * It accepts one synthetic reference only, never a filesystem/network URI. The
 * host context factory and this adapter both verify the active Android
 * MediaProjection session and the owner's per-session cloud consent before one
 * current in-memory frame can leave the phone.
 */
class LiveScreenShareGeminiAnalyzer(
    private val latestFrame: () -> ByteArray?,
    private val isSharing: () -> Boolean,
    private val cloudConsent: () -> Boolean,
    private val generate: suspend (ModelRequest) -> Result<ModelResponse>,
    private val frameCapturedAtEpochMillis: () -> Long? = { System.currentTimeMillis() }
) : MultimodalAnalyzer {
    override val remoteOnly: Boolean = true

    override suspend fun analyze(references: List<String>, prompt: String): MultimodalAnalysis {
        require(references == listOf(LIVE_SCREEN_REFERENCE)) {
            "Only the active owner-shared Android screen can be analyzed by this adapter."
        }
        require(prompt.isNotBlank() && prompt.length <= MAX_PROMPT_CHARS) {
            "A non-empty visual question of at most $MAX_PROMPT_CHARS characters is required."
        }
        check(isSharing()) { "The Android screen-sharing session is not active." }
        check(cloudConsent()) { "The owner has not enabled Gemini visual understanding for this screen-sharing session." }

        val frameTimestamp = frameCapturedAtEpochMillis()
            ?: throw IllegalStateException("The live screen has not produced a frame yet. Wait for the first frame and retry.")
        val frameAgeMillis = System.currentTimeMillis() - frameTimestamp
        check(frameAgeMillis in 0L..MAX_FRAME_AGE_MILLIS) {
            "The latest screen frame is stale. Wait for a fresh frame before visual analysis."
        }
        val frame = latestFrame()
            ?: throw IllegalStateException("No live screen frame is available yet. Wait for the first frame and retry.")
        try {
            require(frame.isNotEmpty() && frame.size <= ModelImage.MAX_BYTES) {
                "The current screen frame is empty or exceeds the 2 MiB image limit."
            }
            check(isSharing() && cloudConsent()) {
                "Screen sharing or owner visual consent ended before the frame could be sent."
            }
            val request = ModelRequest(
                prompt = buildString {
                    appendLine("Analyze the attached owner-shared Android screen image.")
                    appendLine("Answer only from visible evidence. Distinguish uncertain details from what is clear.")
                    appendLine("Do not request or perform device actions; provide explanations and safe next-step suggestions only.")
                    appendLine("OWNER QUESTION: $prompt")
                },
                sensitivity = DataSensitivity.PERSONAL,
                image = ModelImage("image/jpeg", frame),
                providerMode = ProviderMode.CLOUD_ONLY
            )
            val response = generate(request).getOrThrow()
            require(response.providerId == GEMINI_PROVIDER_ID) {
                "Screen visual analysis did not complete through the explicitly selected Gemini provider."
            }
            return MultimodalAnalysis(
                summary = response.text,
                modalityNotes = mapOf(
                    "source" to "Owner-consented live Android screen",
                    "provider" to "Gemini cloud vision",
                    "capture" to "One current in-memory JPEG frame; no continuous cloud video stream",
                    "retention" to "Gemini Interactions request uses store=false"
                )
            )
        } finally {
            frame.fill(0)
        }
    }

    companion object {
        const val LIVE_SCREEN_REFERENCE = "deadshot://live-screen"
        const val GEMINI_PROVIDER_ID = "google-gemini-interactions"
        private const val MAX_PROMPT_CHARS = 2_000
        private const val MAX_FRAME_AGE_MILLIS = 8_000L
    }
}
