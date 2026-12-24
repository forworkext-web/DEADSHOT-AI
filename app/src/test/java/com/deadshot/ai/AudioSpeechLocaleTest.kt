package com.deadshot.ai

import com.deadshot.ai.core.audio.resolveAudioSpeechLocale
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioSpeechLocaleTest {
    @Test
    fun supportedBengaliVoiceKeepsRequestedBengaliLocale() {
        val requested = Locale("bn", "BD")
        assertEquals(requested, resolveAudioSpeechLocale(requested, true))
    }

    @Test
    fun missingBengaliVoiceDoesNotFallBackToEnglishPronunciation() {
        assertNull(resolveAudioSpeechLocale(Locale("bn", "BD"), false))
    }

    @Test
    fun unsupportedNonBengaliLocaleUsesExplicitUsEnglishFallback() {
        assertEquals(Locale.US, resolveAudioSpeechLocale(Locale("fr", "FR"), false))
    }
}
