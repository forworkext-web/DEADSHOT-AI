package com.deadshot.ai.core.media

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.concurrent.CancellationException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorPcmNoiseGateTest {
    @Test
    fun cancellationStopsStreamingProcessingWithoutCommittingPartialOutput() {
        val directory = Files.createTempDirectory("deadshot-noise-gate-test").toFile()
        try {
            val source = File(directory, "source.wav")
            val output = File(directory, "output.wav")
            writeMonoPcmWav(source, frameCount = 8_192)

            var checks = 0
            val failure = runCatching {
                CreatorPcmNoiseGate().process(
                    source = source,
                    destination = output,
                    checkActive = {
                        checks++
                        if (checks == 1) throw CancellationException("test cancellation")
                    }
                )
            }

            assertTrue(failure.isFailure)
            assertTrue(failure.exceptionOrNull() is CancellationException)
            assertTrue(checks >= 1)
            assertFalse(output.exists())
            assertFalse(directory.listFiles().orEmpty().any { it.name.endsWith(".part") })
        } finally {
            directory.deleteRecursively()
        }
    }


    @Test
    fun cancellationAfterLastBlockButBeforeCommitStillLeavesNoOutput() {
        val directory = Files.createTempDirectory("deadshot-noise-gate-commit-test").toFile()
        try {
            val source = File(directory, "source.wav")
            val output = File(directory, "output.wav")
            writeMonoPcmWav(source, frameCount = 8_192)
            var checks = 0
            val failure = runCatching {
                CreatorPcmNoiseGate().process(
                    source = source,
                    destination = output,
                    checkActive = {
                        checks++
                        if (checks == 3) throw CancellationException("cancel before commit")
                    }
                )
            }
            assertTrue(failure.exceptionOrNull() is CancellationException)
            assertTrue(checks == 3)
            assertFalse(output.exists())
            assertFalse(directory.listFiles().orEmpty().any { it.name.endsWith(".part") })
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun writeMonoPcmWav(file: File, frameCount: Int) {
        val dataBytes = frameCount * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(48_000)
            putInt(96_000)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }.array()
        FileOutputStream(file).use { output ->
            output.write(header)
            output.write(ByteArray(dataBytes))
        }
    }
}
