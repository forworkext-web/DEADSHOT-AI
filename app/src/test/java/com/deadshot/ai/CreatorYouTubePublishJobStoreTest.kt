package com.deadshot.ai

import com.deadshot.ai.core.workflow.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CreatorYouTubePublishJobStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    private class Protector : CreatorProjectDataProtector {
        override fun encrypt(plaintext: ByteArray) = plaintext.reversedArray()
        override fun decrypt(ciphertext: ByteArray) = ciphertext.reversedArray()
    }

    private fun metadata() = CreatorYouTubeMetadata(
        title = "Venus: Earth's Evil Twin", description = "Science documentary with reviewed sources.",
        hashtags = listOf("#Venus", "#SpaceScience"), tags = listOf("Venus", "planet documentary"),
        chapters = listOf(CreatorYouTubeChapter(0, "The mystery"), CreatorYouTubeChapter(45, "A hostile world")),
        keyPoints = listOf("Venus has an extreme greenhouse atmosphere."),
        categoryId = "27", language = "en", madeForKids = false, thumbnailPath = null
    )

    private fun job() = CreatorYouTubePublishJob(
        id = "youtube-job-001", projectId = "venus-project", videoPath = "/app-private/final.mp4",
        videoSha256 = "a".repeat(64), metadata = metadata(), metadataSha256 = metadata().sha256(),
        visibility = CreatorYouTubeVisibility.PRIVATE
    )

    private fun approval(visibility: CreatorYouTubeVisibility = CreatorYouTubeVisibility.PRIVATE) =
        CreatorYouTubePublishApproval("a".repeat(64), metadata().sha256(), visibility, System.currentTimeMillis(), true)

    @Test fun encryptedJournalPersistsFullMetadataAndListsIt() {
        val root = temporary.newFolder()
        val store = CreatorYouTubePublishJobStore(root, Protector())
        val saved = store.saveDraft(job())
        assertEquals(CreatorYouTubeJobState.DRAFT, saved.state)
        assertEquals(saved, store.get(saved.id))
        assertEquals(saved.id, store.list().single().id)
        val disk = root.resolve("youtube-publish-jobs/youtube-job-001.json").readText()
        assertFalse(disk.contains("youtube-job-001"))
        assertFalse(disk.contains("Venus: Earth's Evil Twin"))
    }

    @Test fun uploadCannotBeginWithoutExactOwnerApproval() {
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        store.saveDraft(job())
        try { store.beginUpload("youtube-job-001"); fail("Approval required.") }
        catch (_: IllegalArgumentException) { }
        store.approve("youtube-job-001", approval())
        assertEquals(CreatorYouTubeJobState.UPLOAD_PENDING, store.beginUpload("youtube-job-001").state)
        assertEquals(1, store.get("youtube-job-001")!!.attempts)
    }

    @Test fun failedUploadRequiresFreshApprovalBeforeRetry() {
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        store.saveDraft(job()); store.approve("youtube-job-001", approval())
        store.beginUpload("youtube-job-001"); store.markFailed("youtube-job-001", "Network interrupted")
        try { store.beginUpload("youtube-job-001"); fail("Failure must invalidate the old approval.") }
        catch (_: IllegalStateException) { }
        store.approve("youtube-job-001", approval())
        assertEquals(CreatorYouTubeJobState.UPLOAD_PENDING, store.beginUpload("youtube-job-001").state)
        assertEquals(2, store.get("youtube-job-001")!!.attempts)
    }

    @Test fun changedVideoRequiresASeparateUnapprovedJobId() {
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        store.saveDraft(job())
        store.approve("youtube-job-001", approval())

        // A started/approved job is immutable. A changed binary receives a new
        // job identity so the old owner's approval can never be rebound to it.
        val changed = job().copy(
            id = "youtube-job-002",
            videoSha256 = "c".repeat(64)
        )
        val draft = store.saveDraft(changed)

        assertEquals("youtube-job-002", draft.id)
        assertEquals(CreatorYouTubeJobState.DRAFT, draft.state)
        assertNull(draft.approval)
        assertEquals(CreatorYouTubeJobState.APPROVED, store.get("youtube-job-001")!!.state)
        assertEquals("a".repeat(64), store.get("youtube-job-001")!!.videoSha256)
        assertNull(store.get("youtube-job-002")!!.approval)
    }


    @Test fun expiredPublishApprovalCannotBeStored() {
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        store.saveDraft(job())
        val expired = approval().copy(expiresAtEpochMillis = System.currentTimeMillis() - 1L)
        try {
            store.approve("youtube-job-001", expired)
            fail("Expired approval must be rejected.")
        } catch (_: IllegalArgumentException) { }
    }


    @Test fun publishedJobCannotBeResetAndUploadedAgain() {
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        store.saveDraft(job())
        store.approve("youtube-job-001", approval())
        store.beginUpload("youtube-job-001")
        store.markUploadedPrivate("youtube-job-001", "youtube-video-123")
        store.approveVisibilityChange("youtube-job-001", approval(CreatorYouTubeVisibility.PUBLIC))
        store.markPublished("youtube-job-001")
        try {
            store.saveDraft(job())
            fail("A published job must never be reset to DRAFT.")
        } catch (_: IllegalStateException) { }
        try {
            store.approve("youtube-job-001", approval())
            fail("A published job must not receive a new upload approval.")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun metadataSnapshotMustMatchItsDigest() {
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        val changed = job().copy(metadata = metadata().copy(title = "Edited title"))
        try { store.saveDraft(changed); fail("Changed metadata requires a new digest.") }
        catch (_: IllegalArgumentException) { }
    }
    @Test fun resumableSessionAndServerConfirmedOffsetSurviveProcessRestart() {
        val root = temporary.newFolder()
        val store = CreatorYouTubePublishJobStore(root, Protector())
        store.saveDraft(job())
        store.approve("youtube-job-001", approval())
        store.beginUpload("youtube-job-001")
        val session = "https://www.googleapis.com/upload/youtube/v3/videos?upload_id=opaque-session"
        store.saveUploadSession("youtube-job-001", session, 2_000_000L)
        store.recordConfirmedUploadBytes("youtube-job-001", session, 2_000_000L, 524_288L)

        val disk = root.resolve("youtube-publish-jobs/youtube-job-001.json").readText()
        assertFalse(disk.contains("opaque-session"))
        val restartedStore = CreatorYouTubePublishJobStore(root, Protector())
        val restored = restartedStore.get("youtube-job-001")!!
        assertEquals(CreatorYouTubeJobState.UPLOAD_PENDING, restored.state)
        assertEquals(session, restored.uploadSessionUrl)
        assertEquals(2_000_000L, restored.uploadTotalBytes)
        assertEquals(524_288L, restored.confirmedUploadBytes)

        restartedStore.recordConfirmedUploadBytes("youtube-job-001", session, 2_000_000L, 1_000_000L)
        assertEquals(1_000_000L, restartedStore.get("youtube-job-001")!!.confirmedUploadBytes)
        assertFalse(runCatching {
            restartedStore.recordConfirmedUploadBytes("youtube-job-001", session, 2_000_000L, 999_999L)
        }.isSuccess)
    }

    @Test fun rejectsForeignResumableSessionAndMismatchedTotals() {
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        store.saveDraft(job()); store.approve("youtube-job-001", approval()); store.beginUpload("youtube-job-001")
        assertFalse(runCatching {
            store.saveUploadSession("youtube-job-001", "https://attacker.example/upload/youtube/v3/videos?upload_id=x", 100L)
        }.isSuccess)
        val session = "https://www.googleapis.com/upload/youtube/v3/videos?upload_id=opaque"
        store.saveUploadSession("youtube-job-001", session, 100L)
        assertFalse(runCatching {
            store.recordConfirmedUploadBytes("youtube-job-001", session, 101L, 50L)
        }.isSuccess)
        assertEquals(0L, store.get("youtube-job-001")!!.confirmedUploadBytes)
    }

    @Test fun reapprovalOfInterruptedPrivateUploadKeepsSessionAndConfirmedOffset() {
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        store.saveDraft(job()); store.approve("youtube-job-001", approval()); store.beginUpload("youtube-job-001")
        val session = "https://www.googleapis.com/upload/youtube/v3/videos?upload_id=resume-me"
        store.saveUploadSession("youtube-job-001", session, 500_000L)
        store.recordConfirmedUploadBytes("youtube-job-001", session, 500_000L, 262_144L)
        val updated = store.approve("youtube-job-001", approval())
        assertEquals(CreatorYouTubeJobState.UPLOAD_PENDING, updated.state)
        assertEquals(session, updated.uploadSessionUrl)
        assertEquals(262_144L, updated.confirmedUploadBytes)
    }

    @Test fun approvedPrivateUploadCanReceiveFreshOwnerReapproval() {
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        store.saveDraft(job())
        val first = store.approve("youtube-job-001", approval())
        assertEquals(CreatorYouTubeJobState.APPROVED, first.state)
        val second = store.approve("youtube-job-001", approval())
        assertEquals(CreatorYouTubeJobState.APPROVED, second.state)
        assertEquals(first.videoSha256, second.approval!!.videoSha256)
        assertEquals(first.metadataSha256, second.approval!!.metadataSha256)
    }

    @Test fun visibilityChangeCanBeReapprovedAfterTransientApiFailure() {
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        store.saveDraft(job())
        store.approve("youtube-job-001", approval())
        store.beginUpload("youtube-job-001")
        store.markUploadedPrivate("youtube-job-001", "youtube-video-123")

        val first = store.approveVisibilityChange(
            "youtube-job-001", approval(CreatorYouTubeVisibility.PUBLIC)
        )
        assertEquals(CreatorYouTubeJobState.APPROVED, first.state)
        assertEquals(CreatorYouTubeVisibility.PUBLIC, first.visibility)

        // Simulate a failed network response before markPublished(): the video
        // remains private until the owner explicitly confirms a fresh attempt.
        val retry = store.approveVisibilityChange(
            "youtube-job-001", approval(CreatorYouTubeVisibility.UNLISTED)
        )
        assertEquals(CreatorYouTubeJobState.APPROVED, retry.state)
        assertEquals(CreatorYouTubeVisibility.UNLISTED, retry.visibility)
        assertEquals("youtube-video-123", retry.youtubeVideoId)

        val published = store.markPublished("youtube-job-001")
        assertEquals(CreatorYouTubeJobState.PUBLISHED, published.state)
        assertEquals(CreatorYouTubeVisibility.UNLISTED, published.visibility)
    }

}
