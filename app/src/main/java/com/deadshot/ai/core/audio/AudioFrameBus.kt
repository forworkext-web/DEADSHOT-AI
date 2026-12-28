package com.deadshot.ai.core.audio

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

/** A processor consumes transient mono float PCM frames; implementations must not retain raw audio. */
fun interface AudioFrameProcessor {
    fun onAudioFrame(samples: FloatArray, sampleRate: Int)
}

/**
 * Shared in-process fan-out. Each registered consumer receives an isolated copy on
 * its own bounded serial worker, so slow ASR/VAD/KWS work never blocks AudioRecord
 * or another consumer. When overloaded, the oldest pending frame is discarded.
 */
object AudioFrameBus {
    private const val QUEUE_CAPACITY = 4
    private val consumers = ConcurrentHashMap<AudioFrameProcessor, ThreadPoolExecutor>()
    private val droppedFrames = AtomicLong(0)
    private val failedFrames = AtomicLong(0)

    @Synchronized
    fun register(processor: AudioFrameProcessor) {
        consumers.computeIfAbsent(processor) {
            ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                ArrayBlockingQueue(QUEUE_CAPACITY),
                { runnable -> Thread(runnable, "deadshot-audio-consumer").apply { isDaemon = true } },
                ThreadPoolExecutor.AbortPolicy()
            )
        }
    }

    @Synchronized
    fun unregister(processor: AudioFrameProcessor) {
        consumers.remove(processor)?.let { worker ->
            worker.queue.clear()
            worker.shutdownNow()
        }
    }

    internal fun publish(samples: FloatArray, sampleRate: Int) {
        if (samples.isEmpty() || sampleRate <= 0) return
        consumers.forEach { (processor, worker) ->
            val frame = samples.copyOf()
            val task = Runnable {
                try {
                    processor.onAudioFrame(frame, sampleRate)
                } catch (_: Throwable) {
                    failedFrames.incrementAndGet()
                }
            }
            try {
                worker.execute(task)
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                // Queue is full (or consumer is being unregistered). Drop one stale
                // frame and enqueue the newest frame; never block the capture thread.
                if (!worker.isShutdown && worker.queue.poll() != null) {
                    droppedFrames.incrementAndGet()
                    try {
                        worker.execute(task)
                    } catch (_: java.util.concurrent.RejectedExecutionException) {
                        droppedFrames.incrementAndGet()
                    }
                } else {
                    droppedFrames.incrementAndGet()
                }
            }
        }
    }

    fun processorCount(): Int = consumers.size
    fun droppedFrameCount(): Long = droppedFrames.get()
    fun failedFrameCount(): Long = failedFrames.get()
}

/** Lightweight energy/VAD pre-gate. This is not a speech recognizer or sound classifier. */
class EnergyVoiceActivityGate(
    private val thresholdRms: Float = 0.012f,
    private val onVoiceActivity: (Boolean) -> Unit
) : AudioFrameProcessor {
    override fun onAudioFrame(samples: FloatArray, sampleRate: Int) {
        if (samples.isEmpty()) return
        var energy = 0.0
        samples.forEach { energy += it.toDouble() * it.toDouble() }
        val rms = sqrt(energy / samples.size).toFloat()
        onVoiceActivity(rms >= thresholdRms)
    }
}
