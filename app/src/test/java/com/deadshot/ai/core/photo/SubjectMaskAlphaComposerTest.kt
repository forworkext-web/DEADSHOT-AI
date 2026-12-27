package com.deadshot.ai.core.photo

import org.junit.Assert.assertEquals
import org.junit.Test

class SubjectMaskAlphaComposerTest {
    @Test fun appliesForegroundConfidenceAsAlphaWithoutChangingRgb() {
        val source = intArrayOf(0xFF123456.toInt(), 0xFFABCDEF.toInt(), 0xFF010203.toInt())
        val result = SubjectMaskAlphaComposer.apply(source, floatArrayOf(1f, 0.5f, 0f))
        assertEquals(0xFF123456.toInt(), result[0])
        assertEquals(0x80ABCDEF.toInt(), result[1])
        assertEquals(0x00010203, result[2])
    }

    @Test fun nonFiniteMaskValuesBecomeTransparentAndOutOfRangeValuesAreClamped() {
        val source = intArrayOf(0xFF000001.toInt(), 0xFF000002.toInt(), 0xFF000003.toInt())
        val result = SubjectMaskAlphaComposer.apply(source, floatArrayOf(Float.NaN, -1f, 2f))
        assertEquals(0x00000001, result[0])
        assertEquals(0x00000002, result[1])
        assertEquals(0xFF000003.toInt(), result[2])
    }

    @Test fun rejectsMismatchedMaskDimensions() {
        val failure = runCatching {
            SubjectMaskAlphaComposer.apply(intArrayOf(1, 2), floatArrayOf(1f))
        }.exceptionOrNull()
        assertEquals(IllegalArgumentException::class.java, failure?.javaClass)
    }
}
