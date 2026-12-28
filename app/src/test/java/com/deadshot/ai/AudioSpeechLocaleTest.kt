package com.deadshot.ai

import com.deadshot.ai.core.audio.AssistantSpeechLanguageRouter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioSpeechLocaleTest {
    @Test
    fun BengaliRepliesResolveToBengaliPlatformVoiceLocale() {
        assertEquals("bn-BD", AssistantSpeechLanguageRouter.resolve("বাংলায় উত্তর দাও।", Locale.US))
    }

    @Test
    fun EnglishRepliesOnBengaliDeviceResolveToEnglishPlatformVoiceLocale() {
        assertEquals("en-US", AssistantSpeechLanguageRouter.resolve("Hello, your task is complete.", Locale("bn", "BD")))
    }

    @Test
    fun unsupportedFrenchLocaleIsPreservedForExplicitPlatformFallback() {
        assertEquals("fr-FR", AssistantSpeechLanguageRouter.resolve("Bonjour, votre tâche est terminée.", Locale("fr", "FR")))
    }
}
