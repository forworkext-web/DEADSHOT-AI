package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.skills.YouTubeChannelAnalystSkill
import com.deadshot.ai.core.workflow.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class YouTubeChannelAnalystSkillTest {
    private class FakeGateway(
        var capabilities: Set<CreatorYouTubeCapability> = setOf(
            CreatorYouTubeCapability.READ_CHANNEL,
            CreatorYouTubeCapability.READ_ANALYTICS,
            CreatorYouTubeCapability.READ_VIDEOS
        )
    ) : YouTubeAccountReadGateway {
        var analyticsCalls = 0
        var videoCalls = 0
        override suspend fun grantedCapabilities() = capabilities
        override suspend fun channelProfile() =
            CreatorYouTubeChannelProfile("channel-123", "The Cosmic Lens", "Science", "@cosmic", 1200, 75, 90000, 100L)
        override suspend fun analytics(startDate: String, endDate: String): CreatorYouTubeAnalyticsSnapshot {
            analyticsCalls++
            assertEquals("2026-01-01", startDate)
            assertEquals("2026-01-31", endDate)
            return CreatorYouTubeAnalyticsSnapshot(12000, 850.5, 42.5, 55.2, 80, 4, 200L)
        }
        override suspend fun listVideos(pageToken: String?, pageSize: Int): CreatorYouTubePage<CreatorYouTubeVideoSummary> {
            videoCalls++
            assertNull(pageToken)
            assertEquals(50, pageSize)
            return CreatorYouTubePage(
                listOf(CreatorYouTubeVideoSummary("video-123", "A documentary", "", CreatorYouTubeVisibility.PUBLIC,
                    "2026-01-01T00:00:00Z", null, 1000, 80, 12)),
                null, 1
            )
        }
        override suspend fun listComments(videoId: String, pageToken: String?, pageSize: Int) =
            CreatorYouTubePage<CreatorYouTubeComment>(emptyList(), null, 0)
        override suspend fun listPlaylists(pageToken: String?, pageSize: Int) =
            CreatorYouTubePage<CreatorYouTubePlaylistSummary>(emptyList(), null, 0)
    }

    private fun task(json: String) = BrainTask(
        id = "analyst-test", instruction = json, skillId = "youtube_channel_analyst"
    )

    @Test
    fun buildsLiveReportFromScopedApiMetricsAndVideoSample() = runBlocking {
        val gateway = FakeGateway()
        val result = YouTubeChannelAnalystSkill(gateway).execute(
            task("""{"operation":"channel_report","start_date":"2026-01-01","end_date":"2026-01-31"}""")
        ).getOrThrow()
        val json = JSONObject(result.substringAfter("\n"))
        assertEquals("youtube_channel_analytics", json.getString("report_type"))
        assertEquals("The Cosmic Lens", json.getJSONObject("channel").getString("title"))
        assertEquals(12000L, json.getJSONObject("metrics").getLong("views"))
        assertEquals(76.0, json.getJSONObject("metrics").getLong("net_subscribers").toDouble(), 0.001)
        assertEquals(1, json.getJSONObject("recent_video_sample").getInt("sample_size"))
        assertTrue(json.getJSONObject("recent_video_sample").getDouble("sample_engagement_rate_percent") > 0.0)
        assertEquals(1, gateway.analyticsCalls)
        assertEquals(1, gateway.videoCalls)
    }

    @Test
    fun refusesToInventMetricsWhenAnalyticsScopeIsMissing() = runBlocking {
        val gateway = FakeGateway(setOf(CreatorYouTubeCapability.READ_CHANNEL, CreatorYouTubeCapability.READ_VIDEOS))
        val result = YouTubeChannelAnalystSkill(gateway).execute(
            task("""{"operation":"channel_report","start_date":"2026-01-01","end_date":"2026-01-31"}""")
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("read capabilities"))
        assertEquals(0, gateway.analyticsCalls)
    }

    @Test
    fun rejectsDateRangesOverOneYear() = runBlocking {
        val result = YouTubeChannelAnalystSkill(FakeGateway()).execute(
            task("""{"operation":"channel_report","start_date":"2024-01-01","end_date":"2026-01-01"}""")
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("cannot exceed"))
    }
}
