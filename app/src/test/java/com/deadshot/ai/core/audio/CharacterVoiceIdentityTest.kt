package com.deadshot.ai.core.audio

import com.deadshot.ai.core.character.CharacterMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CharacterVoiceIdentityTest {
    @Test
    fun normalAndDarkKeepDistinctAndroidPlatformVoiceProfiles() {
        val normal = CharacterMode.NORMAL.voicePlaybackProfile
        val dark = CharacterMode.DARK.voicePlaybackProfile

        assertEquals("soft-natural-fast", normal.styleName)
        assertEquals("deep-dark-fast", dark.styleName)
        assertNotEquals(normal.pitch, dark.pitch)
        assertEquals(normal.speed, dark.speed)
        assertEquals(0, normal.voiceIdentitySlot)
        assertEquals(1, dark.voiceIdentitySlot)
        assertNotEquals(normal.voiceIdentitySlot, dark.voiceIdentitySlot)
    }
}
