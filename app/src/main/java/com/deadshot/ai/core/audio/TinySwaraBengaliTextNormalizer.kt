package com.deadshot.ai.core.audio

import java.text.Normalizer

/**
 * Deterministic, licence-neutral text preparation before Tiny-Swara G2P.
 *
 * This is deliberately not a phonemizer: Bengali pronunciation, IPA fallback,
 * stress and the model's 77-token inventory remain the responsibility of the
 * pinned, separately verified G2P implementation.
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

        // NFC is used by the upstream evaluation protocol. Keep ZWJ/ZWNJ and
        // Bengali combining marks intact: they can distinguish valid orthography.
        val canonical = Normalizer.normalize(input, Normalizer.Form.NFC)
        return canonical
            .replace(Regex("[\\t\\n\\r\\u000B\\u000C ]+"), " ")
            .trim()
            .also { normalized ->
                require(normalized.isNotEmpty()) { "Tiny-Swara input is empty after normalization." }
            }
    }
}
