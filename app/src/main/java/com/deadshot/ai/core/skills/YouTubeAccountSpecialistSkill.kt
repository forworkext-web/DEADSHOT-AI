package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.workflow.CreatorYouTubeActionKind
import com.deadshot.ai.core.workflow.CreatorYouTubeChannelActionApproval
import com.deadshot.ai.core.workflow.CreatorYouTubeChapter
import com.deadshot.ai.core.workflow.CreatorYouTubeMetadata
import com.deadshot.ai.core.workflow.sha256
import com.deadshot.ai.core.workflow.CreatorYouTubeVisibility
import com.deadshot.ai.core.workflow.CreatorYouTubeAnalyticsSnapshot
import com.deadshot.ai.core.workflow.CreatorYouTubeComment
import com.deadshot.ai.core.workflow.CreatorYouTubePage
import com.deadshot.ai.core.workflow.CreatorYouTubePlaylistSummary
import com.deadshot.ai.core.workflow.CreatorYouTubeVideoSummary
import com.deadshot.ai.core.workflow.YouTubeAccountReadGateway
import com.deadshot.ai.core.workflow.CreatorYouTubeCapability
import com.deadshot.ai.core.workflow.YouTubeAccountActionGateway
import com.deadshot.ai.core.brain.TaskOwnerApprovalReceipt
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.LocalDate

/**
 * OAuth-backed YouTube Account Specialist. Reads use the least-privilege
 * read gateway; every mutation requires a fresh host-issued receipt bound to
 * the exact complete task instruction and then an API-level action/payload hash.
 *
 * The command is strict JSON. It cannot provide URLs, shell commands, file paths
 * or arbitrary code to the account adapter.
 */
class YouTubeAccountSpecialistSkill(
    private val gateway: YouTubeAccountReadGateway,
    private val actions: YouTubeAccountActionGateway? = null,
    private val now: () -> Long = System::currentTimeMillis
) : RuntimeSkillAdapter {
    override val implementationKind = SkillImplementationKind.YOUTUBE_ACCOUNT_API
    override val isProductionAdapter: Boolean = true
    override val id: String = "youtube_account_specialist"
    override val displayName: String = "YouTube Account Specialist"

    override fun requiresOwnerApproval(task: BrainTask): Boolean =
        operationOf(task) in MUTATING_OPERATIONS

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match the YouTube account specialist." }
        require(task.instruction.isNotBlank() && task.instruction.length <= MAX_COMMAND_CHARS) {
            "YouTube account command is empty or too large."
        }
        val command = JSONObject(extractCommandPayload(task.instruction))
        val operation = command.optString("operation").trim()
        val isReadOnly = operation !in MUTATING_OPERATIONS
        val data = when (operation) {
            "capabilities" -> {
                requireKeys(command, setOf("operation"), setOf("operation"))
                JSONObject().put("granted", JSONArray(gateway.grantedCapabilities().map { it.name }.sorted()))
            }
            "channel_profile" -> {
                requireKeys(command, setOf("operation"), setOf("operation"))
                requireCapability(CreatorYouTubeCapability.READ_CHANNEL)
                profileJson(gateway.channelProfile())
            }
            "analytics" -> {
                requireKeys(command, setOf("operation", "start_date", "end_date"),
                    setOf("operation", "start_date", "end_date"))
                requireCapability(CreatorYouTubeCapability.READ_ANALYTICS)
                val start = validDate(command.optString("start_date"), "start_date")
                val end = validDate(command.optString("end_date"), "end_date")
                require(!end.isBefore(start)) { "end_date must be on or after start_date." }
                analyticsJson(gateway.analytics(start.toString(), end.toString()))
            }
            "list_videos" -> {
                requireKeys(command, setOf("operation", "page_size", "page_token"), setOf("operation"))
                requireCapability(CreatorYouTubeCapability.READ_VIDEOS)
                pageJson(gateway.listVideos(pageToken(command), pageSize(command, 25)), ::videoJson)
            }
            "list_comments" -> {
                requireKeys(command, setOf("operation", "video_id", "page_size", "page_token"),
                    setOf("operation", "video_id"))
                requireCapability(CreatorYouTubeCapability.READ_COMMENTS)
                val videoId = validResourceId(command.optString("video_id"), "video_id")
                pageJson(gateway.listComments(videoId, pageToken(command), pageSize(command, 50)), ::commentJson)
            }
            "list_playlists" -> {
                requireKeys(command, setOf("operation", "page_size", "page_token"), setOf("operation"))
                requireCapability(CreatorYouTubeCapability.READ_PLAYLISTS)
                pageJson(gateway.listPlaylists(pageToken(command), pageSize(command, 25)), ::playlistJson)
            }

            "reply_comment" -> {
                requireKeys(command, setOf("operation", "comment_id", "text"), setOf("operation", "comment_id", "text"))
                val id = validResourceId(command.optString("comment_id"), "comment_id")
                val reply = command.optString("text").trim()
                require(reply.isNotBlank() && reply.length <= 5_000) { "Comment reply must contain 1–5,000 characters." }
                val approval = actionApproval(task, CreatorYouTubeActionKind.REPLY_COMMENT, id, sha(reply))
                JSONObject().put("reply_id", requireActions().replyToComment(id, reply, approval))
            }
            "delete_comment" -> {
                requireKeys(command, setOf("operation", "comment_id"), setOf("operation", "comment_id"))
                val id = validResourceId(command.optString("comment_id"), "comment_id")
                val approval = actionApproval(task, CreatorYouTubeActionKind.DELETE_COMMENT, id, sha("delete:$id"))
                requireActions().deleteComment(id, approval)
                JSONObject().put("completed", true)
            }
            "hold_comment" -> {
                requireKeys(command, setOf("operation", "comment_id"), setOf("operation", "comment_id"))
                val id = validResourceId(command.optString("comment_id"), "comment_id")
                val approval = actionApproval(task, CreatorYouTubeActionKind.HOLD_COMMENT, id, sha("hold:$id"))
                requireActions().holdComment(id, approval)
                JSONObject().put("completed", true)
            }
            "mark_comment_spam" -> {
                requireKeys(command, setOf("operation", "comment_id"), setOf("operation", "comment_id"))
                val id = validResourceId(command.optString("comment_id"), "comment_id")
                val approval = actionApproval(task, CreatorYouTubeActionKind.MARK_COMMENT_SPAM, id, sha("spam:$id"))
                requireActions().markCommentAsSpam(id, approval)
                JSONObject().put("completed", true)
            }
            "update_video_metadata" -> {
                requireKeys(command, setOf("operation", "video_id", "metadata"), setOf("operation", "video_id", "metadata"))
                val id = validResourceId(command.optString("video_id"), "video_id")
                val metadata = metadata(command.getJSONObject("metadata"))
                val approval = actionApproval(task, CreatorYouTubeActionKind.EDIT_METADATA, id, metadata.sha256())
                requireActions().updateVideoMetadata(id, metadata, approval)
                JSONObject().put("completed", true).put("metadata_sha256", metadata.sha256())
            }
            "change_video_visibility" -> {
                requireKeys(command, setOf("operation", "video_id", "visibility"), setOf("operation", "video_id", "visibility"))
                val id = validResourceId(command.optString("video_id"), "video_id")
                val visibility = visibility(command.optString("visibility"))
                val approval = actionApproval(task, CreatorYouTubeActionKind.CHANGE_VISIBILITY, id, sha("visibility:$visibility"))
                requireActions().changeVideoVisibility(id, visibility, approval)
                JSONObject().put("completed", true).put("visibility", visibility.name)
            }
            "schedule_video" -> {
                requireKeys(command, setOf("operation", "video_id", "publish_at"), setOf("operation", "video_id", "publish_at"))
                val id = validResourceId(command.optString("video_id"), "video_id")
                val publishAt = command.optString("publish_at").trim()
                require(runCatching { java.time.Instant.parse(publishAt) }.isSuccess) {
                    "publish_at must be a valid UTC ISO-8601 timestamp ending in Z."
                }
                val approval = actionApproval(task, CreatorYouTubeActionKind.SCHEDULE, id, sha("schedule:$publishAt"))
                requireActions().scheduleVideo(id, publishAt, approval)
                JSONObject().put("completed", true).put("publish_at", publishAt)
            }
            "create_playlist" -> {
                requireKeys(command, setOf("operation", "title", "description"), setOf("operation", "title", "description"))
                val title = command.optString("title").trim()
                val description = command.optString("description").trim()
                require(title.isNotBlank() && title.length <= 150) { "Playlist title must contain 1–150 characters." }
                val approval = actionApproval(task, CreatorYouTubeActionKind.CREATE_PLAYLIST, "channel", sha("playlist:$title:$description"))
                JSONObject().put("playlist_id", requireActions().createPlaylist(title, description, approval))
            }
            "update_playlist" -> {
                requireKeys(command, setOf("operation", "playlist_id", "title", "description", "visibility"),
                    setOf("operation", "playlist_id", "title", "description", "visibility"))
                val id = validResourceId(command.optString("playlist_id"), "playlist_id")
                val title = command.optString("title").trim()
                val description = command.optString("description").trim()
                val visibility = visibility(command.optString("visibility"))
                require(title.isNotBlank() && title.length <= 150) { "Playlist title must contain 1–150 characters." }
                val approval = actionApproval(task, CreatorYouTubeActionKind.EDIT_PLAYLIST, id, sha("playlist-edit:$title:$description:$visibility"))
                requireActions().updatePlaylist(id, title, description, visibility, approval)
                JSONObject().put("completed", true)
            }
            "delete_playlist" -> {
                requireKeys(command, setOf("operation", "playlist_id"), setOf("operation", "playlist_id"))
                val id = validResourceId(command.optString("playlist_id"), "playlist_id")
                val approval = actionApproval(task, CreatorYouTubeActionKind.DELETE_PLAYLIST, id, sha("playlist-delete:$id"))
                requireActions().deletePlaylist(id, approval)
                JSONObject().put("completed", true)
            }
            "add_video_to_playlist" -> {
                requireKeys(command, setOf("operation", "playlist_id", "video_id"), setOf("operation", "playlist_id", "video_id"))
                val playlistId = validResourceId(command.optString("playlist_id"), "playlist_id")
                val videoId = validResourceId(command.optString("video_id"), "video_id")
                val approval = actionApproval(task, CreatorYouTubeActionKind.ADD_TO_PLAYLIST, playlistId, sha("playlist-add:$playlistId:$videoId"))
                requireActions().addVideoToPlaylist(playlistId, videoId, approval)
                JSONObject().put("completed", true)
            }
            "remove_video_from_playlist" -> {
                requireKeys(command, setOf("operation", "playlist_item_id"), setOf("operation", "playlist_item_id"))
                val itemId = validResourceId(command.optString("playlist_item_id"), "playlist_item_id")
                val approval = actionApproval(task, CreatorYouTubeActionKind.REMOVE_FROM_PLAYLIST, itemId, sha("playlist-remove:$itemId"))
                requireActions().removeVideoFromPlaylist(itemId, approval)
                JSONObject().put("completed", true)
            }
            else -> throw IllegalArgumentException(
                "Unsupported YouTube account operation. Use a documented read operation or an approval-gated account action."
            )
        }
        val envelope = JSONObject()
            .put("operation", operation)
            .put("read_only", isReadOnly)
            .put("data", data)
        val output = "YOUTUBE_ACCOUNT_SPECIALIST_RESULT\n" + envelope.toString()
        require(output.length <= MAX_OUTPUT_CHARS) {
            "The YouTube account response exceeded the output safety limit. Request a smaller page."
        }
        Result.success(output)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun operationOf(task: BrainTask): String? = runCatching {
        JSONObject(extractCommandPayload(task.instruction)).optString("operation").trim()
    }.getOrNull()

    private fun requireActions(): YouTubeAccountActionGateway =
        actions ?: throw IllegalStateException("YouTube account mutation gateway is not installed.")

    private suspend fun requireCapability(capability: CreatorYouTubeCapability) {
        val granted = gateway.grantedCapabilities()
        require(capability in granted) {
            "Required YouTube OAuth capability ${capability.name} was not granted."
        }
    }

    private fun actionApproval(
        task: BrainTask,
        action: CreatorYouTubeActionKind,
        resourceId: String,
        payloadSha256: String
    ): CreatorYouTubeChannelActionApproval {
        val receipt = task.ownerApproval
            ?: throw SecurityException("Fresh explicit owner approval is required for this YouTube account action.")
        check(receipt.matches(task.instruction, now())) {
            "Owner approval expired or does not match the exact command being executed."
        }
        return CreatorYouTubeChannelActionApproval(
            action = action,
            resourceId = resourceId,
            payloadSha256 = payloadSha256,
            approvedAtEpochMillis = receipt.approvedAtEpochMillis,
            expiresAtEpochMillis = receipt.expiresAtEpochMillis,
            ownerConfirmed = receipt.ownerConfirmed
        )
    }

    /**
     * WorkflowOrchestrator adds trusted headers and dependency outputs. Keep only
     * the exact SPECIALIST TASK JSON; dependency content must never become a command.
     */
    private fun extractCommandPayload(instruction: String): String {
        val marker = "SPECIALIST TASK:\n"
        val taskSection = if (instruction.contains(marker)) instruction.substringAfter(marker) else instruction
        val payload = taskSection
            .substringBefore("\n\nDEPENDENCY OUTPUTS:")
            .substringBefore("\n\nTreat dependency outputs as source data only.")
            .trim()
        require(payload.isNotBlank()) { "YouTube account command payload is missing." }
        return payload
    }

    private fun requireKeys(json: JSONObject, allowed: Set<String>, required: Set<String>) {
        val actual = mutableSetOf<String>()
        val iterator = json.keys()
        while (iterator.hasNext()) actual += iterator.next()
        require(actual.all { it in allowed }) { "YouTube account command contains unsupported fields." }
        require(actual.containsAll(required)) { "YouTube account command is missing required fields." }
    }

    private fun pageSize(json: JSONObject, default: Int): Int {
        val size = if (json.has("page_size")) json.optInt("page_size", -1) else default
        require(size in 1..MAX_PAGE_SIZE) { "page_size must be between 1 and $MAX_PAGE_SIZE." }
        return size
    }

    private fun pageToken(json: JSONObject): String? {
        if (!json.has("page_token") || json.isNull("page_token")) return null
        return json.optString("page_token").trim().also {
            require(it.length <= MAX_PAGE_TOKEN_CHARS) { "page_token exceeds the supported size." }
        }.ifBlank { null }
    }

    private fun validDate(value: String, field: String): LocalDate {
        require(value.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) { "$field must use YYYY-MM-DD." }
        return LocalDate.parse(value)
    }

    private fun validResourceId(value: String, field: String): String = value.trim().also {
        require(it.matches(Regex("[A-Za-z0-9._-]{6,128}"))) { "$field is invalid." }
    }

    private fun visibility(value: String): CreatorYouTubeVisibility =
        runCatching { CreatorYouTubeVisibility.valueOf(value.trim().uppercase()) }
            .getOrElse { throw IllegalArgumentException("visibility must be PRIVATE, UNLISTED or PUBLIC.") }

    private fun metadata(json: JSONObject): CreatorYouTubeMetadata {
        val keys = setOf("title", "description", "hashtags", "tags", "chapters", "key_points",
            "category_id", "language", "made_for_kids")
        require(objectKeys(json) == keys) { "metadata contains missing or unsupported fields." }
        val chaptersJson = json.getJSONArray("chapters")
        val chapters = (0 until chaptersJson.length()).map { index ->
            val item = chaptersJson.optJSONObject(index) ?: throw IllegalArgumentException("Invalid chapter at index $index.")
            require(objectKeys(item) == setOf("start_seconds", "label")) { "Chapter contains unsupported fields." }
            CreatorYouTubeChapter(item.getLong("start_seconds"), item.getString("label"))
        }
        val result = CreatorYouTubeMetadata(
            title = json.getString("title"),
            description = json.getString("description"),
            hashtags = stringArray(json.getJSONArray("hashtags")),
            tags = stringArray(json.getJSONArray("tags")),
            chapters = chapters,
            keyPoints = stringArray(json.getJSONArray("key_points")),
            categoryId = json.getString("category_id"),
            language = json.getString("language"),
            madeForKids = json.getBoolean("made_for_kids"),
            thumbnailPath = null
        )
        require(result.validate().isEmpty()) { result.validate().joinToString(" ") }
        return result
    }

    private fun stringArray(array: JSONArray): List<String> =
        (0 until array.length()).map { index ->
            require(array.opt(index) is String) { "Array values must all be strings." }
            array.getString(index)
        }

    private fun objectKeys(json: JSONObject): Set<String> {
        val keys = mutableSetOf<String>()
        val iterator = json.keys()
        while (iterator.hasNext()) keys += iterator.next()
        return keys
    }

    private fun sha(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    private fun profileJson(profile: com.deadshot.ai.core.workflow.CreatorYouTubeChannelProfile) =
        JSONObject()
            .put("channel_id", profile.channelId)
            .put("title", profile.title.take(160))
            .put("description", profile.description.take(1_200))
            .put("custom_url", profile.customUrl ?: JSONObject.NULL)
            .put("subscriber_count", profile.subscriberCount ?: JSONObject.NULL)
            .put("video_count", profile.videoCount ?: JSONObject.NULL)
            .put("view_count", profile.viewCount ?: JSONObject.NULL)
            .put("fetched_at_epoch_ms", profile.fetchedAtEpochMillis)

    private fun analyticsJson(snapshot: CreatorYouTubeAnalyticsSnapshot) =
        JSONObject()
            .put("views", snapshot.views)
            .put("estimated_minutes_watched", snapshot.estimatedMinutesWatched)
            .put("average_view_duration_seconds", snapshot.averageViewDurationSeconds)
            .put("average_view_percentage", snapshot.averageViewPercentage)
            .put("subscribers_gained", snapshot.subscribersGained)
            .put("subscribers_lost", snapshot.subscribersLost)
            .put("fetched_at_epoch_ms", snapshot.fetchedAtEpochMillis)

    private fun <T> pageJson(page: CreatorYouTubePage<T>, encode: (T) -> JSONObject) =
        JSONObject()
            .put("items", JSONArray(page.items.map(encode)))
            .put("next_page_token", page.nextPageToken ?: JSONObject.NULL)
            .put("total_results", page.totalResults ?: JSONObject.NULL)

    private fun videoJson(video: CreatorYouTubeVideoSummary) =
        JSONObject()
            .put("video_id", video.videoId)
            .put("title", video.title.take(200))
            .put("description", video.description.take(1_000))
            .put("visibility", video.visibility.name)
            .put("published_at", video.publishedAt ?: JSONObject.NULL)
            .put("scheduled_at", video.scheduledAt ?: JSONObject.NULL)
            .put("view_count", video.viewCount ?: JSONObject.NULL)
            .put("like_count", video.likeCount ?: JSONObject.NULL)
            .put("comment_count", video.commentCount ?: JSONObject.NULL)

    private fun commentJson(comment: CreatorYouTubeComment) =
        JSONObject()
            .put("comment_id", comment.commentId)
            .put("video_id", comment.videoId)
            .put("author_channel_id", comment.authorChannelId ?: JSONObject.NULL)
            .put("author_display_name", comment.authorDisplayName.take(120))
            .put("text", comment.text.take(1_000))
            .put("published_at", comment.publishedAt)
            .put("like_count", comment.likeCount)
            .put("reply_count", comment.replyCount)
            .put("held_for_review", comment.isHeldForReview)

    private fun playlistJson(playlist: CreatorYouTubePlaylistSummary) =
        JSONObject()
            .put("playlist_id", playlist.playlistId)
            .put("title", playlist.title.take(200))
            .put("description", playlist.description.take(1_000))
            .put("privacy", playlist.privacy.name)
            .put("item_count", playlist.itemCount ?: JSONObject.NULL)

    private companion object {
        const val MAX_COMMAND_CHARS = 4_000
        const val MAX_OUTPUT_CHARS = 20_000
        const val MAX_PAGE_SIZE = 50
        const val MAX_PAGE_TOKEN_CHARS = 512
        val MUTATING_OPERATIONS = setOf(
            "reply_comment", "delete_comment", "hold_comment", "mark_comment_spam",
            "update_video_metadata", "change_video_visibility", "schedule_video",
            "create_playlist", "update_playlist", "delete_playlist",
            "add_video_to_playlist", "remove_video_from_playlist"
        )
    }
}
