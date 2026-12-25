package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.skills.*
import com.deadshot.ai.core.workflow.WorkflowOrchestrator
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.brain.TaskOrchestrator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CreatorFourVideoFinalizationTest {
    private class FakeVideoFinalizer : CreatorVideoFinalizationEngine {
        val approved = mutableListOf<Pair<String, String>>()
        val finalized = mutableListOf<String>()
        override suspend fun approvePreview(projectId: String, previewSha256: String): Result<String> {
            approved += projectId to previewSha256
            return Result.success("[OWNER PREVIEW APPROVAL RECORDED] $projectId")
        }
        override suspend fun finalizeApprovedExport(projectId: String): Result<String> {
            finalized += projectId
            val hash = when (projectId) {
                "doc-project" -> "1".repeat(64)
                "short-one" -> "2".repeat(64)
                "short-two" -> "3".repeat(64)
                else -> "4".repeat(64)
            }
            return Result.success("FINAL EXPORT SHA-256: $hash")
        }
    }

    private class FakeDelivery : CreatorDeliveryFinalizationEngine {
        override val id = "creator_delivery_packager"
        var request: BrainTask? = null
        override suspend fun packageFinalized(task: BrainTask): Result<String> {
            request = task
            return Result.success("[SEPARATE CREATOR DELIVERY FILES GENERATED]")
        }
    }

    private fun task() = BrainTask(
        id = "four-video-batch",
        instruction = """
            ACTION: FINALIZE_FOUR_VIDEOS
            DOCUMENTARY_PROJECT_ID: doc-project
            DOCUMENTARY_PREVIEW_SHA256: ${"a".repeat(64)}
            SHORT_1_PROJECT_ID: short-one
            SHORT_1_PREVIEW_SHA256: ${"b".repeat(64)}
            SHORT_2_PROJECT_ID: short-two
            SHORT_2_PREVIEW_SHA256: ${"c".repeat(64)}
            SHORT_3_PROJECT_ID: short-three
            SHORT_3_PREVIEW_SHA256: ${"d".repeat(64)}
            METADATA_PATH: AUTO
            THUMBNAILS: AUTO
        """.trimIndent(),
        skillId = "creator_shorts_batch"
    )

    private fun engine(video: FakeVideoFinalizer, delivery: FakeDelivery): CreatorShortsBatchSkill {
        val registry = SkillRegistry()
        return CreatorShortsBatchSkill(
            profile = ProfessionalSkillCatalog.find("creator_shorts_batch")!!,
            workflows = WorkflowOrchestrator(TaskOrchestrator(registry), registry, ProfessionalSkillCatalog.runtimeProfiles()),
            videoFinalizer = video,
            deliveryPackager = delivery
        )
    }

    @Test
    fun finalizesDocumentaryAndThreeShortsThenPackagesSeparateFiles() = runBlocking {
        val video = FakeVideoFinalizer()
        val delivery = FakeDelivery()
        val result = engine(video, delivery).executeWithOwnerApproval(task(), ownerApproved = true).getOrThrow()

        assertEquals(
            listOf("doc-project", "short-one", "short-two", "short-three"),
            video.approved.map { it.first }
        )
        assertEquals(video.approved.map { it.first }, video.finalized)
        assertEquals(4, video.approved.size)
        val packageTask = delivery.request!!
        assertEquals("creator_delivery_packager", packageTask.skillId)
        assertTrue(packageTask.instruction.contains("DOCUMENTARY_SHA256: ${"1".repeat(64)}"))
        assertTrue(packageTask.instruction.contains("SHORT_1_SHA256: ${"2".repeat(64)}"))
        assertTrue(packageTask.instruction.contains("SHORT_2_SHA256: ${"3".repeat(64)}"))
        assertTrue(packageTask.instruction.contains("SHORT_3_SHA256: ${"4".repeat(64)}"))
        assertTrue(packageTask.instruction.contains("THUMBNAILS: AUTO"))
        assertTrue(result.contains("[FOUR-VIDEO FINAL EXPORTS COMPLETED]"))
        assertTrue(result.contains("No ZIP"))
    }

    @Test
    fun missingDocumentaryPreviewHashFailsBeforeAnyFinalExport() = runBlocking {
        val video = FakeVideoFinalizer()
        val delivery = FakeDelivery()
        val invalid = task().copy(instruction = task().instruction.replace(
            "DOCUMENTARY_PREVIEW_SHA256: ${"a".repeat(64)}", "DOCUMENTARY_PREVIEW_SHA256: missing"
        ))
        val result = engine(video, delivery).executeWithOwnerApproval(invalid, ownerApproved = true)
        assertTrue(result.isFailure)
        assertTrue(video.approved.isEmpty())
        assertNull(delivery.request)
    }

    @Test
    fun ownerApprovalIsMandatoryForAllFourFinalExports() = runBlocking {
        val video = FakeVideoFinalizer()
        val delivery = FakeDelivery()
        val result = engine(video, delivery).executeWithOwnerApproval(task(), ownerApproved = false)
        assertTrue(result.isFailure)
        assertTrue(video.approved.isEmpty())
        assertNull(delivery.request)
    }
}
