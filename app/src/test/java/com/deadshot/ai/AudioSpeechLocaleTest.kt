package com.deadshot.ai

import com.deadshot.ai.core.audio.AssistantSpeechLanguageRouter
import com.deadshot.ai.core.audio.CreatorNarrationEngineRouter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioSpeechLocaleTest {
    @Test
    fun BengaliRepliesAlwaysUseNativeTinySwara() {
        val languageTag = AssistantSpeechLanguageRouter.resolve("বাংলায় উত্তর দাও।", Locale.US)
        assertEquals("bn-BD", languageTag)
        assertEquals("tiny-swara", CreatorNarrationEngineRouter.resolve("auto", Locale.forLanguageTag(languageTag).language))
    }

    @Test
    fun EnglishRepliesOnBengaliDeviceUseMithiEnglish() {
        val languageTag = AssistantSpeechLanguageRouter.resolve("Hello, your task is complete.", Locale("bn", "BD"))
        assertEquals("en-US", languageTag)
        assertEquals("mithi-tiny", CreatorNarrationEngineRouter.resolve("auto", Locale.forLanguageTag(languageTag).language))
    }

    @Test
    fun unsupportedFrenchLocaleIsPreservedForExplicitPlatformFallback() {
        assertEquals("fr-FR", AssistantSpeechLanguageRouter.resolve("Bonjour, votre tâche est terminée.", Locale("fr", "FR")))
        assertEquals(null, CreatorNarrationEngineRouter.resolve("auto", "fr"))
    }
}
