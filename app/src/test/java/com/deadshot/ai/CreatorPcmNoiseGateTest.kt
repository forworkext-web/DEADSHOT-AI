package com.deadshot.ai

import com.deadshot.ai.core.media.CreatorPcmAudioAnalyzer
import com.deadshot.ai.core.media.CreatorPcmNoiseGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream

class CreatorPcmNoiseGateTest {
    @Test fun preservesPcmDurationAndAttenuatesLowLevelNoise() {
        val dir = createTempDir(prefix = "deadshot-noise-gate-")
        try {
            val source = File(dir, "source.wav")
            val output = File(dir, "gated.wav")
            writePcm16(source, sampleRate = 16_000, frames = 16_000, sample = 60.toShort())
            val before = CreatorPcmAudioAnalyzer().analyze(source)
            val result = CreatorPcmNoiseGate().process(source, output)
            val after = CreatorPcmAudioAnalyzer().analyze(output)
            assertTrue(output.isFile)
            assertEquals(before.frameCount, after.frameCount)
            assertEquals(before.sampleRate, after.sampleRate)
            assertTrue(result.attenuatedFrames > 0L)
            assertTrue(after.rms < before.rms)
            assertEquals(before.durationMillis, after.durationMillis)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun writePcm16(file: File, sampleRate: Int, frames: Int, sample: Short) {
        val dataBytes = frames * 2
        FileOutputStream(file).use { out ->
            fun ascii(value: String) = out.write(value.toByteArray(Charsets.US_ASCII))
            fun u16(value: Int) { out.write(value and 255); out.write((value shr 8) and 255) }
            fun u32(value: Int) {
                out.write(value and 255); out.write((value shr 8) and 255)
                out.write((value shr 16) and 255); out.write((value shr 24) and 255)
            }
            ascii("RIFF"); u32(36 + dataBytes); ascii("WAVE")
            ascii("fmt "); u32(16); u16(1); u16(1); u32(sampleRate)
            u32(sampleRate * 2); u16(2); u16(16)
            ascii("data"); u32(dataBytes)
            repeat(frames) { u16(sample.toInt() and 0xffff) }
        }
    }
}
