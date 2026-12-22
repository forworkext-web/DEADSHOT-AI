package com.deadshot.ai.core.workflow

/**
 * Least-privilege read boundary for the connected YouTube account.
 * Mutating YouTube methods intentionally do not appear in this interface.
 */
interface YouTubeAccountReadGateway {
    suspend fun grantedCapabilities(): Set<CreatorYouTubeCapability>
    suspend fun channelProfile(): CreatorYouTubeChannelProfile
    suspend fun analytics(startDate: String, endDate: String): CreatorYouTubeAnalyticsSnapshot
    suspend fun listVideos(pageToken: String?, pageSize: Int): CreatorYouTubePage<CreatorYouTubeVideoSummary>
    suspend fun listComments(videoId: String, pageToken: String?, pageSize: Int): CreatorYouTubePage<CreatorYouTubeComment>
    suspend fun listPlaylists(pageToken: String?, pageSize: Int): CreatorYouTubePage<CreatorYouTubePlaylistSummary>
}

/** Bridges the account specialist to the existing OAuth-backed YouTube Data/Analytics API client. */
class CreatorYouTubeAccountReadGateway(
    private val manager: CreatorYouTubeChannelManager
) : YouTubeAccountReadGateway {
    override suspend fun grantedCapabilities(): Set<CreatorYouTubeCapability> =
        manager.grantedCapabilities()

    override suspend fun channelProfile(): CreatorYouTubeChannelProfile {
        requireCapability(CreatorYouTubeCapability.READ_CHANNEL)
        return manager.channelProfile()
    }

    override suspend fun analytics(startDate: String, endDate: String): CreatorYouTubeAnalyticsSnapshot {
        requireCapability(CreatorYouTubeCapability.READ_ANALYTICS)
        return manager.analytics(startDate, endDate)
    }

    override suspend fun listVideos(pageToken: String?, pageSize: Int): CreatorYouTubePage<CreatorYouTubeVideoSummary> {
        requireCapability(CreatorYouTubeCapability.READ_VIDEOS)
        return manager.listVideos(pageToken, pageSize)
    }

    override suspend fun listComments(
        videoId: String,
        pageToken: String?,
        pageSize: Int
    ): CreatorYouTubePage<CreatorYouTubeComment> {
        requireCapability(CreatorYouTubeCapability.READ_COMMENTS)
        return manager.listComments(videoId, pageToken, pageSize)
    }

    override suspend fun listPlaylists(
        pageToken: String?,
        pageSize: Int
    ): CreatorYouTubePage<CreatorYouTubePlaylistSummary> {
        requireCapability(CreatorYouTubeCapability.READ_PLAYLISTS)
        return manager.listPlaylists(pageToken, pageSize)
    }

    private suspend fun requireCapability(capability: CreatorYouTubeCapability) {
        val granted = manager.grantedCapabilities()
        check(capability in granted) {
            "The connected YouTube account has not granted $capability. Reconnect with the minimum read-only scope required for this operation."
        }
    }
}
