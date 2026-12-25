package com.deadshot.ai.core.audio

import android.content.Context
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.text.Normalizer
import java.util.ArrayDeque
import java.util.Locale
import java.util.Random
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Encodes every model phoneme as one vocabulary code point. Unknown symbols
 * must fail closed: silently dropping them changes pronunciation and can make
 * a malformed frontend look like successful but incorrect synthesis.
 */
internal fun encodeMithiPhonemes(phones: String, vocabulary: JSONObject): IntArray {
    require(phones.isNotBlank()) { "Mithi Tiny phonemizer returned no phones." }
    val symbols = phones.codePoints().toArray().map { String(Character.toChars(it)) }
    val missing = symbols.distinct().filterNot(vocabulary::has)
    require(missing.isEmpty()) {
        "Mithi Tiny phonemizer emitted symbols absent from the pinned vocabulary: ${missing.joinToString()}"
    }
    return (listOf(0) + symbols.map(vocabulary::getInt) + listOf(0)).toIntArray()
}

/**
 * Mithi Tiny Android inference engine.
 *
 * Uses the publisher's five modular ONNX graphs with dynamic sequence lengths:
 * word_encoder -> reader -> writer_mem -> autoregressive writer_kv -> decoder.
 * All sessions run through ONNX Runtime CPU; no Python, browser, WebGPU or
 * remote inference is involved. The graph/depth algorithm is adapted from the
 * MIT-licensed NekoSpeak mobile implementation (see THIRD_PARTY_NOTICES.md).
 */
class MithiTinyOnnxRuntime private constructor(
    context: Context,
    private val modelDirectory: File
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val environment = OrtEnvironment.getEnvironment()
    private val sessions = linkedMapOf<String, OrtSession>()
    private val sessionLifecycle = TinySwaraSessionLifecycle()
    private val espeakLeaseAcquired = AtomicBoolean(false)
    private val initializeMutex = Mutex()
    private val generationMutex = Mutex()
    private var phonemizer: MithiTinyPhonemizer? = null

    @Volatile private var initialized = false
    @Volatile private var stopRequested = false

    private lateinit var metadata: JSONObject
    private lateinit var voiceStyles: JSONObject
    private lateinit var vocabulary: JSONObject
    private var depth: MithiTinyDepth? = null
    private lateinit var languages: List<String>
    private lateinit var speakers: List<String>

    val sampleRateHz: Int = SAMPLE_RATE_HZ
    val isInitialized: Boolean get() = initialized && !sessionLifecycle.isClosed

    suspend fun initialize() = initializeMutex.withLock {
        if (isInitialized) return@withLock
        check(!sessionLifecycle.isClosed) { "Mithi Tiny runtime has already been closed." }
        withContext(Dispatchers.IO) {
            if (!espeakLeaseAcquired.get()) {
                EspeakNative.initialize(appContext)
                espeakLeaseAcquired.set(true)
            }
            check(modelDirectory.isDirectory) { "Mithi Tiny runtime assets are missing." }
            val config = readJson("config.json")
            metadata = readJson("mithi.json")
            voiceStyles = readJson("voices.json")
            vocabulary = config.getJSONObject("kokoro").getJSONObject("vocab")
            languages = metadata.getJSONArray("writer_langs").strings()
            speakers = metadata.getJSONArray("voices").strings()
            require(languages.containsAll(MithiTinyPhonemizer.SUPPORTED_LANGUAGES)) {
                "Mithi Tiny language metadata does not match the pinned multilingual frontend."
            }
            require(speakers.containsAll(listOf("satvik", "charvi"))) {
                "Mithi Tiny speaker metadata is incomplete."
            }
            val espeakFrontend = EspeakPhonemizer(EspeakNative::phonemize)
            val englishFrontend = MithiTinyEnglishFrontend.fromFiles(modelDirectory, espeakFrontend)
            phonemizer = MithiTinyPhonemizer(espeakFrontend, englishFrontend)
            depth = MithiTinyDepth(modelDirectory, metadata)

            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
                setInterOpNumThreads(1)
                // Upstream explicitly disables graph fusion on ARM: QLinear
                // signed/unsigned fusion can change quantized writer outputs.
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT)
            }
            try {
                GRAPH_NAMES.forEach { name ->
                    val graph = File(modelDirectory, "$name.onnx")
                    require(graph.isFile && graph.length() > MIN_GRAPH_BYTES) {
                        "Mithi Tiny graph '$name.onnx' is missing or truncated."
                    }
                    sessions[name] = environment.createSession(graph.absolutePath, options)
                }
                validateGraphContracts()
                initialized = true
            } catch (failure: Throwable) {
                sessions.values.forEach { runCatching { it.close() } }
                sessions.clear()
                throw failure
            } finally {
                options.close()
            }
        }
    }

    fun supportedVoices(): List<String> {
        check(isInitialized) { "Mithi Tiny runtime is not initialized." }
        return languages.flatMap { language -> speakers.map { "mithi:$language:$it" } }
    }

    /**
     * Synthesizes text into ordered 24 kHz mono float chunks. Sentences are split
     * at clause boundaries and at the model's 120-character autoregressive limit.
     */
    suspend fun synthesize(
        text: String,
        language: String = "bn",
        speaker: String = "charvi",
        speed: Float = 1.0f
    ): List<FloatArray> = generationMutex.withLock {
        withContext(Dispatchers.Default) {
            check(isInitialized) { "Mithi Tiny runtime is not initialized or has been closed." }
            val normalizedLanguage = language.trim().lowercase(Locale.ROOT)
            require(normalizedLanguage in languages) { "Mithi Tiny does not support '$language'." }
            require(speaker in speakers) { "Mithi Tiny voice '$speaker' is not available." }
            require(speed in 0.5f..2.0f) { "Mithi Tiny speed must be between 0.5x and 2.0x." }
            require(text.isNotBlank() && text.codePointCount(0, text.length) <= MAX_INPUT_CODE_POINTS) {
                "Mithi Tiny input is empty or exceeds the supported text limit."
            }

            stopRequested = false
            val job = currentCoroutineContext()[Job]
            val langIndex = languages.indexOf(normalizedLanguage)
            val result = mutableListOf<FloatArray>()
            var totalSamples = 0
            val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
                .replace('।', '.')
                .replace('॥', '.')
            for (sentence in normalized.split(Regex("(?<=[.!?])\\s+"))) {
                var remaining = sentence.trim()
                while (remaining.isNotEmpty()) {
                    currentCoroutineContext().ensureActive()
                    check(!stopRequested) { "Mithi Tiny generation was stopped." }
                    val cut = if (remaining.length <= MAX_SENTENCE_CHARS) remaining.length
                    else remaining.lastIndexOf(' ', MAX_SENTENCE_CHARS).takeIf { it > 0 } ?: MAX_SENTENCE_CHARS
                    var safeCut = cut
                    if (safeCut in 1 until remaining.length &&
                        Character.isHighSurrogate(remaining[safeCut - 1]) &&
                        Character.isLowSurrogate(remaining[safeCut])
                    ) safeCut--
                    val chunk = remaining.take(safeCut)
                    remaining = remaining.drop(safeCut).trimStart()
                    val audio = sessionLifecycle.withSession {
                        synthesizeChunk(chunk, normalizedLanguage, langIndex, speaker, speed) {
                            stopRequested || job?.isActive == false
                        }
                    }
                    require(audio.isNotEmpty() && audio.size <= MAX_AUDIO_SAMPLES && audio.all { it.isFinite() }) {
                        "Mithi Tiny produced an empty, oversized or non-finite waveform."
                    }
                    totalSamples = Math.addExact(totalSamples, audio.size)
                    require(totalSamples <= MAX_COMBINED_AUDIO_SAMPLES) {
                        "Mithi Tiny narration chunk exceeds the five-minute audio bound."
                    }
                    result += audio
                }
            }
            require(result.isNotEmpty()) { "Mithi Tiny did not produce any audio chunks." }
            result
        }
    }

    fun cancelCurrentGeneration() {
        stopRequested = true
    }

    override fun close() {
        stopRequested = true
        try {
            sessionLifecycle.close {
                initialized = false
                sessions.values.forEach { runCatching { it.close() } }
                sessions.clear()
            }
        } finally {
            phonemizer = null
            depth = null
            if (this::metadata.isInitialized) metadata = JSONObject()
            if (this::voiceStyles.isInitialized) voiceStyles = JSONObject()
            if (this::vocabulary.isInitialized) vocabulary = JSONObject()
            if (this::languages.isInitialized) languages = emptyList()
            if (this::speakers.isInitialized) speakers = emptyList()
            if (espeakLeaseAcquired.compareAndSet(true, false)) EspeakNative.release()
        }
    }

    private fun readJson(name: String): JSONObject =
        JSONObject(File(modelDirectory, name).readText(Charsets.UTF_8))

    private fun validateGraphContracts() {
        val contracts = mapOf(
            "word_encoder" to (setOf("chars", "word_mask", "lang") to setOf("vec")),
            "reader" to (setOf("enc_ids", "word_vec", "has_word", "spk", "lang") to setOf("H")),
            "writer_mem" to (setOf("H") to setOf("mem_k", "mem_v")),
            "writer_kv" to (
                setOf("hrow", "dec_id", "prev", "first", "past_k", "past_v", "mem_k", "mem_v") to
                    setOf("h", "present_k", "present_v")
                ),
            "decoder" to (setOf("ids", "aln", "f0", "en", "style") to setOf("audio"))
        )
        contracts.forEach { (name, contract) ->
            val session = sessions.getValue(name)
            val missingInputs = contract.first - session.inputInfo.keys
            val missingOutputs = contract.second - session.outputInfo.keys
            check(missingInputs.isEmpty() && missingOutputs.isEmpty()) {
                "Mithi Tiny graph '$name' contract mismatch. Missing inputs=$missingInputs outputs=$missingOutputs."
            }
        }
        fun tensorType(graph: String, input: String, expected: OnnxJavaType) {
            val info = sessions.getValue(graph).inputInfo[input]?.info as? TensorInfo
                ?: error("Mithi Tiny graph '$graph' input '$input' is not a tensor.")
            check(info.type == expected) {
                "Mithi Tiny graph '$graph' input '$input' has type ${info.type}; expected $expected."
            }
        }
        fun outputType(graph: String, output: String, expected: OnnxJavaType) {
            val info = sessions.getValue(graph).outputInfo[output]?.info as? TensorInfo
                ?: error("Mithi Tiny graph '$graph' output '$output' is not a tensor.")
            check(info.type == expected) {
                "Mithi Tiny graph '$graph' output '$output' has type ${info.type}; expected $expected."
            }
        }
        mapOf(
            "word_encoder" to mapOf("chars" to OnnxJavaType.INT64, "word_mask" to OnnxJavaType.BOOL, "lang" to OnnxJavaType.INT64),
            "reader" to mapOf("enc_ids" to OnnxJavaType.INT64, "word_vec" to OnnxJavaType.FLOAT, "has_word" to OnnxJavaType.BOOL, "spk" to OnnxJavaType.INT64, "lang" to OnnxJavaType.INT64),
            "writer_mem" to mapOf("H" to OnnxJavaType.FLOAT, "lang" to OnnxJavaType.INT64),
            "writer_kv" to mapOf("hrow" to OnnxJavaType.FLOAT, "dec_id" to OnnxJavaType.INT64, "prev" to OnnxJavaType.INT64, "first" to OnnxJavaType.BOOL, "past_k" to OnnxJavaType.FLOAT, "past_v" to OnnxJavaType.FLOAT, "mem_k" to OnnxJavaType.FLOAT, "mem_v" to OnnxJavaType.FLOAT),
            "decoder" to mapOf("ids" to OnnxJavaType.INT64, "aln" to OnnxJavaType.FLOAT, "f0" to OnnxJavaType.FLOAT, "en" to OnnxJavaType.FLOAT, "style" to OnnxJavaType.FLOAT)
        ).forEach { (graph, inputs) -> inputs.forEach { (name, type) -> tensorType(graph, name, type) } }
        contracts.forEach { (graph, contract) ->
            contract.second.forEach { output -> outputType(graph, output, OnnxJavaType.FLOAT) }
        }

        // The writer KV cache and decoder alignment must be truly dynamic.
        // A fixed-length browser/demo export would pass name checks but fail
        // after the first autoregressive token or when sentence length varies.
        listOf(
            Triple("word_encoder", "chars", 1),
            Triple("word_encoder", "chars", 2),
            Triple("word_encoder", "word_mask", 1),
            Triple("reader", "enc_ids", 1),
            Triple("reader", "word_vec", 1),
            Triple("reader", "has_word", 1),
            Triple("writer_kv", "past_k", 3),
            Triple("writer_kv", "past_v", 3),
            Triple("writer_kv", "mem_k", 3),
            Triple("writer_kv", "mem_v", 3),
            Triple("decoder", "ids", 1),
            Triple("decoder", "aln", 1),
            Triple("decoder", "aln", 2)
        ).forEach { (graph, input, axis) ->
            val info = sessions.getValue(graph).inputInfo[input]?.info as? TensorInfo
                ?: error("Mithi Tiny graph '$graph' input '$input' is not a tensor.")
            check(info.shape.getOrNull(axis) == -1L) {
                "Mithi Tiny graph '$graph' input '$input' axis $axis must be dynamic for variable-length inference."
            }
        }
    }

    private fun longTensor(values: LongArray, vararg shape: Int): OnnxTensor =
        OnnxTensor.createTensor(environment, LongBuffer.wrap(values), shape.map(Int::toLong).toLongArray())

    private fun floatTensor(values: FloatArray, vararg shape: Int): OnnxTensor =
        OnnxTensor.createTensor(environment, FloatBuffer.wrap(values), shape.map(Int::toLong).toLongArray())

    private fun boolTensor(values: ByteArray, vararg shape: Int): OnnxTensor =
        OnnxTensor.createTensor(
            environment,
            ByteBuffer.wrap(values),
            shape.map(Int::toLong).toLongArray(),
            OnnxJavaType.BOOL
        )

    private fun scalar(value: Int) = longTensor(longArrayOf(value.toLong()), 1)

    private fun runGraph(
        name: String,
        inputs: Map<String, OnnxTensor>,
        vararg outputs: String
    ): List<FloatArray> {
        try {
            return sessions.getValue(name).run(inputs).use { result ->
                outputs.map { outputName ->
                    val tensor = result.get(outputName).orElseThrow {
                        IllegalStateException("Mithi Tiny graph '$name' returned no '$outputName' tensor.")
                    } as? OnnxTensor ?: throw IllegalStateException(
                        "Mithi Tiny graph '$name' returned a non-tensor '$outputName' output."
                    )
                    val buffer = tensor.floatBuffer
                    FloatArray(buffer.remaining()).also { buffer.get(it) }
                }
            }
        } finally {
            inputs.values.forEach { runCatching { it.close() } }
        }
    }

    private fun words(text: String): List<String> =
        text.trim().split(Regex("\\s+")).filter(String::isNotEmpty)

    private fun JSONArray.strings(): List<String> =
        (0 until length()).map { getString(it) }

    private fun wordVectors(
        words: List<String>,
        owners: IntArray,
        groups: Int,
        languageIndex: Int
    ): Pair<FloatArray, ByteArray> {
        val dimension = metadata.optInt("word_dim", 192)
        val aligned = FloatArray(owners.size * dimension)
        val hasWord = ByteArray(owners.size)
        if (groups != words.size || words.isEmpty()) return aligned to hasWord

        val encoder = metadata.getJSONObject("word_encoder")
        val charMap = encoder.getJSONArray("chars").strings().withIndex().associate {
            it.value to (it.index + 2).toLong()
        }
        val maxCharacters = encoder.getInt("max_chars")
        val codePoints = words.map { it.codePoints().limit(maxCharacters.toLong()).toArray() }
        val width = codePoints.maxOf { it.size }.coerceAtLeast(1)
        val chars = LongArray(words.size * width) { encoder.getLong("pad") }
        for ((wordIndex, points) in codePoints.withIndex()) {
            points.forEachIndexed { characterIndex, codePoint ->
                chars[wordIndex * width + characterIndex] =
                    charMap[String(Character.toChars(codePoint))] ?: encoder.getLong("unk")
            }
        }
        val vectors = runGraph(
            "word_encoder",
            mapOf(
                "chars" to longTensor(chars, 1, words.size, width),
                "word_mask" to boolTensor(ByteArray(words.size) { 1 }, 1, words.size),
                "lang" to scalar(languageIndex)
            ),
            "vec"
        ).single()

        owners.forEachIndexed { index, owner ->
            if (owner >= 0) hasWord[index] = 1
            val sourceOffset = max(owner, 0) * dimension
            vectors.copyInto(aligned, index * dimension, sourceOffset, sourceOffset + dimension)
        }
        return aligned to hasWord
    }

    private fun synthesizeChunk(
        text: String,
        language: String,
        languageIndex: Int,
        speaker: String,
        speed: Float,
        cancelled: () -> Boolean
    ): FloatArray {
        check(!cancelled()) { "Mithi Tiny generation was stopped." }
        val activePhonemizer = phonemizer ?: error("Mithi Tiny frontend has been released.")
        val activeDepth = depth ?: error("Mithi Tiny depth model has been released.")
        val phones = activePhonemizer.phonemize(text, language)
        val ids = encodeMithiPhonemes(phones, vocabulary).toList()
        require(ids.size in 3..404) { "Mithi Tiny text produced no usable phonemes or is too long." }

        val wordList = words(text)
        val tokenCount = ids.size
        var lastWord = -1
        var insideWord = false
        val owners = IntArray(tokenCount) { index ->
            val token = ids[index]
            when {
                index == 0 || index == tokenCount - 1 || token == 16 -> {
                    insideWord = false
                    -1
                }
                token in 1..15 -> lastWord
                else -> {
                    if (!insideWord) lastWord++
                    insideWord = true
                    lastWord
                }
            }
        }
        val (wordVectors, hasWord) = wordVectors(wordList, owners, lastWord + 1, languageIndex)
        val hidden = runGraph(
            "reader",
            mapOf(
                "enc_ids" to longTensor(ids.map(Int::toLong).toLongArray(), 1, tokenCount),
                "word_vec" to floatTensor(wordVectors, 1, tokenCount, wordVectors.size / tokenCount),
                "has_word" to boolTensor(hasWord, 1, tokenCount),
                "spk" to scalar(speakers.indexOf(speaker)),
                "lang" to scalar(languageIndex)
            ),
            "H"
        ).single()

        val dimension = 192
        val layers = 2
        val heads = 4
        val headDimension = dimension / heads
        val (memoryKey, memoryValue) = runGraph(
            "writer_mem",
            mapOf("H" to floatTensor(hidden, 1, tokenCount, dimension)),
            "mem_k", "mem_v"
        )
        var pastKey = FloatArray(0)
        var pastValue = FloatArray(0)
        val rows = mutableListOf<LongArray>()
        val decoderIds = mutableListOf<Long>()
        val pauseIds = metadata.getJSONArray("pause_ids").let { array ->
            (0 until array.length()).map(array::getInt).toSet()
        }
        val breathId = metadata.getInt("breath_id")
        val inference = metadata.getJSONObject("inference")
        var previousPitch = metadata.getInt("REF_P")
        var previousEnergy = metadata.getInt("REF_E")
        val random = Random(inference.optLong("seed", 0L))
        val queue = ArrayDeque<Pair<Int, Int>>()
        ids.forEachIndexed { index, token -> queue.add(token to index) }

        while (queue.isNotEmpty()) {
            check(!cancelled()) { "Mithi Tiny generation was stopped." }
            val (token, tokenIndex) = queue.removeFirst()
            val position = rows.size
            require(position < MAX_WRITER_STEPS) { "Mithi Tiny writer exceeded its autoregressive step bound." }
            val (hiddenRow, newKey, newValue) = runGraph(
                "writer_kv",
                mapOf(
                    "hrow" to floatTensor(hidden.copyOfRange(tokenIndex * dimension, (tokenIndex + 1) * dimension), 1, 1, dimension),
                    "dec_id" to longTensor(longArrayOf(token.toLong()), 1, 1),
                    "prev" to longTensor(rows.lastOrNull() ?: LongArray(13), 1, 13),
                    "first" to floatTensor(floatArrayOf(if (position == 0) 1f else 0f), 1),
                    "past_k" to floatTensor(pastKey, layers, 1, heads, position, headDimension),
                    "past_v" to floatTensor(pastValue, layers, 1, heads, position, headDimension),
                    "mem_k" to floatTensor(memoryKey, layers, 1, heads, tokenCount, headDimension),
                    "mem_v" to floatTensor(memoryValue, layers, 1, heads, tokenCount, headDimension)
                ),
                "h", "present_k", "present_v"
            )
            pastKey = newKey
            pastValue = newValue
            val row = activeDepth.sampleCodes(
                hiddenRow,
                token in pauseIds && token != breathId && queue.isNotEmpty(),
                previousPitch,
                previousEnergy,
                random
            )
            rows += row
            decoderIds += token.toLong()
            if (row[1] == 1L) previousPitch = row[8].toInt()
            previousEnergy = row[11].toInt()
            if (row[12] == 1L) queue.addFirst(breathId to tokenIndex)
        }

        var carry = 0f
        val edgeMax = inference.getInt("edge_max")
        val durations = IntArray(rows.size) { index ->
            val raw = rows[index][0].toInt()
            val scaled = (if (index == 0 || index == rows.lastIndex) min(raw, edgeMax) else raw) / speed + carry
            val rounded = scaled.roundToInt().coerceAtLeast(0)
            carry = scaled - rounded
            rounded
        }
        val frames = durations.sum()
        require(frames in 1..MAX_OUTPUT_FRAMES) { "Mithi Tiny duration prediction exceeded its frame limit." }
        val (f0, energy) = activeDepth.prosody(rows, durations)
        val alignment = FloatArray(rows.size * frames)
        var position = 0
        for (index in durations.indices) {
            repeat(durations[index]) { alignment[index * frames + position++] = 1f }
        }
        check(!cancelled()) { "Mithi Tiny generation was stopped." }
        val styleArray = voiceStyles.getJSONArray(speaker)
        require(styleArray.length() == 128) { "Mithi Tiny speaker style vector must have 128 values." }
        val style = FloatArray(128) { styleArray.getDouble(it).toFloat() }
        val audio = runGraph(
            "decoder",
            mapOf(
                "ids" to longTensor(decoderIds.toLongArray(), 1, decoderIds.size),
                "aln" to floatTensor(alignment, 1, decoderIds.size, frames),
                "f0" to floatTensor(f0, 1, f0.size),
                "en" to floatTensor(energy, 1, energy.size),
                "style" to floatTensor(style, 1, style.size)
            ),
            "audio"
        ).single()
        check(!cancelled()) { "Mithi Tiny generation was stopped." }
        return audio
    }

    companion object {
        const val SAMPLE_RATE_HZ = 24_000
        private const val MAX_INPUT_CODE_POINTS = 200_000
        private const val MAX_SENTENCE_CHARS = 120
        private const val MAX_WRITER_STEPS = 820
        private const val MAX_OUTPUT_FRAMES = 1_200
        private const val MAX_AUDIO_SAMPLES = SAMPLE_RATE_HZ * 20
        private const val MAX_COMBINED_AUDIO_SAMPLES = SAMPLE_RATE_HZ * 300
        private const val MIN_GRAPH_BYTES = 1_024L
        private val GRAPH_NAMES = listOf("word_encoder", "reader", "writer_mem", "writer_kv", "decoder")

        suspend fun createBundled(context: Context): MithiTinyOnnxRuntime {
            val appContext = context.applicationContext
            val directory = MithiTinyAssetInstaller(appContext).install()
            val runtime = MithiTinyOnnxRuntime(appContext, directory)
            try {
                runtime.initialize()
                return runtime
            } catch (failure: Throwable) {
                runtime.close()
                throw failure
            }
        }
    }
}
