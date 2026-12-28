package com.deadshot.ai.core.audio

/** Small platform-free playback flag shared with the microphone frame router. */
object AudioPlaybackState {
    @Volatile
    var isActive: Boolean = false
        private set

    fun update(active: Boolean) {
        isActive = active
    }
}

/**
 * Local speech gate used only while DEADSHOT is speaking. It requires sustained
 * microphone energy before interrupting TTS, reducing false triggers from single
 * clicks or short transients. It is not a speech recognizer.
 */
class PlaybackBargeInDetector(
    private val thresholdRms: Float = 0.025f,
    private val requiredFrames: Int = 3
) {
    private var consecutiveFrames = 0
    private var triggered = false

    init {
        require(thresholdRms > 0f && thresholdRms <= 1f)
        require(requiredFrames in 1..20)
    }

    @Synchronized
    fun detect(samples: FloatArray, sampleRate: Int): Boolean {
        if (triggered || sampleRate != 16_000 || samples.isEmpty()) return false
        var energy = 0.0
        samples.forEach { energy += it.toDouble() * it.toDouble() }
        val rms = kotlin.math.sqrt(energy / samples.size).toFloat()
        consecutiveFrames = if (rms >= thresholdRms) consecutiveFrames + 1 else 0
        if (consecutiveFrames < requiredFrames) return false
        triggered = true
        return true
    }

    @Synchronized
    fun reset() {
        consecutiveFrames = 0
        triggered = false
    }
}
