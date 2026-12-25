package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MithiTinyPhonemizerTest {
    private data class Call(val text: String, val language: String)

    @Test fun routesLatinRunsToEnglishAndBengaliScriptToRequestedLanguage() {
        val calls = mutableListOf<Call>()
        val frontend = MithiTinyPhonemizer(EspeakPhonemizer { text, language ->
            calls += Call(text, language)
            "a^ɪ"
        })
        val phones = frontend.phonemize("Hello, বাংলা!", "bn")
        assertEquals(listOf(Call("Hello", "en-us"), Call("«বাংলা»", "bn")), calls)
        assertTrue(phones.contains("I"))
        assertTrue(phones.contains(","))
        assertTrue(phones.contains("!"))
    }

    @Test fun mapsEnglishDiphthongsToThePinnedMithiInventory() {
        val frontend = MithiTinyPhonemizer(EspeakPhonemizer { _, _ -> "a^ɪ o^ʊ d^ʒ t^ʃ" })
        val phones = frontend.phonemize("hello world", "en")
        assertTrue(phones.contains("I"))
        assertTrue(phones.contains("O"))
        assertTrue(phones.contains("ʤ"))
        assertTrue(phones.contains("ʧ"))
    }

    @Test fun rejectsLanguagesOutsideTheMithiTinyModelCard() {
        val frontend = MithiTinyPhonemizer(EspeakPhonemizer { _, _ -> "a" })
        assertThrows(IllegalArgumentException::class.java) {
            frontend.phonemize("hello", "fr")
        }
    }

    @Test fun supportsAllElevenPinnedLanguages() {
        assertEquals(
            setOf("bn", "en", "hi", "gu", "kn", "ml", "mr", "or", "pa", "ta", "te"),
            MithiTinyPhonemizer.SUPPORTED_LANGUAGES
        )
    }
}
