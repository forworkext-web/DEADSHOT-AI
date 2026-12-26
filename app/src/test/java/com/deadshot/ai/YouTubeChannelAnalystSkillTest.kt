package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.domain.ActionRiskPolicy
import com.deadshot.ai.core.skills.YouTubeChannelAnalystSkill
import com.deadshot.ai.core.workflow.CreatorYouTubeAnalyticsSnapshot
import com.deadshot.ai.core.workflow.CreatorYouTubeCapability
import com.deadshot.ai.core.workflow.CreatorYouTubeChannelProfile
import com.deadshot.ai.core.workflow.CreatorYouTubePage
import com.deadshot.ai.core.workflow.CreatorYouTubePublicVideoSummary
import com.deadshot.ai.core.workflow.CreatorYouTubeVideoSummary
import com.deadshot.ai.core.workflow.CreatorYouTubeVisibility
import com.deadshot.ai.core.workflow.YouTubeAnalyticsReadGateway
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeChannelAnalystSkillTest {
    @Test
    fun connectedChannelReportUsesOwnerDataAndReadOnlyActionKind() = runBlocking {
        val gateway = FakeGateway()
        val skill = YouTubeChannelAnalystSkill(gateway)
        val result = skill.execute(task())
        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().contains("LIVE YOUTUBE CHANNEL ANALYTICS — READ ONLY"))
        assertTrue(result.getOrThrow().contains("Cosmic Lens"))
        assertTrue(result.getOrThrow().contains("competitor analytics"))
        assertEquals(ActionKind.READ_CONNECTED_ACCOUNT, skill.actionKind)
        assertFalse(ActionRiskPolicy.decision(ActionKind.READ_CONNECTED_ACCOUNT).required)
        assertEquals(3, gateway.readCalls)
    }

    @Test
    fun topicMarketScanUsesBoundedPublicCompetitorSearch() = runBlocking {
        val gateway = FakeGateway()
        val command = """{"operation":"topic_market_scan","start_date":"2026-01-01","end_date":"2026-01-31","topic":"ancient lost civilizations"}"""
        val result = YouTubeChannelAnalystSkill(gateway).execute(task(command))
        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().contains("topic_market_scan"))
        assertTrue(result.getOrThrow().contains("Competitor Channel"))
        assertTrue(result.getOrThrow().contains("public-video sample"))
        assertEquals(1, gateway.publicSearchCalls)
    }

    @Test
    fun missingOAuthReadCapabilitiesBlockBeforeFetchingChannelData() = runBlocking {
        val gateway = FakeGateway(capabilities = setOf(CreatorYouTubeCapability.READ_CHANNEL))
        val result = YouTubeChannelAnalystSkill(gateway).execute(task())
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("read scopes"))
        assertEquals(0, gateway.readCalls)
    }

    @Test
    fun malformedOrOutOfRangeDatesAreRejectedBeforeOAuthReads() = runBlocking {
        val gateway = FakeGateway()
        val invalid = YouTubeChannelAnalystSkill(gateway).execute(
            task("""{"operation":"channel_report","start_date":"2026-01-02","end_date":"2026-01-01"}""")
        )
        val tooWide = YouTubeChannelAnalystSkill(gateway).execute(
            task("""{"operation":"channel_report","start_date":"2024-01-01","end_date":"2026-01-01"}""")
        )
        assertTrue(invalid.isFailure)
        assertTrue(tooWide.isFailure)
        assertEquals(0, gateway.readCalls)
    }

    @Test
    fun arithmeticOverflowAndInvalidApiMetricsFailClosed() = runBlocking {
        val overflow = FakeGateway(videos = listOf(
            video("v1", Long.MAX_VALUE, 0L, 0L),
            video("v2", 1L, 0L, 0L)
        ))
        assertTrue(YouTubeChannelAnalystSkill(overflow).execute(task()).isFailure)
        val invalid = FakeGateway(
            metrics = CreatorYouTubeAnalyticsSnapshot(100, Double.NaN, 0.0, 50.0, 1, 0, 1L)
        )
        assertTrue(YouTubeChannelAnalystSkill(invalid).execute(task()).isFailure)
    }

    private fun task(
        command: String = """{"operation":"channel_report","start_date":"2026-01-01","end_date":"2026-01-31"}"""
    ) = BrainTask(
        id = "youtube-analytics-test",
        instruction = command,
        skillId = "youtube_channel_analyst",
        actionKind = ActionKind.READ_CONNECTED_ACCOUNT
    )

    private fun video(id: String, views: Long?, likes: Long?, comments: Long?) =
        CreatorYouTubeVideoSummary(
            videoId = id,
            title = "Test $id",
            description = "",
            visibility = CreatorYouTubeVisibility.PRIVATE,
            publishedAt = "2026-01-01T00:00:00Z",
            scheduledAt = null,
            viewCount = views,
            likeCount = likes,
            commentCount = comments
        )

    private inner class FakeGateway(
        private val capabilities: Set<CreatorYouTubeCapability> = setOf(
            CreatorYouTubeCapability.READ_CHANNEL,
            CreatorYouTubeCapability.READ_ANALYTICS,
            CreatorYouTubeCapability.READ_VIDEOS
        ),
        private val metrics: CreatorYouTubeAnalyticsSnapshot = CreatorYouTubeAnalyticsSnapshot(
            views = 1_000,
            estimatedMinutesWatched = 600.0,
            averageViewDurationSeconds = 36.0,
            averageViewPercentage = 48.0,
            subscribersGained = 20,
            subscribersLost = 3,
            fetchedAtEpochMillis = 1_767_000_000_000L
        ),
        private val videos: List<CreatorYouTubeVideoSummary> = listOf(
            video("v1", 800, 40, 8),
            video("v2", 400, 20, 4)
        )
    ) : YouTubeAnalyticsReadGateway {
        var readCalls = 0
            private set
        var publicSearchCalls = 0
            private set

        override suspend fun grantedCapabilities() = capabilities

        override suspend fun channelProfile(): CreatorYouTubeChannelProfile {
            readCalls++
            return CreatorYouTubeChannelProfile(
                channelId = "UC-cosmic-lens",
                title = "Cosmic Lens",
                description = "",
                customUrl = null,
                subscriberCount = 10_000,
                videoCount = 25,
                viewCount = 900_000,
                fetchedAtEpochMillis = 1_767_000_000_000L
            )
        }

        override suspend fun analytics(startDate: String, endDate: String): CreatorYouTubeAnalyticsSnapshot {
            readCalls++
            return metrics
        }

        override suspend fun listVideos(pageSize: Int): CreatorYouTubePage<CreatorYouTubeVideoSummary> {
            readCalls++
            return CreatorYouTubePage(videos.take(pageSize), null, videos.size.toLong())
        }

        override suspend fun searchPublicVideos(
            query: String,
            pageSize: Int
        ): CreatorYouTubePage<CreatorYouTubePublicVideoSummary> {
            publicSearchCalls++
            assertEquals("ancient lost civilizations", query)
            return CreatorYouTubePage(
                listOf(CreatorYouTubePublicVideoSummary(
                    videoId = "public-video-1",
                    channelId = "UC-competitor",
                    channelTitle = "Competitor Channel",
                    title = "The Hidden History",
                    publishedAt = "2026-01-05T00:00:00Z",
                    viewCount = 12_000,
                    likeCount = 800,
                    commentCount = 95
                )).take(pageSize),
                null,
                1L
            )
        }
    }
}
