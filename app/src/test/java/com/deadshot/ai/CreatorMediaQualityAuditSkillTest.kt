package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.media.CreatorIndependentMediaQa
import com.deadshot.ai.core.media.CreatorVideoFacts
import com.deadshot.ai.core.media.CreatorVideoMediaProbe
import com.deadshot.ai.core.skills.CreatorMediaQualityAuditSkill
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CreatorMediaQualityAuditSkillTest {
    private val validProbe = CreatorVideoMediaProbe {
        CreatorVideoFacts(1920, 1080, 60_000, "video/avc", "audio/mp4a-latm", 48_000, 2, 30)
    }

    private fun task(path: String) = BrainTask(
        id = "media-qa-test",
        instruction = JSONObject().put("operation", "inspect_mp4").put("relative_path", path).toString(),
        skillId = "documentary_quality_controller"
    )

    @Test
    fun independentlyChecksMp4AndReturnsTechnicalReceipt() = runBlocking {
        val root = Files.createTempDirectory("deadshot-media-qa").toFile()
        try {
            File(root, "review.mp4").writeBytes(ByteArray(2_048) { 7 })
            val skill = CreatorMediaQualityAuditSkill(root, CreatorIndependentMediaQa(validProbe))
            val output = skill.execute(task("review.mp4")).getOrThrow()
            val report = JSONObject(output.substringAfter("\n"))
            assertTrue(report.getBoolean("passed"))
            assertEquals(64, report.getString("sha256").length)
            assertTrue(report.getJSONArray("checks").length() >= 6)
            assertTrue(report.getJSONArray("limitations").length() >= 3)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsTraversalOutsidePrivateProjectRoot() = runBlocking {
        val root = Files.createTempDirectory("deadshot-media-qa").toFile()
        try {
            val result = CreatorMediaQualityAuditSkill(root, CreatorIndependentMediaQa(validProbe))
                .execute(task("../outside.mp4"))
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("safe relative path"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun failedIndependentProbeBlocksTechnicalQa() = runBlocking {
        val root = Files.createTempDirectory("deadshot-media-qa").toFile()
        try {
            File(root, "bad.mp4").writeBytes(ByteArray(2_048) { 1 })
            val failingProbe = CreatorVideoMediaProbe { throw IllegalStateException("container unreadable") }
            val output = CreatorMediaQualityAuditSkill(root, CreatorIndependentMediaQa(failingProbe))
                .execute(task("bad.mp4")).getOrThrow()
            val report = JSONObject(output.substringAfter("\n"))
            assertFalse(report.getBoolean("passed"))
            assertEquals("MP4_PROBE_FAILED", report.getJSONArray("issues").getJSONObject(0).getString("code"))
        } finally {
            root.deleteRecursively()
        }
    }
}
