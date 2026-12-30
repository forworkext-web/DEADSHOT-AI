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
                    val languageTag = AssistantSpeechLanguageRouter.resolve(response, Locale.getDefault())
                    val initialMode = CharacterModeController.mode.value
                    val segments = CharacterSpeechSegmentParser.parse(response, initialMode)
                        .take(MAX_DEBATE_SPEECH_SEGMENTS)
                    val tts = awaitEngine(context.applicationContext)
                    for (segment in segments) {
                        if (run != generation) throw CancellationException("Voice response was interrupted.")
                        speakSegment(tts, segment.text, languageTag, segment.mode, segment.speakerId)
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
        lateinit var created: TextToSpeech
        created = TextToSpeech(context) { status ->
            // Post to the main queue so engine assignment and listener installation
            // always finish before the asynchronous initialization result is handled.
            main.post {
                if (engine !== created) {
                    // A stale initialization callback must never complete or shut down
                    // a newer engine created after shutdown/retry.
                    if (status != TextToSpeech.SUCCESS) runCatching { created.shutdown() }
                    return@post
                }
                if (status == TextToSpeech.SUCCESS) {
                    if (!engineReady.isCompleted) engineReady.complete(created)
                } else if (!engineReady.isCompleted) {
                    engineReady.completeExceptionally(
                        IllegalStateException("Android's installed TextToSpeech engine failed to initialize.")
                    )
                    engine = null
                    runCatching { created.shutdown() }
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

    private suspend fun speakSegment(tts: TextToSpeech, text: String, languageTag: String, mode: CharacterMode, speakerId: String? = null) {
        val locale = Locale.forLanguageTag(languageTag)
        val profile = mode.voicePlaybackProfile
        val speakerProfile = agentVoiceProfile(speakerId, profile.speed, profile.pitch)
        val utteranceId = UUID.randomUUID().toString()
        val completion = CompletableDeferred<Unit>()
        utteranceWaiters[utteranceId] = completion
        withContext(Dispatchers.Main.immediate) {
            val selected = selectVoice(tts, locale, speakerProfile.voiceSlot)
                ?: throw IllegalStateException("Android does not report any usable system text-to-speech voice. Enable a voice in Android Text-to-Speech settings.")
            val languageStatus = tts.setLanguage(selected.locale)
            check(languageStatus >= TextToSpeech.LANG_AVAILABLE) {
                "Android TTS cannot activate the selected system voice ${selected.locale.toLanguageTag()}. Check its language data."
            }
            check(tts.setVoice(selected) == TextToSpeech.SUCCESS) {
                "The selected Android voice could not be activated."
            }
            check(tts.setSpeechRate(speakerProfile.speed.coerceIn(0.5f, 2.0f)) == TextToSpeech.SUCCESS)
            check(tts.setPitch(speakerProfile.pitch.coerceIn(0.5f, 2.0f)) == TextToSpeech.SUCCESS)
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

    /**
     * Prefer a matching offline voice, then a matching Android system voice.
     * If the language pack is absent, fall back to the device language or any
     * installed system voice so basic output does not depend on an AI provider.
     */
    private fun selectVoice(tts: TextToSpeech, locale: Locale, voiceSlot: Int = 0): Voice? {
        val voices = tts.voices.orEmpty()
        val matching = voices.filter { it.locale.language.equals(locale.language, ignoreCase = true) }
        val deviceLanguage = Locale.getDefault().language
        val candidates = sequenceOf(
            matching.filterNot { it.isNetworkConnectionRequired },
            matching,
            voices.filter { it.locale.language.equals(deviceLanguage, ignoreCase = true) && !it.isNetworkConnectionRequired },
            voices.filterNot { it.isNetworkConnectionRequired },
            listOfNotNull(tts.defaultVoice),
            voices
        ).firstOrNull { it.isNotEmpty() }.orEmpty()
        val ranked = candidates.sortedWith(
            compareByDescending<Voice> { it.locale.language.equals(locale.language, ignoreCase = true) }
                .thenByDescending { it.locale.country.equals(locale.country, ignoreCase = true) }
                .thenByDescending { it.quality }
                .thenBy { it.latency }
        )
        if (ranked.isEmpty()) return tts.defaultVoice
        return ranked.getOrNull(voiceSlot.mod(ranked.size))
    }
    private data class AgentVoiceProfile(val speed: Float, val pitch: Float, val voiceSlot: Int)

    private fun agentVoiceProfile(speakerId: String?, defaultSpeed: Float, defaultPitch: Float): AgentVoiceProfile {
        val profile = when (speakerId?.uppercase()) {
            "N1" -> AgentVoiceProfile(0.98f, 1.08f, 0)
            "N2" -> AgentVoiceProfile(1.06f, 1.19f, 1)
            "N3" -> AgentVoiceProfile(1.02f, 0.94f, 2)
            "D1" -> AgentVoiceProfile(0.94f, 0.78f, 3)
            "D2" -> AgentVoiceProfile(1.00f, 0.88f, 4)
            "D3" -> AgentVoiceProfile(0.90f, 0.70f, 5)
            else -> null
        }
        return profile ?: AgentVoiceProfile(defaultSpeed, defaultPitch, 0)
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
    private const val ENGINE_INIT_TIMEOUT_MS = 30_000L
    private const val UTTERANCE_TIMEOUT_MS = 120_000L
}

/** Deterministic script routing shared by the assistant's native voice output. */
internal object AssistantSpeechLanguageRouter {
    private val scriptLanguages = listOf(
        (0x0980..0x09FF) to "bn-BD",
        (0x0900..0x097F) to "hi-IN",
        (0x0A80..0x0AFF) to "gu-IN",
        (0x0C80..0x0CFF) to "kn-IN",
        (0x0D00..0x0D7F) to "ml-IN",
        (0x0B00..0x0B7F) to "or-IN",
        (0x0A00..0x0A7F) to "pa-IN",
        (0x0B80..0x0BFF) to "ta-IN",
        (0x0C00..0x0C7F) to "te-IN"
    )

    fun resolve(text: String, deviceLocale: Locale = Locale.getDefault()): String {
        val detected = scriptLanguages
            .map { (range, tag) -> tag to text.count { it.code in range } }
            .maxByOrNull { it.second }
        if (detected != null && detected.second > 0) return detected.first
        val deviceLanguage = deviceLocale.language.lowercase(Locale.ROOT)
        val hasLatinLetters = text.any { it in 'A'..'Z' || it in 'a'..'z' }
        if (hasLatinLetters && deviceLanguage == "bn") return "en-US"
        return deviceLocale.toLanguageTag().takeIf { it.isNotBlank() && it != "und" } ?: "en-US"
    }

    fun channelId(languageTag: String): String =
        "assistant-" + Locale.forLanguageTag(languageTag).language.lowercase(Locale.ROOT)
}
