package com.deadshot.ai.core.workflow

/**
 * Narrow mutation boundary for the Account Specialist. Every method receives
 * an approval receipt that is revalidated by the API client against the exact
 * action, resource and canonical payload digest.
 */
interface YouTubeAccountActionGateway {
    suspend fun replyToComment(commentId: String, text: String, approval: CreatorYouTubeChannelActionApproval): String
    suspend fun deleteComment(commentId: String, approval: CreatorYouTubeChannelActionApproval)
    suspend fun holdComment(commentId: String, approval: CreatorYouTubeChannelActionApproval)
    suspend fun markCommentAsSpam(commentId: String, approval: CreatorYouTubeChannelActionApproval)
    suspend fun updateVideoMetadata(videoId: String, metadata: CreatorYouTubeMetadata, approval: CreatorYouTubeChannelActionApproval)
    suspend fun changeVideoVisibility(videoId: String, visibility: CreatorYouTubeVisibility, approval: CreatorYouTubeChannelActionApproval)
    suspend fun scheduleVideo(videoId: String, publishAtIso8601: String, approval: CreatorYouTubeChannelActionApproval)
    suspend fun createPlaylist(title: String, description: String, approval: CreatorYouTubeChannelActionApproval): String
    suspend fun updatePlaylist(playlistId: String, title: String, description: String, visibility: CreatorYouTubeVisibility, approval: CreatorYouTubeChannelActionApproval)
    suspend fun deletePlaylist(playlistId: String, approval: CreatorYouTubeChannelActionApproval)
    suspend fun addVideoToPlaylist(playlistId: String, videoId: String, approval: CreatorYouTubeChannelActionApproval)
    suspend fun removeVideoFromPlaylist(playlistItemId: String, approval: CreatorYouTubeChannelActionApproval)
}

/** Enforces the least-privilege OAuth capability before delegating any account mutation. */
class CreatorYouTubeAccountActionGateway(
    private val manager: CreatorYouTubeChannelManager
) : YouTubeAccountActionGateway {
    override suspend fun replyToComment(commentId: String, text: String, approval: CreatorYouTubeChannelActionApproval): String {
        requireCapability(CreatorYouTubeCapability.REPLY_COMMENT)
        return manager.replyToComment(commentId, text, approval)
    }
    override suspend fun deleteComment(commentId: String, approval: CreatorYouTubeChannelActionApproval) {
        requireCapability(CreatorYouTubeCapability.MODERATE_COMMENT)
        manager.deleteComment(commentId, approval)
    }
    override suspend fun holdComment(commentId: String, approval: CreatorYouTubeChannelActionApproval) {
        requireCapability(CreatorYouTubeCapability.MODERATE_COMMENT)
        manager.holdComment(commentId, approval)
    }
    override suspend fun markCommentAsSpam(commentId: String, approval: CreatorYouTubeChannelActionApproval) {
        requireCapability(CreatorYouTubeCapability.MODERATE_COMMENT)
        manager.markCommentAsSpam(commentId, approval)
    }
    override suspend fun updateVideoMetadata(videoId: String, metadata: CreatorYouTubeMetadata, approval: CreatorYouTubeChannelActionApproval) {
        requireCapability(CreatorYouTubeCapability.EDIT_VIDEO)
        manager.updateVideoMetadata(videoId, metadata, approval)
    }
    override suspend fun changeVideoVisibility(videoId: String, visibility: CreatorYouTubeVisibility, approval: CreatorYouTubeChannelActionApproval) {
        requireCapability(CreatorYouTubeCapability.CHANGE_VISIBILITY)
        manager.changeVideoVisibility(videoId, visibility, approval)
    }
    override suspend fun scheduleVideo(videoId: String, publishAtIso8601: String, approval: CreatorYouTubeChannelActionApproval) {
        requireCapability(CreatorYouTubeCapability.SCHEDULE_VIDEO)
        manager.scheduleVideo(videoId, publishAtIso8601, approval)
    }
    override suspend fun createPlaylist(title: String, description: String, approval: CreatorYouTubeChannelActionApproval): String {
        requireCapability(CreatorYouTubeCapability.MANAGE_PLAYLIST)
        return manager.createPlaylist(title, description, approval)
    }
    override suspend fun updatePlaylist(playlistId: String, title: String, description: String, visibility: CreatorYouTubeVisibility, approval: CreatorYouTubeChannelActionApproval) {
        requireCapability(CreatorYouTubeCapability.MANAGE_PLAYLIST)
        manager.updatePlaylist(playlistId, title, description, visibility, approval)
    }
    override suspend fun deletePlaylist(playlistId: String, approval: CreatorYouTubeChannelActionApproval) {
        requireCapability(CreatorYouTubeCapability.MANAGE_PLAYLIST)
        manager.deletePlaylist(playlistId, approval)
    }
    override suspend fun addVideoToPlaylist(playlistId: String, videoId: String, approval: CreatorYouTubeChannelActionApproval) {
        requireCapability(CreatorYouTubeCapability.MANAGE_PLAYLIST)
        manager.addVideoToPlaylist(playlistId, videoId, approval)
    }
    override suspend fun removeVideoFromPlaylist(playlistItemId: String, approval: CreatorYouTubeChannelActionApproval) {
        requireCapability(CreatorYouTubeCapability.MANAGE_PLAYLIST)
        manager.removeVideoFromPlaylist(playlistItemId, approval)
    }

    private suspend fun requireCapability(capability: CreatorYouTubeCapability) {
        check(capability in manager.grantedCapabilities()) {
            "The connected YouTube account has not granted $capability. Reconnect with the minimum scope required for this operation."
        }
    }
}
