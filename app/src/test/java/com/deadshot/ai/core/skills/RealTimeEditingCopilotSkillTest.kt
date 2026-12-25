package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.media.CreatorTimelineProjectCodec
import com.deadshot.ai.core.media.CreatorTimelineProjectStore
import com.deadshot.ai.core.workflow.CreatorProjectDataProtector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class RealTimeEditingCopilotSkillTest {
    @Test fun moveClipCreatesEncryptedRevisionAndUndoRestoresPreviousTiming() {
        val directory = Files.createTempDirectory("deadshot-timeline-copilot").toFile()
        try {
            val store = CreatorTimelineProjectStore(directory, IdentityProtector)
            store.save(CreatorTimelineProjectCodec.decode(sampleProjectJson()))
            val skill = RealTimeEditingCopilotSkill(store)
            val registry = SkillRegistry().apply { register(skill) }
            val task = BrainTask(
                id = "move-clip",
                instruction = "ACTION: MOVE_CLIP\nPROJECT_ID: project-0001\nCLIP_ID: visual-0001\nSTART_FRAME: 120",
                skillId = skill.id,
                actionKind = ActionKind.EDIT_LOCAL_DRAFT
            )
            val moved = TaskOrchestrator(registry).execute(task)
            assertEquals(TaskStatus.SUCCEEDED, moved.status)
            assertEquals(120L, store.load("project-0001")!!.clips.single().startFrame)
            assertEquals(1, store.listVersions("project-0001").size)

            val undo = TaskOrchestrator(registry).execute(
                task.copy(id = "undo", instruction = "ACTION: UNDO\nPROJECT_ID: project-0001")
            )
            assertEquals(TaskStatus.SUCCEEDED, undo.status)
            assertEquals(0L, store.load("project-0001")!!.clips.single().startFrame)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun narrationClipsCannotBeModifiedByGraphicsEditor() {
        val directory = Files.createTempDirectory("deadshot-timeline-protect").toFile()
        try {
            val store = CreatorTimelineProjectStore(directory, IdentityProtector)
            store.save(CreatorTimelineProjectCodec.decode(sampleProjectJson(track = "NARRATION")))
            val skill = RealTimeEditingCopilotSkill(store)
            val registry = SkillRegistry().apply { register(skill) }
            val task = BrainTask(
                id = "blocked-narration-edit",
                instruction = "ACTION: MOVE_CLIP\nPROJECT_ID: project-0001\nCLIP_ID: visual-0001\nSTART_FRAME: 120",
                skillId = skill.id,
                actionKind = ActionKind.EDIT_LOCAL_DRAFT
            )
            val result = TaskOrchestrator(registry).execute(task)
            assertEquals(TaskStatus.FAILED, result.status)
            assertTrue(result.message.contains("GRAPHICS clips only"))
            assertEquals(0L, store.load("project-0001")!!.clips.single().startFrame)
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun sampleProjectJson(track: String = "GRAPHICS") = """
        {
          "schema_version": 1,
          "id": "project-0001",
          "title": "Copilot test",
          "canvas": {
            "width": 1920, "height": 1080,
            "fps_numerator": 30, "fps_denominator": 1,
            "safe_top_px": 0, "safe_right_px": 0,
            "safe_bottom_px": 0, "safe_left_px": 0
          },
          "duration_frames": 90,
          "primary_narrator_id": "narrator",
          "narration_beats": [],
          "assets": [],
          "clips": [{
            "id": "visual-0001",
            "track": "$track",
            "start_frame": 0,
            "duration_frames": 90,
            "beat_ids": [],
            "claim_ids": [],
            "asset_ids": [],
            "visual_treatment": null,
            "motion_description": "Slow cinematic camera push with subtle parallax.",
            "voice_profile_id": null,
            "narration_role": null,
            "attribution": null,
            "headline_text": "Opening title",
            "supporting_text": null
          }]
        }
    """.trimIndent()

    private object IdentityProtector : CreatorProjectDataProtector {
        override fun encrypt(plaintext: ByteArray): ByteArray = plaintext
        override fun decrypt(ciphertext: ByteArray): ByteArray = ciphertext
    }
}
