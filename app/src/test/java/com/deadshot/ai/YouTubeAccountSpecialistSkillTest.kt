package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.workflow.WorkflowPlan
import com.deadshot.ai.core.workflow.WorkflowStepSpec
import com.deadshot.ai.core.workflow.WorkflowStatus
import com.deadshot.ai.core.workflow.WorkflowPreflightStatus
import com.deadshot.ai.core.skills.YouTubeAccountSpecialistSkill
import com.deadshot.ai.core.workflow.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class YouTubeAccountSpecialistSkillTest {
    private class FakeGateway(
        var granted: Set<CreatorYouTubeCapability> = CreatorYouTubeCapability.entries.toSet()
    ) : YouTubeAccountReadGateway {
        val calls = mutableListOf<String>()
        var lastPageSize = 0
        var lastVideoId = ""
        var lastDates = ""

        override suspend fun grantedCapabilities() = granted
        override suspend fun channelProfile(): CreatorYouTubeChannelProfile {
            calls += "channel_profile"
            return CreatorYouTubeChannelProfile("channel-123", "The Cosmic Lens", "Science channel", "@cosmic", 1200, 75, 90_000, 100L)
        }
        override suspend fun analytics(startDate: String, endDate: String): CreatorYouTubeAnalyticsSnapshot {
            calls += "analytics"
            lastDates = "$startDate/$endDate"
            return CreatorYouTubeAnalyticsSnapshot(12_000, 850.5, 42.5, 55.2, 80, 4, 200L)
        }
        override suspend fun listVideos(pageToken: String?, pageSize: Int): CreatorYouTubePage<CreatorYouTubeVideoSummary> {
            calls += "list_videos"
            lastPageSize = pageSize
            return CreatorYouTubePage(
                listOf(CreatorYouTubeVideoSummary("video-123", "Latest documentary", "Description",
                    CreatorYouTubeVisibility.PRIVATE, "2026-01-01T00:00:00Z", null, 1000, 80, 12)),
                "next-page", 51
            )
        }
        override suspend fun listComments(videoId: String, pageToken: String?, pageSize: Int): CreatorYouTubePage<CreatorYouTubeComment> {
            calls += "list_comments"
            lastVideoId = videoId
            lastPageSize = pageSize
            return CreatorYouTubePage(
                listOf(CreatorYouTubeComment("comment-1", videoId, "author-1", "Viewer", "Great video",
                    "2026-01-02T00:00:00Z", 3, 0, false)), null, 1
            )
        }
        override suspend fun listPlaylists(pageToken: String?, pageSize: Int): CreatorYouTubePage<CreatorYouTubePlaylistSummary> {
            calls += "list_playlists"
            lastPageSize = pageSize
            return CreatorYouTubePage(
                listOf(CreatorYouTubePlaylistSummary("playlist-1", "Space", "Space topics",
                    CreatorYouTubeVisibility.UNLISTED, 4)), null, 1
            )
        }
    }

    private fun task(instruction: String) = BrainTask(
        id = "account-test", instruction = instruction,
        skillId = "youtube_account_specialist"
    )

    private fun run(gateway: FakeGateway, operation: JSONObjectBuilder) = runBlocking {
        YouTubeAccountSpecialistSkill(gateway).execute(task(operation.json))
    }

    private class JSONObjectBuilder(val json: String)

    private class FakeActionGateway : YouTubeAccountActionGateway {
        val calls = mutableListOf<String>()
        var replyApproval: CreatorYouTubeChannelActionApproval? = null

        override suspend fun replyToComment(commentId: String, text: String, approval: CreatorYouTubeChannelActionApproval): String {
            calls += "reply:$commentId:$text"
            replyApproval = approval
            return "reply-1"
        }
        override suspend fun deleteComment(commentId: String, approval: CreatorYouTubeChannelActionApproval) { calls += "delete:$commentId" }
        override suspend fun holdComment(commentId: String, approval: CreatorYouTubeChannelActionApproval) { calls += "hold:$commentId" }
        override suspend fun markCommentAsSpam(commentId: String, approval: CreatorYouTubeChannelActionApproval) { calls += "spam:$commentId" }
        override suspend fun updateVideoMetadata(videoId: String, metadata: CreatorYouTubeMetadata, approval: CreatorYouTubeChannelActionApproval) { calls += "metadata:$videoId" }
        override suspend fun changeVideoVisibility(videoId: String, visibility: CreatorYouTubeVisibility, approval: CreatorYouTubeChannelActionApproval) { calls += "visibility:$videoId:$visibility" }
        override suspend fun scheduleVideo(videoId: String, publishAtIso8601: String, approval: CreatorYouTubeChannelActionApproval) { calls += "schedule:$videoId" }
        override suspend fun createPlaylist(title: String, description: String, approval: CreatorYouTubeChannelActionApproval): String { calls += "create_playlist:$title"; return "playlist-new" }
        override suspend fun updatePlaylist(playlistId: String, title: String, description: String, visibility: CreatorYouTubeVisibility, approval: CreatorYouTubeChannelActionApproval) { calls += "update_playlist:$playlistId" }
        override suspend fun deletePlaylist(playlistId: String, approval: CreatorYouTubeChannelActionApproval) { calls += "delete_playlist:$playlistId" }
        override suspend fun addVideoToPlaylist(playlistId: String, videoId: String, approval: CreatorYouTubeChannelActionApproval) { calls += "add_video:$playlistId:$videoId" }
        override suspend fun removeVideoFromPlaylist(playlistItemId: String, approval: CreatorYouTubeChannelActionApproval) { calls += "remove_video:$playlistItemId" }
    }

    @Test
    fun workflowApprovalGateUnlocksOnlyExactYouTubeMutationAndFixesWrappedCommandExtraction() = runBlocking {
        val readGateway = FakeGateway()
        val actionGateway = FakeActionGateway()
        val registry = com.deadshot.ai.core.skills.SkillRegistry().apply {
            register(YouTubeAccountSpecialistSkill(readGateway, actionGateway) { 1_000L })
        }
        val taskRunner = TaskOrchestrator(registry) { 1_000L }
        val workflow = WorkflowOrchestrator(taskRunner, registry, emptyList())
        val instruction = """{"operation":"reply_comment","comment_id":"comment-1","text":"Thanks for the update!"}"""
        val plan = WorkflowPlan(
            "account-test01",
            "Reply to a channel comment",
            listOf(
                WorkflowStepSpec(
                    id = "reply",
                    skillId = "youtube_account_specialist",
                    instruction = instruction,
                    actionKind = ActionKind.CREATE_LOCAL_DRAFT
                )
            )
        )

        val simulation = workflow.simulate(plan)
        assertTrue(simulation.validPlan)
        assertTrue(simulation.requiresApproval)
        assertEquals(WorkflowPreflightStatus.NEEDS_APPROVAL, simulation.steps.single().status)

        val pending = workflow.execute(plan, sensitivity = com.deadshot.ai.core.brain.DataSensitivity.PUBLIC)
        assertEquals(WorkflowStatus.PAUSED_FOR_APPROVAL, pending.status)
        assertTrue(actionGateway.calls.isEmpty())

        val approved = workflow.execute(
            plan,
            ownerApprovedStepIds = setOf("reply"),
            sensitivity = com.deadshot.ai.core.brain.DataSensitivity.PUBLIC
        )
        assertEquals(WorkflowStatus.COMPLETED, approved.status)
        assertEquals(listOf("reply:comment-1:Thanks for the update!"), actionGateway.calls)
        val receipt = actionGateway.replyApproval
        assertTrue(receipt != null)
        assertTrue(
            receipt!!.matches(
                CreatorYouTubeActionKind.REPLY_COMMENT,
                "comment-1",
                java.security.MessageDigest.getInstance("SHA-256")
                    .digest("Thanks for the update!".toByteArray())
                    .joinToString("") { "%02x".format(it) },
                1_000L
            )
        )
    }

    @Test fun channelProfileUsesLiveReadGatewayAndReturnsStructuredResult() = runBlocking {
        val gateway = FakeGateway()
        val result = YouTubeAccountSpecialistSkill(gateway).execute(task("""{"operation":"channel_profile"}""")).getOrThrow()
        assertTrue(result.contains("The Cosmic Lens"))
        assertTrue(result.contains("\"read_only\":true"))
        assertEquals(listOf("channel_profile"), gateway.calls)
    }

    @Test fun capabilitiesAreReportedWithoutCallingAnyMutation() = runBlocking {
        val gateway = FakeGateway()
        val result = YouTubeAccountSpecialistSkill(gateway).execute(task("""{"operation":"capabilities"}""")).getOrThrow()
        assertTrue(result.contains("READ_CHANNEL"))
        assertTrue(result.contains("READ_ANALYTICS"))
        assertTrue(gateway.calls.isEmpty())
    }

    @Test fun analyticsValidatesDatesAndReturnsActualMetrics() = runBlocking {
        val gateway = FakeGateway()
        val result = YouTubeAccountSpecialistSkill(gateway).execute(
            task("""{"operation":"analytics","start_date":"2026-01-01","end_date":"2026-01-31"}""")
        ).getOrThrow()
        assertTrue(result.contains("\"views\":12000"))
        assertEquals("2026-01-01/2026-01-31", gateway.lastDates)
        assertEquals(listOf("analytics"), gateway.calls)
    }

    @Test fun videosArePagedAndPageSizeIsPassedToGateway() = runBlocking {
        val gateway = FakeGateway()
        val result = YouTubeAccountSpecialistSkill(gateway).execute(
            task("""{"operation":"list_videos","page_size":10,"page_token":"cursor-1"}""")
        ).getOrThrow()
        assertTrue(result.contains("Latest documentary"))
        assertTrue(result.contains("next-page"))
        assertEquals(10, gateway.lastPageSize)
        assertEquals(listOf("list_videos"), gateway.calls)
    }

    @Test fun commentsRequireAnExactVideoIdAndAreFetchedFromGateway() = runBlocking {
        val gateway = FakeGateway()
        val result = YouTubeAccountSpecialistSkill(gateway).execute(
            task("""{"operation":"list_comments","video_id":"video-123","page_size":5}""")
        ).getOrThrow()
        assertTrue(result.contains("Great video"))
        assertEquals("video-123", gateway.lastVideoId)
        assertEquals(5, gateway.lastPageSize)
    }

    @Test fun playlistsUseReadOnlyGateway() = runBlocking {
        val gateway = FakeGateway()
        val result = YouTubeAccountSpecialistSkill(gateway).execute(
            task("""{"operation":"list_playlists"}""")
        ).getOrThrow()
        assertTrue(result.contains("Space"))
        assertEquals(listOf("list_playlists"), gateway.calls)
    }

    @Test fun missingOAuthCapabilityFailsClosed() = runBlocking {
        val gateway = FakeGateway(emptySet())
        val result = YouTubeAccountSpecialistSkill(gateway).execute(task("""{"operation":"channel_profile"}"""))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("not granted"))
    }

    @Test fun writeOperationsAndUnknownFieldsAreRejected() = runBlocking {
        val gateway = FakeGateway()
        assertTrue(YouTubeAccountSpecialistSkill(gateway).execute(
            task("""{"operation":"delete_channel"}""")
        ).isFailure)
        assertTrue(YouTubeAccountSpecialistSkill(gateway).execute(
            task("""{"operation":"channel_profile","shell":"rm -rf"}""")
        ).isFailure)
        assertTrue(gateway.calls.isEmpty())
    }

    @Test fun invalidDatesAndOversizedPagesAreRejectedBeforeExecution() = runBlocking {
        val gateway = FakeGateway()
        assertTrue(YouTubeAccountSpecialistSkill(gateway).execute(
            task("""{"operation":"analytics","start_date":"2026-02-01","end_date":"2026-01-01"}""")
        ).isFailure)
        assertTrue(YouTubeAccountSpecialistSkill(gateway).execute(
            task("""{"operation":"list_videos","page_size":51}""")
        ).isFailure)
        assertTrue(gateway.calls.isEmpty())
    }

    @Test fun cancellationPropagates() = runBlocking {
        val gateway = object : YouTubeAccountReadGateway by FakeGateway() {
            override suspend fun channelProfile(): CreatorYouTubeChannelProfile {
                throw CancellationException("owner cancelled")
            }
        }
        try {
            YouTubeAccountSpecialistSkill(gateway).execute(task("""{"operation":"channel_profile"}"""))
            fail("Cancellation must propagate.")
        } catch (cancelled: CancellationException) {
            assertEquals("owner cancelled", cancelled.message)
        }
    }
}
