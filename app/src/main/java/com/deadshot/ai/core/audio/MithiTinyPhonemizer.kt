package com.deadshot.ai.core.audio

import java.text.Normalizer
import java.util.Locale

/**
 * eSpeak-to-Misaki phone frontend used by Mithi Tiny's published word/reader
 * graphs. English runs use the pinned English fallback table; native-script
 * runs use the generic multilingual IPA conversion table.
 */
class MithiTinyPhonemizer(
    private val espeak: EspeakPhonemizer
) {
    fun phonemize(text: String, language: String): String {
        require(language in SUPPORTED_LANGUAGES) { "Mithi Tiny does not support language '$language'." }
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
            .replace('।', '.')
            .replace('॥', '.')
        require(normalized.isNotBlank()) { "Mithi Tiny text is empty." }

        val output = StringBuilder()
        val pattern = Regex("""[A-Za-z][A-Za-z']*(?:\s+[A-Za-z][A-Za-z']*)*|[,.;:!?—…“”"()]|[^A-Za-z,.;:!?—…“”"()]+""")
        for (match in pattern.findAll(normalized)) {
            val piece = match.value
            when {
                piece.isBlank() -> output.append(piece)
                piece.first().isLetter() && piece.first().code < 128 -> {
                    val protected = EspeakG2pMapping.protectPunctuation(piece)
                    val raw = espeak.phonemize(protected, "en-us")
                    output.append(EspeakG2pMapping.english(raw, british = false))
                }
                piece.length == 1 && piece.first() in PUNCTUATION -> output.append(piece)
                else -> {
                    val leading = piece.takeWhile(Char::isWhitespace)
                    val trailing = piece.takeLastWhile(Char::isWhitespace)
                    val content = piece.trim()
                    if (content.isEmpty()) {
                        output.append(piece)
                    } else {
                        val protected = EspeakG2pMapping.protectPunctuation(content)
                        val mapped = EspeakG2pMapping.withClausePunctuation(protected) { segment ->
                            val raw = espeak.phonemize(segment, language)
                            EspeakG2pMapping.generic(raw)
                        }
                        output.append(leading)
                        output.append(EspeakG2pMapping.restoreParens(mapped))
                        output.append(trailing)
                    }
                }
            }
        }
        return output.toString()
            .replace("ɭ", "l")
            .replace("ʉ", "u")
            .replace("ˌ", "")
            .replace("ˈ", "")
            .replace("+", "")
    }

    companion object {
        val SUPPORTED_LANGUAGES = setOf("bn", "en", "hi", "gu", "kn", "ml", "mr", "or", "pa", "ta", "te")
        private val PUNCTUATION = setOf(',', '.', ';', ':', '!', '?', '—', '…', '“', '”', '"', '(', ')')
    }
}
