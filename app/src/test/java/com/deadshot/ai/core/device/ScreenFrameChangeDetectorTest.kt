package com.deadshot.ai.core.device

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenFrameChangeDetectorTest {
    @Test
    fun firstFrameTriggersAndIdenticalFramesAreIgnored() {
        val detector = ScreenFrameChangeDetector()
        val first = ByteArray(32 * 32) { 48 }

        assertTrue(detector.shouldAnalyzeSamples(first))
        assertFalse(detector.shouldAnalyzeSamples(first.copyOf()))
    }

    @Test
    fun insignificantNoiseIsIgnoredButAccumulatesAgainstLastAnalyzedFrame() {
        val detector = ScreenFrameChangeDetector()
        val baseline = ByteArray(32 * 32) { 80 }
        assertTrue(detector.shouldAnalyzeSamples(baseline))

        val smallChange = baseline.copyOf().apply {
            for (index in 0 until 5) this[index] = 120
        }
        assertFalse(detector.shouldAnalyzeSamples(smallChange))

        val accumulatedChange = baseline.copyOf().apply {
            for (index in 0 until 6) this[index] = 120
        }
        assertTrue(detector.shouldAnalyzeSamples(accumulatedChange))
        assertFalse(detector.shouldAnalyzeSamples(accumulatedChange.copyOf()))
    }

    @Test
    fun resetMakesTheNextFrameAFirstFrameAgain() {
        val detector = ScreenFrameChangeDetector()
        val frame = ByteArray(32 * 32) { 128 }
        assertTrue(detector.shouldAnalyzeSamples(frame))
        assertFalse(detector.shouldAnalyzeSamples(frame.copyOf()))

        detector.reset()

        assertTrue(detector.shouldAnalyzeSamples(frame.copyOf()))
    }

    @Test
    fun broadScreenChangeTriggersAnalysis() {
        val detector = ScreenFrameChangeDetector()
        val first = ByteArray(32 * 32) { 0 }
        val second = ByteArray(32 * 32) { 255 }

        assertTrue(detector.shouldAnalyzeSamples(first))
        assertTrue(detector.shouldAnalyzeSamples(second))
    }
}
