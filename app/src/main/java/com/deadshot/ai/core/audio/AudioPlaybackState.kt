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
