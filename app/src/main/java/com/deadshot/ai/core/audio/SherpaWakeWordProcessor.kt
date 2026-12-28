package com.deadshot.ai.core.audio

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import java.io.Closeable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.ArrayDeque

/**
 * Sherpa-ONNX streaming keyword spotter adapter.
 * Inference runs on a dedicated single worker so native decoding never blocks
 * the microphone capture thread. Ordered frames are queued with a bounded backlog.
 */
class SherpaWakeWordProcessor(
    modelConfig: OnlineModelConfig,
    keywordsFile: String,
    private val threshold: Float = 0.25f,
    private val onWakeWord: (String) -> Unit,
) : AudioFrameProcessor, Closeable {
    private val closed = AtomicBoolean(false)
    private val workerScheduled = AtomicBoolean(false)
    private val frameLock = Any()
    private val pendingFrames = ArrayDeque<FloatArray>()
    private var resetBeforeNextFrame = false
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "Deadshot-WakeWord").apply { priority = Thread.NORM_PRIORITY }
    }
    private val spotter = KeywordSpotter(
        config = KeywordSpotterConfig(
            featConfig = FeatureConfig(sampleRate = 16_000, featureDim = 80),
            modelConfig = modelConfig,
            keywordsFile = keywordsFile,
            keywordsThreshold = threshold,
        )
    )
    // The validated model keyword file supplies BPE tokens. Sherpa's inline
    // createStream(keywords) overload also expects tokenized text, not raw "deadshot".
    private val stream: OnlineStream = spotter.createStream()

    override fun onAudioFrame(samples: FloatArray, sampleRate: Int) {
        if (closed.get() || sampleRate != 16_000 || samples.isEmpty()) return
        synchronized(frameLock) {
            if (closed.get()) return
            // KWS streaming decoders require ordered, continuous audio. Dropping
            // every frame while a decode is in flight can make wake detection fail.
            if (pendingFrames.size >= MAX_PENDING_FRAMES) {
                pendingFrames.clear()
                resetBeforeNextFrame = true
            }
            pendingFrames.addLast(samples.copyOf())
        }
        scheduleWorker()
    }

    private fun scheduleWorker() {
        if (!workerScheduled.compareAndSet(false, true)) return
        try {
            executor.execute {
                try {
                    while (!closed.get()) {
                        val next = synchronized(frameLock) {
                            if (pendingFrames.isEmpty()) null else {
                                val reset = resetBeforeNextFrame
                                resetBeforeNextFrame = false
                                pendingFrames.removeFirst() to reset
                            }
                        } ?: break
                        val (frame, reset) = next
                        if (reset) spotter.reset(stream)
                        stream.acceptWaveform(frame, 16_000)
                        var detected = false
                        while (!closed.get() && spotter.isReady(stream)) {
                            spotter.decode(stream)
                            val result = spotter.getResult(stream)
                            // Sherpa returns tokenized BPE text; nonblank keyword is the hit.
                            if (result.keyword.isNotBlank()) {
                                spotter.reset(stream)
                                synchronized(frameLock) { pendingFrames.clear() }
                                onWakeWord(result.keyword)
                                detected = true
                                break
                            }
                        }
                        if (detected) break
                    }
                } finally {
                    workerScheduled.set(false)
                    val hasPending = synchronized(frameLock) { pendingFrames.isNotEmpty() }
                    if (hasPending && !closed.get()) scheduleWorker()
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            workerScheduled.set(false)
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            synchronized(frameLock) { pendingFrames.clear() }
            // Queue native release after any in-flight decode to avoid freeing JNI state mid-call.
            runCatching {
                executor.execute {
                    runCatching { stream.release() }
                    runCatching { spotter.release() }
                }
                executor.shutdown()
            }.onFailure {
                executor.shutdownNow()
            }
        }
    }

    private companion object { const val MAX_PENDING_FRAMES = 30 }
}
