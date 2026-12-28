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
            while (true) {
                val queued = worker.queue.poll() ?: break
                (queued as? FrameDispatch)?.wipe()
            }
            worker.shutdownNow().forEach { queued ->
                (queued as? FrameDispatch)?.wipe()
            }
        }
    }

    internal fun publish(samples: FloatArray, sampleRate: Int) {
        if (samples.isEmpty() || sampleRate <= 0) return
        consumers.forEach { (processor, worker) ->
            val frame = samples.copyOf()
            val task = FrameDispatch(processor, frame, sampleRate) {
                failedFrames.incrementAndGet()
            }
            try {
                worker.execute(task)
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                // Queue is full (or consumer is being unregistered). Drop and wipe one
                // stale pending frame, then enqueue the newest frame without blocking.
                val stale = if (!worker.isShutdown) worker.queue.poll() else null
                if (stale != null) {
                    (stale as? FrameDispatch)?.wipe()
                    droppedFrames.incrementAndGet()
                    try {
                        worker.execute(task)
                    } catch (_: java.util.concurrent.RejectedExecutionException) {
                        task.wipe()
                        droppedFrames.incrementAndGet()
                    }
                } else {
                    task.wipe()
                    droppedFrames.incrementAndGet()
                }
            }
        }
    }

    private class FrameDispatch(
        private val processor: AudioFrameProcessor,
        private val samples: FloatArray,
        private val sampleRate: Int,
        private val onFailure: () -> Unit
    ) : Runnable {
        @Volatile private var wiped = false

        override fun run() {
            try {
                processor.onAudioFrame(samples, sampleRate)
            } catch (_: Exception) {
                onFailure()
            } finally {
                wipe()
            }
        }

        fun wipe() {
            if (!wiped) {
                synchronized(this) {
                    if (!wiped) {
                        samples.fill(0f)
                        wiped = true
                    }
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
