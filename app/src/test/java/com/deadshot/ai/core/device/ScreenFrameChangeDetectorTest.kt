package com.deadshot.ai.core.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenFrameChangeDetectorTest {
    @Test fun firstFrameIsAlwaysDispatched() {
        val detector = ScreenFrameChangeDetector(fingerprint = { 0x00L })
        val result = detector.evaluate(byteArrayOf(1), 10L)
        assertTrue(result.changed)
        assertEquals(ScreenFrameChangeReason.INITIAL_FRAME, result.reason)
    }

    @Test fun similarFramesAreSuppressed() {
        val fingerprints = ArrayDeque(listOf(0x00L, 0x03L))
        val detector = ScreenFrameChangeDetector(thresholdBits = 4, fingerprint = { fingerprints.removeFirst() })
        detector.evaluate(byteArrayOf(1), 10L)
        val result = detector.evaluate(byteArrayOf(2), 20L)
        assertFalse(result.changed)
        assertEquals(2, result.differenceBits)
    }

    @Test fun materiallyChangedFrameIsDispatched() {
        val fingerprints = ArrayDeque(listOf(0x00L, 0x3fL))
        val detector = ScreenFrameChangeDetector(thresholdBits = 4, fingerprint = { fingerprints.removeFirst() })
        detector.evaluate(byteArrayOf(1), 10L)
        val result = detector.evaluate(byteArrayOf(2), 20L)
        assertTrue(result.changed)
        assertEquals(6, result.differenceBits)
        assertEquals(ScreenFrameChangeReason.CONTENT_CHANGED, result.reason)
    }

    @Test fun fingerprintFailureFailsOpenRatherThanHidingAChange() {
        val fingerprints = ArrayDeque<Long?>(listOf(0x00L, null))
        val detector = ScreenFrameChangeDetector(fingerprint = { fingerprints.removeFirst() })
        detector.evaluate(byteArrayOf(1), 10L)
        val result = detector.evaluate(byteArrayOf(2), 20L)
        assertTrue(result.changed)
        assertEquals(ScreenFrameChangeReason.FINGERPRINT_UNAVAILABLE, result.reason)
    }

    @Test fun resetMakesNextFrameTheNewBaseline() {
        val fingerprints = ArrayDeque(listOf(0x00L, 0x3fL, 0x3fL))
        val detector = ScreenFrameChangeDetector(thresholdBits = 4, fingerprint = { fingerprints.removeFirst() })
        detector.evaluate(byteArrayOf(1), 10L)
        detector.reset()
        val firstAfterReset = detector.evaluate(byteArrayOf(2), 20L)
        val unchanged = detector.evaluate(byteArrayOf(3), 30L)
        assertEquals(ScreenFrameChangeReason.INITIAL_FRAME, firstAfterReset.reason)
        assertFalse(unchanged.changed)
    }
}
