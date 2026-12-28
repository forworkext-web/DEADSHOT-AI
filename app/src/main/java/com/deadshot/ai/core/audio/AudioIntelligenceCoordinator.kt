package com.deadshot.ai.core.audio

import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One-stream router for the resident wake-word model and opt-in environment tagging.
 * The owner constructs processors only after their model packs have been verified.
 */
class AudioIntelligenceCoordinator(
    private val wakeWordProcessor: AudioFrameProcessor,
    private val commandVadProcessor: AudioFrameProcessor,
    private val environmentProcessor: AudioFrameProcessor?,
    private val onWakeWord: (String) -> Unit,
    private val continuousConversationEnabled: () -> Boolean = { false },
) : AudioFrameProcessor, Closeable {
    private val closed = AtomicBoolean(false)
    @Volatile private var awaitingCommand = false
    @Volatile private var environmentMonitoring = false
    @Volatile private var routingBargeIn = false
    private val bargeInDetector = PlaybackBargeInDetector()
    private val playbackPreRoll = ArrayDeque<FloatArray>()

    fun onWakeWordDetected(phrase: String) {
        if (closed.get() || awaitingCommand) return
        awaitingCommand = true
        onWakeWord(phrase)
    }

    /** Call after the command utterance has been transcribed and handled. */
    fun finishCommand() {
        awaitingCommand = false
    }

    /** Environmental monitoring is explicit opt-in; it is off by default. */
    fun setEnvironmentMonitoring(enabled: Boolean) {
        environmentMonitoring = enabled && environmentProcessor != null && !closed.get()
    }

    override fun onAudioFrame(samples: FloatArray, sampleRate: Int) {
        if (closed.get()) return
        if (AudioPlaybackState.isActive) {
            if (routingBargeIn) {
                commandVadProcessor.onAudioFrame(samples, sampleRate)
                return
            }
            synchronized(playbackPreRoll) {
                playbackPreRoll.addLast(samples.copyOf())
                while (playbackPreRoll.size > BARGE_IN_PREROLL_FRAMES) {
                    playbackPreRoll.removeFirst().fill(0f)
                }
            }
            if (bargeInDetector.detect(samples, sampleRate)) {
                routingBargeIn = true
                awaitingCommand = true
                // Stop local TTS immediately; keep feeding the same bounded mic stream to VAD.
                AudioSpeechOutput.cancelCurrent()
                synchronized(playbackPreRoll) {
                    while (playbackPreRoll.isNotEmpty()) {
                        val frame = playbackPreRoll.removeFirst()
                        commandVadProcessor.onAudioFrame(frame, sampleRate)
                        frame.fill(0f)
                    }
                }
            }
            return
        }
        if (routingBargeIn) {
            routingBargeIn = false
            bargeInDetector.reset()
            synchronized(playbackPreRoll) {
                playbackPreRoll.forEach { it.fill(0f) }
                playbackPreRoll.clear()
            }
        }
        // Avoid running KWS over the owner's command. Once TTS has stopped,
        // a detected barge-in continues through the normal bounded VAD path.
        if (awaitingCommand || continuousConversationEnabled()) {
            commandVadProcessor.onAudioFrame(samples, sampleRate)
        } else {
            wakeWordProcessor.onAudioFrame(samples, sampleRate)
        }
        if (environmentMonitoring) environmentProcessor?.onAudioFrame(samples, sampleRate)
    }

    fun attach() {
        check(!closed.get()) { "Audio coordinator is closed." }
        AudioFrameBus.register(this)
    }

    companion object { private const val BARGE_IN_PREROLL_FRAMES = 3 }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            AudioFrameBus.unregister(this)
            awaitingCommand = false
            environmentMonitoring = false
            routingBargeIn = false
            bargeInDetector.reset()
            synchronized(playbackPreRoll) {
                playbackPreRoll.forEach { it.fill(0f) }
                playbackPreRoll.clear()
            }
            (wakeWordProcessor as? Closeable)?.close()
            (commandVadProcessor as? Closeable)?.close()
            (environmentProcessor as? Closeable)?.close()
        }
    }
}
