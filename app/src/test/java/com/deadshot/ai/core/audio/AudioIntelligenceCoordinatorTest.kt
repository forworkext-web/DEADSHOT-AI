package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioIntelligenceCoordinatorTest {
    private class Counter : AudioFrameProcessor {
        var frames = 0
        override fun onAudioFrame(samples: FloatArray, sampleRate: Int) { frames++ }
    }

    @Test fun continuousConversationRoutesFramesToVadWithoutRepeatedWakeWord() {
        val wake = Counter()
        val vad = Counter()
        val coordinator = AudioIntelligenceCoordinator(
            wakeWordProcessor = wake,
            commandVadProcessor = vad,
            environmentProcessor = null,
            onWakeWord = {},
            continuousConversationEnabled = { true }
        )
        try {
            coordinator.onAudioFrame(floatArrayOf(0.1f), 16_000)
            coordinator.onAudioFrame(floatArrayOf(0.1f), 16_000)
            assertEquals(0, wake.frames)
            assertEquals(2, vad.frames)
        } finally {
            coordinator.close()
        }
    }

    @Test fun wakeStandbyUsesKeywordSpotterAndOnlyRoutesVadAfterWake() {
        val wake = Counter()
        val vad = Counter()
        val coordinator = AudioIntelligenceCoordinator(
            wakeWordProcessor = wake,
            commandVadProcessor = vad,
            environmentProcessor = null,
            onWakeWord = {},
            continuousConversationEnabled = { false }
        )
        try {
            coordinator.onAudioFrame(floatArrayOf(0.1f), 16_000)
            assertEquals(1, wake.frames)
            assertEquals(0, vad.frames)
            coordinator.onWakeWordDetected("deadshot")
            coordinator.onAudioFrame(floatArrayOf(0.1f), 16_000)
            assertEquals(1, vad.frames)
            coordinator.finishCommand()
            coordinator.onAudioFrame(floatArrayOf(0.1f), 16_000)
            assertEquals(2, wake.frames)
        } finally {
            coordinator.close()
        }
    }
}
