package com.deadshot.ai

import com.deadshot.ai.core.workflow.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class YouTubeDashboardWorkflowControllerTest {
    @get:Rule val temporary = TemporaryFolder()

    private class Protector : CreatorProjectDataProtector {
        override fun encrypt(plaintext: ByteArray) = plaintext.reversedArray()
        override fun decrypt(ciphertext: ByteArray) = ciphertext.reversedArray()
    }

    private fun metadata() = CreatorYouTubeMetadata(
        title = "Original title",
        description = "Evidence-led documentary description.",
        hashtags = listOf("#Science"),
        tags = listOf("science"),
        chapters = emptyList(),
        keyPoints = listOf("A key point."),
        categoryId = "27",
        language = "en",
        madeForKids = false,
        thumbnailPath = null
    )

    private fun job() = CreatorYouTubePublishJob(
        id = "dashboard-job-001",
        projectId = "dashboard-project",
        videoPath = "/private/final.mp4",
        videoSha256 = "a".repeat(64),
        metadata = metadata(),
        metadataSha256 = metadata().sha256(),
        visibility = CreatorYouTubeVisibility.PRIVATE
    )

    @Test
    fun metadataEditPersistsAndInvalidatesAnyPriorApproval() {
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        store.saveDraft(job())
        val controller = YouTubeDashboardWorkflowController(
            jobs = store,
            isConnected = { true },
            approvePrivateUpload = {},
            enqueuePrivateUpload = {},
            publishVisibilityAction = { _, _ -> }
        )

        val updated = controller.saveDraftMetadata(
            "dashboard-job-001",
            "Edited documentary title",
            "Edited description after owner review."
        )

        assertEquals("Edited documentary title", updated.metadata.title)
        assertEquals("Edited description after owner review.", updated.metadata.description)
        assertEquals(updated.metadata.sha256(), updated.metadataSha256)
        assertNull(updated.approval)
        assertEquals(CreatorYouTubeJobState.DRAFT, updated.state)
    }

    @Test
    fun explicitApproveActionBindsExactMetadataAndQueuesPrivateOnly() {
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        store.saveDraft(job())
        val enqueued = mutableListOf<String>()
        var approved = false
        val controller = YouTubeDashboardWorkflowController(
            jobs = store,
            isConnected = { true },
            approvePrivateUpload = { id ->
                val draft = store.get(id)!!
                store.approve(id, CreatorYouTubePublishApproval(
                    videoSha256 = draft.videoSha256,
                    metadataSha256 = draft.metadataSha256,
                    visibility = CreatorYouTubeVisibility.PRIVATE,
                    approvedAtEpochMillis = System.currentTimeMillis(),
                    ownerConfirmed = true
                ))
                approved = true
            },
            enqueuePrivateUpload = { enqueued += it },
            publishVisibilityAction = { _, _ -> }
        )

        val queued = controller.approveAndQueuePrivateUpload(
            "dashboard-job-001",
            "Final reviewed title",
            "Final reviewed description."
        )

        assertTrue(approved)
        assertEquals(listOf("dashboard-job-001"), enqueued)
        assertEquals(CreatorYouTubeJobState.APPROVED, queued.state)
        assertEquals(CreatorYouTubeVisibility.PRIVATE, queued.visibility)
        assertTrue(queued.approval!!.matches(
            queued.videoSha256, queued.metadataSha256, CreatorYouTubeVisibility.PRIVATE
        ))
    }

    @Test
    fun disconnectedAccountCannotApproveOrEnqueueUpload() {
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        store.saveDraft(job())
        var approvalCalled = false
        var enqueueCalled = false
        val controller = YouTubeDashboardWorkflowController(
            jobs = store,
            isConnected = { false },
            approvePrivateUpload = { approvalCalled = true },
            enqueuePrivateUpload = { enqueueCalled = true },
            publishVisibilityAction = { _, _ -> }
        )

        assertFalse(runCatching {
            controller.approveAndQueuePrivateUpload("dashboard-job-001", "Title", "Description.")
        }.isSuccess)
        assertFalse(approvalCalled)
        assertFalse(enqueueCalled)
        assertEquals("Original title", store.get("dashboard-job-001")!!.metadata.title)
    }

    @Test
    fun visibilityChangeRequiresCompletedPrivateUploadAndFreshHostAction() = runBlocking {
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        store.saveDraft(job())
        var visibilityAction: CreatorYouTubeVisibility? = null
        val controller = YouTubeDashboardWorkflowController(
            jobs = store,
            isConnected = { true },
            approvePrivateUpload = { id ->
                val draft = store.get(id)!!
                store.approve(id, CreatorYouTubePublishApproval(
                    draft.videoSha256, draft.metadataSha256, CreatorYouTubeVisibility.PRIVATE,
                    System.currentTimeMillis(), true
                ))
            },
            enqueuePrivateUpload = {},
            publishVisibilityAction = { id, visibility ->
                visibilityAction = visibility
                val uploaded = store.get(id)!!
                store.approveVisibilityChange(id, CreatorYouTubePublishApproval(
                    uploaded.videoSha256, uploaded.metadataSha256, visibility,
                    System.currentTimeMillis(), true
                ))
            }
        )

        assertFalse(runCatching {
            controller.publishVisibility("dashboard-job-001", CreatorYouTubeVisibility.PUBLIC)
        }.isSuccess)

        controller.approveAndQueuePrivateUpload("dashboard-job-001", "Title", "Description.")
        store.beginUpload("dashboard-job-001")
        store.markUploadedPrivate("dashboard-job-001", "youtube-video-123")
        controller.publishVisibility("dashboard-job-001", CreatorYouTubeVisibility.UNLISTED)

        assertEquals(CreatorYouTubeVisibility.UNLISTED, visibilityAction)
        assertEquals(CreatorYouTubeVisibility.UNLISTED, store.get("dashboard-job-001")!!.visibility)
    }
}
