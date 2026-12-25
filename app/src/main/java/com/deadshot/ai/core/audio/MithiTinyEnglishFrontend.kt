package com.deadshot.ai.core.audio

import org.json.JSONObject
import java.io.File
import java.util.Locale

fun interface MithiTinyEnglishPhonemizer {
    fun phonemize(text: String): String
}

/**
 * Misaki US English frontend for Mithi Tiny's Latin runs.
 *
 * Uses the pinned gold/silver pronunciation lexicons, neural spaCy-style POS
 * tagger and number normalizer. Only out-of-lexicon words use eSpeak fallback.
 */
class MithiTinyEnglishFrontend private constructor(
    private val gold: JSONObject,
    private val silver: JSONObject,
    private val espeak: EspeakPhonemizer,
    private val posTagger: MithiTinyPosTagger?
) : MithiTinyEnglishPhonemizer {
    private val numbers = EnglishNumberDetector()

    override fun phonemize(text: String): String {
        require(text.isNotBlank()) { "Mithi Tiny English text is empty." }
        val normalized = numbers.detectAndConvert(text)
        val tokens = TOKEN.findAll(normalized).map { it.value }.toList()
        val tagTokens = tokens.mapIndexed { index, token ->
            val isSpace = token.all { it.isWhitespace() }
            val hasSpace = tokens.getOrNull(index + 1)?.all { it.isWhitespace() } == true
            PosTagger.TagToken(token, hasSpace = hasSpace, isSpace = isSpace)
        }
        val tags = posTagger?.tag(tagTokens) ?: tagTokens.map { heuristicTag(it.text) }
        val phoneCache = mutableMapOf<Int, String>()

        fun basePhones(index: Int): String {
            return phoneCache.getOrPut(index) {
                val word = tokens[index]
                val tag = tags.getOrNull(index)
                lookup(word, tag)
                    ?: lookupMorphology(word)
                    ?: spellOutInitialism(word, tag)
                    ?: fallback(word)
            }
        }

        val output = ArrayList<String>(tokens.size)
        tokens.indices.forEach { index ->
            val token = tokens[index]
            if (token.isBlank()) return@forEach
            if (token.first().isLetter()) {
                var nextIndex: Int? = null
                for (candidateIndex in index + 1 until tokens.size) {
                    val candidate = tokens[candidateIndex]
                    if (candidate.isBlank()) continue
                    if (candidate.first().isLetter()) {
                        nextIndex = candidateIndex
                        break
                    }
                    if (candidate in SENTENCE_BOUNDARIES) break
                }
                val nextWord = nextIndex?.let { tokens[it] }
                val nextPhones = nextIndex?.let(::basePhones)
                val firstNextPhone = nextPhones?.firstOrNull { it !in STRESS_MARKS }
                val futureVowel = firstNextPhone != null && firstNextPhone in VOWELS
                val tag = tags.getOrNull(index) ?: "NN"
                val phones = specialCase(token, tag, futureVowel)
                    ?: basePhones(index)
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

    private fun heuristicTag(word: String): String = when (word.lowercase(Locale.ROOT)) {
        "a", "an", "the" -> "DT"
        "to" -> "TO"
        "in" -> "IN"
        "i" -> "PRP"
        "by" -> "IN"
        else -> "NN"
    }

    private fun specialCase(word: String, tag: String, futureVowel: Boolean): String? {
        val lower = word.lowercase(Locale.ROOT)
        return when {
            lower == "a" && tag == "DT" -> "ɐ"
            lower == "an" && tag == "DT" -> "ɐn"
            lower == "the" && tag == "DT" -> if (futureVowel) "ði" else "ðə"
            lower == "to" && tag == "TO" -> if (futureVowel) "tʊ" else "tə"
            lower == "in" && tag == "IN" -> "ɪn"
            lower == "am" && tag == "VBP" && futureVowel -> "ɐm"
            lower == "by" && tag == "RB" -> "bˈI"
            word == "I" && tag == "PRP" -> "ˌI"
            else -> null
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
                val preferred = listOfNotNull(preferredTag) +
                    listOf("DEFAULT", "None", "NN", "NOUN", "VBP", "VB", "VBD", "JJ")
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
        if (word.endsWith("ied") && word.length > 4) {
            lookup(word.dropLast(3) + "y")?.let { return applyEd(it) }
        }
        if (word.endsWith("ing") && word.length > 5) {
            val stem = word.dropLast(3)
            val doubledConsonant = Regex("""([bcdgklmnprstvxz])\1ing$|cking$""").containsMatchIn(word)
            val base = lookup(stem)
                ?: lookup(stem + "e")
                ?: if (doubledConsonant) lookup(word.dropLast(4)) else null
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

    private fun spellOutInitialism(word: String, tag: String?): String? {
        if (word.length < 2 || (word != word.uppercase(Locale.ROOT) && tag != "NNP")) return null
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
        private val TOKEN = Regex("""\s+|[A-Za-z]+(?:['’][A-Za-z]+)*|\d+(?:[.,]\d+)*|[^A-Za-z0-9\s]""")
        private val US_TAUS = "AIOWYiuæɑəɛɪɹʊʌ".toSet()
        private val VOWELS = "AIOQWYaiuæɑɒɔəɛɜɪʊʌᵻɐɨɘɵɯʉɤɞɶɚɝ".toSet()
        private val STRESS_MARKS = setOf('ˈ', 'ˌ')
        private val SENTENCE_BOUNDARIES = setOf(".", "!", "?", ";", ":", "—", "…")

        fun fromFiles(directory: File, espeak: EspeakPhonemizer): MithiTinyEnglishFrontend {
            val goldFile = File(directory, "us_gold.json")
            val silverFile = File(directory, "us_silver.json")
            val posBin = File(directory, "en_pos_tagger.bin")
            val posMeta = File(directory, "en_pos_meta.json")
            require(goldFile.isFile && silverFile.isFile && posBin.isFile && posMeta.isFile) {
                "Pinned Mithi Tiny English G2P lexicons or POS model are missing."
            }
            return MithiTinyEnglishFrontend(
                JSONObject(goldFile.readText(Charsets.UTF_8)),
                JSONObject(silverFile.readText(Charsets.UTF_8)),
                espeak,
                PosTagger.loadFromFiles(posBin, posMeta)
            )
        }

        internal fun forTesting(
            gold: JSONObject,
            silver: JSONObject,
            espeak: EspeakPhonemizer,
            posTagger: MithiTinyPosTagger? = null
        ) = MithiTinyEnglishFrontend(gold, silver, espeak, posTagger)
    }
}
