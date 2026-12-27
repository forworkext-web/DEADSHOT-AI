package com.deadshot.ai.core.audio

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.text.Normalizer
import java.util.UUID

data class CreatorNarrationChunk(val index: Int, val file: File, val characters: Int, val bytes: Long, val sha256: String)
data class CreatorNarrationResult(
    val projectId: String,
    val languageTag: String,
    val voiceName: String,
    val enginePackage: String?,
    val outputDirectory: File,
    val manifestFile: File,
    val chunks: List<CreatorNarrationChunk>,
    val totalBytes: Long
)

/**
 * Generates app-private narration audio through the bundled offline neural engines
 * when supported, otherwise through an installed offline Android TTS voice.
 * Network-required voices are never silently selected and narrator changes are blocked.
 */
class AndroidPlatformNarrationEngine(context: Context) {
    private val appContext = context.applicationContext

    suspend fun generate(
        projectId: String,
        script: String,
        languageTag: String = DEFAULT_LANGUAGE_TAG,
        channelId: String = "default",
        engineId: String = "auto",
        speechRate: Float = DEFAULT_SPEECH_RATE,
        tinySwaraVoice: TinySwaraVoice = TinySwaraVoice.BF
    ): CreatorNarrationResult = withContext(Dispatchers.IO) {
        require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Invalid Creator Studio project ID." }
        val normalizedChannelId = channelId.trim().lowercase(Locale.ROOT)
        require(normalizedChannelId.matches(Regex("[a-z0-9._-]{3,48}"))) { "Invalid Creator Studio channel ID." }
        val normalizedScript = CreatorNarrationText.normalize(script)
        require(normalizedScript.isNotBlank()) { "Narration script is empty after cleanup." }
        require(normalizedScript.length <= MAX_SCRIPT_CHARS) {
            "Narration script exceeds the 200,000 character safety limit."
        }

        val locale = Locale.forLanguageTag(languageTag)
        require(locale.language.isNotBlank() && locale.language != "und") {
            "Unsupported narration language tag: $languageTag"
        }
        val textChunks = CreatorNarrationText.chunk(normalizedScript, MAX_CHUNK_CHARS)
        require(textChunks.isNotEmpty()) { "Narration script did not produce any audio chunks." }

        val selectedBundledEngine = CreatorNarrationEngineRouter.resolve(engineId, locale.language)
        if (selectedBundledEngine != null) {
            try {
                return@withContext BundledTtsNarrationEngine(appContext).generate(
                    projectId = projectId,
                    textChunks = textChunks,
                    languageTag = locale.toLanguageTag(),
                    channelId = normalizedChannelId,
                    engineId = selectedBundledEngine,
                    speed = speechRate,
                    tinySwaraVoice = tinySwaraVoice
                )
            } catch (primaryFailure: Exception) {
                // AUTO mode must not turn a broken optional neural adapter into a silent failure.
                // For Bengali, try the independent multilingual Mithi engine; if that also fails,
                // continue to Android's installed offline voice. Explicit engine choices remain strict.
                if (engineId != "auto") throw primaryFailure
                val alternateEngine = when {
                    selectedBundledEngine == BundledTtsNarrationEngine.ENGINE_TINY_SWARA &&
                        locale.language in MithiTinyPhonemizer.SUPPORTED_LANGUAGES ->
                        BundledTtsNarrationEngine.ENGINE_MITHI_TINY
                    else -> null
                }
                if (alternateEngine != null) {
                    try {
                        return@withContext BundledTtsNarrationEngine(appContext).generate(
                            projectId = projectId,
                            textChunks = textChunks,
                            languageTag = locale.toLanguageTag(),
                            channelId = normalizedChannelId,
                            engineId = alternateEngine,
                            speed = speechRate,
                            tinySwaraVoice = tinySwaraVoice
                        )
                    } catch (alternateFailure: Exception) {
                        primaryFailure.addSuppressed(alternateFailure)
                    }
                }
                // The platform path below selects an offline-only Android voice.
                // Keep the bundled-engine failures attached for diagnostics if that also fails.
                try {
                    return@withContext generateWithAndroidOfflineVoice(
                        projectId, normalizedScript, locale, normalizedChannelId, speechRate
                    )
                } catch (platformFailure: Exception) {
                    primaryFailure.addSuppressed(platformFailure)
                    throw IOException(
                        "Offline speech failed in Tiny-Swara/Mithi Tiny and Android's offline voice fallback.",
                        primaryFailure
                    )
                }
            }
        }

        val tts = createEngine()
        try {
            val voice = selectOfflineVoice(tts, locale, normalizedChannelId)
            withContext(Dispatchers.Main.immediate) {
                check(tts.setVoice(voice) == TextToSpeech.SUCCESS) { "The selected offline voice could not be activated." }
                check(tts.setSpeechRate(speechRate) == TextToSpeech.SUCCESS) { "The narration speech rate could not be applied." }
                check(tts.setPitch(DEFAULT_PITCH) == TextToSpeech.SUCCESS) { "The narration pitch could not be applied." }
            }

            val runId = UUID.randomUUID().toString().replace("-", "").take(12)
            val outputDirectory = File(appContext.filesDir, "creator-projects/$projectId/generated/narration/$runId")
            if (!outputDirectory.exists() && !outputDirectory.mkdirs()) {
                throw IllegalStateException("Could not create the private narration output directory.")
            }

            try {
                val generated = mutableListOf<CreatorNarrationChunk>()
                textChunks.forEachIndexed { index, chunk ->
                    val finalFile = File(outputDirectory, "narration-%03d.wav".format(Locale.ROOT, index + 1))
                    val temporary = File.createTempFile(".narration-", ".part", outputDirectory)
                    try {
                        synthesizeChunk(tts, chunk, temporary, "$runId-$index")
                        validateWaveFile(temporary)
                        if (!temporary.renameTo(finalFile)) {
                            throw IllegalStateException("Could not commit generated narration chunk ${index + 1}.")
                        }
                        generated += CreatorNarrationChunk(
                            index + 1, finalFile, chunk.length, finalFile.length(), sha256(finalFile)
                        )
                    } finally {
                        if (temporary.exists()) temporary.delete()
                    }
                }
    
                val manifest = File(outputDirectory, "narration-manifest.json")
                writeManifest(
                    manifest, projectId, locale.toLanguageTag(), voice, tts.defaultEngine, generated, normalizedChannelId
                )
                // Lock the narrator only after all audio chunks and the manifest exist.
                persistOfflineVoiceLock(normalizedChannelId, voice, tts.defaultEngine.orEmpty(), locale.toLanguageTag())
                CreatorNarrationResult(
                    projectId, locale.toLanguageTag(), voice.name, tts.defaultEngine,
                    outputDirectory, manifest, generated, generated.sumOf { it.bytes }
                )
            } catch (failure: Throwable) {
                // A cancelled or failed multi-chunk run must not leave a partial
                // narration directory that a later export could mistake as complete.
                outputDirectory.listFiles()?.forEach { partial ->
                    if (partial.isFile) runCatching { partial.delete() }
                }
                runCatching { outputDirectory.delete() }
                throw failure
            }
        } finally {
            withContext(Dispatchers.Main.immediate) {
                runCatching { tts.stop() }
                runCatching { tts.shutdown() }
            }
        }
    }

    private suspend fun createEngine(): TextToSpeech = withContext(Dispatchers.Main.immediate) {
        val initialized = CompletableDeferred<TextToSpeech>()
        lateinit var engine: TextToSpeech
        engine = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) initialized.complete(engine)
            else initialized.completeExceptionally(
                IllegalStateException("Android's installed text-to-speech engine failed to initialize.")
            )
        }
        try {
            withTimeout(INIT_TIMEOUT_MS) { initialized.await() }
        } catch (error: Exception) {
            runCatching { engine.shutdown() }
            throw error
        }
    }

    /**
     * Locks one exact offline voice per channel on first use. A missing voice,
     * changed TTS engine or changed locale is a hard blocker: no silent fallback
     * is permitted because that would change the narrator character.
     */
    private fun selectOfflineVoice(
        tts: TextToSpeech,
        requestedLocale: Locale,
        channelId: String
    ): Voice = synchronized(CreatorNarratorIdentityLock.monitor) {
        val preferences = appContext.getSharedPreferences(NARRATOR_LOCK_PREFS, Context.MODE_PRIVATE)
        val keyPrefix = channelId.lowercase(Locale.ROOT)
        val voiceKey = keyPrefix + ".voice_name"
        val engineKey = keyPrefix + ".engine_package"
        val localeKey = keyPrefix + ".locale_tag"
        val currentEngine = tts.defaultEngine.orEmpty()
        val installedVoices = tts.voices.orEmpty()
        val lockedVoiceName = preferences.getString(voiceKey, null)

        if (lockedVoiceName != null) {
            val lockedEngine = preferences.getString(engineKey, "").orEmpty()
            val lockedLocale = preferences.getString(localeKey, "").orEmpty()
            check(lockedEngine == currentEngine) {
                "This channel's narrator is locked to TTS engine '" + lockedEngine + "', but '" + currentEngine +
                    "' is active. Restore the original offline TTS engine; DEADSHOT will not replace the narrator silently."
            }
            check(lockedLocale.equals(requestedLocale.toLanguageTag(), ignoreCase = true)) {
                "This channel's narrator is locked to " + lockedLocale.ifBlank { "an earlier locale" } +
                    ". Use that language for this channel or configure a separate channel identity."
            }
            return installedVoices.firstOrNull { voice ->
                voice.name == lockedVoiceName &&
                    !voice.isNetworkConnectionRequired &&
                    voice.locale.toLanguageTag().equals(lockedLocale, ignoreCase = true)
            } ?: throw IllegalStateException(
                "The locked narrator voice '" + lockedVoiceName + "' is not installed as an offline voice. " +
                    "Restore that voice in Android Text-to-Speech settings; no substitute will be selected."
            )
        }

        val candidates = installedVoices.filter { voice ->
            voice.locale.language.equals(requestedLocale.language, ignoreCase = true) &&
                !voice.isNetworkConnectionRequired
        }
        val exactCountry = candidates.filter {
            requestedLocale.country.isBlank() ||
                it.locale.country.equals(requestedLocale.country, ignoreCase = true)
        }
        val selected = (exactCountry.ifEmpty { candidates })
            .sortedWith(compareByDescending<Voice> { it.quality }.thenBy { it.latency })
            .firstOrNull()
            ?: throw IllegalStateException(
                "No offline " + requestedLocale.toLanguageTag() + " voice is installed. " +
                    "Install an offline voice in Android Text-to-Speech settings; network-only voices are not used."
            )

        // Do not persist a new narrator here: synthesis may still fail or be cancelled.
        return selected
    }

    private fun persistOfflineVoiceLock(
        channelId: String,
        voice: Voice,
        enginePackage: String,
        languageTag: String
    ) = synchronized(CreatorNarratorIdentityLock.monitor) {
        val preferences = appContext.getSharedPreferences(NARRATOR_LOCK_PREFS, Context.MODE_PRIVATE)
        val prefix = channelId.lowercase(Locale.ROOT)
        val voiceKey = prefix + ".voice_name"
        val engineKey = prefix + ".engine_package"
        val localeKey = prefix + ".locale_tag"
        val existingVoice = preferences.getString(voiceKey, null)
        if (existingVoice != null) {
            check(existingVoice == voice.name &&
                preferences.getString(engineKey, "").orEmpty() == enginePackage &&
                preferences.getString(localeKey, "").orEmpty().equals(languageTag, ignoreCase = true)
            ) { "This channel's narrator identity changed while synthesis was running; output was rejected." }
            return
        }
        val saved = preferences.edit()
            .putString(voiceKey, voice.name)
            .putString(engineKey, enginePackage)
            .putString(localeKey, languageTag)
            .commit()
        check(saved) { "Could not persist the narrator identity after successful synthesis." }
    }

    private suspend fun synthesizeChunk(tts: TextToSpeech, text: String, destination: File, utteranceId: String) {
        val completed = CompletableDeferred<Unit>()
        withContext(Dispatchers.Main.immediate) {
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) = Unit
                override fun onDone(id: String) {
                    if (id == utteranceId) completed.complete(Unit)
                }
                @Deprecated("Deprecated by Android; required for API compatibility.")
                override fun onError(id: String) {
                    if (id == utteranceId) completed.completeExceptionally(
                        IllegalStateException("Text-to-speech failed while generating narration.")
                    )
                }
                override fun onError(id: String, errorCode: Int) {
                    if (id == utteranceId) completed.completeExceptionally(
                        IllegalStateException("Text-to-speech failed with error code $errorCode.")
                    )
                }
                override fun onStop(id: String, interrupted: Boolean) {
                    if (id == utteranceId && !completed.isCompleted) completed.completeExceptionally(
                        IllegalStateException("Narration synthesis was interrupted.")
                    )
                }
            })
            val status = tts.synthesizeToFile(text, Bundle(), destination, utteranceId)
            if (status != TextToSpeech.SUCCESS) completed.completeExceptionally(
                IllegalStateException("The Android TTS engine rejected a narration chunk.")
            )
        }
        try {
            withTimeout(CHUNK_TIMEOUT_MS) { completed.await() }
        } catch (error: Exception) {
            if (!completed.isCompleted) withContext(Dispatchers.Main.immediate) { runCatching { tts.stop() } }
            throw error
        }
    }

    private fun validateWaveFile(file: File) {
        require(file.isFile && file.length() >= MIN_WAVE_BYTES) {
            "The TTS engine reported success but produced an empty or truncated audio file."
        }
        val header = ByteArray(12)
        FileInputStream(file).use { input ->
            require(input.read(header) == header.size) { "Narration audio header is incomplete." }
        }
        require(
            String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(header, 8, 4, Charsets.US_ASCII) == "WAVE"
        ) { "The installed TTS engine did not produce a supported WAV narration file." }
    }

    private fun writeManifest(
        manifest: File,
        projectId: String,
        languageTag: String,
        voice: Voice,
        enginePackage: String?,
        chunks: List<CreatorNarrationChunk>,
        channelId: String
    ) {
        val files = org.json.JSONArray()
        chunks.forEach { chunk ->
            files.put(
                org.json.JSONObject()
                    .put("index", chunk.index)
                    .put("path", chunk.file.name)
                    .put("characters", chunk.characters)
                    .put("size_bytes", chunk.bytes)
                    .put("sha256", chunk.sha256)
            )
        }
        val json = org.json.JSONObject()
            .put("schema_version", 2)
            .put("status", "generated")
            .put("project_id", projectId)
            .put("channel_id", channelId)
            .put("narrator_profile_id", channelId + "_primary_narrator_v1")
            .put("voice_lock_policy", "persist exact offline voice and engine per channel; block silent substitution")
            .put("language_tag", languageTag)
            .put("voice_name", voice.name)
            .put("speech_rate", DEFAULT_SPEECH_RATE)
            .put("pitch", DEFAULT_PITCH)
            .put("voice_locale", voice.locale.toLanguageTag())
            .put("network_required", voice.isNetworkConnectionRequired)
            .put("engine_package", enginePackage ?: org.json.JSONObject.NULL)
            .put("synthesis_engine", "android-platform-text-to-speech")
            .put("files", files)
            .put("note", "Generated on this device. Voice quality and language support depend on the installed Android TTS engine.")
            .toString(2) + "\n"
        val temporary = File.createTempFile(".narration-manifest-", ".part", manifest.parentFile)
        try {
            FileOutputStream(temporary).use { output ->
                output.write(json.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            if (!temporary.renameTo(manifest)) throw IllegalStateException("Could not write the narration manifest.")
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val DEFAULT_LANGUAGE_TAG = "en-US"
        private const val NARRATOR_LOCK_PREFS = "creator_narrator_identity_locks"
        private const val MAX_SCRIPT_CHARS = 200_000
        private const val MAX_CHUNK_CHARS = 3_000
        private const val DEFAULT_SPEECH_RATE = 0.94f
        private const val DEFAULT_PITCH = 1.0f
        private const val INIT_TIMEOUT_MS = 30_000L
        private const val CHUNK_TIMEOUT_MS = 120_000L
        private const val MIN_WAVE_BYTES = 44L
    }
}

/** Pure script cleanup and chunking so long documents fit the platform TTS request limit. */
object CreatorNarrationText {
    fun normalize(raw: String): String {
        if (raw.isBlank()) return ""
        return Normalizer.normalize(raw, Normalizer.Form.NFC)
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(Regex("(?m)^[ \\t]{0,3}#{1,6}[ \\t]+"), "")
            .replace(Regex("(?m)^[ \\t]*[-*+][ \\t]+"), "")
            .replace(Regex("(?m)^[ \\t]*>[ \\t]?"), "")
            .replace("**", "")
            .replace("`", "")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("[ \\t]*\\n[ \\t]*"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    fun chunk(text: String, maxCharacters: Int): List<String> {
        require(maxCharacters >= 100) { "TTS chunk size is too small." }
        val normalized = normalize(text)
        if (normalized.isBlank()) return emptyList()
        val result = mutableListOf<String>()
        var start = 0
        while (normalized.length - start > maxCharacters) {
            val limit = (start + maxCharacters).coerceAtMost(normalized.length)
            val segment = normalized.substring(start, limit)
            val boundary = segment.indexOfLast { it in charArrayOf('.', '?', '!', '।', '\n') }
            val minimumUsefulBoundary = start + (maxCharacters * 0.55f).toInt()
            var splitAt = when {
                boundary >= 0 && start + boundary >= minimumUsefulBoundary -> start + boundary + 1
                else -> {
                    val whitespace = normalized.lastIndexOf(' ', limit - 1)
                    if (whitespace >= minimumUsefulBoundary) whitespace + 1 else limit
                }
            }.coerceIn(start + 1, limit)

            // Kotlin String indexes UTF-16 code units. Never cut between a
            // supplementary character's high and low surrogate.
            if (splitAt in 1 until normalized.length &&
                Character.isHighSurrogate(normalized[splitAt - 1]) &&
                Character.isLowSurrogate(normalized[splitAt])
            ) splitAt--
            require(splitAt > start) { "Could not split narration at a safe Unicode boundary." }
            val part = normalized.substring(start, splitAt)
            require(part.isNotBlank()) { "Could not split narration at a safe boundary." }
            result += part
            start = splitAt
        }
        val remainder = normalized.substring(start)
        if (remainder.isNotBlank()) result += remainder
        return result
    }
}
