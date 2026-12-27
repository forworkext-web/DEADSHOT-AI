package com.deadshot.ai.core.audio

import android.content.Context
import android.media.MediaPlayer
import android.media.PlaybackParams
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Shared voice output for wake-word replies.
 *
 * Follows OpenUltron's Android implementation: Android TextToSpeech is the
 * phone-native voice engine. No bundled Tiny-Swara, Mithi Tiny, Kokoro/PyTorch
 * or second neural model is loaded on the phone. Only installed offline Android
 * voices are eligible; network-required voices are rejected by the narration
 * engine. Character presentation is applied during playback, not by loading
 * another TTS model.
 */
object AudioSpeechOutput {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val playbackMutex = Mutex()

    private var currentJob: Job? = null
    val isBusy: Boolean get() = AudioPlaybackState.isActive
    @Volatile private var playbackGeneration: Long = 0L

    fun initialize(context: Context) {
        // Android TextToSpeech is initialized only when the first response is spoken.
    }

    fun speak(context: Context, text: String, onFinished: ((Throwable?) -> Unit)? = null) {
        val response = text.trim().take(MAX_SPOKEN_CHARACTERS)
        if (response.isBlank()) {
            onFinished?.invoke(null)
            return
        }
        val application = context.applicationContext
        mainHandler.post {
            currentJob?.cancel()
            val generation = ++playbackGeneration
            AudioPlaybackState.update(true)
            currentJob = scope.launch {
                var callbackDelivered = false
                try {
                    playbackMutex.withLock {
                        var failure: Throwable? = null
                        val generatedDirectories = mutableListOf<File>()
                        try {
                            val characterMode = CharacterModeController.mode.value
                            val segments = CharacterSpeechSegmentParser.parse(response, characterMode)
                                .take(MAX_DEBATE_SPEECH_SEGMENTS)
                            require(segments.isNotEmpty()) { "No speakable response segments were produced." }

                            segments.forEachIndexed { index, segment ->
                                currentCoroutineContext().ensureActive()
                                val languageTag = AssistantSpeechLanguageRouter.resolve(segment.text, Locale.getDefault())
                                val language = Locale.forLanguageTag(languageTag).language
                                val channel = (
                                    AssistantSpeechLanguageRouter.channelId(languageTag) + "-" +
                                        segment.mode.name.lowercase(Locale.ROOT)
                                    ).take(48)
                                AudioUiStateStore.thinking("Preparing Android offline voice.")
                                val generated = withContext(Dispatchers.IO) {
                                    AndroidPlatformNarrationEngine(application).generate(
                                        projectId = ASSISTANT_PROJECT_ID,
                                        script = segment.text,
                                        languageTag = languageTag,
                                        channelId = channel,
                                        engineId = "android-platform",
                                        speechRate = 1.0f
                                    )
                                }
                                generatedDirectories += generated.outputDirectory
                                generated.chunks.forEach { chunk ->
                                    currentCoroutineContext().ensureActive()
                                    playWaveFile(chunk.file, segment.mode)
                                }
                            }
                            if (AudioCaptureController.isActive) AudioUiStateStore.armed()
                            else AudioUiStateStore.idle("Voice response finished.")
                        } catch (cancelled: CancellationException) {
                            failure = cancelled
                            throw cancelled
                        } catch (error: Exception) {
                            failure = error
                            AudioUiStateStore.error(
                                "Android offline voice output failed: " +
                                    (error.message ?: "No compatible offline system voice is installed.")
                            )
                        } finally {
                            generatedDirectories.forEach { directory ->
                                withContext(NonCancellable + Dispatchers.IO) {
                                    directory.deleteRecursively()
                                }
                            }
                            callbackDelivered = true
                            onFinished?.invoke(failure)
                        }
                    }
                } finally {
                    if (playbackGeneration == generation) AudioPlaybackState.update(false)
                    if (!callbackDelivered) {
                        onFinished?.invoke(
                            CancellationException("Android voice playback was cancelled before it started.")
                        )
                    }
                }
            }
        }
    }

    private suspend fun playWaveFile(file: File, characterMode: CharacterMode) {
        require(file.isFile && file.length() >= 46L) {
            "Android TextToSpeech produced a missing or empty WAV file."
        }
        val completion = CompletableDeferred<Unit>()
        val player = MediaPlayer()
        try {
            player.setOnPreparedListener { prepared ->
                if (completion.isActive) {
                    AudioUiStateStore.speaking()
                    runCatching { prepared.start() }
                        .onFailure { completion.completeExceptionally(it) }
                }
            }
            player.setOnCompletionListener { completion.complete(Unit) }
            player.setOnErrorListener { _, what, extra ->
                completion.completeExceptionally(
                    IllegalStateException("Android voice playback failed (MediaPlayer $what/$extra).")
                )
                true
            }
            player.setDataSource(file.absolutePath)
            val profile = characterMode.voicePlaybackProfile
            player.setPlaybackParams(
                PlaybackParams()
                    .setSpeed(profile.speed.coerceIn(0.5f, 2.0f))
                    .setPitch(profile.pitch.coerceIn(0.5f, 2.0f))
            )
            player.prepareAsync()
            completion.await()
        } catch (cancelled: CancellationException) {
            completion.cancel(cancelled)
            runCatching { player.stop() }
            throw cancelled
        } finally {
            completion.cancel()
            runCatching { player.release() }
        }
    }

    fun cancelCurrent() {
        mainHandler.post {
            currentJob?.cancel()
            currentJob = null
            playbackGeneration++
            AudioPlaybackState.update(false)
        }
    }

    fun shutdown() = cancelCurrent()

    private const val ASSISTANT_PROJECT_ID = "assistant-voice"
    private const val MAX_SPOKEN_CHARACTERS = 6_000
    private const val MAX_DEBATE_SPEECH_SEGMENTS = 16
}

/** Deterministic script routing shared by the assistant's native voice output. */
internal object AssistantSpeechLanguageRouter {
    private val scriptLanguages = listOf(
        ('\u0980'..'\u09FF') to "bn-BD",
        ('\u0900'..'\u097F') to "hi-IN",
        ('\u0A80'..'\u0AFF') to "gu-IN",
        ('\u0C80'..'\u0CFF') to "kn-IN",
        ('\u0D00'..'\u0D7F') to "ml-IN",
        ('\u0B00'..'\u0B7F') to "or-IN",
        ('\u0A00'..'\u0A7F') to "pa-IN",
        ('\u0B80'..'\u0BFF') to "ta-IN",
        ('\u0C00'..'\u0C7F') to "te-IN"
    )

    fun resolve(text: String, deviceLocale: Locale = Locale.getDefault()): String {
        val detected = scriptLanguages
            .map { (range, tag) -> tag to text.count { it in range } }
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
