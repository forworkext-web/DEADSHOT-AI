package com.deadshot.ai.core.audio

/**
 * Independent documentary/video narration port.
 *
 * This interface is deliberately separate from DEADSHOT assistant speech (Libra).
 * A production Textor adapter must implement this port; the Android platform TTS
 * adapter is only a compatibility fallback and must never be advertised as Textor.
 */
interface CreatorVoiceoverEngine {
    suspend fun generate(
        projectId: String,
        script: String,
        languageTag: String = "en-US",
        channelId: String = "default"
    ): CreatorNarrationResult
}
