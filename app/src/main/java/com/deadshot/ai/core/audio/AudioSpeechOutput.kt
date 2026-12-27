package com.deadshot.ai.core.audio

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.os.Handler
import android.os.Looper
import com.deadshot.ai.core.character.CharacterMode
import com.deadshot.ai.core.character.CharacterModeController
import com.deadshot.ai.core.character.CharacterSpeechSegmentParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.Locale
import java.util.UUID

/**
 * Low-footprint Android-native voice output, adapted from OpenUltron's
 * VoicePlugin.kt (Apache-2.0). Uses the phone's installed TextToSpeech engine;
 * no bundled acoustic model, ONNX session, or background model download.
 */
object AudioSpeechOutput {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var engine: TextToSpeech? = null
    private var engineReady = CompletableDeferred<TextToSpeech>()
    private var currentJob: Job? = null
    @Volatile private var generation = 0L

    val isBusy: Boolean get() = AudioPlaybackState.isActive

    fun initialize(context: Context) {
        main.post { ensureEngine(context.applicationContext) }
    }

    fun speak(context: Context, text: String, onFinished: ((Throwable?) -> Unit)? = null) {
        val response = text.trim().take(MAX_SPOKEN_CHARACTERS)
        if (response.isBlank()) {
            onFinished?.invoke(null)
            return
        }
        main.post {
            currentJob?.cancel()
            val run = ++generation
            AudioPlaybackState.update(true)
            currentJob = scope.launch {
                var failure: Throwable? = null
                try {
                    AudioUiStateStore.thinking("Preparing Android system voice.")
                    val initialMode = CharacterModeController.mode.value
                    val segments = CharacterSpeechSegmentParser.parse(response, initialMode)
                        .take(MAX_DEBATE_SPEECH_SEGMENTS)
                    val tts = awaitEngine(context.applicationContext)
                    for (segment in segments) {
                        if (run != generation) throw CancellationException("Voice response was interrupted.")
                        val languageSegments = AssistantSpeechLanguageRouter.splitByLanguage(
                            segment.text,
                            Locale.getDefault()
                        ).take(MAX_LANGUAGE_SEGMENTS)
                        for (languageSegment in languageSegments) {
                            if (run != generation) throw CancellationException("Voice response was interrupted.")
                            speakSegment(tts, languageSegment.text, languageSegment.languageTag, segment.mode)
                        }
                    }
                    if (AudioCaptureController.isActive) AudioUiStateStore.armed()
                    else AudioUiStateStore.idle("Voice response finished.")
                } catch (cancelled: CancellationException) {
                    failure = cancelled
                    throw cancelled
                } catch (error: Throwable) {
                    failure = error
                    AudioUiStateStore.error(error.message ?: "Android text-to-speech failed.")
                } finally {
                    if (run == generation) AudioPlaybackState.update(false)
                    onFinished?.invoke(failure)
                }
            }
        }
    }

    private fun ensureEngine(context: Context) {
        if (engine != null) return
        engineReady = CompletableDeferred()
        val created = TextToSpeech(context) { status ->
            // Post to the main queue so engine assignment and listener installation
            // always finish before the asynchronous initialization result is handled.
            main.post {
                if (status == TextToSpeech.SUCCESS) {
                    engine?.let { active ->
                        if (!engineReady.isCompleted) engineReady.complete(active)
                    }
                } else if (!engineReady.isCompleted) {
                    engineReady.completeExceptionally(
                        IllegalStateException("Android's installed TextToSpeech engine failed to initialize.")
                    )
                }
            }
        }
        engine = created
        created.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Unit
            override fun onDone(utteranceId: String) {
                utteranceWaiters.remove(utteranceId)?.complete(Unit)
            }
            @Deprecated("Deprecated by Android")
            override fun onError(utteranceId: String) {
                utteranceWaiters.remove(utteranceId)?.completeExceptionally(
                    IllegalStateException("Android TextToSpeech failed for utterance $utteranceId.")
                )
            }
            override fun onError(utteranceId: String, errorCode: Int) {
                utteranceWaiters.remove(utteranceId)?.completeExceptionally(
                    IllegalStateException("Android TextToSpeech error $errorCode.")
                )
            }
            override fun onStop(utteranceId: String, interrupted: Boolean) {
                utteranceWaiters.remove(utteranceId)?.let {
                    if (!it.isCompleted) it.completeExceptionally(CancellationException("Speech stopped."))
                }
            }
        })
    }

    private suspend fun awaitEngine(context: Context): TextToSpeech {
        withContext(Dispatchers.Main.immediate) { ensureEngine(context) }
        return withTimeout(ENGINE_INIT_TIMEOUT_MS) { engineReady.await() }
    }

    private suspend fun speakSegment(tts: TextToSpeech, text: String, languageTag: String, mode: CharacterMode) {
        val locale = Locale.forLanguageTag(languageTag)
        val profile = mode.voicePlaybackProfile
        val utteranceId = UUID.randomUUID().toString()
        val completion = CompletableDeferred<Unit>()
        utteranceWaiters[utteranceId] = completion
        withContext(Dispatchers.Main.immediate) {
            var languageStatus = tts.setLanguage(locale)
            if (languageStatus < TextToSpeech.LANG_AVAILABLE) {
                // Some Android engines ship Bengali (bn-IN) but not a separate
                // Bangladesh locale (bn-BD). Fall back by language, never network.
                languageStatus = tts.setLanguage(Locale(locale.language))
            }
            check(languageStatus >= TextToSpeech.LANG_AVAILABLE) {
                "No installed Android TTS voice supports ${locale.toLanguageTag()}. Install an offline voice in Android Text-to-Speech settings."
            }
            val selected = selectVoice(tts, locale, mode)
                ?: throw IllegalStateException(
                    "A distinct offline ${mode.name.lowercase()} voice is not installed for ${locale.toLanguageTag()}. " +
                        "Install a second offline voice for this language in Android Text-to-Speech settings; " +
                        "DEADSHOT will not disguise one speaker as two character identities."
                )
            check(tts.setVoice(selected) == TextToSpeech.SUCCESS) {
                "The selected Android voice could not be activated."
            }
            check(tts.setSpeechRate(profile.speed.coerceIn(0.5f, 2.0f)) == TextToSpeech.SUCCESS)
            check(tts.setPitch(profile.pitch.coerceIn(0.5f, 2.0f)) == TextToSpeech.SUCCESS)
            val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), utteranceId)
            check(result == TextToSpeech.SUCCESS) { "Android TextToSpeech rejected the utterance." }
            AudioUiStateStore.speaking()
        }
        try {
            withTimeout(UTTERANCE_TIMEOUT_MS) { completion.await() }
        } finally {
            utteranceWaiters.remove(utteranceId)
        }
    }

    /** Select a distinct offline Android TTS voice identity for each character and language. */
    private fun selectVoice(tts: TextToSpeech, locale: Locale, mode: CharacterMode): Voice? {
        val candidates = tts.voices.orEmpty().filter { voice ->
            voice.locale.language.equals(locale.language, ignoreCase = true) &&
                !voice.isNetworkConnectionRequired
        }
        val ranked = candidates.distinctBy { it.name }.sortedWith(
            compareByDescending<Voice> { it.locale.country.equals(locale.country, ignoreCase = true) }
                .thenByDescending { it.quality }
                .thenBy { it.latency }
                .thenBy { it.name }
        )
        // Slot 0 and slot 1 must resolve to different installed Voice IDs. No pitch-only fallback.
        return ranked.getOrNull(mode.voicePlaybackProfile.voiceIdentitySlot)
    }

    fun cancelCurrent() {
        main.post {
            generation++
            currentJob?.cancel()
            currentJob = null
            runCatching { engine?.stop() }
            utteranceWaiters.values.forEach {
                if (!it.isCompleted) it.completeExceptionally(CancellationException("Speech interrupted."))
            }
            utteranceWaiters.clear()
            AudioPlaybackState.update(false)
        }
    }

    fun shutdown() {
        cancelCurrent()
        main.post {
            runCatching { engine?.shutdown() }
            engine = null
            engineReady = CompletableDeferred()
        }
    }

    private val utteranceWaiters = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private const val MAX_SPOKEN_CHARACTERS = 6_000
    private const val MAX_DEBATE_SPEECH_SEGMENTS = 16
    private const val MAX_LANGUAGE_SEGMENTS = 64
    private const val ENGINE_INIT_TIMEOUT_MS = 30_000L
    private const val UTTERANCE_TIMEOUT_MS = 120_000L
}

/** Deterministic script routing shared by the assistant's native voice output. */
internal object AssistantSpeechLanguageRouter {
    data class LanguageSegment(val languageTag: String, val text: String)

    private val scriptLanguages = listOf(
        (0x0980..0x09FF) to "bn-BD", // Bengali
        (0x0900..0x097F) to "hi-IN", // Devanagari
        (0x0A80..0x0AFF) to "gu-IN", // Gujarati
        (0x0C80..0x0CFF) to "kn-IN", // Kannada
        (0x0D00..0x0D7F) to "ml-IN", // Malayalam
        (0x0B00..0x0B7F) to "or-IN", // Odia
        (0x0A00..0x0A7F) to "pa-IN", // Gurmukhi
        (0x0B80..0x0BFF) to "ta-IN", // Tamil
        (0x0C00..0x0C7F) to "te-IN", // Telugu
        (0x0600..0x06FF) to "ar",    // Arabic
        (0x0750..0x077F) to "ar",
        (0x0400..0x04FF) to "ru-RU", // Cyrillic
        (0x0370..0x03FF) to "el-GR", // Greek
        (0x0590..0x05FF) to "he-IL", // Hebrew
        (0x0E00..0x0E7F) to "th-TH", // Thai
        (0x1000..0x109F) to "my-MM", // Myanmar
        (0x1780..0x17FF) to "km-KH", // Khmer
        (0xAC00..0xD7AF) to "ko-KR", // Hangul
        (0x3040..0x30FF) to "ja-JP", // Hiragana/Katakana
        (0x4E00..0x9FFF) to "zh-CN", // Han
        (0x0530..0x058F) to "hy-AM", // Armenian
        (0x10A0..0x10FF) to "ka-GE", // Georgian
        (0x1200..0x137F) to "am-ET"  // Ethiopic
    )

    fun resolve(text: String, deviceLocale: Locale = Locale.getDefault()): String {
        val detected = scriptLanguages
            .map { (range, tag) -> tag to text.count { it.code in range } }
            .maxByOrNull { it.second }
        if (detected != null && detected.second > 0) return detected.first
        val hasLatinLetters = text.any { it in 'A'..'Z' || it in 'a'..'z' }
        if (hasLatinLetters && deviceLocale.language.equals("bn", ignoreCase = true)) return "en-US"
        return deviceLocale.toLanguageTag().takeIf { it.isNotBlank() && it != "und" } ?: "en-US"
    }

    /**
     * Split mixed-script responses so Bengali and English phrases use the matching
     * offline voice rather than forcing an entire mixed response through one locale.
     * Languages sharing the Latin script follow the device locale; accurate language
     * identification for those languages requires upstream language metadata.
     */
    fun splitByLanguage(text: String, deviceLocale: Locale = Locale.getDefault()): List<LanguageSegment> {
        if (text.isBlank()) return emptyList()
        val result = mutableListOf<LanguageSegment>()
        val buffer = StringBuilder()
        var activeTag: String? = null

        fun flush() {
            val value = buffer.toString()
            if (value.isNotBlank()) result += LanguageSegment(activeTag ?: resolve(value, deviceLocale), value)
            buffer.setLength(0)
        }

        text.forEach { char ->
            val detectedTag = scriptLanguages.firstOrNull { (range, _) -> char.code in range }?.second
                ?: if (char in 'A'..'Z' || char in 'a'..'z') {
                    if (deviceLocale.language.equals("bn", ignoreCase = true)) "en-US"
                    else deviceLocale.toLanguageTag().takeIf { it.isNotBlank() && it != "und" } ?: "en-US"
                } else null

            if (detectedTag != null && activeTag != null && detectedTag != activeTag) flush()
            if (detectedTag != null) activeTag = detectedTag
            if (activeTag == null && !char.isWhitespace()) activeTag = resolve(char.toString(), deviceLocale)
            buffer.append(char)
        }
        flush()
        return result
    }

    fun channelId(languageTag: String): String =
        "assistant-" + Locale.forLanguageTag(languageTag).language.lowercase(Locale.ROOT)
}
