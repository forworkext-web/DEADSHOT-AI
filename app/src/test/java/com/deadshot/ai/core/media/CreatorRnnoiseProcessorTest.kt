package com.deadshot.ai.core.media

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.concurrent.CancellationException
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorRnnoiseProcessorTest {
    private class PassthroughEngine : CreatorRnnoiseEngine {
        var created = false
        var destroyed = false
        var frames = 0
        override fun create(): Long { created = true; return 42L }
        override fun processFrame(handle: Long, input: FloatArray, output: FloatArray): Boolean {
            assertEquals(42L, handle)
            frames++
            input.copyInto(output)
            return true
        }
        override fun destroy(handle: Long) { assertEquals(42L, handle); destroyed = true }
    }

    @Test
    fun resamplesMonoInputTo48KhzStereoAndPreservesDuration() {
        val directory = Files.createTempDirectory("deadshot-rnnoise-test").toFile()
        val engine = PassthroughEngine()
        try {
            val source = File(directory, "source.wav")
            val output = File(directory, "denoised.wav")
            writeMonoWav(source, frames = 800)
            val result = CreatorRnnoiseProcessor(engine).process(source, output)
            val format = CreatorPcmWavReader.inspect(output)
            assertEquals(48_000, result.sampleRate)
            assertEquals(2, result.channels)
            assertEquals(4_800L, result.frameCount)
            assertEquals(48_000, format.sampleRate)
            assertEquals(2, format.channels)
            assertEquals(4_800L, format.frameCount)
            assertEquals(10, engine.frames)
            assertTrue(engine.created)
            assertTrue(engine.destroyed)
            assertTrue(output.length() >= 44L + 4_800L * 4L)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun cancellationDeletesPartialWavAndAlwaysDestroysNativeState() {
        val directory = Files.createTempDirectory("deadshot-rnnoise-cancel").toFile()
        val engine = PassthroughEngine()
        try {
            val source = File(directory, "source.wav")
            val output = File(directory, "denoised.wav")
            writeMonoWav(source, frames = 8_000)
            var checks = 0
            val failure = runCatching {
                CreatorRnnoiseProcessor(engine).process(source, output) {
                    checks++
                    if (checks == 2) throw CancellationException("test cancellation")
                }
            }
            assertTrue(failure.exceptionOrNull() is CancellationException)
            assertFalse(output.exists())
            assertTrue(directory.listFiles().orEmpty().none { it.name.endsWith(".part") })
            assertTrue(engine.destroyed)
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun writeMonoWav(file: File, frames: Int) {
        val sampleRate = 8_000
        val dataBytes = frames * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }.array()
        FileOutputStream(file).use { output ->
            output.write(header)
            val samples = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
            repeat(frames) { index ->
                val value = (sin(2.0 * PI * 440.0 * index / sampleRate) * 8_000.0).toInt()
                samples.putShort(value.toShort())
            }
            output.write(samples.array())
        }
    }
}
