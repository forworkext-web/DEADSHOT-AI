package com.deadshot.ai

import android.net.Uri
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.SkillExecutionStatusException
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.photo.NormalizedPhotoCrop
import com.deadshot.ai.core.photo.PhotoEditPlan
import com.deadshot.ai.core.photo.PhotoEditReceipt
import com.deadshot.ai.core.photo.PhotoOutputFormat
import com.deadshot.ai.core.skills.IntelligentPhotoStudioSkill
import com.deadshot.ai.core.skills.ImageRestorationGuardianSkill
import com.deadshot.ai.core.skills.PhotoStudioOperations
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IntelligentPhotoStudioSkillTest {
    private class FakeOperations : PhotoStudioOperations {
        var editCalls = 0
        var exportCalls = 0
        var restoreCalls = 0
        var lastSource: Uri? = null
        var lastPlan: PhotoEditPlan? = null
        var lastReceiptId: String? = null
        var lastExpectedSha256: String? = null

        private fun receipt(name: String = "photo-12345678.jpg") =
            PhotoEditReceipt(File(name), 640, 480, PhotoOutputFormat.JPEG, 12_345L, "a".repeat(64))

        override suspend fun edit(source: Uri, plan: PhotoEditPlan): PhotoEditReceipt {
            editCalls++
            lastSource = source
            lastPlan = plan
            return receipt()
        }

        override suspend fun extractSubject(source: Uri, maxLongEdge: Int): PhotoEditReceipt {
            lastSource = source
            return receipt("subject-12345678.png")
        }

        override suspend fun removeForegroundObject(source: Uri, maxLongEdge: Int, threshold: Float): PhotoEditReceipt {
            lastSource = source
            return receipt("object-removed-12345678.jpg")
        }

        override suspend fun restoreX4(source: Uri): PhotoEditReceipt {
            restoreCalls++
            lastSource = source
            return receipt("restored-12345678.jpg")
        }

        override suspend fun exportToGallery(receiptId: String, expectedSha256: String): String {
            exportCalls++
            lastReceiptId = receiptId
            lastExpectedSha256 = expectedSha256
            return "content://media/external/images/123"
        }
    }

    private fun task(id: String, instruction: String) = BrainTask(
        id = id,
        instruction = instruction,
        skillId = "intelligent_photo_studio",
        actionKind = ActionKind.EDIT_LOCAL_DRAFT
    )

    @Test fun editUsesOwnerSelectedContentUriAndValidatedPlan() = runBlocking {
        val operations = FakeOperations()
        val skill = IntelligentPhotoStudioSkill(operations)
        val result = skill.execute(
            task(
                "photo-edit-0001",
                """
                    ACTION: EDIT
                    SOURCE_URI: content://media/external/images/42
                    CROP_LEFT: 0.1
                    CROP_TOP: 0.2
                    CROP_RIGHT: 0.9
                    CROP_BOTTOM: 0.8
                    ROTATION_DEGREES: 90
                    BRIGHTNESS: 0.1
                    CONTRAST: 1.2
                    SATURATION: 0.8
                    FORMAT: PNG
                """.trimIndent()
            )
        )

        assertTrue(result.isSuccess)
        assertEquals(1, operations.editCalls)
        assertEquals("content://media/external/images/42", operations.lastSource.toString())
        assertEquals(NormalizedPhotoCrop(0.1f, 0.2f, 0.9f, 0.8f), operations.lastPlan?.crop)
        assertEquals(90, operations.lastPlan?.rotationDegrees)
        assertEquals(PhotoOutputFormat.PNG, operations.lastPlan?.outputFormat)
        assertTrue(result.getOrThrow().contains("SHA256:"))
    }

    @Test fun galleryExportRequiresFreshApprovalAndBoundReceiptId() = runBlocking {
        val operations = FakeOperations()
        val skill = IntelligentPhotoStudioSkill(operations)
        val exportTask = task(
            "photo-export-0001",
            "ACTION: EXPORT_TO_GALLERY\nRECEIPT_ID: photo-12345678.jpg\nEXPECTED_SHA256: ${"a".repeat(64)}"
        )

        assertTrue(skill.requiresOwnerApproval(exportTask))
        val pending = skill.executeWithOwnerApproval(exportTask, ownerApproved = false)
        assertEquals(TaskStatus.NEEDS_APPROVAL, (pending.exceptionOrNull() as SkillExecutionStatusException).taskStatus)
        assertEquals(0, operations.exportCalls)

        val approved = skill.executeWithOwnerApproval(exportTask, ownerApproved = true)
        assertTrue(approved.isSuccess)
        assertEquals(1, operations.exportCalls)
        assertEquals("photo-12345678.jpg", operations.lastReceiptId)
        assertEquals("a".repeat(64), operations.lastExpectedSha256)
        assertTrue(approved.getOrThrow().contains("content://media/external/images/123"))
    }

    @Test fun imageRestorationGuardianExposesPinnedEdsrAsItsOwnBackendTool() = runBlocking {
        val operations = FakeOperations()
        val skill = ImageRestorationGuardianSkill(operations)
        val result = skill.execute(
            BrainTask(
                id = "restoration-0001",
                instruction = "SOURCE_URI: content://media/external/images/99",
                skillId = "image_restoration_guardian",
                actionKind = ActionKind.EDIT_LOCAL_DRAFT
            )
        )
        assertTrue(result.isSuccess)
        assertEquals(1, operations.restoreCalls)
        assertEquals("content://media/external/images/99", operations.lastSource.toString())
        assertTrue(result.getOrThrow().contains("EDSR_X4"))
        assertTrue(result.getOrThrow().contains("SHA256:"))
    }

    @Test fun rejectsFileUrisPartialCropsAndMalformedNumbers() = runBlocking {
        val operations = FakeOperations()
        val skill = IntelligentPhotoStudioSkill(operations)
        val fileUri = skill.execute(task("photo-edit-0002", "ACTION: EDIT\nSOURCE_URI: file:///sdcard/private.jpg"))
        assertFalse(fileUri.isSuccess)

        val partialCrop = skill.execute(
            task(
                "photo-edit-0003",
                "ACTION: EDIT\nSOURCE_URI: content://media/external/images/42\nCROP_LEFT: 0.1"
            )
        )
        assertFalse(partialCrop.isSuccess)

        val malformed = skill.execute(
            task(
                "photo-edit-0004",
                "ACTION: EDIT\nSOURCE_URI: content://media/external/images/42\nBRIGHTNESS: not-a-number"
            )
        )
        assertFalse(malformed.isSuccess)
        assertEquals(0, operations.editCalls)
    }
}
