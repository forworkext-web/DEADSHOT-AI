package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.media.CreatorPreviewArtifactStore
import com.deadshot.ai.core.media.CreatorTimelineProjectStore
import com.deadshot.ai.core.skills.CreatorVideoEditorSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import com.deadshot.ai.core.workflow.CreatorProjectDataProtector
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CreatorVideoEditorSkillTest {
    @get:Rule val temporary = TemporaryFolder()

    private class TestProtector : CreatorProjectDataProtector {
        override fun encrypt(plaintext: ByteArray): ByteArray = byteArrayOf(0x44.toByte()) + plaintext
        override fun decrypt(ciphertext: ByteArray): ByteArray {
            require(ciphertext.isNotEmpty() && ciphertext[0] == 0x44.toByte())
            return ciphertext.copyOfRange(1, ciphertext.size)
        }
    }

    @Test
    fun previewIsBlockedBeforeCodecWorkWhenSavedTimelineIsMissing() = runBlocking {
        val projectsRoot = File(temporary.root, "creator-projects").also { assertTrue(it.mkdirs()) }
        val timelineStore = CreatorTimelineProjectStore(File(temporary.root, "creator-media"), TestProtector())
        val artifactStore = CreatorPreviewArtifactStore(projectsRoot, TestProtector())
        val skill = CreatorVideoEditorSkill(
            profile = ProfessionalSkillCatalog.find("professional_video_editor")!!,
            projectsRootDirectory = projectsRoot,
            timelineStore = timelineStore,
            previewArtifactStore = artifactStore
        )

        val result = skill.execute(
            BrainTask(
                id = "video-task-0001",
                instruction = "WORKFLOW: video-project-001",
                skillId = "professional_video_editor"
            )
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("editable Creator timeline"))
        assertFalse(File(projectsRoot, "preview-approvals/video-project-001/previews").exists())
    }
}
