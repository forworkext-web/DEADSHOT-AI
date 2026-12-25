package com.deadshot.ai.core.skills

import android.net.Uri
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.files.FileIntelligenceBackend
import com.deadshot.ai.core.files.FileIntelligenceHit
import com.deadshot.ai.core.files.FileIntelligenceReport
import com.deadshot.ai.core.files.FileIntelligenceRoot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileIntelligenceSkillTest {
    private val backend = FakeFileIntelligenceBackend()
    private val skill = FileIntelligenceSkill(
        ProfessionalSkillCatalog.find("file_intelligence")!!,
        backend
    )

    @Test
    fun searchRequiresFreshOwnerApproval() = runBlocking {
        val task = task("ACTION: SEARCH\nQUERY: invoice")
        assertTrue(skill.requiresOwnerApproval(task))
        assertTrue(skill.execute(task).isFailure)
        assertTrue(skill.executeWithOwnerApproval(task, ownerApproved = false).isFailure)
        val approved = skill.executeWithOwnerApproval(task, ownerApproved = true)
        assertTrue(approved.isSuccess)
        assertTrue(approved.getOrThrow().contains("invoice.pdf"))
    }

    @Test
    fun listingSelectedFoldersDoesNotReadDocumentContentsOrRequireApproval() = runBlocking {
        val task = task("ACTION: LIST_ROOTS")
        assertFalse(skill.requiresOwnerApproval(task))
        val result = skill.execute(task)
        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().contains("Owner Documents"))
        assertTrue(result.getOrThrow().contains("No file contents were read"))
        assertTrue(backend.searchCalls == 0)
    }

    private fun task(instruction: String) = BrainTask(
        id = "test-file-intelligence",
        instruction = instruction,
        skillId = "file_intelligence",
        actionKind = ActionKind.READ_LOCAL_FILE,
        requiresApproval = false,
        sensitivity = DataSensitivity.PERSONAL
    )

    private class FakeFileIntelligenceBackend : FileIntelligenceBackend {
        var searchCalls = 0
        override fun addRoot(treeUri: Uri) = Unit
        override fun removeRoot(treeUri: Uri) = Unit
        override fun listRoots() = listOf(
            FileIntelligenceRoot(Uri.parse("content://provider/tree/docs"), "Owner Documents", true)
        )
        override suspend fun search(query: String, limit: Int): FileIntelligenceReport {
            searchCalls += 1
            return FileIntelligenceReport(
                rootsScanned = 1,
                filesVisited = 2,
                filesRead = 2,
                filesSkipped = 0,
                hits = listOf(
                    FileIntelligenceHit(
                        displayName = "invoice.pdf",
                        mimeType = "application/pdf",
                        sizeBytes = 1024,
                        modifiedAtEpochMillis = 1_766_000_000_000,
                        score = 203,
                        excerpt = "Invoice payment due date."
                    )
                )
            )
        }
    }
}
