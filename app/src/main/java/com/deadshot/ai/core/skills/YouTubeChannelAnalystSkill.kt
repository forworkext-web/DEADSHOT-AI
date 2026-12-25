package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.workflow.CreatorYouTubeAnalyticsSnapshot
import com.deadshot.ai.core.workflow.CreatorYouTubeCapability
import com.deadshot.ai.core.workflow.YouTubeAnalyticsReadGateway
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Read-only strategist backed only by the connected owner's YouTube APIs. */
class YouTubeChannelAnalystSkill(
    private val gateway: YouTubeAnalyticsReadGateway
) : DeadshotSkill {
    override val id = "youtube_channel_analyst"
    override val displayName = "YouTube Channel & Analytics Strategist"
    override val actionKind = ActionKind.READ_CONNECTED_ACCOUNT

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match YouTube Channel Analyst." }
        require(task.instruction.length in 1..MAX_COMMAND_CHARS) { "Analytics command is empty or too large." }
        val command = JSONObject(task.instruction.trim())
        val keys = command.keys().asSequence().toSet()
        val operation = command.optString("operation")
        require(keys.containsAll(setOf("operation", "start_date", "end_date")) &&
            keys.all { it in setOf("operation", "start_date", "end_date", "topic") } &&
            operation in setOf("channel_report", "topic_market_scan")) {
            "Expected operation, start_date and end_date, with optional topic; operation must be channel_report or topic_market_scan."
        }
        val topic = command.optString("topic").trim().takeIf { it.isNotBlank() }
        if (operation == "topic_market_scan") {
            require(topic != null && topic.length in 2..180) {
                "topic_market_scan requires a topic between 2 and 180 characters."
            }
        }
        val start = LocalDate.parse(command.getString("start_date"))
        val end = LocalDate.parse(command.getString("end_date"))
        require(!end.isBefore(start)) { "end_date must be on or after start_date." }
        require(ChronoUnit.DAYS.between(start, end) <= MAX_RANGE_DAYS) {
            "Analytics range cannot exceed $MAX_RANGE_DAYS days."
        }

        val capabilities = gateway.grantedCapabilities()
        val required = setOf(
            CreatorYouTubeCapability.READ_CHANNEL,
            CreatorYouTubeCapability.READ_ANALYTICS,
            CreatorYouTubeCapability.READ_VIDEOS
        )
        require(capabilities.containsAll(required)) {
            "The connected YouTube account must grant channel, analytics and video read scopes. No data was requested."
        }

        val profile = gateway.channelProfile()
        require(profile.channelId.isNotBlank() && profile.title.isNotBlank()) {
            "YouTube returned an incomplete connected-channel identity."
        }
        val metrics = gateway.analytics(start.toString(), end.toString())
        validateMetrics(metrics)
        val page = gateway.listVideos(MAX_VIDEO_SAMPLE)
        require(page.items.size <= MAX_VIDEO_SAMPLE) { "The YouTube gateway exceeded the bounded video sample." }
        require(page.items.all {
            (it.viewCount == null || it.viewCount >= 0L) &&
                (it.likeCount == null || it.likeCount >= 0L) &&
                (it.commentCount == null || it.commentCount >= 0L)
        }) { "YouTube returned a negative video metric; the report was blocked." }

        val marketPage = topic?.let { gateway.searchPublicVideos(it, MAX_PUBLIC_SEARCH_SAMPLE) }
        if (marketPage != null) {
            require(marketPage.items.size <= MAX_PUBLIC_SEARCH_SAMPLE) {
                "The YouTube gateway exceeded the bounded public competitor sample."
            }
            require(marketPage.items.all {
                it.videoId.isNotBlank() && it.channelId.isNotBlank() && it.channelTitle.isNotBlank() &&
                    it.title.isNotBlank() &&
                    (it.viewCount == null || it.viewCount >= 0L) &&
                    (it.likeCount == null || it.likeCount >= 0L) &&
                    (it.commentCount == null || it.commentCount >= 0L)
            }) { "YouTube public search returned invalid competitor metrics." }
        }

        val viewSum = page.items.mapNotNull { it.viewCount }
            .fold(0L) { sum, value -> Math.addExact(sum, value) }
        val engagementSum = page.items.fold(0L) { sum, video ->
            Math.addExact(sum, Math.addExact(video.likeCount ?: 0L, video.commentCount ?: 0L))
        }
        val views = page.items.mapNotNull { it.viewCount }
        val averageViews = views.takeIf { it.isNotEmpty() }?.average()
        val engagementRate = if (viewSum > 0L) engagementSum.toDouble() / viewSum * 100.0 else null
        val netSubscribers = Math.subtractExact(metrics.subscribersGained, metrics.subscribersLost)

        val topVideos = JSONArray()
        page.items.sortedByDescending { it.viewCount ?: -1L }.take(10).forEach { video ->
            topVideos.put(JSONObject()
                .put("video_id", video.videoId)
                .put("title", video.title)
                .put("published_at", video.publishedAt ?: JSONObject.NULL)
                .put("views", video.viewCount ?: JSONObject.NULL)
                .put("likes", video.likeCount ?: JSONObject.NULL)
                .put("comments", video.commentCount ?: JSONObject.NULL))
        }

        val report = JSONObject()
            .put("report_type", "youtube_connected_owner_channel_analytics")
            .put("schema_version", 1)
            .put("channel", JSONObject()
                .put("channel_id", profile.channelId)
                .put("title", profile.title)
                .put("subscriber_count", profile.subscriberCount ?: JSONObject.NULL)
                .put("video_count", profile.videoCount ?: JSONObject.NULL)
                .put("view_count", profile.viewCount ?: JSONObject.NULL))
            .put("period", JSONObject().put("start_date", start.toString()).put("end_date", end.toString()))
            .put("source", "Connected owner's YouTube Data API v3 and Analytics API v2")
            .put("metrics", JSONObject()
                .put("views", metrics.views)
                .put("estimated_minutes_watched", metrics.estimatedMinutesWatched)
                .put("average_view_duration_seconds", metrics.averageViewDurationSeconds)
                .put("average_view_percentage", metrics.averageViewPercentage)
                .put("subscribers_gained", metrics.subscribersGained)
                .put("subscribers_lost", metrics.subscribersLost)
                .put("net_subscribers", netSubscribers)
                .put("fetched_at_epoch_ms", metrics.fetchedAtEpochMillis))
            .put("top_videos", topVideos)
            .put("topic_market_scan", marketPage?.let { page ->
                val items = JSONArray()
                page.items.sortedByDescending { it.viewCount ?: -1L }.forEach { video ->
                    items.put(JSONObject()
                        .put("video_id", video.videoId)
                        .put("channel_id", video.channelId)
                        .put("channel_title", video.channelTitle)
                        .put("title", video.title)
                        .put("published_at", video.publishedAt ?: JSONObject.NULL)
                        .put("views", video.viewCount ?: JSONObject.NULL)
                        .put("likes", video.likeCount ?: JSONObject.NULL)
                        .put("comments", video.commentCount ?: JSONObject.NULL))
                }
                JSONObject()
                    .put("query", topic)
                    .put("source", "YouTube Data API v3 public search")
                    .put("sample_size", page.items.size)
                    .put("api_total_results", page.totalResults ?: JSONObject.NULL)
                    .put("has_more_pages", !page.nextPageToken.isNullOrBlank())
                    .put("videos", items)
                    .put("limitation", "Public topic search sample only; it is not private competitor analytics or a complete market census.")
            } ?: JSONObject.NULL)
            .put("recent_video_sample", JSONObject()
                .put("sample_size", page.items.size)
                .put("api_total_results", page.totalResults ?: JSONObject.NULL)
                .put("has_more_pages", !page.nextPageToken.isNullOrBlank())
                .put("sample_view_sum", viewSum)
                .put("sample_average_views", averageViews ?: JSONObject.NULL)
                .put("sample_likes_and_comments_per_view_percent", engagementRate ?: JSONObject.NULL))
            .put("insights", buildInsights(metrics, engagementRate, averageViews, page.items.size))
            .put("limitations", JSONArray(listOf(
                "Connected-owner analytics are private to the owner; public topic search is a bounded public-video sample and does not expose private competitor analytics.",
                "The recent-video sample is limited to the first $MAX_VIDEO_SAMPLE API results.",
                "Likes plus comments divided by sampled views is a descriptive proxy, not YouTube's official engagement metric.",
                "Recommendations are hypotheses; causal impact requires controlled experiments.",
                "This tool is read-only. Publishing, metadata edits, comment replies and moderation require separate owner-approved actions."
            )))
        Result.success("[LIVE YOUTUBE CHANNEL ANALYTICS — READ ONLY]\n" + report.toString())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun validateMetrics(metrics: CreatorYouTubeAnalyticsSnapshot) {
        require(metrics.views >= 0L && metrics.subscribersGained >= 0L && metrics.subscribersLost >= 0L) {
            "YouTube returned a negative channel metric."
        }
        require(metrics.estimatedMinutesWatched.isFinite() && metrics.estimatedMinutesWatched >= 0.0 &&
            metrics.averageViewDurationSeconds.isFinite() && metrics.averageViewDurationSeconds >= 0.0 &&
            metrics.averageViewPercentage.isFinite() && metrics.averageViewPercentage >= 0.0) {
            "YouTube returned an invalid analytics value."
        }
    }

    private fun buildInsights(
        metrics: CreatorYouTubeAnalyticsSnapshot,
        engagementRate: Double?,
        averageViews: Double?,
        sampleSize: Int
    ): JSONArray = JSONArray().apply {
        if (metrics.averageViewPercentage > 0.0) put(JSONObject()
            .put("type", "retention_baseline")
            .put("observation", "API-reported average view percentage is " +
                String.format(Locale.US, "%.1f%%", metrics.averageViewPercentage))
            .put("hypothesis", "Compare first-30-second retention and chapter drop-offs across future uploads before changing intro structure."))
        if (engagementRate != null && engagementRate.isFinite()) put(JSONObject()
            .put("type", "sample_engagement")
            .put("observation", "Likes plus comments were " +
                String.format(Locale.US, "%.2f%%", engagementRate) +
                " of sampled views across $sampleSize videos.")
            .put("hypothesis", "Test one specific viewer question in the closing segment and compare comment rate on a matched-format upload."))
        if (averageViews != null && averageViews.isFinite()) put(JSONObject()
            .put("type", "recent_video_baseline")
            .put("observation", "The sampled recent videos averaged " +
                String.format(Locale.US, "%.0f", averageViews) + " views.")
            .put("hypothesis", "Compare topic, publication age and format before interpreting outliers."))
        if (length() == 0) put(JSONObject()
            .put("type", "insufficient_data")
            .put("observation", "The API returned insufficient positive metrics for a meaningful baseline.")
            .put("hypothesis", "Reconnect with the required read scopes or choose a different date range."))
    }

    private companion object {
        const val MAX_COMMAND_CHARS = 1_000
        const val MAX_RANGE_DAYS = 365
        const val MAX_VIDEO_SAMPLE = 50
        const val MAX_PUBLIC_SEARCH_SAMPLE = 10
    }
}
