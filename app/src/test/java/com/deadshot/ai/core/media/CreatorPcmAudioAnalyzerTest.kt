package com.deadshot.ai.core.media

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorPcmAudioAnalyzerTest {
    @Test
    fun computesFiniteIntegratedLoudnessFor48KhzStereoProgram() {
        val directory = kotlin.io.path.createTempDirectory("deadshot-lufs").toFile()
        try {
            val wav = File(directory, "stereo.wav")
            writeSineWav(wav, sampleRate = 48_000, seconds = 2, channels = 2)
            val result = CreatorPcmAudioAnalyzer().analyze(wav)
            assertNotNull(result.integratedLufs)
            assertTrue(result.integratedLufs!! in -30f..-5f)
            assertTrue(result.peakDbfs < 0f)
            assertTrue(result.clippedSampleCount == 0L)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun leavesIntegratedLoudnessUnavailableWhenNoFull400MsBlockExists() {
        val directory = kotlin.io.path.createTempDirectory("deadshot-lufs-short").toFile()
        try {
            val wav = File(directory, "short.wav")
            writeSineWav(wav, sampleRate = 48_000, seconds = 0, channels = 1, extraFrames = 4_000)
            assertNull(CreatorPcmAudioAnalyzer().analyze(wav).integratedLufs)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun doesNotClaimEbuIntegratedLoudnessForUnsupportedSampleRate() {
        val directory = kotlin.io.path.createTempDirectory("deadshot-lufs-rate").toFile()
        try {
            val wav = File(directory, "rate.wav")
            writeSineWav(wav, sampleRate = 44_100, seconds = 1, channels = 1)
            assertNull(CreatorPcmAudioAnalyzer().analyze(wav).integratedLufs)
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun writeSineWav(
        file: File,
        sampleRate: Int,
        seconds: Int,
        channels: Int,
        extraFrames: Int = 0
    ) {
        val frames = seconds * sampleRate + extraFrames
        val dataBytes = frames * channels * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(sampleRate * channels * 2)
            putShort((channels * 2).toShort())
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }.array()
        FileOutputStream(file).use { output ->
            output.write(header)
            val frame = ByteBuffer.allocate(channels * 2).order(ByteOrder.LITTLE_ENDIAN)
            repeat(frames) { index ->
                val sample = (sin(2.0 * PI * 440.0 * index / sampleRate) * 8192.0).toInt().toShort()
                frame.clear()
                repeat(channels) { frame.putShort(sample) }
                output.write(frame.array())
            }
        }
    }
}
