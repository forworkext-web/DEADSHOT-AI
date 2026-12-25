package com.deadshot.ai.core.audio

import org.json.JSONObject
import java.io.File
import java.util.Locale

fun interface MithiTinyEnglishPhonemizer {
    fun phonemize(text: String): String
}

/**
 * Lexicon-first Misaki US English frontend for Mithi Tiny's Latin runs.
 *
 * Uses the pinned gold/silver dictionaries and Misaki number normalizer; only
 * out-of-lexicon words fall back to the shared eSpeak NG IPA mapper.
 */
class MithiTinyEnglishFrontend private constructor(
    private val gold: JSONObject,
    private val silver: JSONObject,
    private val espeak: EspeakPhonemizer
) : MithiTinyEnglishPhonemizer {
    private val numbers = EnglishNumberDetector()

    override fun phonemize(text: String): String {
        require(text.isNotBlank()) { "Mithi Tiny English text is empty." }
        val normalized = numbers.detectAndConvert(text)
        val tokens = TOKEN.findAll(normalized).map { it.value }.filter { it.isNotBlank() }.toList()
        val output = ArrayList<String>(tokens.size)
        tokens.forEachIndexed { index, token ->
            if (token.first().isLetter()) {
                val nextWord = tokens.drop(index + 1).firstOrNull { it.firstOrNull()?.isLetter() == true }
                val phones = specialCase(token, nextWord)
                    ?: lookup(token, if (token.equals("used", ignoreCase = true) && nextWord?.equals("to", ignoreCase = true) == true) "VBD" else null)
                    ?: lookupMorphology(token)
                    ?: spellOutInitialism(token)
                    ?: fallback(token)
                if (phones.isNotBlank()) output += phones
            } else {
                output += token
            }
        }
        return output.joinToString(" ")
            .replace(Regex("""\s+([,.;:!?])"""), "$1")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun specialCase(word: String, nextWord: String?): String? {
        val lower = word.lowercase(Locale.ROOT)
        val nextFirst = nextWord?.firstOrNull()?.lowercaseChar()
        val nextStartsVowel = nextFirst != null && nextFirst in setOf('a', 'e', 'i', 'o', 'u')
        return when (lower) {
            "a" -> "ɐ"
            "an" -> "ɐn"
            "the" -> if (nextStartsVowel) "ði" else "ðə"
            "to" -> if (nextStartsVowel) "tʊ" else "tə"
            "in" -> "ˈɪn"
            "am" -> lookup("am")
            "by" -> lookup("by") ?: "bˈI"
            else -> if (word == "I") "ˌI" else null
        }
    }

    private fun lookup(word: String, preferredTag: String? = null): String? {
        val key = word.lowercase(Locale.ROOT)
        return lookupObject(gold, key, preferredTag) ?: lookupObject(silver, key, preferredTag)
    }

    private fun lookupObject(dictionary: JSONObject, key: String, preferredTag: String? = null): String? {
        val value = dictionary.opt(key) ?: return null
        return when (value) {
            is String -> value.takeIf(String::isNotBlank)
            is JSONObject -> {
                val preferred = listOfNotNull(preferredTag) + listOf("DEFAULT", "None", "NN", "NOUN", "VBP", "VB", "VBD", "JJ")
                preferred.firstNotNullOfOrNull { tag ->
                    value.optString(tag).takeIf { it.isNotBlank() && it != "null" }
                } ?: run {
                    val keys = value.keys()
                    var selected: String? = null
                    while (keys.hasNext() && selected == null) {
                        val candidate = value.optString(keys.next())
                        if (candidate.isNotBlank() && candidate != "null") selected = candidate
                    }
                    selected
                }
            }
            else -> null
        }
    }

    private fun lookupMorphology(word: String): String? {
        if (word.length < 3) return null
        if (word.endsWith("ies") && word.length > 4) {
            lookup(word.dropLast(3) + "y")?.let { return applyPlural(it) }
        }
        if (word.endsWith("ing") && word.length > 5) {
            val stem = word.dropLast(3)
            val base = lookup(stem)
                ?: lookup(stem + "e")
                ?: if (Regex("([bcdgklmnprstvxz])\\1ing$|cking$").containsMatchIn(word)) {
                    lookup(word.dropLast(4))
                } else null
            if (base != null) return applyIng(base)
        }
        if (word.endsWith("ed") && word.length > 4) {
            val stem = word.dropLast(2)
            val base = lookup(stem) ?: lookup(word.dropLast(1))
            if (base != null) return applyEd(base)
        }
        if (word.endsWith("es") && word.length > 4) {
            lookup(word.dropLast(2))?.let { return applyPlural(it) }
        }
        if (word.endsWith("s") && !word.endsWith("ss") && word.length > 3) {
            lookup(word.dropLast(1))?.let { return applyPlural(it) }
        }
        return null
    }

    private fun applyPlural(phones: String): String {
        val last = phones.lastOrNull() ?: return phones
        return when {
            last in "ptkfθ" -> phones + "s"
            last in "szʃʒʧʤ" -> phones + "ᵻz"
            else -> phones + "z"
        }
    }

    private fun applyEd(phones: String): String {
        val last = phones.lastOrNull() ?: return phones
        return when {
            last in "pkfθʃsʧ" -> phones + "t"
            last == 'd' -> phones + "ᵻd"
            last != 't' -> phones + "d"
            phones.length > 1 && phones[phones.length - 2] in US_TAUS ->
                phones.dropLast(1) + "ɾᵻd"
            else -> phones + "ᵻd"
        }
    }

    private fun applyIng(phones: String): String {
        if (phones.length > 1 && phones.last() == 't' && phones[phones.length - 2] in US_TAUS) {
            return phones.dropLast(1) + "ɾɪŋ"
        }
        return phones + "ɪŋ"
    }

    private fun spellOutInitialism(word: String): String? {
        if (word.length < 2 || word != word.uppercase(Locale.ROOT)) return null
        val letters = word.map { lookup(it.toString()) ?: return null }
        val joined = letters.joinToString("")
        if (joined.isBlank()) return null
        if ('ˈ' in joined || 'ˌ' in joined) return joined
        val vowel = joined.indexOfFirst { it in VOWELS }
        return if (vowel < 0) joined else joined.substring(0, vowel) + "ˌ" + joined.substring(vowel)
    }

    private fun fallback(word: String): String {
        val raw = espeak.phonemize(word, "en-us")
        return EspeakG2pMapping.english(raw, british = false)
    }

    companion object {
        private val TOKEN = Regex("""[A-Za-z]+(?:['’][A-Za-z]+)*|\d+(?:[.,]\d+)*|[^A-Za-z0-9\s]""")
        private val US_TAUS = "AIOWYiuæɑəɛɪɹʊʌ".toSet()
        private val VOWELS = "AIOQWYaiuæɑɒɔəɛɜɪʊʌᵻ".toSet()

        fun fromFiles(directory: File, espeak: EspeakPhonemizer): MithiTinyEnglishFrontend {
            val goldFile = File(directory, "us_gold.json")
            val silverFile = File(directory, "us_silver.json")
            require(goldFile.isFile && silverFile.isFile) {
                "Pinned Mithi Tiny English G2P dictionaries are missing."
            }
            return MithiTinyEnglishFrontend(
                JSONObject(goldFile.readText(Charsets.UTF_8)),
                JSONObject(silverFile.readText(Charsets.UTF_8)),
                espeak
            )
        }

        internal fun forTesting(
            gold: JSONObject,
            silver: JSONObject,
            espeak: EspeakPhonemizer
        ) = MithiTinyEnglishFrontend(gold, silver, espeak)
    }
}
