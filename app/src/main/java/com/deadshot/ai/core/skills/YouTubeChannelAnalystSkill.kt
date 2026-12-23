package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.workflow.CreatorYouTubeCapability
import com.deadshot.ai.core.workflow.YouTubeAccountReadGateway
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Read-only YouTube analytics strategist backed by the connected owner's live API data. */
class YouTubeChannelAnalystSkill(
    private val gateway: YouTubeAccountReadGateway
) : RuntimeSkillAdapter {
    override val id = "youtube_channel_analyst"
    override val displayName = "YouTube Channel & Analytics Strategist"
    override val implementationKind = SkillImplementationKind.YOUTUBE_ACCOUNT_API
    override val isProductionAdapter = true

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match YouTube Channel Analyst." }
        require(task.instruction.length <= MAX_COMMAND_CHARS) { "Analytics request is too large." }
        val command = JSONObject(task.instruction.trim())
        require(command.length() == 3 && command.has("operation") &&
            command.has("start_date") && command.has("end_date") &&
            command.optString("operation") == "channel_report") {
            "Expected a channel_report command with start_date and end_date."
        }
        val start = LocalDate.parse(command.getString("start_date"))
        val end = LocalDate.parse(command.getString("end_date"))
        require(!end.isBefore(start)) { "end_date must be on or after start_date." }
        require(ChronoUnit.DAYS.between(start, end) <= MAX_RANGE_DAYS) {
            "Analytics range cannot exceed $MAX_RANGE_DAYS days."
        }
        val capabilities = gateway.grantedCapabilities()
        require(CreatorYouTubeCapability.READ_CHANNEL in capabilities &&
            CreatorYouTubeCapability.READ_ANALYTICS in capabilities &&
            CreatorYouTubeCapability.READ_VIDEOS in capabilities) {
            "The connected account must grant channel, analytics and video read capabilities."
        }
        val profile = gateway.channelProfile()
        val metrics = gateway.analytics(start.toString(), end.toString())
        val page = gateway.listVideos(null, MAX_VIDEO_SAMPLE)
        val videos = page.items
        val viewSum = videos.mapNotNull { it.viewCount }.sum()
        val engagementSum = videos.sumOf { (it.likeCount ?: 0L) + (it.commentCount ?: 0L) }
        val engagementRate = if (viewSum > 0L) engagementSum.toDouble() / viewSum.toDouble() * 100.0 else null
        val averageViews = videos.mapNotNull { it.viewCount }.takeIf { it.isNotEmpty() }?.average()
        val netSubscribers = metrics.subscribersGained - metrics.subscribersLost
        val report = JSONObject()
            .put("report_type", "youtube_channel_analytics")
            .put("schema_version", 1)
            .put("channel", JSONObject()
                .put("channel_id", profile.channelId)
                .put("title", profile.title)
                .put("subscriber_count", profile.subscriberCount ?: JSONObject.NULL)
                .put("video_count", profile.videoCount ?: JSONObject.NULL))
            .put("period", JSONObject().put("start_date", start.toString()).put("end_date", end.toString()))
            .put("source", "Connected YouTube Data API v3 and Analytics API v2")
            .put("metrics", JSONObject()
                .put("views", metrics.views)
                .put("estimated_minutes_watched", metrics.estimatedMinutesWatched)
                .put("average_view_duration_seconds", metrics.averageViewDurationSeconds)
                .put("average_view_percentage", metrics.averageViewPercentage)
                .put("subscribers_gained", metrics.subscribersGained)
                .put("subscribers_lost", metrics.subscribersLost)
                .put("net_subscribers", netSubscribers)
                .put("fetched_at_epoch_ms", metrics.fetchedAtEpochMillis))
            .put("recent_video_sample", JSONObject()
                .put("sample_size", videos.size)
                .put("api_total_results", page.totalResults ?: JSONObject.NULL)
                .put("has_more_pages", !page.nextPageToken.isNullOrBlank())
                .put("sample_view_sum", viewSum)
                .put("sample_average_views", averageViews ?: JSONObject.NULL)
                .put("sample_engagement_rate_percent", engagementRate ?: JSONObject.NULL))
            .put("insights", buildInsights(metrics, engagementRate, averageViews, videos.size))
            .put("limitations", org.json.JSONArray(listOf(
                "This report uses only the connected owner's channel data; it does not claim competitor analytics.",
                "The recent-video sample is limited to the first $MAX_VIDEO_SAMPLE API results.",
                "Likes plus comments divided by sampled views is a descriptive proxy, not YouTube's official engagement metric.",
                "Recommendations are hypotheses; causal impact requires controlled experiments."
            )))
        Result.success("[LIVE YOUTUBE CHANNEL ANALYTICS — READ ONLY]\n" + report.toString())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun buildInsights(
        metrics: com.deadshot.ai.core.workflow.CreatorYouTubeAnalyticsSnapshot,
        engagementRate: Double?,
        averageViews: Double?,
        sampleSize: Int
    ): org.json.JSONArray = org.json.JSONArray().apply {
        if (metrics.averageViewPercentage > 0.0) {
            put(JSONObject().put("type", "retention_baseline")
                .put("observation", "API-reported average view percentage is " +
                    String.format(java.util.Locale.US, "%.1f%%", metrics.averageViewPercentage))
                .put("hypothesis", "Compare first-30-second retention and chapter drop-offs across future uploads before changing intro structure."))
        }
        if (engagementRate != null) {
            put(JSONObject().put("type", "sample_engagement")
                .put("observation", "Likes plus comments were " +
                    String.format(java.util.Locale.US, "%.2f%%", engagementRate) +
                    " of views across $sampleSize sampled videos.")
                .put("hypothesis", "Test one specific viewer question in the closing segment and compare comment rate on a matched-format upload."))
        }
        if (averageViews != null) {
            put(JSONObject().put("type", "recent_video_baseline")
                .put("observation", "The sampled recent videos averaged " +
                    String.format(java.util.Locale.US, "%.0f", averageViews) + " views.")
                .put("hypothesis", "Compare topic, publication age and format before interpreting outliers."))
        }
        if (length() == 0) put(JSONObject().put("type", "insufficient_data")
            .put("observation", "The API returned insufficient positive metrics for a meaningful baseline.")
            .put("hypothesis", "Reconnect with the required read scopes or widen the date range."))
    }

    private companion object {
        const val MAX_COMMAND_CHARS = 1_000
        const val MAX_RANGE_DAYS = 365
        const val MAX_VIDEO_SAMPLE = 50
    }
}
