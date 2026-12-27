package com.deadshot.ai.core.audio

import android.content.Context
import android.media.MediaPlayer
import android.media.PlaybackParams
import com.deadshot.ai.core.character.CharacterMode
import com.deadshot.ai.core.character.CharacterModeController
import com.deadshot.ai.core.character.CharacterSpeechSegmentParser
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Shared voice output for always-ready wake-word replies.
 *
 * Bengali replies use the bundled Tiny-Swara neural engine. Other supported
 * Mithi Tiny languages use its on-device ONNX pipeline. Android system TTS is
 * reached only through AndroidPlatformNarrationEngine for languages outside
 * those native model contracts; Bengali never silently falls back to a
 * different system voice.
 */
internal fun tinySwaraVoiceFor(mode: CharacterMode): TinySwaraVoice =
    when (mode) {
        CharacterMode.NORMAL -> TinySwaraVoice.BF
        CharacterMode.DARK -> TinySwaraVoice.BM
    }

object AudioSpeechOutput {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val playbackMutex = Mutex()

    private var currentJob: Job? = null
    val isBusy: Boolean get() = AudioPlaybackState.isActive
    @Volatile private var playbackGeneration: Long = 0L

    @Suppress("UNUSED_PARAMETER")
    fun initialize(context: Context) {
        // Neural runtimes are loaded on the first spoken response, avoiding
        // model RAM use while voice is idle.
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
                    var generated: CreatorNarrationResult? = null
                    var failure: Throwable? = null
                    try {
                        AudioUiStateStore.thinking("Preparing offline neural voice response.")
                        val languageTag = AssistantSpeechLanguageRouter.resolve(response, Locale.getDefault())
                        val language = Locale.forLanguageTag(languageTag).language
                        val characterMode = CharacterModeController.mode.value
                        val speechSegments = CharacterSpeechSegmentParser.parse(response, characterMode)
                        val alternatesCharacters = language == "bn" &&
                            speechSegments.map { it.mode }.distinct().size > 1
                        if (alternatesCharacters) {
                            // One Tiny-Swara ONNX session synthesizes all speaker turns; switching
                            // voices never reloads Qwen or creates a second TTS model.
                            val runtime = withContext(Dispatchers.IO) {
                                TinySwaraOnnxRuntime.createBundled(application)
                            }
                            try {
                                speechSegments.take(MAX_DEBATE_SPEECH_SEGMENTS).forEach { segment ->
                                    currentCoroutineContext().ensureActive()
                                    val profile = segment.mode.voicePlaybackProfile
                                    val audio = runtime.synthesize(
                                        text = segment.text,
                                        voice = tinySwaraVoiceFor(segment.mode),
                                        speed = 1.0f,
                                        pitchShift = (profile.pitch - 1.0f).coerceIn(-1.0f, 1.0f)
                                    )
                                    try {
                                        playWaveFile(audio.file, segment.mode, pitchAlreadyApplied = true)
                                    } finally {
                                        audio.file.delete()
                                    }
                                }
                            } finally {
                                withContext(NonCancellable + Dispatchers.IO) { runtime.close() }
                            }
                        } else {
                            generated = withContext(Dispatchers.IO) {
                                AndroidPlatformNarrationEngine(application).generate(
                                    projectId = ASSISTANT_PROJECT_ID,
                                    script = response,
                                    languageTag = languageTag,
                                    channelId = AssistantSpeechLanguageRouter.channelId(languageTag) +
                                        if (language == "bn") "-" + characterMode.name.lowercase(Locale.ROOT) else "",
                                    engineId = "auto",
                                    speechRate = 1.0f,
                                    tinySwaraVoice = tinySwaraVoiceFor(characterMode)
                                )
                            }
                            generated.chunks.forEach { chunk ->
                                currentCoroutineContext().ensureActive()
                                playWaveFile(chunk.file, characterMode)
                            }
                        }
                        if (AudioCaptureController.isActive) AudioUiStateStore.armed()
                        else AudioUiStateStore.idle("Voice response finished.")
                    } catch (cancelled: CancellationException) {
                        failure = cancelled
                        throw cancelled
                    } catch (error: Exception) {
                        // Tiny-Swara's alternating-speaker path also gets a deterministic
                        // fallback. The Android engine selects only already-installed offline
                        // voices; network-required TTS voices remain excluded.
                        try {
                            val fallbackLanguageTag = AssistantSpeechLanguageRouter.resolve(response, Locale.getDefault())
                            val fallbackLanguage = Locale.forLanguageTag(fallbackLanguageTag).language
                            val fallbackMode = CharacterModeController.mode.value
                            generated = withContext(Dispatchers.IO) {
                                AndroidPlatformNarrationEngine(application).generate(
                                    projectId = ASSISTANT_PROJECT_ID,
                                    script = response,
                                    languageTag = fallbackLanguageTag,
                                    channelId = (AssistantSpeechLanguageRouter.channelId(fallbackLanguageTag) + "-system-fallback").take(48),
                                    engineId = "android-platform",
                                    speechRate = 1.0f,
                                    tinySwaraVoice = tinySwaraVoiceFor(fallbackMode)
                                )
                            }
                            generated?.chunks?.forEach { chunk ->
                                currentCoroutineContext().ensureActive()
                                playWaveFile(chunk.file, fallbackMode)
                            }
                            AudioUiStateStore.idle("Offline Android voice fallback finished.")
                            failure = null
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (fallbackError: Exception) {
                            fallbackError.addSuppressed(error)
                            failure = IllegalStateException(
                                "Bundled offline voice failed and the installed offline Android TTS fallback also failed: " +
                                    (fallbackError.message ?: "no compatible offline voice is installed."),
                                fallbackError
                            )
                            AudioUiStateStore.error(failure?.message ?: "Offline voice output failed.")
                        }
                    } finally {
                        generated?.outputDirectory?.let { directory ->
                            withContext(NonCancellable + Dispatchers.IO) { directory.deleteRecursively() }
                        }
                        callbackDelivered = true
                        onFinished?.invoke(failure)
                    }
                }
                } finally {
                    if (playbackGeneration == generation) AudioPlaybackState.update(false)
                    if (!callbackDelivered) {
                        onFinished?.invoke(CancellationException("Neural voice playback was cancelled before it started."))
                    }
                }
            }
        }
    }

    private suspend fun playWaveFile(file: File, characterMode: CharacterMode, pitchAlreadyApplied: Boolean = false) {
        require(file.isFile && file.length() >= 46L) {
            "The native voice engine produced a missing or empty WAV file."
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
                    IllegalStateException("Voice playback failed (MediaPlayer $what/$extra).")
                )
                true
            }
            player.setDataSource(file.absolutePath)
            // Each character selects a distinct trained Tiny-Swara speaker ID from the same
            // bundled Bengali model; pitch shaping and playback speed remain mode-controlled.
            val voiceProfile = characterMode.voicePlaybackProfile
            player.setPlaybackParams(
                PlaybackParams()
                    .setSpeed(voiceProfile.speed)
                    .setPitch(if (pitchAlreadyApplied) 1.0f else voiceProfile.pitch)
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

        // Respect a supported device locale for Mithi, and preserve unsupported
        // locales so AndroidPlatformNarrationEngine can use its explicit system
        // TTS fallback instead of pronouncing them with an English voice.
        return deviceLocale.toLanguageTag().takeIf { it.isNotBlank() && it != "und" } ?: "en-US"
    }

    fun channelId(languageTag: String): String =
        "assistant-" + Locale.forLanguageTag(languageTag).language.lowercase(Locale.ROOT)
}
