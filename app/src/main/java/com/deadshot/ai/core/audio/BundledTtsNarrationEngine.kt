package com.deadshot.ai.core.audio

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

/** Backend router for the two bundled offline neural TTS engines. */
internal object CreatorNarratorIdentityLock { val monitor = Any() }

internal object CreatorNarrationEngineRouter {
    fun resolve(engineId: String, language: String): String? {
        val requested = engineId.trim().lowercase(Locale.ROOT)
        val lang = language.trim().lowercase(Locale.ROOT)
        require(lang.isNotBlank()) { "Narration language is missing." }
        return when (requested) {
            "auto" -> when {
                lang == "bn" -> BundledTtsNarrationEngine.ENGINE_TINY_SWARA
                lang in MithiTinyPhonemizer.SUPPORTED_LANGUAGES ->
                    BundledTtsNarrationEngine.ENGINE_MITHI_TINY
                else -> null
            }
            BundledTtsNarrationEngine.ENGINE_TINY_SWARA -> {
                require(lang == "bn") { "Tiny-Swara is the Bengali-only narration engine." }
                BundledTtsNarrationEngine.ENGINE_TINY_SWARA
            }
            BundledTtsNarrationEngine.ENGINE_MITHI_TINY -> {
                require(lang in MithiTinyPhonemizer.SUPPORTED_LANGUAGES) {
                    "Mithi Tiny does not support the requested narration language."
                }
                BundledTtsNarrationEngine.ENGINE_MITHI_TINY
            }
            "android-platform" -> null
            else -> throw IllegalArgumentException("Unknown narration engine: " + engineId)
        }
    }
}

class BundledTtsNarrationEngine(context: Context) {
    private val appContext = context.applicationContext

    suspend fun generate(
        projectId: String,
        textChunks: List<String>,
        languageTag: String,
        channelId: String,
        engineId: String,
        speed: Float = 0.94f,
        tinySwaraVoice: TinySwaraVoice = TinySwaraVoice.BF,
        emotion: NarrationEmotion = NarrationEmotion.CINEMATIC
    ): CreatorNarrationResult = withContext(Dispatchers.IO) {
        require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Invalid narration project ID." }
        require(channelId.matches(Regex("[a-z0-9._-]{3,48}"))) { "Invalid narration channel ID." }
        require(engineId == ENGINE_TINY_SWARA || engineId == ENGINE_MITHI_TINY)
        require(speed in 0.5f..2.0f) { "Narration speed is outside the supported range." }
        require(textChunks.isNotEmpty() && textChunks.all { it.isNotBlank() && it.length <= 3_000 }) {
            "Bundled narration chunks are empty or exceed the supported length."
        }
        val locale = Locale.forLanguageTag(languageTag)
        require(locale.language.isNotBlank() && locale.language != "und")
        val voiceName = if (engineId == ENGINE_TINY_SWARA) tinySwaraVoice.name else "mithi:" + locale.language + ":charvi"
        val enginePackage = if (engineId == ENGINE_TINY_SWARA) PACKAGE_TINY_SWARA else PACKAGE_MITHI_TINY
        // Reject a conflicting channel identity before spending time or RAM on synthesis.
        lockNarrator(channelId, enginePackage, voiceName, locale.toLanguageTag(), persist = false)
        val runId = UUID.randomUUID().toString().replace("-", "").take(12)
        val outputDirectory = File(appContext.filesDir, "creator-projects/" + projectId + "/generated/narration/" + runId)
        if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
            throw IllegalStateException("Could not create the private bundled narration directory.")
        }

        try {
            val generated = when (engineId) {
                ENGINE_TINY_SWARA -> generateTinySwara(
                    textChunks, outputDirectory, ((speed * emotion.speedMultiplier).coerceIn(0.5f, 2.0f)).coerceIn(0.5f, 2.0f), tinySwaraVoice,
                    emotion.pitchShift, emotion.pitchRange
                )
                ENGINE_MITHI_TINY -> generateMithiTiny(textChunks, locale.language, outputDirectory, (speed * emotion.speedMultiplier).coerceIn(0.5f, 2.0f))
                else -> error("Unknown bundled TTS engine.")
            }
            val manifest = File(outputDirectory, "narration-manifest.json")
            writeManifest(manifest, projectId, channelId, locale.toLanguageTag(), voiceName, enginePackage, engineId, generated, emotion)
            // Persist the channel's exact narrator only after synthesis and manifest
            // validation succeed; failed runs must not permanently lock a channel.
            lockNarrator(channelId, enginePackage, voiceName, locale.toLanguageTag(), persist = true)
            CreatorNarrationResult(
                projectId, locale.toLanguageTag(), voiceName, enginePackage,
                outputDirectory, manifest, generated, generated.sumOf { it.bytes }
            )
        } catch (failure: Throwable) {
            outputDirectory.listFiles()?.forEach { partial ->
                if (partial.isFile) runCatching { partial.delete() }
            }
            runCatching { outputDirectory.delete() }
            throw failure
        }
    }

    private suspend fun generateTinySwara(
        textChunks: List<String>,
        outputDirectory: File,
        speed: Float,
        voice: TinySwaraVoice,
        pitchShift: Float,
        pitchRange: Float
    ): List<CreatorNarrationChunk> {
        val runtime = TinySwaraOnnxRuntime.createBundled(appContext)
        try {
            val result = mutableListOf<CreatorNarrationChunk>()
            textChunks.forEachIndexed { index, text ->
                val audio = runtime.synthesize(text, voice = voice, speed = speed, pitchShift = pitchShift, pitchRange = pitchRange)
                val finalFile = File(outputDirectory, "narration-%03d.wav".format(Locale.ROOT, index + 1))
                val temporary = File.createTempFile(".tiny-swara-", ".part", outputDirectory)
                try {
                    FileInputStream(audio.file).use { input ->
                        FileOutputStream(temporary).use { output ->
                            input.copyTo(output, 128 * 1024)
                            output.fd.sync()
                        }
                    }
                    validateWaveFile(temporary)
                    if (!temporary.renameTo(finalFile)) {
                        throw IllegalStateException("Could not commit Tiny-Swara narration chunk " + (index + 1) + ".")
                    }
                    result += CreatorNarrationChunk(index + 1, finalFile, text.length, finalFile.length(), sha256(finalFile))
                } finally {
                    temporary.delete()
                    audio.file.delete()
                }
            }
            return result
        } finally {
            runtime.close()
        }
    }

    private suspend fun generateMithiTiny(
        textChunks: List<String>,
        language: String,
        outputDirectory: File,
        speed: Float
    ): List<CreatorNarrationChunk> {
        val runtime = MithiTinyOnnxRuntime.createBundled(appContext)
        try {
            val result = mutableListOf<CreatorNarrationChunk>()
            textChunks.forEachIndexed { index, text ->
                val segments = runtime.synthesize(text, language, speaker = "charvi", speed = speed)
                val finalFile = File(outputDirectory, "narration-%03d.wav".format(Locale.ROOT, index + 1))
                val temporary = File.createTempFile(".mithi-tiny-", ".part", outputDirectory)
                try {
                    writePcm16Wav(temporary, segments)
                    validateWaveFile(temporary)
                    if (!temporary.renameTo(finalFile)) {
                        throw IllegalStateException("Could not commit Mithi Tiny narration chunk " + (index + 1) + ".")
                    }
                    result += CreatorNarrationChunk(index + 1, finalFile, text.length, finalFile.length(), sha256(finalFile))
                } finally {
                    temporary.delete()
                }
            }
            return result
        } finally {
            runtime.close()
        }
    }

    private fun lockNarrator(
        channelId: String,
        enginePackage: String,
        voiceName: String,
        languageTag: String,
        persist: Boolean
    ) = synchronized(CreatorNarratorIdentityLock.monitor) {
        val preferences = appContext.getSharedPreferences(NARRATOR_LOCK_PREFS, Context.MODE_PRIVATE)
        val prefix = channelId.lowercase(Locale.ROOT)
        val voiceKey = prefix + ".voice_name"
        val engineKey = prefix + ".engine_package"
        val localeKey = prefix + ".locale_tag"
        val lockedVoice = preferences.getString(voiceKey, null)
        if (lockedVoice != null) {
            val lockedEngine = preferences.getString(engineKey, "").orEmpty()
            val lockedLocale = preferences.getString(localeKey, "").orEmpty()
            check(lockedEngine == enginePackage) {
                "This channel is locked to narrator engine '" + lockedEngine + "'; no silent TTS engine switch is allowed."
            }
            check(lockedVoice == voiceName && lockedLocale.equals(languageTag, ignoreCase = true)) {
                "This channel's exact offline narrator/locale is locked. Use a separate channel identity to change it."
            }
            return
        }
        if (!persist) return
        val saved = preferences.edit()
            .putString(voiceKey, voiceName)
            .putString(engineKey, enginePackage)
            .putString(localeKey, languageTag)
            .commit()
        check(saved) { "Could not persist the bundled narrator identity; narration was not started." }
    }

    private fun writeManifest(
        manifest: File,
        projectId: String,
        channelId: String,
        languageTag: String,
        voiceName: String,
        enginePackage: String,
        engineId: String,
        chunks: List<CreatorNarrationChunk>,
        emotion: NarrationEmotion
    ) {
        val files = JSONArray()
        chunks.forEach { chunk ->
            files.put(
                JSONObject()
                    .put("index", chunk.index)
                    .put("path", chunk.file.name)
                    .put("characters", chunk.characters)
                    .put("size_bytes", chunk.bytes)
                    .put("sha256", chunk.sha256)
            )
        }
        val modelRevision = if (engineId == ENGINE_TINY_SWARA) {
            "9432a340c46249c8acae4ff4b062d46b9cbd1991"
        } else {
            "Oomni/mithi-tiny root=b56ed156bbcbd059bc70985542c01c16ed1d06ef; onnx=7015ece3e202cac76dfb12e1c73bf8225570666a"
        }
        val json = JSONObject()
            .put("schema_version", 3)
            .put("status", "generated")
            .put("project_id", projectId)
            .put("channel_id", channelId)
            .put("narrator_profile_id", channelId + "_primary_narrator_v1")
            .put("voice_lock_policy", "persist exact bundled engine, voice and locale per channel; block silent substitution")
            .put("language_tag", languageTag)
            .put("voice_name", voiceName)
            .put("voice_locale", languageTag)
            .put("network_required", false)
            .put("engine_package", enginePackage)
            .put("engine_id", engineId)
            .put("synthesis_engine", if (engineId == ENGINE_TINY_SWARA) "tiny-swara-onnxruntime" else "mithi-tiny-onnxruntime")
            .put("model_revision", modelRevision)
            .put("sample_rate_hz", 24_000)
            .put("channels", 1)
            .put("sample_format", "pcm_s16le")
            .put("speed", 0.94)
            .put("emotion", emotion.name.lowercase(Locale.ROOT))
            .put("prosody", JSONObject()
                .put("speed_multiplier", emotion.speedMultiplier)
                .put("pitch_shift", emotion.pitchShift)
                .put("pitch_range", emotion.pitchRange))
            .put("files", files)
            .put("note", "Generated fully offline on-device using the pinned bundled neural TTS graph pipeline.")
            .toString(2) + "\n"
        val temporary = File.createTempFile(".narration-manifest-", ".part", manifest.parentFile)
        try {
            FileOutputStream(temporary).use { output ->
                output.write(json.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            if (!temporary.renameTo(manifest)) {
                throw IllegalStateException("Could not write the bundled narration manifest.")
            }
        } finally {
            temporary.delete()
        }
    }

    private fun writePcm16Wav(file: File, segments: List<FloatArray>) {
        require(segments.isNotEmpty() && segments.all { it.isNotEmpty() }) {
            "Mithi Tiny returned no audio segments."
        }
        val silence = SAMPLE_RATE_HZ / 10
        val totalSamples = segments.sumOf { it.size } + silence * (segments.size - 1)
        require(totalSamples in 1..MAX_CHUNK_SAMPLES) {
            "Mithi Tiny audio chunk exceeds the five-minute safety limit."
        }
        val peak = segments.maxOf { part -> part.maxOf { abs(it) } }.coerceAtLeast(1e-7f)
        val pcmBytes = Math.multiplyExact(totalSamples, 2)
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
            segments.forEachIndexed { index, part ->
                part.forEach { sample ->
                    require(sample.isFinite()) { "Mithi Tiny returned a non-finite waveform sample." }
                    val normalized = (sample / peak * 0.9f).coerceIn(-1f, 1f)
                    val value = (normalized * if (normalized < 0f) 32768f else 32767f).toInt()
                    writeLeShort(out, value)
                }
                if (index != segments.lastIndex) repeat(silence) { writeLeShort(out, 0) }
            }
            out.fd.sync()
        }
    }

    private fun validateWaveFile(file: File) {
        require(file.isFile && file.length() >= 46L) { "Bundled TTS produced an empty or truncated WAV file." }
        val header = ByteArray(44)
        FileInputStream(file).use { input ->
            var offset = 0
            while (offset < header.size) {
                val count = input.read(header, offset, header.size - offset)
                require(count > 0) { "Bundled TTS WAV header is incomplete." }
                offset += count
            }
        }
        fun leInt(offset: Int): Long =
            (header[offset].toLong() and 0xffL) or
                ((header[offset + 1].toLong() and 0xffL) shl 8) or
                ((header[offset + 2].toLong() and 0xffL) shl 16) or
                ((header[offset + 3].toLong() and 0xffL) shl 24)
        fun leShort(offset: Int): Int =
            (header[offset].toInt() and 0xff) or ((header[offset + 1].toInt() and 0xff) shl 8)

        val dataBytes = file.length() - 44L
        require(
            String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(header, 8, 4, Charsets.US_ASCII) == "WAVE" &&
                String(header, 12, 4, Charsets.US_ASCII) == "fmt " &&
                leInt(4) == file.length() - 8L &&
                leInt(16) == 16L &&
                leShort(20) == 1 &&
                leShort(22) == 1 &&
                leInt(24) == SAMPLE_RATE_HZ.toLong() &&
                leInt(28) == (SAMPLE_RATE_HZ * 2).toLong() &&
                leShort(32) == 2 &&
                leShort(34) == 16 &&
                String(header, 36, 4, Charsets.US_ASCII) == "data" &&
                dataBytes > 0L && dataBytes % 2L == 0L &&
                leInt(40) == dataBytes
        ) { "Bundled TTS output does not satisfy the 24 kHz mono PCM16 WAV contract." }

        // Validate signal content as well as the RIFF container. A correctly
        // shaped WAV containing only silence or a single non-speech impulse
        // must never be accepted as a successful neural narration artifact.
        var sampleCount = 0L
        var activeSamples = 0L
        var clippedSamples = 0L
        var sumSquares = 0.0
        var peak = 0
        FileInputStream(file).buffered(64 * 1024).use { input ->
            check(input.skip(44L) == 44L) { "Bundled TTS WAV data offset is invalid." }
            val buffer = ByteArray(64 * 1024)
            var carry = -1
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                var index = 0
                if (carry >= 0) {
                    require(count > 0) { "Bundled TTS WAV contains an incomplete PCM16 sample." }
                    val unsigned = carry or ((buffer[0].toInt() and 0xff) shl 8)
                    val sample = if (unsigned >= 0x8000) unsigned - 0x10000 else unsigned
                    val magnitude = kotlin.math.abs(sample)
                    sampleCount++
                    if (magnitude >= 256) activeSamples++
                    if (magnitude >= 32760) clippedSamples++
                    if (magnitude > peak) peak = magnitude
                    sumSquares += sample.toDouble() * sample.toDouble()
                    index = 1
                    carry = -1
                }
                while (index + 1 < count) {
                    val unsigned = (buffer[index].toInt() and 0xff) or
                        ((buffer[index + 1].toInt() and 0xff) shl 8)
                    val sample = if (unsigned >= 0x8000) unsigned - 0x10000 else unsigned
                    val magnitude = kotlin.math.abs(sample)
                    sampleCount++
                    if (magnitude >= 256) activeSamples++
                    if (magnitude >= 32760) clippedSamples++
                    if (magnitude > peak) peak = magnitude
                    sumSquares += sample.toDouble() * sample.toDouble()
                    index += 2
                }
                if (index < count) carry = buffer[index].toInt() and 0xff
            }
            require(carry < 0) { "Bundled TTS WAV contains an incomplete PCM16 sample." }
        }
        require(sampleCount > 0L) { "Bundled TTS WAV contains no PCM samples." }
        val rms = kotlin.math.sqrt(sumSquares / sampleCount) / 32768.0
        val activeRatio = activeSamples.toDouble() / sampleCount
        val clippedRatio = clippedSamples.toDouble() / sampleCount
        require(peak >= 512 && rms >= 0.003 && activeRatio >= 0.002 && clippedRatio <= 0.001) {
            "Bundled TTS output is silent, degenerate or clipped (peak=$peak, rms=$rms, activeRatio=$activeRatio, clippedRatio=$clippedRatio)."
        }
    }

    private fun sha256(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        FileInputStream(file).buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun writeLeInt(out: FileOutputStream, value: Int) {
        repeat(4) { out.write(value ushr (8 * it) and 0xff) }
    }

    private fun writeLeShort(out: FileOutputStream, value: Int) {
        out.write(value and 0xff)
        out.write(value ushr 8 and 0xff)
    }

    companion object {
        const val ENGINE_TINY_SWARA = "tiny-swara"
        const val ENGINE_MITHI_TINY = "mithi-tiny"
        const val PACKAGE_TINY_SWARA = "deadshot.ai.tiny-swara"
        const val PACKAGE_MITHI_TINY = "deadshot.ai.mithi-tiny"
        private const val NARRATOR_LOCK_PREFS = "creator_narrator_identity_locks"
        private const val SAMPLE_RATE_HZ = 24_000
        private const val MAX_CHUNK_SAMPLES = SAMPLE_RATE_HZ * 300
    }
}
