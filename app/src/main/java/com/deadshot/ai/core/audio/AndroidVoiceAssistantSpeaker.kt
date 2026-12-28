package com.deadshot.ai.core.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.Closeable
import java.util.Locale
import java.util.UUID

/**
 * App-wide speech output for the small voice assistant.
 * Uses only an installed Android TTS voice that does not require network access.
 */
class AndroidVoiceAssistantSpeaker(context: Context) : Closeable {
    private val appContext = context.applicationContext
    private val engineMutex = Mutex()
    private val speechMutex = Mutex()
    @Volatile private var engine: TextToSpeech? = null

    suspend fun speak(text: String) = speechMutex.withLock {
        val clean = text.trim().take(MAX_CHARACTERS)
        require(clean.isNotBlank()) { "Voice response is empty." }
        val tts = obtainEngine()
        val voice = chooseOfflineVoice(tts, clean)
        val completion = CompletableDeferred<Unit>()
        val utteranceId = UUID.randomUUID().toString()
        withContext(Dispatchers.Main.immediate) {
            check(tts.setVoice(voice) == TextToSpeech.SUCCESS) {
                "Android could not activate the installed offline voice."
            }
            tts.setSpeechRate(SPEECH_RATE)
            tts.setPitch(SPEECH_PITCH)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) = Unit
                override fun onDone(id: String) {
                    if (id == utteranceId) completion.complete(Unit)
                }
                @Deprecated("Required for Android API compatibility.")
                override fun onError(id: String) {
                    if (id == utteranceId) completion.completeExceptionally(
                        IllegalStateException("Android Text-to-Speech failed.")
                    )
                }
                override fun onError(id: String, errorCode: Int) {
                    if (id == utteranceId) completion.completeExceptionally(
                        IllegalStateException("Android Text-to-Speech failed with code $errorCode.")
                    )
                }
                override fun onStop(id: String, interrupted: Boolean) {
                    if (id == utteranceId && !completion.isCompleted) {
                        completion.completeExceptionally(
                            IllegalStateException(if (interrupted) "Speech was interrupted." else "Speech stopped.")
                        )
                    }
                }
            })
            val result = tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            check(result != TextToSpeech.ERROR) { "Android rejected the voice response." }
        }
        withTimeout(SPEECH_TIMEOUT_MS) { completion.await() }
    }

    private suspend fun obtainEngine(): TextToSpeech = engineMutex.withLock {
        engine?.let { return@withLock it }
        withContext(Dispatchers.Main.immediate) {
            val initialized = CompletableDeferred<TextToSpeech>()
            lateinit var created: TextToSpeech
            created = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) initialized.complete(created)
                else initialized.completeExceptionally(
                    IllegalStateException("Android's installed Text-to-Speech engine is unavailable.")
                )
            }
            try {
                val ready = withTimeout(INIT_TIMEOUT_MS) { initialized.await() }
                engine = ready
                ready
            } catch (error: Throwable) {
                runCatching { created.shutdown() }
                throw error
            }
        }
    }

    private fun chooseOfflineVoice(tts: TextToSpeech, text: String): Voice {
        val voices = tts.voices.orEmpty().filterNot { it.isNetworkConnectionRequired }
        check(voices.isNotEmpty()) {
            "No offline Android TTS voice is installed. Install an offline voice in Android Text-to-Speech settings."
        }
        val requestedLanguage = if (BENGALI_PATTERN.containsMatchIn(text)) "bn" else Locale.getDefault().language
        val languageMatches = voices.filter { it.locale.language.equals(requestedLanguage, ignoreCase = true) }
        return (languageMatches.ifEmpty {
            val defaultVoice = tts.defaultVoice
            if (defaultVoice != null && !defaultVoice.isNetworkConnectionRequired) listOf(defaultVoice) else emptyList()
        }.ifEmpty { voices })
            .sortedWith(compareByDescending<Voice> { it.quality }.thenBy { it.latency })
            .first()
    }

    override fun close() {
        val active = engine
        engine = null
        if (active != null) {
            Handler(Looper.getMainLooper()).post {
                runCatching { active.stop() }
                runCatching { active.shutdown() }
            }
        }
    }

    companion object {
        private const val MAX_CHARACTERS = 1_200
        private const val INIT_TIMEOUT_MS = 12_000L
        private const val SPEECH_TIMEOUT_MS = 45_000L
        private const val SPEECH_RATE = 1.0f
        private const val SPEECH_PITCH = 1.05f
        private val BENGALI_PATTERN = Regex("[\\u0980-\\u09FF]")
    }
}
