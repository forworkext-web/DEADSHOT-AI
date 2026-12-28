package com.deadshot.ai.core.device

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameChangeDetectorTest {
    private fun frame(value: Int) = IntArray(FrameChangeDetector.SAMPLE_COUNT) { value }

    @Test fun firstFrameAlwaysTriggersAnalysis() {
        assertTrue(FrameChangeDetector.hasSignificantChange(null, frame(80)))
    }

    @Test fun identicalFrameDoesNotTriggerRedundantAnalysis() {
        assertFalse(FrameChangeDetector.hasSignificantChange(frame(80), frame(80)))
    }

    @Test fun smallCompressionNoiseDoesNotTriggerAnalysis() {
        assertFalse(FrameChangeDetector.hasSignificantChange(frame(80), frame(84)))
    }

    @Test fun largeSceneChangeTriggersAnalysis() {
        assertTrue(FrameChangeDetector.hasSignificantChange(frame(30), frame(110)))
    }

    @Test fun localizedChangeMustCrossTheChangedSampleThreshold() {
        val before = frame(60)
        val after = before.copyOf()
        repeat(7) { after[it] = 100 }
        assertTrue(FrameChangeDetector.hasSignificantChange(before, after))
    }

    @Test fun invalidSignatureSizeIsRejected() {
        assertTrue(runCatching {
            FrameChangeDetector.hasSignificantChange(null, intArrayOf(1, 2))
        }.isFailure)
    }
}
