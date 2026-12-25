package com.deadshot.ai.core.audio

import java.text.Normalizer

/**
 * Text normalization matching the pinned Tiny-Swara frontend.js protocol.
 * Keeps Bengali join controls and combining marks while normalizing Unicode,
 * punctuation, danda and whitespace before language-aware G2P.
 */
object TinySwaraBengaliTextNormalizer {
    const val MAX_INPUT_CODE_POINTS = 8_192

    fun normalize(input: String): String {
        require(input.isNotBlank()) { "Tiny-Swara input text is empty." }
        require(input.codePointCount(0, input.length) <= MAX_INPUT_CODE_POINTS) {
            "Tiny-Swara input exceeds the supported text length."
        }
        require(input.none { it == '\u0000' || (it.isISOControl() && !it.isWhitespace()) }) {
            "Tiny-Swara input contains unsupported control characters."
        }

        val canonical = Normalizer.normalize(input, Normalizer.Form.NFKC)
        return canonical
            .replace(Regex("[‘’‚‛\u0060´]"), "'")
            .replace(Regex("[“„”‟«»]"), "\"")
            .replace(Regex("[–―]"), "—")
            .replace(Regex("[।॥]"), ".")
            .replace(Regex("[\\[{]"), "(")
            .replace(Regex("[\\]}]"), ")")
            .replace(Regex("\\.{3,}"), "…")
            .replace(Regex("-{2,}|\\s-\\s"), "—")
            .replace(Regex("[\\t\\n\\r\\u000B\\u000C ]+"), " ")
            .trim()
            .also { normalized ->
                require(normalized.isNotEmpty()) { "Tiny-Swara input is empty after normalization." }
            }
    }
}
