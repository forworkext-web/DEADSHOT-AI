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
            assertTrue(chunks.all { samples ->
                samples.isNotEmpty() && samples.all { it.isFinite() } && samples.any { kotlin.math.abs(it) > 1e-7f }
            })
        } finally {
            runtime.close()
        }
    }

    @Test fun mithiTinyRunsEnglishDynamicGraph() = runBlocking {
        val runtime = MithiTinyOnnxRuntime.createBundled(context)
        try {
            val chunks = runtime.synthesize("Hello, this is an offline voice test.", "en", "satvik", 1.0f)
            assertFalse(chunks.isEmpty())
            assertTrue(chunks.all { samples -> samples.all { it.isFinite() } })
        } finally {
            runtime.close()
        }
    }
}
