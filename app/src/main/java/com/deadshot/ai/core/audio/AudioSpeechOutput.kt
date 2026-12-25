package com.deadshot.ai.core.audio

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
object AudioSpeechOutput {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val playbackMutex = Mutex()

    @Volatile private var appContext: Context? = null
    private var currentJob: Job? = null
    private var currentPlayer: MediaPlayer? = null

    fun initialize(context: Context) {
        // Keep the application context only. Neural runtimes are loaded on the
        // first spoken response, avoiding model RAM use while voice is idle.
        appContext = context.applicationContext
    }

    fun speak(context: Context, text: String) {
        val response = text.trim().take(MAX_SPOKEN_CHARACTERS)
        if (response.isBlank()) return
        val application = context.applicationContext
        initialize(application)
        mainHandler.post {
            currentJob?.cancel()
            currentJob = scope.launch {
                playbackMutex.withLock {
                    var generated: CreatorNarrationResult? = null
                    try {
                        AudioUiStateStore.thinking("Preparing offline neural voice response.")
                        val languageTag = AssistantSpeechLanguageRouter.resolve(response, Locale.getDefault())
                        val language = Locale.forLanguageTag(languageTag).language
                        generated = withContext(Dispatchers.IO) {
                            AndroidPlatformNarrationEngine(application).generate(
                                projectId = ASSISTANT_PROJECT_ID,
                                script = response,
                                languageTag = languageTag,
                                channelId = "assistant-$language",
                                engineId = "auto"
                            )
                        }
                        generated.chunks.forEach { chunk ->
                            currentCoroutineContext().ensureActive()
                            playWaveFile(chunk.file)
                        }
                        if (AudioCaptureController.isActive) AudioUiStateStore.armed()
                        else AudioUiStateStore.idle("Voice response finished.")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        AudioUiStateStore.error(
                            "Offline voice output failed: ${error.message ?: "unknown synthesis or playback error"}"
                        )
                    } finally {
                        generated?.outputDirectory?.let { directory ->
                            withContext(Dispatchers.IO) { directory.deleteRecursively() }
                        }
                    }
                }
            }
        }
    }

    private suspend fun playWaveFile(file: File) {
        require(file.isFile && file.length() >= 46L) {
            "The native voice engine produced a missing or empty WAV file."
        }
        val completion = CompletableDeferred<Unit>()
        val player = MediaPlayer()
        currentPlayer = player
        try {
            player.setOnPreparedListener { prepared ->
                AudioUiStateStore.speaking()
                prepared.start()
            }
            player.setOnCompletionListener { completion.complete(Unit) }
            player.setOnErrorListener { _, what, extra ->
                completion.completeExceptionally(
                    IllegalStateException("Voice playback failed (MediaPlayer $what/$extra).")
                )
                true
            }
            player.setDataSource(file.absolutePath)
            player.prepareAsync()
            completion.await()
        } catch (cancelled: CancellationException) {
            runCatching { player.stop() }
            throw cancelled
        } finally {
            if (currentPlayer === player) currentPlayer = null
            runCatching { player.release() }
        }
    }

    fun shutdown() {
        mainHandler.post {
            currentJob?.cancel()
            currentJob = null
            val player = currentPlayer
            currentPlayer = null
            if (player != null) {
                runCatching { player.stop() }
                runCatching { player.release() }
            }
        }
    }

    private const val ASSISTANT_PROJECT_ID = "assistant-voice"
    private const val MAX_SPOKEN_CHARACTERS = 6_000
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

        // Latin-script replies use Mithi's English voice even when the phone's
        // UI locale is Bengali. This prevents English text being sent to the
        // Bengali phoneme frontend.
        if (text.any { it in 'A'..'Z' || it in 'a'..'z' }) return "en-US"

        val deviceLanguage = deviceLocale.language.lowercase(Locale.ROOT)
        return if (deviceLanguage in MithiTinyPhonemizer.SUPPORTED_LANGUAGES) {
            deviceLocale.toLanguageTag()
        } else {
            deviceLocale.toLanguageTag().takeIf { it.isNotBlank() && it != "und" } ?: "en-US"
        }
    }

    fun channelId(languageTag: String): String =
        "assistant-" + Locale.forLanguageTag(languageTag).language.lowercase(Locale.ROOT)
}
