package com.deadshot.ai.core.audio

import java.text.Normalizer

/**
 * Misaki/eSpeak multilingual frontend used by Mithi Tiny's word/reader graphs.
 * Latin runs use the pinned gold/silver English lexicons; native scripts use
 * the model-matched eSpeak IPA conversion and language-specific corrections.
 */
class MithiTinyPhonemizer(
    private val espeak: EspeakPhonemizer,
    private val english: MithiTinyEnglishPhonemizer =
        MithiTinyEnglishPhonemizer { text ->
            EspeakG2pMapping.english(espeak.phonemize(text, "en-us"), british = false)
        }
) {
    fun phonemize(text: String, language: String): String {
        val lang = language.trim().lowercase(java.util.Locale.ROOT)
        require(lang in SUPPORTED_LANGUAGES) { "Mithi Tiny does not support language '$language'." }
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
            .replace('।', '.')
            .replace('॥', '.')
        require(normalized.isNotBlank()) { "Mithi Tiny text is empty." }

        val pieces = TOKEN_RUNS.findAll(normalized)
            .map { it.value.trim() }
            .filter { it.isNotEmpty() }
        val mapped = pieces.map { piece ->
            when {
                piece.length == 1 && piece.first() in PUNCTUATION -> piece
                piece.first().isLetter() && piece.first().code < 128 ->
                    english.phonemize(piece)
                else -> {
                    val protected = EspeakG2pMapping.protectPunctuation(piece)
                    val raw = espeak.phonemize(protected, lang)
                    val phones = EspeakG2pMapping.generic(raw)
                    if (lang == "hi") phones.replace("r.", "ɽ").replace(".", "") else phones
                }
            }
        }
        return mapped.joinToString(" ")
            .replace(Regex("""\s+([,.;:!?])"""), "$1")
            .replace("ɭ", "l")
            .replace("ʉ", "u")
            .replace("̩", "")
            .replace("+", "")
    }

    companion object {
        val SUPPORTED_LANGUAGES = setOf("bn", "en", "hi", "gu", "kn", "ml", "mr", "or", "pa", "ta", "te")
        private val PUNCTUATION = setOf(',', '.', ';', ':', '!', '?', '—', '…', '“', '”', '"', '(', ')')
        private val TOKEN_RUNS = Regex(
            """[A-Za-z][A-Za-z']*(?:\s+[A-Za-z][A-Za-z']*)*|[,.;:!?—…“”"()]|[^A-Za-z,.;:!?—…“”"()]+"""
        )
    }
}
