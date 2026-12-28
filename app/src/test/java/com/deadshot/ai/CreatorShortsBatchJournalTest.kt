package com.deadshot.ai

import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import com.deadshot.ai.core.workflow.AesGcmCreatorProjectDataProtector
import com.deadshot.ai.core.workflow.CreatorShortsBatchJournal
import com.deadshot.ai.core.workflow.CreatorWorkflowPlanFactory
import com.deadshot.ai.core.workflow.WorkflowStepResult
import com.deadshot.ai.core.workflow.WorkflowStepStatus
import java.io.File
import java.nio.file.Files
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorShortsBatchJournalTest {
    private fun protector() = AesGcmCreatorProjectDataProtector {
        SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
    }

    private fun batch() = CreatorWorkflowPlanFactory.createThreeShortsBatch(
        "creator-batch02",
        "Mars climate",
        listOf("Dust storm scale", "Lost water", "The thin atmosphere")
    )

    @Test
    fun savesAndReloadsEncryptedThreeWorkflowCheckpointWithSuccessfulStepsOnly() {
        val directory = Files.createTempDirectory("deadshot-shorts-journal").toFile()
        try {
            val journal = CreatorShortsBatchJournal(directory, protector())
            val batch = batch()
            val first = batch.plans.first()
            val research = first.steps.first()
            journal.save(
                batch,
                mapOf(first.id to listOf(
                    WorkflowStepResult(
                        research.id, research.skillId, WorkflowStepStatus.SUCCEEDED, "Evidence ledger saved."
                    )
                ))
            )

            val stored = journal.fileFor(batch.id)
            assertTrue(stored.isFile)
            assertFalse(stored.readText().contains("Mars climate"))
            val restored = journal.load(batch.id, ProfessionalSkillCatalog.ids().toSet())
            assertNotNull(restored)
            assertEquals(batch, restored!!.batch)
            assertEquals(
                listOf(research.id),
                restored.resumeResultsByWorkflow[first.id].orEmpty().map { it.stepId }
            )
            assertTrue(restored.resumeResultsByWorkflow[batch.plans[1].id].orEmpty().isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun refusesToReplaceAnExistingBatchWhenCreatingANewJob() {
        val directory = Files.createTempDirectory("deadshot-shorts-journal-duplicate").toFile()
        try {
            val journal = CreatorShortsBatchJournal(directory, protector())
            val batch = batch()
            journal.create(batch)
            val failure = runCatching { journal.create(batch) }
            assertTrue(failure.exceptionOrNull() is IllegalArgumentException)
            assertTrue(journal.contains(batch.id))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsTamperedEncryptedJournalAndSupportsExplicitDeletion() {
        val directory = Files.createTempDirectory("deadshot-shorts-journal-tamper").toFile()
        try {
            val journal = CreatorShortsBatchJournal(directory, protector())
            val batch = batch()
            journal.save(batch, emptyMap())
            val stored = journal.fileFor(batch.id)
            val bytes = stored.readBytes()
            bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0x7f).toByte()
            stored.writeBytes(bytes)
            val failure = runCatching {
                journal.load(batch.id, ProfessionalSkillCatalog.ids().toSet())
            }
            assertTrue(failure.isFailure)
            assertTrue(journal.delete(batch.id))
            assertEquals(null, journal.load(batch.id, ProfessionalSkillCatalog.ids().toSet()))
        } finally {
            directory.deleteRecursively()
        }
    }
}
