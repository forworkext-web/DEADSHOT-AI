package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class AssistantSpeechLanguageRouterTest {
    @Test
    fun BengaliAndMixedBengaliRepliesUseTinySwara() {
        listOf("বাংলায় উত্তর দাও।", "Hello, আপনার কাজ শেষ হয়েছে।").forEach { text ->
            val language = AssistantSpeechLanguageRouter.resolve(text, Locale.US)
            assertEquals("bn-BD", language)
            assertEquals("tiny-swara", CreatorNarrationEngineRouter.resolve("auto", Locale.forLanguageTag(language).language))
        }
    }

    @Test
    fun LatinRepliesUseMithiEnglishEvenOnBengaliPhoneLocale() {
        val language = AssistantSpeechLanguageRouter.resolve("Hello, your task is complete.", Locale("bn", "BD"))
        assertEquals("en-US", language)
        assertEquals("mithi-tiny", CreatorNarrationEngineRouter.resolve("auto", Locale.forLanguageTag(language).language))
    }

    @Test
    fun SupportedIndicScriptsRouteToMithiTiny() {
        val samples = mapOf(
            "नमस्ते" to "hi-IN",
            "ગુજરાતી" to "gu-IN",
            "ಕನ್ನಡ" to "kn-IN",
            "മലയാളം" to "ml-IN",
            "ଓଡ଼ିଆ" to "or-IN",
            "ਪੰਜਾਬੀ" to "pa-IN",
            "தமிழ்" to "ta-IN",
            "తెలుగు" to "te-IN"
        )
        samples.forEach { (text, expected) ->
            val language = AssistantSpeechLanguageRouter.resolve(text, Locale.US)
            assertEquals(expected, language)
            assertEquals("mithi-tiny", CreatorNarrationEngineRouter.resolve("auto", Locale.forLanguageTag(language).language))
        }
    }

    @Test
    fun languageSpecificChannelsKeepNarratorLocksIndependent() {
        assertEquals("assistant-bn", AssistantSpeechLanguageRouter.channelId("bn-BD"))
        assertEquals("assistant-en", AssistantSpeechLanguageRouter.channelId("en-US"))
        assertEquals("assistant-hi", AssistantSpeechLanguageRouter.channelId("hi-IN"))
    }
}
