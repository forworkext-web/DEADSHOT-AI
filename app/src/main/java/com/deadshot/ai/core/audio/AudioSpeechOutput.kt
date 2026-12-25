package com.deadshot.ai.core.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

/**
 * Shared Android TTS output for always-ready wake-word replies.
 * Bengali is attempted when system Bengali voice data is installed; otherwise
 * a clear diagnostic is surfaced instead of silently pretending to speak Bengali.
 */
object AudioSpeechOutput {
    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var engine: TextToSpeech? = null
    @Volatile private var ready = false
    private var initializing = false
    private var pendingText: String? = null

    fun initialize(context: Context) {
        synchronized(lock) {
            if (engine != null || initializing) return
            initializing = true
        }
        mainHandler.post {
            try {
                val created = TextToSpeech(context.applicationContext) { status ->
                    val queued = synchronized(lock) {
                        ready = status == TextToSpeech.SUCCESS
                        initializing = false
                        pendingText.also { pendingText = null }
                    }
                    if (status != TextToSpeech.SUCCESS) {
                        AudioUiStateStore.error(
                            "Android Text-to-Speech initialization failed. Check that a system speech engine is installed."
                        )
                    } else if (!queued.isNullOrBlank()) {
                        // Post once more: OnInit can be delivered before the constructor's
                        // return value has been stored in the shared engine field.
                        mainHandler.post {
                            val readyEngine = synchronized(lock) { engine }
                            speakNow(readyEngine, queued)
                        }
                    }
                }
                created.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String) {
                        AudioUiStateStore.speaking()
                    }

                    override fun onDone(utteranceId: String) {
                        if (AudioCaptureController.isActive) AudioUiStateStore.armed()
                        else AudioUiStateStore.idle("Voice response finished.")
                    }

                    override fun onError(utteranceId: String) {
                        AudioUiStateStore.error("Android Text-to-Speech could not finish the voice response.")
                    }

                    override fun onStop(utteranceId: String, interrupted: Boolean) {
                        if (AudioCaptureController.isActive) AudioUiStateStore.armed()
                        else AudioUiStateStore.idle("Voice response stopped.")
                    }
                })
                synchronized(lock) { engine = created }
            } catch (error: Exception) {
                synchronized(lock) {
                    initializing = false
                    ready = false
                    pendingText = null
                }
                AudioUiStateStore.error(
                    "Could not initialize Android Text-to-Speech: ${error.message ?: "unknown system error"}"
                )
            }
        }
    }

    fun speak(context: Context, text: String) {
        val response = text.trim().take(MAX_SPOKEN_CHARACTERS)
        if (response.isBlank()) return
        initialize(context)
        mainHandler.post {
            val activeEngine = synchronized(lock) {
                if (!ready || engine == null) {
                    pendingText = response
                    null
                } else engine
            }
            if (activeEngine != null) speakNow(activeEngine, response)
        }
    }

    private fun speakNow(tts: TextToSpeech?, text: String) {
        if (tts == null) {
            synchronized(lock) { pendingText = text }
            return
        }
        val preferredLocale = if (text.any { it in '\u0980'..'\u09FF' }) {
            Locale("bn", "BD")
        } else {
            Locale.getDefault()
        }
        val preferredLanguageAvailable =
            tts.isLanguageAvailable(preferredLocale) >= TextToSpeech.LANG_AVAILABLE
        val language = resolveAudioSpeechLocale(preferredLocale, preferredLanguageAvailable)
        if (language == null) {
            AudioUiStateStore.error(
                "No Bengali system voice is installed. Install Bengali voice data in Android Text-to-Speech settings."
            )
            return
        }
        val languageResult = tts.setLanguage(language)
        if (languageResult == TextToSpeech.LANG_MISSING_DATA ||
            languageResult == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            AudioUiStateStore.error("No supported system voice is installed. Check Android Text-to-Speech settings.")
            return
        }
        val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        if (result == TextToSpeech.ERROR) {
            AudioUiStateStore.error("Android Text-to-Speech rejected the voice response.")
        }
    }

    fun shutdown() {
        mainHandler.post {
            val old = synchronized(lock) {
                val previous = engine
                engine = null
                ready = false
                initializing = false
                pendingText = null
                previous
            }
            runCatching { old?.stop() }
            runCatching { old?.shutdown() }
        }
    }

    private const val MAX_SPOKEN_CHARACTERS = 6_000
}


/**
 * Do not pronounce Bengali text with an unrelated English voice when Bengali
 * system voice data is missing. Other unsupported locales may use the explicit
 * English system fallback.
 */
internal fun resolveAudioSpeechLocale(
    preferredLocale: Locale,
    preferredLanguageAvailable: Boolean
): Locale? = when {
    preferredLanguageAvailable -> preferredLocale
    preferredLocale.language.equals("bn", ignoreCase = true) -> null
    else -> Locale.US
}
