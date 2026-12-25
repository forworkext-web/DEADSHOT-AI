package com.deadshot.ai.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class ItuTruePeakDetector48kTest {
    @Test
    fun polyphaseFirTracksA48KhzSinePeak() {
        val detector = ItuTruePeakDetector48k(channelCount = 1)
        var peak = 0f
        val amplitude = 0.5
        repeat(48_000) { frame ->
            val sample = (sin(2.0 * PI * 997.0 * frame / 48_000.0) * amplitude).toFloat()
            peak = maxOf(peak, detector.process(0, sample))
        }
        peak = maxOf(peak, detector.flush())
        assertTrue("FIR output must be finite", peak.isFinite())
        assertEquals(amplitude.toFloat(), peak, 0.015f)
    }

    @Test
    fun flushIsIdempotentAndRejectsFurtherSamples() {
        val detector = ItuTruePeakDetector48k(channelCount = 2)
        repeat(16) {
            detector.process(0, if (it == 8) 0.9f else 0f)
            detector.process(1, 0f)
        }
        assertTrue(detector.flush().isFinite())
        assertEquals(0f, detector.flush(), 0f)
        try {
            detector.process(0, 0f)
            throw AssertionError("A flushed detector must reject additional input.")
        } catch (expected: IllegalStateException) {
            // Expected: one detector instance represents one finite PCM stream.
        }
    }
}
