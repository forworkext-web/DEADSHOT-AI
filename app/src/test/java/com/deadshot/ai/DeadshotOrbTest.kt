package com.deadshot.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadshotOrbTest {
    @Test
    fun idleOrbHasVisibleMotionRatherThanVerySlowStaticAppearance() {
        val profile = orbMotionProfile("READY")
        assertTrue(profile.rotationMillis <= 10_000)
        assertTrue(profile.pulseMillis <= 1_600)
        assertTrue(profile.maximumScale > profile.minimumScale)
    }

    @Test
    fun orbUsesDistinctListeningThinkingSpeakingAndErrorProfiles() {
        val ready = orbMotionProfile("READY")
        val listening = orbMotionProfile("LISTENING")
        val thinking = orbMotionProfile("THINKING")
        val speaking = orbMotionProfile("SPEAKING")
        val error = orbMotionProfile("ERROR")

        assertTrue(listening.pulseMillis != ready.pulseMillis)
        assertTrue(thinking.rotationMillis < listening.rotationMillis)
        assertTrue(speaking.pulseMillis < thinking.pulseMillis)
        assertTrue(error.error)
    }

    @Test
    fun errorProfileIsExplicitlyMarked() {
        assertEquals(true, orbMotionProfile("ERROR").error)
    }
}
