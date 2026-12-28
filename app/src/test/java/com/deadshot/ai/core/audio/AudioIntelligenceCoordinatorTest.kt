package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioIntelligenceCoordinatorTest {
    private class Counter : AudioFrameProcessor {
        var frames = 0
        override fun onAudioFrame(samples: FloatArray, sampleRate: Int) { frames++ }
    }

    @Test fun bargeInDetectorRequiresSustainedSpeechEnergy() {
        val detector = PlaybackBargeInDetector(thresholdRms = 0.02f, requiredFrames = 3)
        val speech = FloatArray(1_600) { 0.08f }
        val silence = FloatArray(1_600)
        assertEquals(false, detector.detect(speech, 16_000))
        assertEquals(false, detector.detect(silence, 16_000))
        assertEquals(false, detector.detect(speech, 16_000))
        assertEquals(false, detector.detect(speech, 16_000))
        assertEquals(true, detector.detect(speech, 16_000))
        assertEquals(false, detector.detect(speech, 16_000))
        detector.reset()
        assertEquals(false, detector.detect(speech, 8_000))
        assertEquals(false, detector.detect(speech, 16_000))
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
