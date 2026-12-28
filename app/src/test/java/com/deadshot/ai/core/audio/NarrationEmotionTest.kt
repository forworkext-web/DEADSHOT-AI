package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NarrationEmotionTest {
    @Test
    fun parsesSupportedNarrationEmotionNames() {
        assertEquals(NarrationEmotion.SUSPENSEFUL, NarrationEmotion.parse("suspenseful"))
        assertEquals(NarrationEmotion.INSPIRING, NarrationEmotion.parse("inspiring"))
        assertEquals(NarrationEmotion.CALM, NarrationEmotion.parse("calm"))
        assertEquals(NarrationEmotion.CINEMATIC, NarrationEmotion.parse(null))
        assertEquals(NarrationEmotion.CINEMATIC, NarrationEmotion.parse("unknown-style"))
    }

    @Test
    fun expressiveProfilesChangeProsodyWithoutChangingVoiceIdentity() {
        assertTrue(NarrationEmotion.SUSPENSEFUL.speedMultiplier < NarrationEmotion.NEUTRAL.speedMultiplier)
        assertTrue(NarrationEmotion.INSPIRING.pitchShift > NarrationEmotion.NEUTRAL.pitchShift)
        assertTrue(NarrationEmotion.SOMBER.pitchShift < NarrationEmotion.NEUTRAL.pitchShift)
    }
}
