package com.deadshot.ai.core.workflow

/**
 * Least-privilege read boundary for Qwen's connected-channel analyst.
 * Mutation methods are intentionally absent from this interface.
 */
interface YouTubeAnalyticsReadGateway {
    suspend fun grantedCapabilities(): Set<CreatorYouTubeCapability>
    suspend fun channelProfile(): CreatorYouTubeChannelProfile
    suspend fun analytics(startDate: String, endDate: String): CreatorYouTubeAnalyticsSnapshot
    suspend fun listVideos(pageSize: Int): CreatorYouTubePage<CreatorYouTubeVideoSummary>
    suspend fun searchPublicVideos(query: String, pageSize: Int): CreatorYouTubePage<CreatorYouTubePublicVideoSummary> =
        CreatorYouTubePage(emptyList(), null, 0)
}

/** Adapts the existing OAuth-backed manager without exposing its mutation methods. */
class CreatorYouTubeAnalyticsReadGateway(
    private val manager: CreatorYouTubeChannelManager
) : YouTubeAnalyticsReadGateway {
    override suspend fun grantedCapabilities(): Set<CreatorYouTubeCapability> = manager.grantedCapabilities()
    override suspend fun channelProfile(): CreatorYouTubeChannelProfile = manager.channelProfile()
    override suspend fun analytics(startDate: String, endDate: String): CreatorYouTubeAnalyticsSnapshot =
        manager.analytics(startDate, endDate)
    override suspend fun listVideos(pageSize: Int): CreatorYouTubePage<CreatorYouTubeVideoSummary> =
        manager.listVideos(pageToken = null, pageSize = pageSize)
    override suspend fun searchPublicVideos(
        query: String,
        pageSize: Int
    ): CreatorYouTubePage<CreatorYouTubePublicVideoSummary> =
        manager.searchPublicVideos(query, pageSize)
}
