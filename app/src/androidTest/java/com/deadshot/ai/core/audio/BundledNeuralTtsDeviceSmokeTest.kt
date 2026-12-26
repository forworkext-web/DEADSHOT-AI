package com.deadshot.ai.core.audio

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BundledNeuralTtsDeviceSmokeTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test fun tinySwaraRunsFullBengaliFrontendAndProducesPcmWav() = runBlocking {
        val runtime = TinySwaraOnnxRuntime.createBundled(context)
        try {
            val audio = runtime.synthesize("আমি ভালো আছি। বাংলাদেশ একটি সুন্দর দেশ।")
            assertTrue(audio.file.isFile)
            assertTrue(audio.file.length() > 44L)
            assertEquals(24_000, audio.sampleRateHz)
            assertEquals(1, audio.channels)
            assertTrue(audio.sha256.matches(Regex("[0-9a-f]{64}")))
            assertTrue(audio.durationSamples > 0)
            val wavMetrics = measurePcm16Wav(audio.file)
            assertTrue("Tiny-Swara output must contain audible signal energy.", wavMetrics.rms > 0.003)
            assertTrue("Tiny-Swara output must not be mostly silence.", wavMetrics.activeRatio > 0.002)
            audio.file.delete()
        } finally {
            runtime.close()
        }
    }

    @Test fun mithiTinyRunsDynamicBengaliGraphAndProducesFiniteAudio() = runBlocking {
        val runtime = MithiTinyOnnxRuntime.createBundled(context)
        try {
            assertTrue(runtime.supportedVoices().contains("mithi:bn:charvi"))
            val chunks = runtime.synthesize(
                text = "আমি ভালো আছি। বাংলাদেশ একটি সুন্দর দেশ।",
                language = "bn",
                speaker = "charvi",
                speed = 1.0f
            )
            assertFalse(chunks.isEmpty())
            assertSpeechLikeSignal(chunks.flatMap { it.asList() }, "Mithi Bengali")
        } finally {
            runtime.close()
        }
    }

    @Test fun mithiTinyRunsEnglishDynamicGraph() = runBlocking {
        val runtime = MithiTinyOnnxRuntime.createBundled(context)
        try {
            val chunks = runtime.synthesize("Hello, this is an offline voice test.", "en", "satvik", 1.0f)
            assertFalse(chunks.isEmpty())
            assertSpeechLikeSignal(chunks.flatMap { it.asList() }, "Mithi English")
        } finally {
            runtime.close()
        }
    }

    private data class WavMetrics(val rms: Double, val activeRatio: Double)

    private fun measurePcm16Wav(file: java.io.File): WavMetrics {
        val samples = mutableListOf<Int>()
        java.io.FileInputStream(file).use { input ->
            val header = ByteArray(44)
            var offset = 0
            while (offset < header.size) {
                val count = input.read(header, offset, header.size - offset)
                check(count > 0) { "WAV header is truncated." }
                offset += count
            }
            check(String(header, 0, 4, Charsets.US_ASCII) == "RIFF")
            check(String(header, 8, 4, Charsets.US_ASCII) == "WAVE")
            while (true) {
                val low = input.read()
                if (low < 0) break
                val high = input.read()
                check(high >= 0) { "PCM16 data is truncated." }
                val unsigned = low or (high shl 8)
                samples += if (unsigned >= 0x8000) unsigned - 0x10000 else unsigned
            }
        }
        check(samples.isNotEmpty()) { "WAV contains no samples." }
        val rms = kotlin.math.sqrt(samples.sumOf { it.toDouble() * it } / samples.size) / 32768.0
        val active = samples.count { kotlin.math.abs(it) >= 256 }.toDouble() / samples.size
        return WavMetrics(rms, active)
    }

    private fun assertSpeechLikeSignal(samples: List<Float>, engine: String) {
        assertTrue("$engine returned no waveform.", samples.isNotEmpty())
        assertTrue("$engine returned non-finite samples.", samples.all { it.isFinite() })
        val peak = samples.maxOf { kotlin.math.abs(it) }
        val rms = kotlin.math.sqrt(samples.sumOf { it.toDouble() * it } / samples.size)
        val activeRatio = samples.count { kotlin.math.abs(it) >= 1e-6f }.toDouble() / samples.size
        assertTrue("$engine waveform is silent (peak=$peak).", peak > 1e-5f)
        assertTrue("$engine waveform has negligible energy (rms=$rms).", rms > 1e-7)
        assertTrue("$engine waveform is mostly silence (activeRatio=$activeRatio).", activeRatio > 0.002)
    }
}
