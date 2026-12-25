package com.deadshot.ai

import com.deadshot.ai.core.media.CreatorPcmWavReader
import com.deadshot.ai.core.media.CreatorSpectralNoiseRepair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.sin

class CreatorSpectralNoiseRepairTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun spectralRepairUsesExplicitNoiseProfileAndPreservesPcmFormatAndDuration() {
        val noise = temporary.newFile("noise-only.wav")
        val source = temporary.newFile("narration.wav")
        val output = File(temporary.root, "repaired.wav")
        writeWave(noise, 8_000, ShortArray(8_000) { index -> ((index * 37) % 2_000 - 1_000).toShort() })
        writeWave(source, 8_000, ShortArray(16_000) { index ->
            val voice = sin(2.0 * PI * 440.0 * index / 8_000.0) * 7_000.0
            val noiseSample = ((index * 37) % 2_000 - 1_000).toDouble()
            (voice + noiseSample).toInt().toShort()
        })

        CreatorSpectralNoiseRepair().repair(source, noise, output)

        assertTrue(output.isFile)
        assertEquals(source.length(), output.length())
        val sourceFormat = CreatorPcmWavReader.inspect(source)
        val outputFormat = CreatorPcmWavReader.inspect(output)
        assertEquals(sourceFormat.sampleRate, outputFormat.sampleRate)
        assertEquals(sourceFormat.channels, outputFormat.channels)
        assertEquals(sourceFormat.frameCount, outputFormat.frameCount)
    }

    @Test
    fun rejectsNoiseProfileWithDifferentSampleRate() {
        val noise = temporary.newFile("noise-44k.wav")
        val source = temporary.newFile("narration-8k.wav")
        val output = File(temporary.root, "repaired.wav")
        writeWave(noise, 44_100, ShortArray(44_100) { 10 })
        writeWave(source, 8_000, ShortArray(8_000) { 100 })
        try {
            CreatorSpectralNoiseRepair().repair(source, noise, output)
            throw AssertionError("Mismatched noise profile must be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("must match"))
        }
    }

    private fun writeWave(file: java.io.File, sampleRate: Int, samples: ShortArray) {
        RandomAccessFile(file, "rw").use { out ->
            val dataBytes = samples.size * 2
            out.writeBytes("RIFF"); out.writeIntLE(36 + dataBytes); out.writeBytes("WAVEfmt ")
            out.writeIntLE(16); out.writeShortLE(1); out.writeShortLE(1)
            out.writeIntLE(sampleRate); out.writeIntLE(sampleRate * 2)
            out.writeShortLE(2); out.writeShortLE(16)
            out.writeBytes("data"); out.writeIntLE(dataBytes)
            samples.forEach { out.writeShortLE(it.toInt()) }
        }
    }

    private fun RandomAccessFile.writeIntLE(value: Int) {
        write(value and 0xff); write((value ushr 8) and 0xff)
        write((value ushr 16) and 0xff); write((value ushr 24) and 0xff)
    }

    private fun RandomAccessFile.writeShortLE(value: Int) {
        write(value and 0xff); write((value ushr 8) and 0xff)
    }
}
