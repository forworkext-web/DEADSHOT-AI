package com.deadshot.ai.core.audio

import android.content.Context
import android.media.MediaPlayer
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.TensorInfo
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.io.FileOutputStream
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Exact tensor contract for Xeven7/tiny-swara INT8:
 * tokens/stress [1,N] int64; voice [1] int64; speed/pitch_shift/pitch_range [1] float32.
 * The ONNX graph returns float32 mono waveform at 24 kHz and token durations.
 */
class TinySwaraPhonemeSequence(
    tokenIds: LongArray,
    stress: LongArray
) {
    // LongArray is mutable: snapshot constructor inputs and never expose the
    // internal buffers, otherwise a caller could mutate IDs after validation.
    private val tokenIdValues = tokenIds.copyOf()
    private val stressValues = stress.copyOf()

    val tokenIds: LongArray get() = tokenIdValues.copyOf()
    val stress: LongArray get() = stressValues.copyOf()

    init {
        require(tokenIdValues.isNotEmpty() && tokenIdValues.size == stressValues.size)
        require(tokenIdValues.size <= MAX_TOKENS)
        require(tokenIdValues.all { it in 0L until VOCAB_SIZE.toLong() }) {
            "Tiny-Swara token IDs must be within the pinned 77-entry training vocabulary."
        }
        require(stressValues.all { it in 0L..2L }) { "Tiny-Swara stress values must be 0, 1 or 2." }
    }

    companion object {
        const val MAX_TOKENS = 512
        const val VOCAB_SIZE = 77
    }
}

/** Production frontend must be the Bengali-patched eSpeak NG implementation. */
fun interface TinySwaraBengaliPhonemizer {
    fun phonemize(text: String): TinySwaraPhonemeSequence
}

enum class TinySwaraVoice(val graphIndex: Long) { BF(0), BM(1) }

data class TinySwaraAudio(
    val file: File,
    val sampleRateHz: Int = 24_000,
    val channels: Int = 1,
    val voice: TinySwaraVoice,
    val durationSamples: Int,
    val sha256: String
)

/**
 * ONNX Runtime CPU adapter. This class intentionally accepts a phonemizer
 * dependency instead of pretending Android platform TTS or generic eSpeak
 * output is compatible with Tiny-Swara's 77-token Bengali training inventory.
 */
class TinySwaraOnnxRuntime(
    context: Context,
    phonemizer: TinySwaraBengaliPhonemizer,
    private val modelFile: File
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val env = OrtEnvironment.getEnvironment()
    private val sessionLifecycle = TinySwaraSessionLifecycle()
    @Volatile private var activePhonemizer: TinySwaraBengaliPhonemizer? = phonemizer
    private val generationMutex = Mutex()
    private val espeakLeaseAcquired = AtomicBoolean(false)
    @Volatile private var stopRequested = false
    private val session: OrtSession

    init {
        require(modelFile.isFile && modelFile.length() > MIN_MODEL_BYTES) {
            "Tiny-Swara INT8 ONNX model is missing or truncated."
        }
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val createdSession = try {
            env.createSession(modelFile.absolutePath, options)
        } finally {
            // SessionOptions owns native resources independently of the session.
            // Release them even when model parsing or session creation fails.
            options.close()
        }
        try {
            validateGraphContract(createdSession)
            session = createdSession
        } catch (failure: Throwable) {
            // A graph-contract mismatch must not leak the native ONNX session.
            runCatching { createdSession.close() }
            throw failure
        }
    }

    suspend fun synthesize(
        text: String,
        voice: TinySwaraVoice = TinySwaraVoice.BF,
        speed: Float = 1.0f,
        pitchShift: Float = 0.0f,
        pitchRange: Float = 1.0f
    ): TinySwaraAudio = generationMutex.withLock {
        withContext(Dispatchers.Default) {
            currentCoroutineContext().ensureActive()
            check(!sessionLifecycle.isClosed) { "Tiny-Swara runtime is closed." }
            stopRequested = false
            val normalizedText = TinySwaraBengaliTextNormalizer.normalize(text)
            require(speed in 0.5f..2.0f && pitchShift in -1.0f..1.0f && pitchRange in 0.25f..2.0f) {
                "Tiny-Swara voice controls are outside the supported safe range."
            }

            // The checkpoint accepts at most 512 phoneme tokens per graph call.
            // Split long scripts at sentence/word boundaries, then concatenate the
            // independently synthesized waveforms into one deterministic WAV.
            val textSegments = CreatorNarrationText.chunk(normalizedText, MAX_TEXT_SEGMENT_CHARS)
            val waveforms = mutableListOf<FloatArray>()
            textSegments.forEach { segment ->
                currentCoroutineContext().ensureActive()
                check(!stopRequested && !sessionLifecycle.isClosed) { "Tiny-Swara generation was stopped or closed." }
                val frontend = activePhonemizer ?: error("Tiny-Swara frontend has been released.")
                val sequence = sessionLifecycle.withSession { frontend.phonemize(segment) }
                require(sequence.tokenIds.size in 2..TinySwaraPhonemeSequence.MAX_TOKENS) {
                    "Tiny-Swara text segment exceeds the 512-token graph limit."
                }
                waveforms += synthesizeSequence(sequence, voice, speed, pitchShift, pitchRange)
            }
            val silenceSamples = if (waveforms.size > 1) SILENCE_SAMPLES else 0
            val totalSamples = waveforms.sumOf { it.size } + silenceSamples * (waveforms.size - 1).coerceAtLeast(0)
            require(totalSamples in 1..MAX_COMBINED_OUTPUT_SAMPLES) {
                "Tiny-Swara combined narration exceeds the supported output duration."
            }
            val waveform = FloatArray(totalSamples)
            var offset = 0
            waveforms.forEachIndexed { index, part ->
                part.copyInto(waveform, offset)
                offset += part.size
                if (index != waveforms.lastIndex) offset += silenceSamples
            }
            currentCoroutineContext().ensureActive()
            check(!stopRequested && !sessionLifecycle.isClosed) { "Tiny-Swara generation was stopped or closed." }
            val wav = File(appContext.cacheDir, "tiny-swara-" + System.nanoTime() + ".wav")
            try {
                writePcm16Wav(wav, waveform)
                currentCoroutineContext().ensureActive()
                TinySwaraAudio(wav, voice = voice, durationSamples = waveform.size, sha256 = sha256(wav))
            } catch (failure: Throwable) {
                wav.delete()
                throw failure
            }
        }
    }

    fun cancelCurrentGeneration() {
        stopRequested = true
    }

    private suspend fun synthesizeSequence(
        sequence: TinySwaraPhonemeSequence,
        voice: TinySwaraVoice,
        speed: Float,
        pitchShift: Float,
        pitchRange: Float
    ): FloatArray {
        currentCoroutineContext().ensureActive()
        check(!stopRequested && !sessionLifecycle.isClosed) { "Tiny-Swara generation was stopped or closed." }
        val tokenIds = sequence.tokenIds
        val stress = sequence.stress
        val tensors = linkedMapOf<String, OnnxTensor>()
        try {
            tensors["tokens"] = OnnxTensor.createTensor(
                env, LongBuffer.wrap(tokenIds), longArrayOf(1, tokenIds.size.toLong())
            )
            tensors["stress"] = OnnxTensor.createTensor(
                env, LongBuffer.wrap(stress), longArrayOf(1, stress.size.toLong())
            )
            tensors["voice"] = OnnxTensor.createTensor(
                env, LongBuffer.wrap(longArrayOf(voice.graphIndex)), longArrayOf(1)
            )
            tensors["speed"] = floatTensor(speed)
            tensors["pitch_shift"] = floatTensor(pitchShift)
            tensors["pitch_range"] = floatTensor(pitchRange)
            val (waveform, durations) = sessionLifecycle.withSession {
                session.run(tensors).use { result ->
                    val audioOutput = result.get("audio").orElseThrow {
                        IllegalStateException("Tiny-Swara returned no audio output.")
                    }
                    val durationOutput = result.get("durations").orElseThrow {
                        IllegalStateException("Tiny-Swara returned no token-duration output.")
                    }
                    val audio = (audioOutput.value as? Array<FloatArray>)?.firstOrNull()?.copyOf()
                        ?: throw IllegalStateException("Tiny-Swara returned an unsupported waveform tensor.")
                    val durationValues = (durationOutput.value as? Array<LongArray>)?.firstOrNull()?.copyOf()
                        ?: throw IllegalStateException("Tiny-Swara returned unsupported token durations.")
                    audio to durationValues
                }
            }
            require(durations.size == tokenIds.size && durations.all { it >= 0L }) {
                "Tiny-Swara returned token durations that do not match the input sequence."
            }
            require(waveform.isNotEmpty() && waveform.size <= MAX_OUTPUT_SAMPLES) {
                "Tiny-Swara returned an empty or oversized waveform."
            }
            require(waveform.all { it.isFinite() }) {
                "Tiny-Swara returned non-finite audio samples."
            }
            currentCoroutineContext().ensureActive()
            check(!stopRequested && !sessionLifecycle.isClosed) { "Tiny-Swara generation was stopped or closed." }
            return waveform
        } finally {
            tensors.values.forEach { runCatching { it.close() } }
        }
    }

    /** Plays a generated 24 kHz mono WAV without using Android's speech engine. */
    suspend fun play(audio: TinySwaraAudio) = withContext(Dispatchers.IO) {
        check(audio.file.isFile && sha256(audio.file) == audio.sha256) {
            "Tiny-Swara WAV is missing or failed its SHA-256 check."
        }
        val player = MediaPlayer()
        try {
            player.setDataSource(audio.file.absolutePath)
            player.prepare()
            kotlinx.coroutines.suspendCancellableCoroutine<Unit> { continuation ->
                // Install callbacks before start(): short utterances can otherwise finish
                // before the completion listener exists, leaving the coroutine suspended.
                player.setOnCompletionListener {
                    if (continuation.isActive) continuation.resume(Unit)
                }
                player.setOnErrorListener { _, what, extra ->
                    if (continuation.isActive) continuation.resumeWith(
                        Result.failure(IllegalStateException("Tiny-Swara playback failed ($what/$extra)."))
                    )
                    true
                }
                continuation.invokeOnCancellation {
                    runCatching { if (player.isPlaying) player.stop() }
                }
                try {
                    player.start()
                } catch (failure: Throwable) {
                    if (continuation.isActive) continuation.resumeWith(Result.failure(failure))
                }
            }
        } finally {
            player.release()
        }
    }

    private fun floatTensor(value: Float): OnnxTensor =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(value)), longArrayOf(1))

    private fun validateGraphContract(candidate: OrtSession) {
        val inputs = candidate.inputInfo.keys
        val required = setOf("tokens", "stress", "voice", "speed", "pitch_shift", "pitch_range")
        check(inputs.containsAll(required)) {
            "Tiny-Swara graph input contract mismatch. Missing: " + (required - inputs).joinToString()
        }
        val outputs = candidate.outputInfo.keys
        val requiredOutputs = setOf("audio", "durations")
        check(outputs.containsAll(requiredOutputs)) {
            "Tiny-Swara graph output contract mismatch. Missing: " + (requiredOutputs - outputs).joinToString()
        }
        fun input(name: String): TensorInfo =
            candidate.inputInfo[name]?.info as? TensorInfo
                ?: error("Tiny-Swara input '" + name + "' is not a tensor.")
        fun output(name: String): TensorInfo =
            candidate.outputInfo[name]?.info as? TensorInfo
                ?: error("Tiny-Swara output '" + name + "' is not a tensor.")
        check(input("tokens").type == OnnxJavaType.INT64 && input("stress").type == OnnxJavaType.INT64)
        check(input("voice").type == OnnxJavaType.INT64)
        check(listOf("speed", "pitch_shift", "pitch_range").all { input(it).type == OnnxJavaType.FLOAT })
        check(output("audio").type == OnnxJavaType.FLOAT && output("durations").type == OnnxJavaType.INT64)
        listOf("voice", "speed", "pitch_shift", "pitch_range").forEach { name ->
            check(input(name).shape.contentEquals(longArrayOf(1L))) {
                "Tiny-Swara '$name' input must have the fixed [1] batch shape."
            }
        }
        listOf("tokens", "stress").forEach { name ->
            val shape = input(name).shape
            check(shape.size == 2 && shape[0] == 1L && shape[1] == -1L) {
                "Tiny-Swara '" + name + "' input must have a dynamic [1,N] token axis."
            }
        }
        listOf("audio", "durations").forEach { name ->
            val shape = output(name).shape
            check(shape.size == 2 && shape[0] == 1L && shape[1] == -1L) {
                "Tiny-Swara '" + name + "' output must have a dynamic [1,N] axis."
            }
        }
    }

    override fun close() {
        stopRequested = true
        try {
            sessionLifecycle.close { session.close() }
        } finally {
            activePhonemizer = null
            if (espeakLeaseAcquired.compareAndSet(true, false)) EspeakNative.release()
        }
    }

    private fun writePcm16Wav(file: File, samples: FloatArray) {
        require(samples.all { it.isFinite() }) { "Tiny-Swara waveform contains non-finite samples." }
        val peak = samples.maxOf { abs(it) }.coerceAtLeast(1e-7f)
        val pcmBytes = samples.size * 2
        FileOutputStream(file).use { out ->
            out.write("RIFF".toByteArray(Charsets.US_ASCII))
            writeLeInt(out, 36 + pcmBytes)
            out.write("WAVEfmt ".toByteArray(Charsets.US_ASCII))
            writeLeInt(out, 16)
            writeLeShort(out, 1)
            writeLeShort(out, 1)
            writeLeInt(out, SAMPLE_RATE_HZ)
            writeLeInt(out, SAMPLE_RATE_HZ * 2)
            writeLeShort(out, 2)
            writeLeShort(out, 16)
            out.write("data".toByteArray(Charsets.US_ASCII))
            writeLeInt(out, pcmBytes)
            samples.forEach { sample ->
                val normalized = (sample / peak * 0.9f).coerceIn(-1.0f, 1.0f)
                val value = (normalized * if (normalized < 0) 32768f else 32767f).toInt()
                writeLeShort(out, value)
            }
            out.fd.sync()
        }
    }

    private fun sha256(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun writeLeInt(out: FileOutputStream, value: Int) {
        repeat(4) { out.write(value ushr (8 * it) and 0xff) }
    }
    private fun writeLeShort(out: FileOutputStream, value: Int) {
        out.write(value and 0xff); out.write(value ushr 8 and 0xff)
    }

    companion object {
        suspend fun createBundled(context: Context): TinySwaraOnnxRuntime {
            val appContext = context.applicationContext
            EspeakNative.initialize(appContext)
            try {
                val store = BundledTtsAssets(appContext)
                val model = store.materializeVerified("tiny-swara/onnx/tiny-swara-int8.onnx")
                val frontend = TinySwaraBengaliFrontend.create(appContext)
                return TinySwaraOnnxRuntime(appContext, frontend, model).also {
                    it.espeakLeaseAcquired.set(true)
                }
            } catch (failure: Throwable) {
                EspeakNative.release()
                throw failure
            }
        }

        const val SAMPLE_RATE_HZ = 24_000
        private const val MIN_MODEL_BYTES = 1024L
        private const val MAX_OUTPUT_SAMPLES = SAMPLE_RATE_HZ * 32
        private const val MAX_TEXT_SEGMENT_CHARS = 100
        private const val MAX_COMBINED_OUTPUT_SAMPLES = SAMPLE_RATE_HZ * 300
        private const val SILENCE_SAMPLES = SAMPLE_RATE_HZ / 20
    }
}
