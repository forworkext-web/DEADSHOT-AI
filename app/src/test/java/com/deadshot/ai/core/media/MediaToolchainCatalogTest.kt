package com.deadshot.ai.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaToolchainCatalogTest {
    @Test fun catalogHasUniqueValidatedEntries() {
        assertTrue(MediaToolchainCatalog.validate().isEmpty())
    }

    @Test fun heavyToolsAreNotPackagedInTheApk() {
        assertEquals(listOf("tesseract"), MediaToolchainCatalog.apkRuntimeTools().map { it.id })
        assertTrue(MediaToolchainCatalog.tools.none {
            it.id in setOf("ffmpeg", "opentimelineio", "blender", "opencv", "natron") && it.apkPayload
        })
    }

    @Test fun speechAndWorkflowServicesAvoidDuplicateLocalPayloads() {
        val whisper = MediaToolchainCatalog.tools.single { it.id == "whisper_cpp" }
        val queue = MediaToolchainCatalog.tools.single { it.id == "celery_redis" }
        val temporal = MediaToolchainCatalog.tools.single { it.id == "temporal" }
        assertEquals(MediaExecutionTarget.REMOTE_WORKER, whisper.executionTarget)
        assertEquals(MediaIntegrationState.DEFERRED_PENDING_WORKER, queue.integrationState)
        assertEquals(MediaIntegrationState.DEFERRED_PENDING_WORKER, temporal.integrationState)
    }
}
