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
        val approvals = mutableListOf<CreatorYouTubeChannelActionApproval>()

        override suspend fun replyToComment(commentId: String, text: String, approval: CreatorYouTubeChannelActionApproval): String {
            calls += "reply:$commentId:$text"
            replyApproval = approval
            approvals += approval
            return "reply-1"
        }
        override suspend fun deleteComment(commentId: String, approval: CreatorYouTubeChannelActionApproval) { calls += "delete:$commentId"; approvals += approval }
        override suspend fun holdComment(commentId: String, approval: CreatorYouTubeChannelActionApproval) { calls += "hold:$commentId"; approvals += approval }
        override suspend fun markCommentAsSpam(commentId: String, approval: CreatorYouTubeChannelActionApproval) { calls += "spam:$commentId"; approvals += approval }
        override suspend fun updateVideoMetadata(videoId: String, metadata: CreatorYouTubeMetadata, approval: CreatorYouTubeChannelActionApproval) { calls += "metadata:$videoId"; approvals += approval }
        override suspend fun changeVideoVisibility(videoId: String, visibility: CreatorYouTubeVisibility, approval: CreatorYouTubeChannelActionApproval) { calls += "visibility:$videoId:$visibility"; approvals += approval }
        override suspend fun scheduleVideo(videoId: String, publishAtIso8601: String, approval: CreatorYouTubeChannelActionApproval) { calls += "schedule:$videoId"; approvals += approval }
        override suspend fun createPlaylist(title: String, description: String, approval: CreatorYouTubeChannelActionApproval): String { calls += "create_playlist:$title"; approvals += approval; return "playlist-new" }
        override suspend fun updatePlaylist(playlistId: String, title: String, description: String, visibility: CreatorYouTubeVisibility, approval: CreatorYouTubeChannelActionApproval) { calls += "update_playlist:$playlistId"; approvals += approval }
        override suspend fun deletePlaylist(playlistId: String, approval: CreatorYouTubeChannelActionApproval) { calls += "delete_playlist:$playlistId"; approvals += approval }
        override suspend fun addVideoToPlaylist(playlistId: String, videoId: String, approval: CreatorYouTubeChannelActionApproval) { calls += "add_video:$playlistId:$videoId"; approvals += approval }
        override suspend fun removeVideoFromPlaylist(playlistItemId: String, approval: CreatorYouTubeChannelActionApproval) { calls += "remove_video:$playlistItemId"; approvals += approval }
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

    private suspend fun runApprovedMutation(
        command: String,
        actionGateway: FakeActionGateway = FakeActionGateway()
    ): Pair<com.deadshot.ai.core.brain.BrainTaskResult, FakeActionGateway> {
        val registry = com.deadshot.ai.core.skills.SkillRegistry().apply {
            register(YouTubeAccountSpecialistSkill(FakeGateway(), actionGateway) { 1_000L })
        }
        val result = TaskOrchestrator(registry) { 1_000L }.execute(
            BrainTask(
                id = "account-mutation01",
                instruction = command,
                skillId = "youtube_account_specialist",
                actionKind = ActionKind.CREATE_LOCAL_DRAFT
            ),
            ownerApproved = true
        )
        return result to actionGateway
    }

    private val validMetadataJson = """
        {
          "title":"A new science video",
          "description":"A carefully researched documentary.",
          "hashtags":["#science"],
          "tags":["science","space"],
          "chapters":[],
          "key_points":["Evidence-led explanation"],
          "category_id":"28",
          "language":"en",
          "made_for_kids":false
        }
    """.trimIndent()

    @Test fun deleteCommentRunsOnlyAfterItsOwnOwnerApproval() = runBlocking {
        val (result, gateway) = runApprovedMutation("""{"operation":"delete_comment","comment_id":"comment-123"}""")
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(listOf("delete:comment-123"), gateway.calls)
        assertEquals(CreatorYouTubeActionKind.DELETE_COMMENT, gateway.approvals.single().action)
    }

    @Test fun holdCommentUsesTheModerationActionAndApprovalReceipt() = runBlocking {
        val (result, gateway) = runApprovedMutation("""{"operation":"hold_comment","comment_id":"comment-123"}""")
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(listOf("hold:comment-123"), gateway.calls)
        assertEquals(CreatorYouTubeActionKind.HOLD_COMMENT, gateway.approvals.single().action)
    }

    @Test fun spamCommentUsesTheSeparateSpamActionAndApprovalReceipt() = runBlocking {
        val (result, gateway) = runApprovedMutation("""{"operation":"mark_comment_spam","comment_id":"comment-123"}""")
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(listOf("spam:comment-123"), gateway.calls)
        assertEquals(CreatorYouTubeActionKind.MARK_COMMENT_SPAM, gateway.approvals.single().action)
    }

    @Test fun videoMetadataUpdateBindsTheExactMetadataDigest() = runBlocking {
        val (result, gateway) = runApprovedMutation(
            """{"operation":"update_video_metadata","video_id":"video-123","metadata":$validMetadataJson}"""
        )
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(listOf("metadata:video-123"), gateway.calls)
        assertEquals(CreatorYouTubeActionKind.EDIT_METADATA, gateway.approvals.single().action)
        assertTrue(result.message.contains("metadata_sha256"))
    }

    @Test fun videoVisibilityChangeUsesTheRequestedVisibility() = runBlocking {
        val (result, gateway) = runApprovedMutation(
            """{"operation":"change_video_visibility","video_id":"video-123","visibility":"UNLISTED"}"""
        )
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(listOf("visibility:video-123:UNLISTED"), gateway.calls)
        assertEquals(CreatorYouTubeActionKind.CHANGE_VISIBILITY, gateway.approvals.single().action)
    }

    @Test fun videoSchedulingRequiresAValidUtcTimestampAndApproval() = runBlocking {
        val (result, gateway) = runApprovedMutation(
            """{"operation":"schedule_video","video_id":"video-123","publish_at":"2030-01-01T00:00:00Z"}"""
        )
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(listOf("schedule:video-123"), gateway.calls)
        assertEquals(CreatorYouTubeActionKind.SCHEDULE, gateway.approvals.single().action)
    }

    @Test fun playlistCreationUsesChannelScopedApproval() = runBlocking {
        val (result, gateway) = runApprovedMutation(
            """{"operation":"create_playlist","title":"Space Explained","description":"A space documentary collection"}"""
        )
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(listOf("create_playlist:Space Explained"), gateway.calls)
        assertEquals(CreatorYouTubeActionKind.CREATE_PLAYLIST, gateway.approvals.single().action)
        assertTrue(result.message.contains("playlist-new"))
    }

    @Test fun playlistUpdateUsesExactPlaylistPayloadApproval() = runBlocking {
        val (result, gateway) = runApprovedMutation(
            """{"operation":"update_playlist","playlist_id":"playlist-123","title":"Space Explained","description":"Updated description","visibility":"UNLISTED"}"""
        )
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(listOf("update_playlist:playlist-123"), gateway.calls)
        assertEquals(CreatorYouTubeActionKind.EDIT_PLAYLIST, gateway.approvals.single().action)
    }

    @Test fun playlistDeletionRequiresExplicitOwnerApproval() = runBlocking {
        val (result, gateway) = runApprovedMutation("""{"operation":"delete_playlist","playlist_id":"playlist-123"}""")
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(listOf("delete_playlist:playlist-123"), gateway.calls)
        assertEquals(CreatorYouTubeActionKind.DELETE_PLAYLIST, gateway.approvals.single().action)
    }

    @Test fun addVideoToPlaylistUsesPlaylistScopedApproval() = runBlocking {
        val (result, gateway) = runApprovedMutation(
            """{"operation":"add_video_to_playlist","playlist_id":"playlist-123","video_id":"video-123"}"""
        )
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(listOf("add_video:playlist-123:video-123"), gateway.calls)
        assertEquals(CreatorYouTubeActionKind.ADD_TO_PLAYLIST, gateway.approvals.single().action)
    }

    @Test fun removeVideoFromPlaylistUsesPlaylistItemScopedApproval() = runBlocking {
        val (result, gateway) = runApprovedMutation(
            """{"operation":"remove_video_from_playlist","playlist_item_id":"item-123"}"""
        )
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(listOf("remove_video:item-123"), gateway.calls)
        assertEquals(CreatorYouTubeActionKind.REMOVE_FROM_PLAYLIST, gateway.approvals.single().action)
    }

    @Test fun accountMutationCannotRunWithoutHostMintedOwnerReceipt() = runBlocking {
        val gateway = FakeActionGateway()
        val skill = YouTubeAccountSpecialistSkill(FakeGateway(), gateway) { 1_000L }
        val result = skill.execute(task("""{"operation":"delete_comment","comment_id":"comment-123"}"""))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("owner approval"))
        assertTrue(gateway.calls.isEmpty())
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

    @Test fun everyReadOperationFailsClosedWhenItsSpecificOAuthScopeIsMissing() = runBlocking {
        val cases = listOf(
            """{"operation":"channel_profile"}""",
            """{"operation":"analytics","start_date":"2026-01-01","end_date":"2026-01-31"}""",
            """{"operation":"list_videos"}""",
            """{"operation":"list_comments","video_id":"video-123"}""",
            """{"operation":"list_playlists"}"""
        )
        cases.forEach { command ->
            val gateway = FakeGateway(emptySet())
            val result = YouTubeAccountSpecialistSkill(gateway).execute(task(command))
            assertTrue("Expected missing-scope rejection for $command", result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("not granted"))
            assertTrue("Gateway must not be called for $command", gateway.calls.isEmpty())
        }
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
