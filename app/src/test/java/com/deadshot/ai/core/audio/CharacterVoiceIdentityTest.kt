package com.deadshot.ai.core.audio

import com.deadshot.ai.core.character.CharacterMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CharacterVoiceIdentityTest {
    @Test
    fun normalAndDarkUseDistinctBundledTinySwaraSpeakerIdentities() {
        assertEquals(TinySwaraVoice.BF, tinySwaraVoiceFor(CharacterMode.NORMAL))
        assertEquals(TinySwaraVoice.BM, tinySwaraVoiceFor(CharacterMode.DARK))
        assertNotEquals(
            tinySwaraVoiceFor(CharacterMode.NORMAL),
            tinySwaraVoiceFor(CharacterMode.DARK)
        )
    }
}
