package com.deadshot.ai

import com.deadshot.ai.core.audio.AudioFrameBus
import com.deadshot.ai.core.audio.AudioFrameProcessor
import com.deadshot.ai.core.audio.EnergyVoiceActivityGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class AudioFrameBusTest {
    @Test
    fun publishesFramesAsynchronouslyOnlyToRegisteredProcessors() {
        val received = AtomicInteger()
        val delivered = CountDownLatch(1)
        val processor = AudioFrameProcessor { samples, rate ->
            assertEquals(16_000, rate)
            assertEquals(3, samples.size)
            received.incrementAndGet()
            delivered.countDown()
        }
        AudioFrameBus.register(processor)
        try {
            AudioFrameBus.publish(floatArrayOf(0.1f, 0.2f, 0.3f), 16_000)
            assertTrue("Registered processor did not receive the frame", delivered.await(2, TimeUnit.SECONDS))
            assertEquals(1, received.get())
        } finally {
            AudioFrameBus.unregister(processor)
        }
        AudioFrameBus.publish(floatArrayOf(0.1f), 16_000)
        Thread.sleep(50)
        assertEquals(1, received.get())
    }

    @Test
    fun consumerPcmCopyIsWipedAfterProcessingCompletes() {
        val delivered = CountDownLatch(1)
        val observed = AtomicReference<FloatArray?>()
        val processor = AudioFrameProcessor { samples, _ ->
            observed.set(samples)
            delivered.countDown()
        }
        AudioFrameBus.register(processor)
        try {
            AudioFrameBus.publish(FloatArray(160) { 0.25f }, 16_000)
            assertTrue(delivered.await(2, TimeUnit.SECONDS))
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (System.nanoTime() < deadline && observed.get()?.any { it != 0f } == true) {
                Thread.sleep(1)
            }
            assertTrue("Consumer PCM copy remained in memory after its callback returned.",
                observed.get()?.all { it == 0f } == true)
        } finally {
            AudioFrameBus.unregister(processor)
        }
    }

    @Test
    fun slowConsumerDoesNotBlockCapturePublisher() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val processor = AudioFrameProcessor { _, _ ->
            entered.countDown()
            release.await(1, TimeUnit.SECONDS)
        }
        AudioFrameBus.register(processor)
        try {
            val started = System.nanoTime()
            AudioFrameBus.publish(FloatArray(160), 16_000)
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 100)
            assertTrue(entered.await(1, TimeUnit.SECONDS))
        } finally {
            release.countDown()
            AudioFrameBus.unregister(processor)
        }
    }

    @Test
    fun energyGateSeparatesQuietAndLoudFrames() {
        val states = mutableListOf<Boolean>()
        val gate = EnergyVoiceActivityGate(thresholdRms = 0.01f) { states.add(it) }
        gate.onAudioFrame(FloatArray(160) { 0.001f }, 16_000)
        gate.onAudioFrame(FloatArray(160) { 0.1f }, 16_000)
        assertEquals(2, states.size)
        assertFalse(states[0])
        assertTrue(states[1])
    }
}
