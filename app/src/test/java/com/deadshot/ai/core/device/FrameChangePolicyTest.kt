package com.deadshot.ai.core.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameChangePolicyTest {
    @Test fun firstFrameIsChanged() {
        assertEquals(1f, FrameChangePolicy.score(null, byteArrayOf(1, 2, 3)), 0f)
    }
    @Test fun tinyDifferencesAreIgnoredAndLargeChangesDetected() {
        val baseline = ByteArray(96) { 80 }
        val smallNoise = ByteArray(96) { 82 }
        assertFalse(FrameChangePolicy.isSignificant(FrameChangePolicy.score(baseline, smallNoise)))
        val tinyUiChange = baseline.copyOf()
        for (index in 0 until 2) tinyUiChange[index] = 140.toByte()
        assertFalse(FrameChangePolicy.isSignificant(FrameChangePolicy.score(baseline, tinyUiChange)))
        val smallUiChange = baseline.copyOf()
        for (index in 0 until 4) smallUiChange[index] = 140.toByte()
        assertTrue(FrameChangePolicy.isSignificant(FrameChangePolicy.score(baseline, smallUiChange)))
    }
}
