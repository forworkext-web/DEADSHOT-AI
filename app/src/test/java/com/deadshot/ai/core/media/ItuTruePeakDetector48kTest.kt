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
    fun syntheticEbuTech3341TruePeakCases15To19MeetPublishedTolerance() {
        // Synthetic equivalents of EBU Tech 3341 (2023), Table 1, cases 15-19.
        // Only the published signal definitions/tolerances are used; no EBU test
        // audio files are bundled or redistributed.
        val cases = listOf(
            Triple(12_000.0, 0.50, 0.0) to -6.0,
            Triple(12_000.0, 0.50, PI / 4.0) to -6.0,
            Triple(8_000.0, 0.50, PI / 3.0) to -6.0,
            Triple(6_000.0, 0.50, 3.0 * PI / 8.0) to -6.0,
            Triple(12_000.0, 1.41, PI / 4.0) to 3.0
        )
        cases.forEachIndexed { index, (signal, expectedDbtp) ->
            val measured = measureSteadyToneDbtp(
                frequencyHz = signal.first,
                amplitude = signal.second,
                phaseRadians = signal.third
            )
            val lower = expectedDbtp - 0.4
            val upper = expectedDbtp + 0.2
            assertTrue(
                "EBU Tech 3341 case ${index + 15}: measured ${measured} dBTP outside [${lower}, ${upper}]",
                measured in lower..upper
            )
        }
    }

    private fun measureSteadyToneDbtp(
        frequencyHz: Double,
        amplitude: Double,
        phaseRadians: Double
    ): Double {
        val detector = ItuTruePeakDetector48k(channelCount = 2)
        var peak = 0f
        // Prime the 12-sample FIR history with the periodic signal so file-edge
        // zero-padding transients are not mistaken for the steady-state test tone.
        for (frame in -12 until 48_000) {
            val sample = (sin(2.0 * PI * frequencyHz * frame / 48_000.0 + phaseRadians) * amplitude).toFloat()
            val left = detector.process(0, sample)
            val right = detector.process(1, sample)
            if (frame >= 0) peak = maxOf(peak, left, right)
        }
        return 20.0 * kotlin.math.log10(peak.toDouble())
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
