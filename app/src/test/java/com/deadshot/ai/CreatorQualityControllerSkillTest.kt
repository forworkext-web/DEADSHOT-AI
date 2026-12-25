package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.media.CreatorPreviewArtifactStore
import com.deadshot.ai.core.skills.CreatorQualityControllerSkill
import com.deadshot.ai.core.workflow.CreatorProjectDataProtector
import com.deadshot.ai.core.workflow.CreatorProjectHistoryStore
import com.deadshot.ai.core.workflow.CreatorProjectRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CreatorQualityControllerSkillTest {
    private class TestProtector : CreatorProjectDataProtector {
        override fun encrypt(plaintext: ByteArray): ByteArray =
            plaintext.map { (it.toInt() xor 0x5a).toByte() }.toByteArray()

        override fun decrypt(ciphertext: ByteArray): ByteArray = encrypt(ciphertext)
    }

    @Test
    fun documentaryAuditFailsClosedWhenFinalAndThreeShortArtifactsAreMissing() = runBlocking {
        val root = Files.createTempDirectory("deadshot-qa-documentary").toFile()
        try {
            val protector = TestProtector()
            val history = CreatorProjectHistoryStore(File(root, "creator-history"), protector)
            history.save(
                CreatorProjectRecord(
                    id = "quality-doc-01",
                    title = "Test documentary",
                    format = "YouTube Documentary",
                    topic = "A test topic",
                    status = "RUNNING",
                    content = "Test script"
                )
            )
            val projectsRoot = File(root, "creator-projects")
            val skill = CreatorQualityControllerSkill(
                projectsRootDirectory = projectsRoot,
                previewArtifacts = CreatorPreviewArtifactStore(projectsRoot, protector),
                projectHistory = history
            )

            val result = skill.execute(
                BrainTask(
                    id = "audit",
                    instruction = "WORKFLOW: quality-doc-01\nACTION: AUDIT",
                    skillId = skill.id,
                    actionKind = ActionKind.CREATE_LOCAL_DRAFT
                )
            )

            assertTrue(result.isFailure)
            val report = File(projectsRoot, "quality-doc-01/generated/delivery/documentary-qa-report.txt")
            assertTrue(report.isFile)
            val reportText = report.readText()
            assertTrue(reportText.contains("Final documentary MP4"))
            assertTrue(reportText.contains("Short 1/3 is missing"))
            assertTrue(reportText.contains("Short 2/3 is missing"))
            assertTrue(reportText.contains("Short 3/3 is missing"))
            assertTrue(reportText.contains("Status: BLOCKED"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fourVideoAuditRequiresExactFinalHashesForFourSeparateProjects() = runBlocking {
        val root = Files.createTempDirectory("deadshot-qa-four-videos").toFile()
        try {
            val protector = TestProtector()
            val history = CreatorProjectHistoryStore(File(root, "creator-history"), protector)
            history.save(CreatorProjectRecord(
                id = "quality-doc-02", title = "Documentary", format = "YouTube Documentary",
                topic = "Test topic", status = "RUNNING", content = "Script"
            ))
            val projectsRoot = File(root, "creator-projects")
            val skill = CreatorQualityControllerSkill(
                projectsRootDirectory = projectsRoot,
                previewArtifacts = CreatorPreviewArtifactStore(projectsRoot, protector),
                projectHistory = history
            )
            val result = skill.auditFourVideos(
                "quality-doc-02", "a".repeat(64),
                listOf("quality-short-01" to "b".repeat(64), "quality-short-02" to "c".repeat(64), "quality-short-03" to "d".repeat(64))
            )
            assertTrue(result.isFailure)
            val report = File(projectsRoot, "quality-doc-02/generated/delivery/documentary-qa-report.txt")
            assertTrue(report.isFile)
            val text = report.readText()
            assertTrue(text.contains("Short 1 final MP4 or exact SHA-256 export receipt is missing"))
            assertTrue(text.contains("Short 2 final MP4 or exact SHA-256 export receipt is missing"))
            assertTrue(text.contains("Short 3 final MP4 or exact SHA-256 export receipt is missing"))
            assertTrue(text.contains("Status: BLOCKED"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun retiredZipPackageActionIsRejectedWithoutCreatingAnArchive() = runBlocking {
        val root = Files.createTempDirectory("deadshot-qa-no-zip").toFile()
        try {
            val protector = TestProtector()
            val history = CreatorProjectHistoryStore(File(root, "creator-history"), protector)
            history.save(CreatorProjectRecord(
                id = "quality-doc-03", title = "Documentary", format = "YouTube Documentary",
                topic = "Test topic", status = "RUNNING", content = "Script"
            ))
            val projectsRoot = File(root, "creator-projects")
            val skill = CreatorQualityControllerSkill(
                projectsRootDirectory = projectsRoot,
                previewArtifacts = CreatorPreviewArtifactStore(projectsRoot, protector),
                projectHistory = history
            )
            val result = skill.execute(BrainTask(
                id = "retired-package",
                instruction = "WORKFLOW: quality-doc-03\\nACTION: PACKAGE",
                skillId = skill.id
            ))
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message?.contains("ZIP packaging is retired") == true)
            assertFalse(File(projectsRoot, "quality-doc-03/generated/delivery/DEADSHOT-Delivery.zip").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun singleShortAuditDoesNotPretendThatOneShortIsACompleteDocumentaryPackage() = runBlocking {
        val root = Files.createTempDirectory("deadshot-qa-short").toFile()
        try {
            val protector = TestProtector()
            val history = CreatorProjectHistoryStore(File(root, "creator-history"), protector)
            history.save(
                CreatorProjectRecord(
                    id = "quality-short-01",
                    title = "Test Short",
                    format = "YouTube Shorts",
                    topic = "A short test topic",
                    status = "RUNNING",
                    content = "Test short script"
                )
            )
            val projectsRoot = File(root, "creator-projects")
            val skill = CreatorQualityControllerSkill(
                projectsRootDirectory = projectsRoot,
                previewArtifacts = CreatorPreviewArtifactStore(projectsRoot, protector),
                projectHistory = history
            )

            val result = skill.execute(
                BrainTask(
                    id = "audit-short",
                    instruction = "WORKFLOW: quality-short-01\nACTION: AUDIT",
                    skillId = skill.id,
                    actionKind = ActionKind.CREATE_LOCAL_DRAFT
                )
            )

            assertTrue(result.isFailure)
            val report = File(projectsRoot, "quality-short-01/generated/delivery/documentary-qa-report.txt")
            assertTrue(report.isFile)
            val reportText = report.readText()
            assertTrue(reportText.contains("owner-approved final Short MP4"))
            assertTrue(reportText.contains("Single-Short project was classified"))
            assertFalse(reportText.contains("Short 2/3 is missing"))
        } finally {
            root.deleteRecursively()
        }
    }
}
