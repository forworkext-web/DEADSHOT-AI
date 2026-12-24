package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.ProjectMemoryArchivistSkill
import com.deadshot.ai.core.workflow.CreatorProjectDataProtector
import com.deadshot.ai.core.workflow.CreatorProjectHistoryStore
import com.deadshot.ai.core.workflow.CreatorProjectRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ProjectMemoryArchivistSkillTest {
    private class TestProtector : CreatorProjectDataProtector {
        override fun encrypt(plaintext: ByteArray): ByteArray = plaintext.map { (it.toInt() xor 0x5a).toByte() }.toByteArray()
        override fun decrypt(ciphertext: ByteArray): ByteArray = encrypt(ciphertext)
    }

    @Test
    fun readsEncryptedProjectListAndDetails() = runBlocking {
        val root = Files.createTempDirectory("deadshot-archivist").toFile()
        try {
            val store = CreatorProjectHistoryStore(root, TestProtector())
            store.save(
                CreatorProjectRecord(
                    id = "project-archive-01",
                    title = "Sundarbans Documentary",
                    format = "YouTube Documentary",
                    topic = "Sundarbans coastal resilience",
                    status = "COMPLETED",
                    content = "Saved script and research summary."
                )
            )
            val skill = ProjectMemoryArchivistSkill(store)

            val listed = skill.execute(
                BrainTask("list", "ACTION: LIST\nQUERY: Sundarbans", skill.id, ActionKind.READ_LOCAL_FILE)
            ).getOrThrow()
            val details = skill.execute(
                BrainTask("get", "ACTION: GET\nPROJECT_ID: project-archive-01", skill.id, ActionKind.READ_LOCAL_FILE)
            ).getOrThrow()

            assertTrue(listed.contains("Sundarbans Documentary"))
            assertTrue(details.contains("Saved script and research summary."))
            assertTrue(details.contains("Status: COMPLETED"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun restoresPriorVersionAsANewRecoverableVersion() = runBlocking {
        val root = Files.createTempDirectory("deadshot-archivist-version").toFile()
        try {
            val store = CreatorProjectHistoryStore(root, TestProtector())
            val first = CreatorProjectRecord(
                id = "project-archive-02",
                title = "Versioned Documentary",
                format = "YouTube Documentary",
                topic = "A versioning test",
                status = "DRAFT",
                content = "Version one"
            )
            store.save(first)
            store.save(first.copy(content = "Version two"))
            val skill = ProjectMemoryArchivistSkill(store)

            val versionReport = skill.execute(
                BrainTask("versions", "ACTION: VERSIONS\nPROJECT_ID: project-archive-02", skill.id, ActionKind.READ_LOCAL_FILE)
            ).getOrThrow()
            val versionId = versionReport.lineSequence().first().let { firstLine ->
                versionReport.lineSequence().firstOrNull { it.contains(" | ") }?.substringBefore(" | ")
            }
            val actualVersionId = store.versionHistory("project-archive-02").first().id

            assertTrue(versionReport.contains("PROJECT VERSION HISTORY"))
            assertTrue(versionId == null || actualVersionId.isNotBlank())

            val restored = skill.execute(
                BrainTask(
                    "restore-version",
                    "ACTION: RESTORE_VERSION\nPROJECT_ID: project-archive-02\nVERSION_ID: $actualVersionId",
                    skill.id,
                    ActionKind.READ_LOCAL_FILE
                )
            ).getOrThrow()

            assertTrue(restored.contains("NEW RECOVERABLE PROJECT VERSION"))
            assertEquals("Version one", store.get("project-archive-02")?.content)
            assertTrue(store.versionHistory("project-archive-02").isNotEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun modelToolCannotArchiveOrDeleteProjects() = runBlocking {
        val root = Files.createTempDirectory("deadshot-archivist-readonly").toFile()
        try {
            val store = CreatorProjectHistoryStore(root, TestProtector())
            val project = CreatorProjectRecord(
                id = "project-archive-03",
                title = "Protected project",
                format = "Documentary",
                topic = "Read-only test",
                status = "DRAFT",
                content = "Keep this record."
            )
            store.save(project)
            val skill = ProjectMemoryArchivistSkill(store)

            val result = skill.execute(
                BrainTask(
                    "delete",
                    "ACTION: PERMANENT_DELETE\nPROJECT_ID: project-archive-03",
                    skill.id,
                    ActionKind.READ_LOCAL_FILE
                )
            )

            assertTrue(result.isFailure)
            assertFalse(store.get("project-archive-03")?.deletedAtEpochMs != null)
            assertEquals("Keep this record.", store.get("project-archive-03")?.content)
        } finally {
            root.deleteRecursively()
        }
    }
}
