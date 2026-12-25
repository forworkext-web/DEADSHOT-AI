package com.deadshot.ai.core.audio

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TinySwaraBengaliFrontendTest {
    private data class Call(val text: String, val language: String)

    private fun fixture(espeak: EspeakPhonemizer): TinySwaraBengaliFrontend {
        fun json(name: String): JSONObject {
            val stream = javaClass.getResourceAsStream("/tiny-swara/$name.json")
                ?: error("Missing Tiny-Swara fixture $name.json")
            return stream.bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
        }
        return TinySwaraBengaliFrontend.forTesting(
            json("config"), json("inventory"), json("lexicon"), espeak
        )
    }

    @Test fun matchesPinnedCheckpointVocabularyAndFingerprint() {
        val frontend = fixture(EspeakPhonemizer { _, _ -> "ˌa_m_i" })
        val sequence = frontend.phonemize("বাংলা")
        assertTrue(sequence.tokenIds.size >= 4)
        assertEquals(sequence.tokenIds.size, sequence.stress.size)
        assertTrue(sequence.tokenIds.all { it in 0L until 77L })
    }

    @Test fun expandsKnownEnglishWordsThroughBengaliLexicon() {
        val calls = mutableListOf<Call>()
        val frontend = fixture(EspeakPhonemizer { text, language ->
            calls += Call(text, language)
            "ˌa_m_i"
        })
        frontend.phonemize("order")
        assertEquals(listOf(Call("অর্ডার", "bn")), calls)
    }

    @Test fun routesUnknownLatinWordsThroughEnglishVoice() {
        val calls = mutableListOf<Call>()
        val frontend = fixture(EspeakPhonemizer { text, language ->
            calls += Call(text, language)
            "ˈa_m_i"
        })
        frontend.phonemize("OpenAI")
        assertEquals(listOf(Call("OpenAI", "en-us")), calls)
    }

    @Test fun keepsDecimalPointInsideTheTextChunk() {
        val calls = mutableListOf<Call>()
        val frontend = fixture(EspeakPhonemizer { text, language ->
            calls += Call(text, language)
            "a_m_i"
        })
        frontend.phonemize("3.14")
        assertEquals(listOf(Call("3.14", "bn")), calls)
    }

    @Test fun carriesStressToTheFirstVowelAndKeepsTokenStressAligned() {
        val frontend = fixture(EspeakPhonemizer { _, _ -> "ˌa_m_i" })
        val sequence = frontend.phonemize("বাংলা")
        val ids = sequence.tokenIds
        val stress = sequence.stress
        val aId = 62L
        val aIndex = ids.indexOf(aId)
        assertTrue(aIndex >= 0)
        assertEquals(2L, stress[aIndex])
        assertEquals(ids.size, stress.size)
    }

    @Test fun unknownIpaIsMappedToPinnedUnknownTokenInsteadOfInventingIds() {
        val frontend = fixture(EspeakPhonemizer { _, _ -> "ɤ" })
        val sequence = frontend.phonemize("বাংলা")
        assertTrue(sequence.tokenIds.contains(4L))
        assertTrue(sequence.tokenIds.all { it in 0L until 77L })
    }

    @Test fun deduplicatesRepeatedPunctuation() {
        val frontend = fixture(EspeakPhonemizer { _, _ -> "a_m_i" })
        val sequence = frontend.phonemize("order!!!")
        val exclamationId = 8L
        assertEquals(1, sequence.tokenIds.count { it == exclamationId })
    }
}
