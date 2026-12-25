package com.deadshot.ai.core.audio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.Locale

fun interface EspeakPhonemizer {
    fun phonemize(text: String, language: String): String
}

/**
 * Kotlin/Android port of the pinned Tiny-Swara frontend.js:
 * punctuation segmentation, mixed Bengali/English lexicon handling,
 * longest-match IPA parsing, model fallback mapping, stress and token IDs.
 *
 * Frontend source: Xeven777/tiny-swara-gh, Apache-2.0, pinned in
 * docs/audio/TTS_NATIVE_ADAPTER_ACCEPTANCE.md.
 */
class TinySwaraBengaliFrontend internal constructor(
    config: JSONObject,
    inventory: JSONObject,
    lexicon: JSONObject,
    private val espeak: EspeakPhonemizer
) : TinySwaraBengaliPhonemizer {
    private val vocab = config.getJSONObject("vocab")
    private val voice = inventory.getString("voice")
    private val consonants = inventory.getJSONArray("consonants").toStringSet()
    private val vowels = inventory.getJSONArray("vowels").toStringSet()
    private val phoneSet = consonants + vowels
    private val fallback = inventory.getJSONObject("fallback").toStringArrayMap()
    private val lexiconMap = lexicon.keys().asSequence().associateWith { lexicon.getString(it) }
    private val knownPhones = (phoneSet + fallback.keys).sortedByDescending { it.length }

    init {
        require(config.getJSONObject("model").optInt("vocab_size") == TinySwaraPhonemeSequence.VOCAB_SIZE) {
            "Tiny-Swara config does not describe the pinned 77-token model."
        }
        require(config.optString("frontend_fingerprint") == FRONTEND_FINGERPRINT) {
            "Tiny-Swara frontend fingerprint does not match the pinned checkpoint."
        }
        require(config.optInt("sample_rate") == TinySwaraOnnxRuntime.SAMPLE_RATE_HZ) {
            "Tiny-Swara sample rate does not match the Android audio contract."
        }
        require(vocab.length() == TinySwaraPhonemeSequence.VOCAB_SIZE) {
            "Tiny-Swara vocabulary must contain exactly 77 entries."
        }
        val required = SPECIALS + PUNCTUATION + phoneSet
        required.forEach { symbol ->
            require(vocab.has(symbol)) { "Tiny-Swara vocabulary is missing '$symbol'." }
        }
        require(voice == "bn") { "This adapter is pinned for the Bengali Tiny-Swara frontend." }
        require(consonants.isNotEmpty() && vowels.isNotEmpty() && fallback.isNotEmpty())
        require(config.optJSONArray("voices")?.length() == 2) {
            "Tiny-Swara must expose the pinned BF/BM speaker pair."
        }
    }

    override fun phonemize(text: String): TinySwaraPhonemeSequence {
        val normalized = TinySwaraBengaliTextNormalizer.normalize(text)
        val symbols = mutableListOf("<bos>")
        val stress = mutableListOf(0)

        for (chunk in chunks(normalized)) {
            if (chunk.punctuation) {
                if (symbols.lastOrNull() != chunk.text) {
                    symbols += chunk.text
                    stress += 0
                }
                continue
            }
            val words = speakMixed(chunk.text)
            for (word in words) {
                if (symbols.lastOrNull() in phoneSet || symbols.lastOrNull() == "<unk>") {
                    symbols += "<sp>"
                    stress += 0
                }
                for ((phone, level) in word) {
                    val mapped = canonical(phone)
                    val finalPhones = mapped ?: listOf("<unk>")
                    val carrier = finalPhones.indexOfFirst { it in vowels }.let { if (it < 0) 0 else it }
                    finalPhones.forEachIndexed { index, token ->
                        symbols += token
                        stress += if (index == carrier) level else 0
                    }
                }
            }
        }

        symbols += "<eos>"
        stress += 0
        require(symbols.any { it in phoneSet || it == "<unk>" }) {
            "The text has nothing Tiny-Swara can pronounce."
        }
        val tokenIds = symbols.map { symbol ->
            require(vocab.has(symbol)) { "Tiny-Swara emitted a symbol absent from its pinned vocabulary: $symbol" }
            vocab.getLong(symbol)
        }.toLongArray()
        return TinySwaraPhonemeSequence(tokenIds, stress.map(Int::toLong).toLongArray())
    }

    private fun speakMixed(piece: String): List<List<Pair<String, Int>>> {
        val words = mutableListOf<List<Pair<String, Int>>>()
        var position = 0
        LATIN_RUN.findAll(piece).forEach { match ->
            val prefix = piece.substring(position, match.range.first)
            if (prefix.isNotBlank()) words += speak(prefix, voice)
            val latin = match.value
            val bengali = lexiconMap[latin.lowercase(Locale.ROOT)]
            if (bengali != null) words += speak(bengali, voice)
            else words += speak(latin, "en-us")
            position = match.range.last + 1
        }
        val suffix = piece.substring(position)
        if (suffix.isNotBlank()) words += speak(suffix, voice)
        return words
    }

    private fun speak(piece: String, language: String): List<List<Pair<String, Int>>> {
        val raw = espeak.phonemize(piece.trim(), language)
            .replace('^', '')
            .replace('_', '')
            .replace(LANGUAGE_TAG, "")
            .trim()
        if (raw.isEmpty()) return emptyList()
        return raw.split(Regex("\\s+"))
            .filter(String::isNotBlank)
            .mapNotNull { token ->
                val parsed = parseIpaWord(token)
                parsed.takeIf { it.isNotEmpty() }
            }
    }

    private fun parseIpaWord(word: String): List<Pair<String, Int>> {
        val units = mutableListOf<Pair<String, Int>>()
        var pendingStress = 0
        var index = 0
        while (index < word.length) {
            val mark = STRESS_MARKS[word[index]]
            if (mark != null) {
                if (pendingStress == 0) pendingStress = mark
                index++
                continue
            }
            val unit = knownPhones.firstOrNull { word.startsWith(it, index) }
                ?: String(Character.toChars(word.codePointAt(index)))
            val clean = unit.filterNot { Character.getType(it) == Character.FORMAT.toInt() || it == '(' || it == ')' }
            if (clean.isNotEmpty()) units += clean to pendingStress
            pendingStress = 0
            index += unit.length
        }
        return units
    }

    private fun canonical(phone: String): List<String>? {
        if (phone in phoneSet) return listOf(phone)
        fallback[phone]?.let { return it }
        val stripped = Normalizer.normalize(phone, Normalizer.Form.NFD)
            .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() ||
                Character.getType(it) == Character.COMBINING_SPACING_MARK.toInt() ||
                Character.getType(it) == Character.ENCLOSING_MARK.toInt() }
        val candidates = listOf(stripped, stripped.replace("ː", ""), stripped + "ː")
        for (candidate in candidates) {
            if (candidate != phone && candidate in phoneSet) return listOf(candidate)
            if (candidate != phone) fallback[candidate]?.let { return it }
        }
        return null
    }

    private fun chunks(text: String): List<TextChunk> {
        val output = mutableListOf<TextChunk>()
        var start = 0
        for (index in text.indices) {
            val char = text[index]
            if (char.toString() !in PUNCTUATION) continue
            val previous = if (index > 0) text[index - 1] else null
            val next = if (index + 1 < text.length) text[index + 1] else null
            if (char == '\'' && previous.isAlphaNumeric() && next.isAlphaNumeric()) continue
            if (char in ",.:" && previous.isDigitChar() && next.isDigitChar()) continue
            if (char == '.') {
                val word = Regex("([A-Za-z]+)$").find(text.substring(0, index))?.groupValues?.get(1)
                if (word != null && word.lowercase(Locale.ROOT) in ABBREVIATIONS) continue
                if (previous.isLetterChar() && next.isLetterChar()) continue
            }
            val before = text.substring(start, index).trim()
            if (before.isNotEmpty()) output += TextChunk(false, before)
            output += TextChunk(true, char.toString())
            start = index + 1
        }
        val rest = text.substring(start).trim()
        if (rest.isNotEmpty()) output += TextChunk(false, rest)
        return output
    }

    private data class TextChunk(val punctuation: Boolean, val text: String)

    companion object {
        const val FRONTEND_FINGERPRINT = "54cece4f400be1fbb56c30bbeedbcdcf5d432702e6d8c6389f44fbb79dc4c94b"
        private val SPECIALS = listOf("<pad>", "<bos>", "<eos>", "<sp>", "<unk>")
        private val PUNCTUATION = listOf(",", ".", "?", "!", ";", ":", "\"", "'", "(", ")", "—", "…")
        private val STRESS_MARKS = mapOf('ˈ' to 1, 'ˌ' to 2)
        private val ABBREVIATIONS = setOf("mr", "mrs", "ms", "dr", "prof", "st", "jr", "sr", "vs", "etc")
        private val LATIN_RUN = Regex("[A-Za-z][A-Za-z']*")
                private val LANGUAGE_TAG = Regex("""\((?:_?[a-z0-9]_?){2,3}(?:-(?:_?[a-z0-9]_?)+)*\)""")

        suspend fun create(context: Context): TinySwaraBengaliFrontend {
            EspeakNative.initialize(context)
            val store = BundledTtsAssets(context)
            val config = JSONObject(store.materializeVerified("tiny-swara/config.json").readText())
            val inventory = JSONObject(store.materializeVerified("tiny-swara/inventory.json").readText())
            val lexicon = JSONObject(store.materializeVerified("tiny-swara/lexicon.json").readText())
            return TinySwaraBengaliFrontend(config, inventory, lexicon, EspeakPhonemizer(EspeakNative::phonemize))
        }

        internal fun forTesting(
            config: JSONObject,
            inventory: JSONObject,
            lexicon: JSONObject,
            espeak: EspeakPhonemizer
        ) = TinySwaraBengaliFrontend(config, inventory, lexicon, espeak)
    }
}

private fun JSONArray.toStringSet(): Set<String> =
    (0 until length()).map { getString(it) }.toSet()

private fun JSONObject.toStringArrayMap(): Map<String, List<String>> =
    keys().asSequence().associateWith { key ->
        getJSONArray(key).let { array -> (0 until array.length()).map(array::getString) }
    }

private fun Char?.isAlphaNumeric(): Boolean = this != null && Character.isLetterOrDigit(this)
private fun Char?.isDigitChar(): Boolean = this != null && Character.isDigit(this)
private fun Char?.isLetterChar(): Boolean = this != null && Character.isLetter(this)
