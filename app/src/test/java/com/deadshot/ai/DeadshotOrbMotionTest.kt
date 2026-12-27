package com.deadshot.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadshotOrbMotionTest {
    @Test
    fun allRuntimeStatesHaveDistinctOrbMotionProfiles() {
        val idle = orbMotionProfile("IDLE")
        val listening = orbMotionProfile("LISTENING")
        val thinking = orbMotionProfile("THINKING")
        val processing = orbMotionProfile("PROCESSING")
        val speaking = orbMotionProfile("SPEAKING")
        val error = orbMotionProfile("ERROR")

        assertEquals(22_000, idle.rotationMillis)
        assertEquals(8_200, listening.rotationMillis)
        assertEquals(3_800, thinking.rotationMillis)
        assertEquals(thinking, processing)
        assertEquals(6_800, speaking.rotationMillis)
        assertEquals(24_000, error.rotationMillis)
        assertTrue(thinking.glowAlpha > listening.glowAlpha)
        assertTrue(speaking.pulseMillis < idle.pulseMillis)
        assertTrue(error.error)
    }

    @Test
    fun darkCharacterUsesFasterMoreExpressiveOrbMotionWithoutChangingRuntimeStates() {
        val normal = orbMotionProfile("THINKING")
        val dark = orbMotionProfile("THINKING", darkMode = true)
        assertTrue(dark.rotationMillis < normal.rotationMillis)
        assertTrue(dark.pulseMillis < normal.pulseMillis)
        assertTrue(dark.glowAlpha > normal.glowAlpha)
    }

    @Test
    fun stateMatchingIsCaseInsensitiveAndSupportsAliases() {
        assertEquals(orbMotionProfile("LISTENING"), orbMotionProfile("listening"))
        assertEquals(orbMotionProfile("THINKING"), orbMotionProfile("Generating"))
        assertEquals(orbMotionProfile("PROCESSING"), orbMotionProfile("executing"))
        assertEquals(orbMotionProfile("SPEAKING"), orbMotionProfile("speaking"))
        assertEquals(orbMotionProfile("ERROR"), orbMotionProfile("runtime error"))
    }
    @Test
    fun reducedMotionDisablesContinuousOrbMovementAndLimitsGlow() {
        val reduced = orbMotionProfile("SPEAKING", reducedMotion = true)
        assertEquals(60_000, reduced.rotationMillis)
        assertEquals(60_000, reduced.pulseMillis)
        assertEquals(1f, reduced.minimumScale, 0f)
        assertEquals(1f, reduced.maximumScale, 0f)
        assertTrue(reduced.glowAlpha <= 0.34f)
    }
}
