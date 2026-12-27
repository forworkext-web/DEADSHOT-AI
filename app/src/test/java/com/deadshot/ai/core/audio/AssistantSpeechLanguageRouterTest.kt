package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class AssistantSpeechLanguageRouterTest {
    @Test
    fun BengaliAndMixedBengaliRepliesResolveToBengali() {
        listOf("বাংলায় উত্তর দাও।", "Hello, আপনার কাজ শেষ হয়েছে।").forEach { text ->
            assertEquals("bn-BD", AssistantSpeechLanguageRouter.resolve(text, Locale.US))
        }
    }

    @Test
    fun LatinRepliesResolveToEnglishEvenOnBengaliPhoneLocale() {
        assertEquals("en-US", AssistantSpeechLanguageRouter.resolve("Hello, your task is complete.", Locale("bn", "BD")))
    }

    @Test
    fun supportedIndicScriptsResolveToTheirLanguageLocales() {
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
            assertEquals(expected, AssistantSpeechLanguageRouter.resolve(text, Locale.US))
        }
    }

    @Test
    fun mixedBengaliAndEnglishTextUsesSeparateLanguageSegments() {
        val segments = AssistantSpeechLanguageRouter.splitByLanguage(
            "আমি DEADSHOT ব্যবহার করছি. Please check this.",
            Locale.forLanguageTag("bn-BD")
        )
        assertTrue(segments.size >= 2)
        assertTrue(segments.any { it.languageTag == "bn-BD" && it.text.contains("আমি") })
        assertTrue(segments.any { it.languageTag == "en-US" && it.text.contains("DEADSHOT") })
    }

    @Test
    fun devanagariAndArabicScriptsAreRecognized() {
        assertEquals("hi-IN", AssistantSpeechLanguageRouter.resolve("नमस्ते", Locale.US))
        assertEquals("ar", AssistantSpeechLanguageRouter.resolve("مرحبا", Locale.US))
    }

    @Test
    fun languageSpecificChannelsKeepNarratorLocksIndependent() {
        assertEquals("assistant-bn", AssistantSpeechLanguageRouter.channelId("bn-BD"))
        assertEquals("assistant-en", AssistantSpeechLanguageRouter.channelId("en-US"))
        assertEquals("assistant-hi", AssistantSpeechLanguageRouter.channelId("hi-IN"))
    }
}
