package com.deadshot.ai.core.audio

import java.util.Locale

/** Shared lock protecting stable Android system narrator identity across channels. */
internal object CreatorNarratorIdentityLock { val monitor = Any() }

/**
 * Migration guard for saved settings and older workflow payloads.
 * Tiny-Swara and Mithi Tiny are retired; all narration uses Android TextToSpeech.
 */
internal object CreatorNarrationEngineRouter {
    fun resolve(engineId: String, language: String): String? {
        val requested = engineId.trim().lowercase(Locale.ROOT)
        val lang = language.trim().lowercase(Locale.ROOT)
        require(lang.isNotBlank()) { "Narration language is missing." }
        return when (requested) {
            "auto", "android-platform" -> null
            "tiny-swara", "mithi-tiny" -> throw IllegalArgumentException(
                "The selected TTS engine has been retired. Choose Android system Text-to-Speech."
            )
            else -> throw IllegalArgumentException("Unknown narration engine: " + engineId)
        }
    }
}
