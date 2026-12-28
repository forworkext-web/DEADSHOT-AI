package com.deadshot.ai

import com.deadshot.ai.core.workflow.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class CreatorYouTubePublishCoordinatorTest {
    @get:Rule val temporary = TemporaryFolder()

    private class Protector : CreatorProjectDataProtector {
        override fun encrypt(plaintext: ByteArray) = plaintext.reversedArray()
        override fun decrypt(ciphertext: ByteArray) = ciphertext.reversedArray()
    }

    private class FakeChannel : CreatorYouTubeChannelManager {
        var uploaded = false
        var visibility: CreatorYouTubeVisibility? = null
        var thumbnailUploaded = false
        var failUpload = false
        var failAfterCheckpoint = false
        var lastCheckpoint: CreatorYouTubeUploadCheckpoint? = null
        var successfulUploadCalls = 0

        override suspend fun grantedCapabilities() = setOf(
            CreatorYouTubeCapability.UPLOAD_VIDEO,
            CreatorYouTubeCapability.UPLOAD_THUMBNAIL,
            CreatorYouTubeCapability.CHANGE_VISIBILITY
        )
        override suspend fun channelProfile(): CreatorYouTubeChannelProfile = error("Not used")
        override suspend fun uploadVideo(
            file: File,
            metadata: CreatorYouTubeMetadata,
            visibility: CreatorYouTubeVisibility,
            approval: CreatorYouTubeChannelActionApproval
        ): CreatorYouTubeVideoSummary {
            if (failUpload) throw IOException("Simulated connection loss.")
            assertEquals(CreatorYouTubeActionKind.UPLOAD, approval.action)
            assertEquals(CreatorYouTubePublishCoordinatorTest.sha256(file), approval.resourceId)
            assertEquals(CreatorYouTubePublishCoordinatorTest.sha256("upload:${CreatorYouTubePublishCoordinatorTest.sha256(file)}:${metadata.sha256()}:PRIVATE"), approval.payloadSha256)
            assertTrue(approval.ownerConfirmed)
            uploaded = true
            successfulUploadCalls += 1
            return CreatorYouTubeVideoSummary("video_12345", metadata.title, metadata.description, visibility, null, null, null, null, null)
        }
        override suspend fun uploadVideoResumable(
            file: File,
            metadata: CreatorYouTubeMetadata,
            visibility: CreatorYouTubeVisibility,
            approval: CreatorYouTubeChannelActionApproval,
            checkpoint: CreatorYouTubeUploadCheckpoint?,
            onCheckpoint: (CreatorYouTubeUploadCheckpoint) -> Unit
        ): CreatorYouTubeVideoSummary {
            if (failAfterCheckpoint && checkpoint == null) {
                val session = "https://www.googleapis.com/upload/youtube/v3/videos?upload_id=resume-session"
                val initial = CreatorYouTubeUploadCheckpoint(session, 0L, file.length())
                onCheckpoint(initial)
                val partial = CreatorYouTubeUploadCheckpoint(session, file.length() / 2, file.length())
                onCheckpoint(partial)
                lastCheckpoint = partial
                throw IOException("Simulated connection loss after server acknowledged a partial chunk.")
            }
            if (checkpoint != null) {
                assertEquals(lastCheckpoint?.sessionUrl, checkpoint.sessionUrl)
                assertEquals(lastCheckpoint?.nextOffsetBytes, checkpoint.nextOffsetBytes)
                val complete = CreatorYouTubeUploadCheckpoint(checkpoint.sessionUrl, file.length(), file.length())
                onCheckpoint(complete)
                lastCheckpoint = complete
            }
            return uploadVideo(file, metadata, visibility, approval)
        }
        override suspend fun uploadThumbnail(videoId: String, file: File, approval: CreatorYouTubeChannelActionApproval) {
            assertEquals(CreatorYouTubeActionKind.UPLOAD_THUMBNAIL, approval.action)
            assertEquals(videoId, approval.resourceId)
            assertEquals(
                CreatorYouTubePublishCoordinatorTest.sha256("thumbnail:$videoId:${CreatorYouTubePublishCoordinatorTest.sha256(file)}"),
                approval.payloadSha256
            )
            assertTrue(approval.ownerConfirmed)
            thumbnailUploaded = true
        }
        override suspend fun analytics(startDate: String, endDate: String): CreatorYouTubeAnalyticsSnapshot = error("Not used")
        override suspend fun listVideos(pageToken: String?, pageSize: Int): CreatorYouTubePage<CreatorYouTubeVideoSummary> = error("Not used")
        override suspend fun listComments(videoId: String, pageToken: String?, pageSize: Int): CreatorYouTubePage<CreatorYouTubeComment> = error("Not used")
        override suspend fun replyToComment(commentId: String, text: String, approval: CreatorYouTubeChannelActionApproval): String = error("Not used")
        override suspend fun deleteComment(commentId: String, approval: CreatorYouTubeChannelActionApproval) = error("Not used")
        override suspend fun holdComment(commentId: String, approval: CreatorYouTubeChannelActionApproval) = error("Not used")
        override suspend fun markCommentAsSpam(commentId: String, approval: CreatorYouTubeChannelActionApproval) = error("Not used")
        override suspend fun updateVideoMetadata(videoId: String, metadata: CreatorYouTubeMetadata, approval: CreatorYouTubeChannelActionApproval) = error("Not used")
        override suspend fun changeVideoVisibility(videoId: String, visibility: CreatorYouTubeVisibility, approval: CreatorYouTubeChannelActionApproval) {
            assertEquals(CreatorYouTubeActionKind.CHANGE_VISIBILITY, approval.action)
            assertEquals(videoId, approval.resourceId)
            assertEquals(sha256("visibility:$visibility"), approval.payloadSha256)
            this.visibility = visibility
        }
        override suspend fun scheduleVideo(videoId: String, publishAtIso8601: String, approval: CreatorYouTubeChannelActionApproval) = error("Not used")
        override suspend fun listPlaylists(pageToken: String?, pageSize: Int): CreatorYouTubePage<CreatorYouTubePlaylistSummary> = error("Not used")
        override suspend fun createPlaylist(title: String, description: String, approval: CreatorYouTubeChannelActionApproval): String = error("Not used")
        override suspend fun updatePlaylist(playlistId: String, title: String, description: String, visibility: CreatorYouTubeVisibility, approval: CreatorYouTubeChannelActionApproval) = error("Not used")
        override suspend fun deletePlaylist(playlistId: String, approval: CreatorYouTubeChannelActionApproval) = error("Not used")
        override suspend fun addVideoToPlaylist(playlistId: String, videoId: String, approval: CreatorYouTubeChannelActionApproval) = error("Not used")
        override suspend fun removeVideoFromPlaylist(playlistItemId: String, approval: CreatorYouTubeChannelActionApproval) = error("Not used")
    }

    private fun metadata() = CreatorYouTubeMetadata(
        title = "Venus: Earth's Evil Twin",
        description = "A reviewed science documentary.",
        hashtags = listOf("#Venus"),
        tags = listOf("Venus", "space"),
        chapters = listOf(CreatorYouTubeChapter(0, "The mystery"), CreatorYouTubeChapter(45, "The atmosphere")),
        keyPoints = listOf("Venus has a dense atmosphere."),
        categoryId = "27",
        language = "en",
        madeForKids = false,
        thumbnailPath = null
    )

    private fun approval(job: CreatorYouTubePublishJob, visibility: CreatorYouTubeVisibility) =
        CreatorYouTubePublishApproval(
            job.videoSha256, job.metadataSha256, visibility,
            System.currentTimeMillis(), true
        )


    @Test fun pendingUploadResumesTheSameEncryptedSessionAfterFreshOwnerApproval() {
        val file = temporary.newFile("resumable.mp4").apply { writeBytes(ByteArray(1_024) { it.toByte() }) }
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        val channel = FakeChannel().apply { failAfterCheckpoint = true }
        val coordinator = CreatorYouTubePublishCoordinator(channel, store)
        val draft = kotlinx.coroutines.runBlocking {
            coordinator.createDraft("venus-job-005", "venus-project", file, metadata())
        }
        try {
            kotlinx.coroutines.runBlocking {
                coordinator.uploadPrivately(draft.id, approval(draft, CreatorYouTubeVisibility.PRIVATE))
            }
            throw AssertionError("The simulated interrupted upload must be surfaced.")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("outcome is uncertain"))
        }
        val pending = store.get(draft.id)!!
        assertEquals(CreatorYouTubeJobState.UPLOAD_PENDING, pending.state)
        assertTrue(pending.uploadOffsetBytes > 0L)
        assertEquals("resume-session", pending.uploadSessionUrl?.substringAfter("upload_id="))

        channel.failAfterCheckpoint = false
        kotlinx.coroutines.runBlocking {
            coordinator.approvePrivateUpload(draft.id, approval(pending, CreatorYouTubeVisibility.PRIVATE))
            coordinator.uploadApprovedPrivately(draft.id)
        }
        assertEquals(1, channel.successfulUploadCalls)
        assertEquals(CreatorYouTubeJobState.UPLOADED_PRIVATE, store.get(draft.id)!!.state)
        assertNull(store.get(draft.id)!!.uploadSessionUrl)
    }

    @Test fun privateUploadAndPublicReleaseRequireTwoSeparateApprovals() {
        val file = temporary.newFile("final.mp4").apply { writeBytes(ByteArray(512) { it.toByte() }) }
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        val channel = FakeChannel()
        val coordinator = CreatorYouTubePublishCoordinator(channel, store)
        val draft = kotlinx.coroutines.runBlocking {
            coordinator.createDraft("venus-job-001", "venus-project", file, metadata())
        }

        val uploaded = kotlinx.coroutines.runBlocking {
            coordinator.uploadPrivately(draft.id, approval(draft, CreatorYouTubeVisibility.PRIVATE))
        }
        assertTrue(channel.uploaded)
        assertEquals(CreatorYouTubeVisibility.PRIVATE, uploaded.visibility)
        assertEquals(CreatorYouTubeJobState.UPLOADED_PRIVATE, store.get(draft.id)!!.state)

        val published = kotlinx.coroutines.runBlocking {
            coordinator.publishWithFreshVisibilityApproval(
                draft.id,
                approval(draft, CreatorYouTubeVisibility.PUBLIC)
            )
        }
        assertEquals(CreatorYouTubeVisibility.PUBLIC, published.visibility)
        assertEquals(CreatorYouTubeVisibility.PUBLIC, channel.visibility)
        assertEquals(CreatorYouTubeJobState.PUBLISHED, store.get(draft.id)!!.state)
        val uploadRetry = kotlinx.coroutines.runBlocking { coordinator.uploadApprovedPrivately(draft.id) }
        val publishRetry = kotlinx.coroutines.runBlocking { coordinator.publishApprovedVisibility(draft.id) }
        assertEquals(uploaded.videoId, uploadRetry.videoId)
        assertEquals(published.videoId, publishRetry.videoId)
        assertEquals(1, channel.successfulUploadCalls)
    }


    @Test fun thumbnailRequiresItsOwnApprovalBoundToTheExactFile() {
        val video = temporary.newFile("final.mp4").apply { writeText("video bytes") }
        val thumbnail = temporary.newFile("thumbnail.jpg").apply { writeText("thumbnail bytes") }
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        val channel = FakeChannel()
        val coordinator = CreatorYouTubePublishCoordinator(channel, store)
        val draft = kotlinx.coroutines.runBlocking {
            coordinator.createDraft(
                "venus-job-004", "venus-project", video,
                metadata().copy(thumbnailPath = thumbnail.canonicalPath)
            )
        }
        val uploaded = kotlinx.coroutines.runBlocking {
            coordinator.uploadPrivately(draft.id, approval(draft, CreatorYouTubeVisibility.PRIVATE))
        }
        val now = System.currentTimeMillis()
        val thumbnailApproval = CreatorYouTubeChannelActionApproval(
            CreatorYouTubeActionKind.UPLOAD_THUMBNAIL,
            uploaded.videoId,
            CreatorYouTubePublishCoordinatorTest.sha256(
                "thumbnail:${uploaded.videoId}:${CreatorYouTubePublishCoordinatorTest.sha256(thumbnail)}"
            ),
            now,
            now + 5 * 60 * 1000L,
            true
        )
        kotlinx.coroutines.runBlocking {
            coordinator.uploadApprovedThumbnail(draft.id, thumbnail, thumbnailApproval)
        }
        assertTrue(channel.thumbnailUploaded)
    }

    @Test fun changedFileIsRejectedBeforeUploadApprovalIsConsumed() {
        val file = temporary.newFile("final.mp4").apply { writeText("first version") }
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        val channel = FakeChannel()
        val coordinator = CreatorYouTubePublishCoordinator(channel, store)
        val draft = kotlinx.coroutines.runBlocking {
            coordinator.createDraft("venus-job-002", "venus-project", file, metadata())
        }
        file.writeText("changed after approval")
        try {
            kotlinx.coroutines.runBlocking {
                coordinator.uploadPrivately(draft.id, approval(draft, CreatorYouTubeVisibility.PRIVATE))
            }
            throw AssertionError("Changed media must not be uploaded.")
        } catch (_: IllegalArgumentException) {
            assertFalse(channel.uploaded)
            assertEquals(CreatorYouTubeJobState.DRAFT, store.get(draft.id)!!.state)
        }
    }

    @Test fun ambiguousUploadFailureStaysPendingAndIsNotAutomaticallyRetried() {
        val file = temporary.newFile("final.mp4").apply { writeText("video bytes") }
        val store = CreatorYouTubePublishJobStore(temporary.newFolder(), Protector())
        val channel = FakeChannel().apply { failUpload = true }
        val coordinator = CreatorYouTubePublishCoordinator(channel, store)
        val draft = kotlinx.coroutines.runBlocking {
            coordinator.createDraft("venus-job-003", "venus-project", file, metadata())
        }
        try {
            kotlinx.coroutines.runBlocking {
                coordinator.uploadPrivately(draft.id, approval(draft, CreatorYouTubeVisibility.PRIVATE))
            }
            throw AssertionError("An ambiguous upload error must be surfaced.")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("outcome is uncertain"))
            assertEquals(CreatorYouTubeJobState.UPLOAD_PENDING, store.get(draft.id)!!.state)
        }
    }

    private companion object {
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count > 0) digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        fun sha256(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }
}
