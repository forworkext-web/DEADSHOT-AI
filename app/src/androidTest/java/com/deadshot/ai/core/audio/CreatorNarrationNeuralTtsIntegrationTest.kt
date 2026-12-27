package com.deadshot.ai.core.audio

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CreatorNarrationNeuralTtsIntegrationTest {
    @Test fun autoRoutesBengaliCreatorNarrationToTinySwara() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val projectId = "tts-device-" + UUID.randomUUID().toString().take(8)
        val channelId = "tts-bn-" + UUID.randomUUID().toString().take(8)
        val result = AndroidPlatformNarrationEngine(context).generate(
            projectId = projectId,
            script = "আমি ভালো আছি। বাংলাদেশ একটি সুন্দর দেশ।",
            languageTag = "bn-BD",
            channelId = channelId,
            engineId = "auto"
        )
        try {
            assertEquals(BundledTtsNarrationEngine.PACKAGE_TINY_SWARA, result.enginePackage)
            assertEquals("BF", result.voiceName)
            assertTrue(result.manifestFile.isFile)
            assertTrue(result.chunks.isNotEmpty())
            assertTrue(result.chunks.all { it.file.isFile && it.file.length() > 44L && it.sha256.matches(Regex("[0-9a-f]{64}")) })
        } finally {
            result.outputDirectory.deleteRecursively()
        }
    }

    @Test fun explicitMithiCanNarrateBengaliThroughCreatorBackend() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val projectId = "mithi-device-" + UUID.randomUUID().toString().take(8)
        val channelId = "mithi-bn-" + UUID.randomUUID().toString().take(8)
        val result = AndroidPlatformNarrationEngine(context).generate(
            projectId = projectId,
            script = "আমি ভালো আছি।",
            languageTag = "bn-BD",
            channelId = channelId,
            engineId = "mithi-tiny"
        )
        try {
            assertEquals(BundledTtsNarrationEngine.PACKAGE_MITHI_TINY, result.enginePackage)
            assertEquals("mithi:bn:charvi", result.voiceName)
            assertTrue(result.manifestFile.isFile)
            assertTrue(result.chunks.isNotEmpty())
        } finally {
            result.outputDirectory.deleteRecursively()
        }
    }
    @Test fun explicitMithiUsesMisakiEnglishLexiconAndPosFrontend() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val projectId = "mithi-en-" + UUID.randomUUID().toString().take(8)
        val channelId = "mithi-en-" + UUID.randomUUID().toString().take(8)
        val result = AndroidPlatformNarrationEngine(context).generate(
            projectId = projectId,
            script = "I read a book. I record a record.",
            languageTag = "en-US",
            channelId = channelId,
            engineId = "mithi-tiny"
        )
        try {
            assertEquals(BundledTtsNarrationEngine.PACKAGE_MITHI_TINY, result.enginePackage)
            assertEquals("mithi:en:charvi", result.voiceName)
            assertTrue(result.manifestFile.isFile)
            assertTrue(result.chunks.isNotEmpty())
        } finally {
            result.outputDirectory.deleteRecursively()
        }
    }

}
