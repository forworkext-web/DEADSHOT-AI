package com.deadshot.ai.core.audio

/**
 * Expressive delivery controls shared by offline narration backends.
 * Neural engines that expose prosody inputs use pitch shift/range; other engines
 * receive the same emotional pacing and pitch direction where supported.
 */
enum class NarrationEmotion(
    val speedMultiplier: Float,
    val pitchMultiplier: Float,
    val pitchShift: Float,
    val pitchRange: Float
) {
    CINEMATIC(0.96f, 1.02f, 0.04f, 1.08f),
    NEUTRAL(1.00f, 1.00f, 0.00f, 1.00f),
    WARM(0.94f, 1.03f, 0.04f, 1.05f),
    CURIOUS(0.98f, 1.08f, 0.12f, 1.16f),
    SUSPENSEFUL(0.88f, 0.94f, -0.08f, 0.86f),
    INSPIRING(1.02f, 1.08f, 0.10f, 1.20f),
    SOMBER(0.90f, 0.92f, -0.12f, 0.86f),
    URGENT(1.12f, 1.04f, 0.06f, 1.14f),
    CALM(0.88f, 0.98f, 0.00f, 0.90f);

    companion object {
        fun parse(value: String?): NarrationEmotion {
            val normalized = value.orEmpty().trim().uppercase()
                .replace('-', '_').replace(' ', '_')
            return values().firstOrNull { it.name == normalized } ?: CINEMATIC
        }
    }
}
