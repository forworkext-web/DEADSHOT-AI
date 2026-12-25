package com.deadshot.ai.core.audio

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MithiTinyEnglishFrontendTest {
    @Test fun usesPinnedGoldAndSilverLexiconsBeforeEspeakFallback() {
        val calls = mutableListOf<String>()
        val frontend = MithiTinyEnglishFrontend.forTesting(
            gold = JSONObject()
                .put("hello", "hˈɛloʊ")
                .put("run", "ɹˈʌn"),
            silver = JSONObject().put("world", "wˈɜɹld"),
            espeak = EspeakPhonemizer { text, _ ->
                calls += text
                "oʊpən"
            }
        )

        assertEquals("hˈɛloʊ wˈɜɹld", frontend.phonemize("Hello world"))
        assertTrue(calls.isEmpty())
        assertTrue(frontend.phonemize("OpenAI").isNotBlank())
        assertEquals(listOf("OpenAI"), calls)
    }

    @Test fun appliesContextSensitiveFunctionWordsAndMorphology() {
        val frontend = MithiTinyEnglishFrontend.forTesting(
            gold = JSONObject()
                .put("apple", "ˈæpəl")
                .put("cat", "kˈæt")
                .put("study", "stˈʌdi")
                .put("run", "ɹˈʌn"),
            silver = JSONObject(),
            espeak = EspeakPhonemizer { _, _ -> "ə" }
        )

        assertEquals("ði ˈæpəl", frontend.phonemize("the apple"))
        assertEquals("ɐ kˈæt", frontend.phonemize("a cat"))
        assertEquals("stˈʌdiz", frontend.phonemize("studies"))
        assertEquals("ɹˈʌnɪŋ", frontend.phonemize("running"))
    }

    @Test fun doesNotCarryFutureVowelAcrossSentenceBoundary() {
        val frontend = MithiTinyEnglishFrontend.forTesting(
            gold = JSONObject().put("apple", "ˈæpəl"),
            silver = JSONObject(),
            espeak = EspeakPhonemizer { _, _ -> "ə" }
        )
        assertEquals("ðə. ˈæpəl", frontend.phonemize("the. apple"))
    }

    @Test fun expandsYearsAndOrdinalsBeforeLexiconLookup() {
        val frontend = MithiTinyEnglishFrontend.forTesting(
            gold = JSONObject()
                .put("twenty", "twˈɛnti")
                .put("six", "sˈɪks")
                .put("first", "fˈɜɹst"),
            silver = JSONObject(),
            espeak = EspeakPhonemizer { text, _ -> "fallback" }
        )
        val year = frontend.phonemize("2026")
        assertTrue(year.contains("twˈɛnti"))
        assertTrue(year.contains("six") || year.contains("sˈɪks"))
        assertTrue(frontend.phonemize("1st").contains("fˈɜɹst"))
    }
    @Test fun usesContextualPennTagsForEnglishHeteronyms() {
        val frontend = MithiTinyEnglishFrontend.forTesting(
            gold = JSONObject()
                .put("read", JSONObject().put("VB", "ɹˈid").put("VBD", "ɹˈɛd").put("DEFAULT", "ɹˈɛd"))
                .put("it", "ɪt"),
            silver = JSONObject(),
            espeak = EspeakPhonemizer { _, _ -> "ə" },
            posTagger = MithiTinyPosTagger { tokens ->
                tokens.map { token ->
                    when (token.text) {
                        "I" -> "PRP"
                        "read" -> "VBD"
                        "it" -> "PRP"
                        else -> "NN"
                    }
                }
            }
        )

        assertEquals("ˌI ɹˈɛd ɪt", frontend.phonemize("I read it"))
    }

}
