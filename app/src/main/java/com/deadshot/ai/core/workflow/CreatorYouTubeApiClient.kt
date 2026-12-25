package com.deadshot.ai.core.workflow

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/** OAuth implementation must use Google authorization, refresh tokens securely and never log tokens. */
interface CreatorYouTubeOAuthSession {
    suspend fun accessToken(): String?
    suspend fun grantedScopes(): Set<String>
    suspend fun isConnected(): Boolean
}

data class CreatorYouTubeAnalyticsSnapshot(
    val views: Long,
    val estimatedMinutesWatched: Double,
    val averageViewDurationSeconds: Double,
    val averageViewPercentage: Double,
    val subscribersGained: Long,
    val subscribersLost: Long,
    val fetchedAtEpochMillis: Long
)

/**
 * YouTube's resumable session URL is server-provided. Validate it before sending the
 * bearer token or video bytes so a malformed/redirected URL cannot exfiltrate credentials.
 */
internal fun validateYouTubeUploadSessionUrl(raw: String): URL {
    val url = URL(raw)
    require(url.protocol.equals("https", ignoreCase = true) &&
        url.host.equals("www.googleapis.com", ignoreCase = true) &&
        url.port in setOf(-1, 443) &&
        url.userInfo == null &&
        url.path == "/upload/youtube/v3/videos" &&
        url.query.orEmpty().split('&').any { it.startsWith("upload_id=") && it.length > "upload_id=".length }
    ) { "YouTube returned an invalid resumable upload session URL." }
    return url
}

/**
 * YouTube Range uses an inclusive last-byte index. Store the next byte to send
 * (exclusive offset); an absent header means that the server has committed zero bytes.
 */
internal fun parseYouTubeConfirmedOffset(rangeHeader: String?, totalBytes: Long): Long {
    require(totalBytes > 0L)
    if (rangeHeader.isNullOrBlank()) return 0L
    val match = Regex("^bytes=0-(\\d+)$", RegexOption.IGNORE_CASE)
        .matchEntire(rangeHeader.trim())
        ?: throw IOException("YouTube returned an invalid resumable Range header.")
    val lastInclusive = match.groupValues[1].toLongOrNull()
        ?: throw IOException("YouTube resumable Range offset is not a number.")
    require(lastInclusive in 0 until totalBytes) {
        "YouTube resumable Range offset exceeds the uploaded file size."
    }
    return lastInclusive + 1L
}

/** Real YouTube Data API v3 and Analytics API v2 adapter. Requires an injected, authorized OAuth session. */
class CreatorYouTubeApiClient(
    private val session: CreatorYouTubeOAuthSession,
    private val now: () -> Long = System::currentTimeMillis,
    private val publishJobStore: CreatorYouTubePublishJobStore? = null
) : CreatorYouTubeChannelManager {
    private val resumableUploadMutex = Mutex()

    override suspend fun grantedCapabilities(): Set<CreatorYouTubeCapability> {
        val scopes = session.grantedScopes()
        return buildSet {
            if (READ in scopes) addAll(setOf(CreatorYouTubeCapability.READ_CHANNEL, CreatorYouTubeCapability.READ_VIDEOS, CreatorYouTubeCapability.READ_COMMENTS))
            if (ANALYTICS in scopes) add(CreatorYouTubeCapability.READ_ANALYTICS)
            if (SCOPE_UPLOAD in scopes) add(CreatorYouTubeCapability.UPLOAD_VIDEO)
            if (MANAGE in scopes) addAll(setOf(CreatorYouTubeCapability.EDIT_VIDEO, CreatorYouTubeCapability.CHANGE_VISIBILITY, CreatorYouTubeCapability.SCHEDULE_VIDEO, CreatorYouTubeCapability.REPLY_COMMENT, CreatorYouTubeCapability.MODERATE_COMMENT, CreatorYouTubeCapability.MANAGE_PLAYLIST))
        }
    }

    override suspend fun channelProfile() = withContext(Dispatchers.IO) {
        val j = get(auth(READ), "$DATA/channels?part=snippet,statistics&mine=true").arr("items").optJSONObject(0)
            ?: error("No YouTube channel was returned for this Google account.")
        val s = j.optJSONObject("snippet") ?: JSONObject()
        val n = j.optJSONObject("statistics") ?: JSONObject()
        CreatorYouTubeChannelProfile(j.optString("id"), s.optString("title"), s.optString("description"),
            s.optString("customUrl").ifBlank { null }, n.num("subscriberCount"), n.num("videoCount"), n.num("viewCount"), now())
    }

    override suspend fun listVideos(pageToken: String?, pageSize: Int): CreatorYouTubePage<CreatorYouTubeVideoSummary> = withContext(Dispatchers.IO) {
        require(pageSize in 1..50)
        val t = auth(READ)
        val channel = get(t, "$DATA/channels?part=contentDetails&mine=true").arr("items").optJSONObject(0)
        val playlist = channel?.optJSONObject("contentDetails")?.optJSONObject("relatedPlaylists")?.optString("uploads").orEmpty()
        if (playlist.isBlank()) return@withContext CreatorYouTubePage(emptyList(), null, 0)
        val page = pageToken?.let { "&pageToken=${enc(it)}" }.orEmpty()
        val response = get(t, "$DATA/playlistItems?part=contentDetails&maxResults=$pageSize&playlistId=${enc(playlist)}$page")
        val ids = response.arr("items").strings("contentDetails", "videoId")
        val videos = if (ids.isEmpty()) emptyList() else
            get(t, "$DATA/videos?part=snippet,status,statistics&id=${enc(ids.joinToString(","))}").arr("items").objects().map { v ->
                val s = v.optJSONObject("snippet") ?: JSONObject()
                val st = v.optJSONObject("status") ?: JSONObject()
                val stats = v.optJSONObject("statistics") ?: JSONObject()
                CreatorYouTubeVideoSummary(v.optString("id"), s.optString("title"), s.optString("description"),
                    st.optString("privacyStatus").visibility(), s.optString("publishedAt").ifBlank { null },
                    st.optString("publishAt").ifBlank { null }, stats.num("viewCount"), stats.num("likeCount"), stats.num("commentCount"))
            }
        CreatorYouTubePage(videos, response.optString("nextPageToken").ifBlank { null },
            response.optJSONObject("pageInfo")?.optLong("totalResults"))
    }

    override suspend fun searchPublicVideos(
        query: String,
        pageSize: Int
    ): CreatorYouTubePage<CreatorYouTubePublicVideoSummary> = withContext(Dispatchers.IO) {
        val normalized = query.replace(Regex("\\s+"), " ").trim()
        require(normalized.length in 2..180 && pageSize in 1..25) {
            "Public YouTube search requires a topic of 2..180 characters and a 1..25 result limit."
        }
        val token = auth(READ)
        val search = get(token,
            "$DATA/search?part=snippet&type=video&order=viewCount&maxResults=$pageSize&q=${enc(normalized)}")
        val ids = search.arr("items").objects().mapNotNull { item ->
            item.optJSONObject("id")?.optString("videoId")?.takeIf(String::isNotBlank)
        }.distinct()
        if (ids.isEmpty()) return@withContext CreatorYouTubePage(emptyList(), null, 0)
        val videos = get(token,
            "$DATA/videos?part=snippet,statistics&id=${enc(ids.joinToString(","))}")
            .arr("items").objects().map { item ->
                val snippet = item.optJSONObject("snippet") ?: JSONObject()
                val stats = item.optJSONObject("statistics") ?: JSONObject()
                CreatorYouTubePublicVideoSummary(
                    videoId = item.optString("id"),
                    channelId = snippet.optString("channelId"),
                    channelTitle = snippet.optString("channelTitle"),
                    title = snippet.optString("title"),
                    publishedAt = snippet.optString("publishedAt").ifBlank { null },
                    viewCount = stats.num("viewCount"),
                    likeCount = stats.num("likeCount"),
                    commentCount = stats.num("commentCount")
                )
            }
        require(videos.size <= pageSize && videos.all {
            it.videoId.isNotBlank() && it.channelId.isNotBlank() && it.channelTitle.isNotBlank() &&
                (it.viewCount == null || it.viewCount >= 0L) &&
                (it.likeCount == null || it.likeCount >= 0L) &&
                (it.commentCount == null || it.commentCount >= 0L)
        }) { "YouTube public search returned invalid competitor metadata." }
        CreatorYouTubePage(videos, search.optString("nextPageToken").ifBlank { null },
            search.optJSONObject("pageInfo")?.optLong("totalResults"))
    }

    override suspend fun listComments(videoId: String, pageToken: String?, pageSize: Int): CreatorYouTubePage<CreatorYouTubeComment> = withContext(Dispatchers.IO) {
        require(videoId.isNotBlank() && pageSize in 1..100)
        val page = pageToken?.let { "&pageToken=${enc(it)}" }.orEmpty()
        val response = get(auth(READ), "$DATA/commentThreads?part=snippet&textFormat=plainText&maxResults=$pageSize&videoId=${enc(videoId)}$page")
        val comments = response.arr("items").objects().mapNotNull { thread ->
            val top = thread.optJSONObject("snippet")?.optJSONObject("topLevelComment") ?: return@mapNotNull null
            val s = top.optJSONObject("snippet") ?: JSONObject()
            CreatorYouTubeComment(top.optString("id"), videoId, s.optJSONObject("authorChannelId")?.optString("value"),
                s.optString("authorDisplayName"), s.optString("textDisplay"), s.optString("publishedAt"),
                s.optLong("likeCount"), thread.optJSONObject("snippet")?.optLong("totalReplyCount") ?: 0L, false)
        }
        CreatorYouTubePage(comments, response.optString("nextPageToken").ifBlank { null },
            response.optJSONObject("pageInfo")?.optLong("totalResults"))
    }

    override suspend fun replyToComment(commentId: String, text: String, approval: CreatorYouTubeChannelActionApproval) = withContext(Dispatchers.IO) {
        val t = auth(MANAGE); require(text.isNotBlank())
        approve(approval, CreatorYouTubeActionKind.REPLY_COMMENT, commentId, sha(text))
        post(t, "$DATA/comments?part=snippet", JSONObject().put("snippet", JSONObject().put("parentId", commentId).put("textOriginal", text))).optString("id")
    }

    override suspend fun deleteComment(commentId: String, approval: CreatorYouTubeChannelActionApproval) = withContext(Dispatchers.IO) {
        val t = auth(MANAGE); approve(approval, CreatorYouTubeActionKind.DELETE_COMMENT, commentId, sha("delete:$commentId"))
        delete(t, "$DATA/comments?id=${enc(commentId)}")
    }

    override suspend fun holdComment(commentId: String, approval: CreatorYouTubeChannelActionApproval) = withContext(Dispatchers.IO) {
        val t = auth(MANAGE); approve(approval, CreatorYouTubeActionKind.HOLD_COMMENT, commentId, sha("hold:$commentId"))
        post(t, "$DATA/comments/setModerationStatus?id=${enc(commentId)}&moderationStatus=heldForReview"); Unit
    }

    override suspend fun markCommentAsSpam(commentId: String, approval: CreatorYouTubeChannelActionApproval) = withContext(Dispatchers.IO) {
        val t = auth(MANAGE); approve(approval, CreatorYouTubeActionKind.MARK_COMMENT_SPAM, commentId, sha("spam:$commentId"))
        post(t, "$DATA/comments/setModerationStatus?id=${enc(commentId)}&moderationStatus=rejected"); Unit
    }

    override suspend fun updateVideoMetadata(videoId: String, metadata: CreatorYouTubeMetadata, approval: CreatorYouTubeChannelActionApproval) = withContext(Dispatchers.IO) {
        val t = auth(MANAGE); require(metadata.validate().isEmpty()) { metadata.validate().joinToString() }
        approve(approval, CreatorYouTubeActionKind.EDIT_METADATA, videoId, metadata.sha256())
        put(t, "$DATA/videos?part=snippet", JSONObject().put("id", videoId).put("snippet", JSONObject()
            .put("title", metadata.title).put("description", metadata.youtubeDescription()).put("tags", JSONArray(metadata.tags))
            .put("categoryId", metadata.categoryId).put("defaultLanguage", metadata.language))); Unit
    }

    override suspend fun changeVideoVisibility(videoId: String, visibility: CreatorYouTubeVisibility, approval: CreatorYouTubeChannelActionApproval) = withContext(Dispatchers.IO) {
        val t = auth(MANAGE); approve(approval, CreatorYouTubeActionKind.CHANGE_VISIBILITY, videoId, sha("visibility:$visibility"))
        val v = get(t, "$DATA/videos?part=status&id=${enc(videoId)}").arr("items").optJSONObject(0) ?: error("Video not found.")
        val status = v.optJSONObject("status") ?: JSONObject()
        status.put("privacyStatus", visibility.api()).remove("publishAt")
        put(t, "$DATA/videos?part=status", JSONObject().put("id", videoId).put("status", status)); Unit
    }

    override suspend fun scheduleVideo(videoId: String, publishAtIso8601: String, approval: CreatorYouTubeChannelActionApproval) = withContext(Dispatchers.IO) {
        val t = auth(MANAGE)
        val publishAt = runCatching { java.time.Instant.parse(publishAtIso8601) }
            .getOrElse { throw IllegalArgumentException("Use a valid UTC ISO-8601 timestamp ending in Z.", it) }
        require(publishAt.toEpochMilli() > now()) { "Scheduled publish time must be in the future." }
        approve(approval, CreatorYouTubeActionKind.SCHEDULE, videoId, sha("schedule:$publishAtIso8601"))
        val v = get(t, "$DATA/videos?part=status&id=${enc(videoId)}").arr("items").optJSONObject(0) ?: error("Video not found.")
        val status = v.optJSONObject("status") ?: JSONObject()
        status.put("privacyStatus", "private").put("publishAt", publishAtIso8601)
        put(t, "$DATA/videos?part=status", JSONObject().put("id", videoId).put("status", status)); Unit
    }

    override suspend fun listPlaylists(pageToken: String?, pageSize: Int): CreatorYouTubePage<CreatorYouTubePlaylistSummary> = withContext(Dispatchers.IO) {
        require(pageSize in 1..50)
        val page = pageToken?.let { "&pageToken=${enc(it)}" }.orEmpty()
        val response = get(auth(READ), "$DATA/playlists?part=snippet,status,contentDetails&mine=true&maxResults=$pageSize$page")
        val playlists = response.arr("items").objects().map { item ->
            val snippet = item.optJSONObject("snippet") ?: JSONObject()
            val status = item.optJSONObject("status") ?: JSONObject()
            val details = item.optJSONObject("contentDetails") ?: JSONObject()
            CreatorYouTubePlaylistSummary(
                item.optString("id"), snippet.optString("title"), snippet.optString("description"),
                status.optString("privacyStatus").visibility(), details.num("itemCount")
            )
        }
        CreatorYouTubePage(playlists, response.optString("nextPageToken").ifBlank { null },
            response.optJSONObject("pageInfo")?.optLong("totalResults"))
    }

    override suspend fun createPlaylist(title: String, description: String, approval: CreatorYouTubeChannelActionApproval) = withContext(Dispatchers.IO) {
        val t = auth(MANAGE); require(title.isNotBlank() && title.length <= 150)
        approve(approval, CreatorYouTubeActionKind.CREATE_PLAYLIST, "channel", sha("playlist:$title:$description"))
        post(t, "$DATA/playlists?part=snippet,status", JSONObject().put("snippet", JSONObject().put("title", title).put("description", description))
            .put("status", JSONObject().put("privacyStatus", "private"))).optString("id")
    }

    override suspend fun updatePlaylist(playlistId: String, title: String, description: String, visibility: CreatorYouTubeVisibility, approval: CreatorYouTubeChannelActionApproval) = withContext(Dispatchers.IO) {
        val t = auth(MANAGE)
        require(playlistId.isNotBlank() && title.isNotBlank() && title.length <= 150)
        val digest = sha("playlist-edit:$title:$description:$visibility")
        approve(approval, CreatorYouTubeActionKind.EDIT_PLAYLIST, playlistId, digest)
        put(t, "$DATA/playlists?part=snippet,status", JSONObject()
            .put("id", playlistId)
            .put("snippet", JSONObject().put("title", title).put("description", description))
            .put("status", JSONObject().put("privacyStatus", visibility.api())))
        Unit
    }

    override suspend fun deletePlaylist(playlistId: String, approval: CreatorYouTubeChannelActionApproval) = withContext(Dispatchers.IO) {
        val t = auth(MANAGE)
        approve(approval, CreatorYouTubeActionKind.DELETE_PLAYLIST, playlistId, sha("playlist-delete:$playlistId"))
        delete(t, "$DATA/playlists?id=${enc(playlistId)}")
        Unit
    }

    override suspend fun addVideoToPlaylist(playlistId: String, videoId: String, approval: CreatorYouTubeChannelActionApproval) = withContext(Dispatchers.IO) {
        val t = auth(MANAGE); approve(approval, CreatorYouTubeActionKind.ADD_TO_PLAYLIST, playlistId, sha("playlist-add:$playlistId:$videoId"))
        post(t, "$DATA/playlistItems?part=snippet", JSONObject().put("snippet", JSONObject().put("playlistId", playlistId)
            .put("resourceId", JSONObject().put("kind", "youtube#video").put("videoId", videoId)))); Unit
    }

    override suspend fun removeVideoFromPlaylist(playlistItemId: String, approval: CreatorYouTubeChannelActionApproval) = withContext(Dispatchers.IO) {
        val t = auth(MANAGE); approve(approval, CreatorYouTubeActionKind.REMOVE_FROM_PLAYLIST, playlistItemId, sha("playlist-remove:$playlistItemId"))
        delete(t, "$DATA/playlistItems?id=${enc(playlistItemId)}")
    }

    /** Resumable MP4 upload; returns only after YouTube confirms a video ID. */
    override suspend fun uploadVideo(
        file: File,
        metadata: CreatorYouTubeMetadata,
        visibility: CreatorYouTubeVisibility,
        approval: CreatorYouTubeChannelActionApproval
    ): CreatorYouTubeVideoSummary = withContext(Dispatchers.IO) {
        val store = publishJobStore
            ?: throw IllegalStateException("Direct YouTube uploads are disabled; a durable owner-approved publish-job store is required.")
        require(file.isFile && file.length() > 0L && file.extension.equals("mp4", ignoreCase = true)) {
            "YouTube upload requires a verified MP4 file."
        }
        require(visibility == CreatorYouTubeVisibility.PRIVATE) {
            "New uploads must be staged as private. Public visibility requires a separate owner-approved action."
        }
        require(metadata.validate().isEmpty()) { metadata.validate().joinToString(" ") }
        val fileHash = fileSha(file)
        val metadataHash = metadata.sha256()
        val payload = sha("upload:$fileHash:$metadataHash:$visibility")
        approve(approval, CreatorYouTubeActionKind.UPLOAD, fileHash, payload)
        val matchingJob = store.list().firstOrNull { job ->
            job.videoPath == file.canonicalPath &&
                job.videoSha256.equals(fileHash, true) &&
                job.metadataSha256.equals(metadataHash, true) &&
                job.visibility == visibility &&
                job.state in setOf(
                    CreatorYouTubeJobState.APPROVED,
                    CreatorYouTubeJobState.UPLOAD_PENDING,
                    CreatorYouTubeJobState.UPLOADED_PRIVATE
                )
        } ?: throw IllegalStateException(
            "Create and owner-approve a durable YouTube publish job for this exact MP4 and metadata before upload."
        )
        uploadVideoResumable(matchingJob.id, store)
    }

    /**
     * Durable YouTube upload path used by the encrypted publish-job journal.
     * It resumes only the same approved MP4 + metadata digest, queries server
     * progress before every continuation, and persists only the Range offset
     * returned by YouTube. Initial uploads are always PRIVATE.
     *
     * Transient network errors deliberately leave the job UPLOAD_PENDING with
     * its encrypted session URI so the same job can resume after process death.
     */
    suspend fun uploadVideoResumable(
        jobId: String,
        jobStore: CreatorYouTubePublishJobStore
    ): CreatorYouTubeVideoSummary = withContext(Dispatchers.IO) {
        resumableUploadMutex.withLock {
            val token = auth(SCOPE_UPLOAD)
            var job = jobStore.get(jobId) ?: throw IOException("YouTube publish job not found.")
            if (job.state == CreatorYouTubeJobState.UPLOADED_PRIVATE) {
                val videoId = job.youtubeVideoId ?: throw IOException("Uploaded job has no YouTube video ID.")
                return@withLock CreatorYouTubeVideoSummary(
                    videoId, job.metadata.title, job.metadata.description,
                    CreatorYouTubeVisibility.PRIVATE, null, null, null, null, null
                )
            }
            require(job.state == CreatorYouTubeJobState.APPROVED ||
                job.state == CreatorYouTubeJobState.UPLOAD_PENDING) {
                "Only an owner-approved or already-started private upload job can run."
            }
            require(job.visibility == CreatorYouTubeVisibility.PRIVATE) {
                "Resumable upload only stages videos as PRIVATE. Public visibility requires a separate fresh approval."
            }
            require(job.metadata.validate().isEmpty() &&
                job.metadataSha256.equals(job.metadata.sha256(), true)) {
                "YouTube metadata changed after owner review."
            }

            val file = File(job.videoPath).canonicalFile
            require(file.isFile && file.canRead() && file.extension.equals("mp4", true)) {
                "The approved project MP4 is missing or unreadable."
            }
            require(file.length() > 0L && fileSha(file).equals(job.videoSha256, true)) {
                "The MP4 bytes no longer match the owner-approved SHA-256."
            }
            val fileHash = job.videoSha256.lowercase()
            val payload = sha("upload:$fileHash:${job.metadataSha256}:PRIVATE")
            val publishApproval = job.approval
                ?: throw IllegalStateException("A fresh owner upload approval is required.")
            require(publishApproval.matches(
                job.videoSha256, job.metadataSha256, CreatorYouTubeVisibility.PRIVATE, now()
            )) { "Owner approval expired or no longer matches this exact MP4 and metadata." }
            approve(
                CreatorYouTubeChannelActionApproval(
                    CreatorYouTubeActionKind.UPLOAD,
                    fileHash,
                    payload,
                    publishApproval.approvedAtEpochMillis,
                    publishApproval.expiresAtEpochMillis,
                    publishApproval.ownerConfirmed
                ),
                CreatorYouTubeActionKind.UPLOAD,
                fileHash,
                payload
            )

            if (job.state == CreatorYouTubeJobState.APPROVED) {
                job = jobStore.beginUpload(jobId)
            }

            var sessionUrl = job.uploadSessionUrl
            if (sessionUrl != null) {
                validateYouTubeUploadSessionUrl(sessionUrl)
                require(job.uploadTotalBytes == file.length()) {
                    "Stored upload session size differs from the approved MP4."
                }
            }

            var expiredSessionRestarts = 0
            while (true) {
                if (sessionUrl == null) {
                    val created = createResumableSession(token, job.metadata, file.length())
                    job = jobStore.saveUploadSession(jobId, created, file.length())
                    sessionUrl = created
                }
                val activeSessionUrl = requireNotNull(sessionUrl)

                when (val status = queryResumableStatus(token, activeSessionUrl, file.length())) {
                    is ResumableStatus.Complete -> {
                        jobStore.markUploadedPrivate(jobId, status.videoId)
                        return@withLock CreatorYouTubeVideoSummary(
                            status.videoId, job.metadata.title, job.metadata.description,
                            CreatorYouTubeVisibility.PRIVATE, null, null, null, null, null
                        )
                    }
                    ResumableStatus.Expired -> {
                        // Never retain a known-expired upload capability. If the single
                        // in-attempt restart is exhausted, WorkManager will retry this
                        // same approved job with a clean session and a zero server offset.
                        job = jobStore.clearUploadSession(jobId)
                        sessionUrl = null
                        if (expiredSessionRestarts++ >= MAX_EXPIRED_SESSION_RESTARTS) {
                            throw IOException("YouTube resumable session expired repeatedly; the expired URI was cleared. Retry this same owner-approved job.")
                        }
                        continue
                    }
                    is ResumableStatus.Incomplete -> {
                        var offset = status.confirmedExclusive
                        job = jobStore.recordConfirmedUploadBytes(
                            jobId, activeSessionUrl, file.length(), offset
                        )
                        if (offset == file.length()) {
                            throw IOException("YouTube reports all bytes received but has not finalized the video. Retry this same job to re-check the session.")
                        }

                        while (offset < file.length()) {
                            val endInclusive = minOf(offset + UPLOAD_CHUNK_BYTES - 1L, file.length() - 1L)
                            when (val chunk = sendResumableChunk(token, activeSessionUrl, file, offset, endInclusive)) {
                                is ResumableStatus.Complete -> {
                                    jobStore.markUploadedPrivate(jobId, chunk.videoId)
                                    return@withLock CreatorYouTubeVideoSummary(
                                        chunk.videoId, job.metadata.title, job.metadata.description,
                                        CreatorYouTubeVisibility.PRIVATE, null, null, null, null, null
                                    )
                                }
                                ResumableStatus.Expired -> {
                                    job = jobStore.clearUploadSession(jobId)
                                    sessionUrl = null
                                    if (expiredSessionRestarts++ >= MAX_EXPIRED_SESSION_RESTARTS) {
                                        throw IOException("YouTube resumable session expired repeatedly; the expired URI was cleared. Retry this same owner-approved job.")
                                    }
                                    break
                                }
                                is ResumableStatus.Incomplete -> {
                                    require(chunk.confirmedExclusive > offset) {
                                        "YouTube did not confirm forward progress for the uploaded chunk."
                                    }
                                    offset = chunk.confirmedExclusive
                                    job = jobStore.recordConfirmedUploadBytes(
                                        jobId, activeSessionUrl, file.length(), offset
                                    )
                                }
                            }
                        }
                        if (sessionUrl == null) continue
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE")
            error("Unreachable resumable upload state.")
        }
    }

    private fun createResumableSession(
        token: String,
        metadata: CreatorYouTubeMetadata,
        totalBytes: Long
    ): String {
        val body = JSONObject()
            .put("snippet", JSONObject()
                .put("title", metadata.title)
                .put("description", metadata.youtubeDescription())
                .put("tags", JSONArray(metadata.tags))
                .put("categoryId", metadata.categoryId))
            .put("status", JSONObject()
                .put("privacyStatus", "private")
                .put("selfDeclaredMadeForKids", metadata.madeForKids))
        val init = (URL("$UPLOAD_URL/videos?uploadType=resumable&part=snippet,status")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("X-Upload-Content-Type", "video/mp4")
            setRequestProperty("X-Upload-Content-Length", totalBytes.toString())
            setFixedLengthStreamingMode(body.toString().toByteArray(Charsets.UTF_8).size)
        }
        try {
            init.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = init.responseCode
            check(code in 200..299) { apiError(init) }
            val raw = init.getHeaderField("Location")
                ?: throw IOException("YouTube did not return a resumable upload session URL.")
            return validateYouTubeUploadSessionUrl(raw).toString()
        } finally {
            init.disconnect()
        }
    }

    private fun queryResumableStatus(
        token: String,
        sessionUrl: String,
        totalBytes: Long
    ): ResumableStatus {
        val request = (validateYouTubeUploadSessionUrl(sessionUrl)
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            doOutput = true
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Range", "bytes */$totalBytes")
            setFixedLengthStreamingMode(0)
        }
        try {
            request.outputStream.use { }
            return when (request.responseCode) {
                308 -> ResumableStatus.Incomplete(parseYouTubeConfirmedOffset(
                    request.getHeaderField("Range"), totalBytes
                ))
                200, 201 -> ResumableStatus.Complete(parseUploadedVideoId(request))
                404, 410 -> ResumableStatus.Expired
                else -> throw IOException("YouTube upload-status query failed: ${apiError(request)}")
            }
        } finally {
            request.disconnect()
        }
    }

    private fun sendResumableChunk(
        token: String,
        sessionUrl: String,
        file: File,
        startInclusive: Long,
        endInclusive: Long
    ): ResumableStatus {
        val totalBytes = file.length()
        require(startInclusive in 0 until totalBytes && endInclusive in startInclusive until totalBytes)
        val length = endInclusive - startInclusive + 1L
        val request = (validateYouTubeUploadSessionUrl(sessionUrl)
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            doOutput = true
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 120_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "video/mp4")
            setRequestProperty("Content-Range", "bytes $startInclusive-$endInclusive/$totalBytes")
            setFixedLengthStreamingMode(length.toInt())
        }
        try {
            FileInputStream(file).use { input ->
                input.channel.position(startInclusive)
                request.outputStream.use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var remaining = length
                    while (remaining > 0L) {
                        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (count < 0) throw IOException("Approved MP4 ended before the requested upload range.")
                        output.write(buffer, 0, count)
                        remaining -= count.toLong()
                    }
                    output.flush()
                }
            }
            return when (request.responseCode) {
                308 -> ResumableStatus.Incomplete(parseYouTubeConfirmedOffset(
                    request.getHeaderField("Range"), totalBytes
                ))
                200, 201 -> ResumableStatus.Complete(parseUploadedVideoId(request))
                404, 410 -> ResumableStatus.Expired
                else -> throw IOException("YouTube chunk upload failed: ${apiError(request)}")
            }
        } finally {
            request.disconnect()
        }
    }

    private fun parseUploadedVideoId(connection: HttpURLConnection): String {
        val response = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val id = JSONObject(response).optString("id")
        if (id.isBlank()) throw IOException("YouTube finalized upload without returning a video ID.")
        return id
    }

    private sealed class ResumableStatus {
        data class Incomplete(val confirmedExclusive: Long) : ResumableStatus()
        data class Complete(val videoId: String) : ResumableStatus()
        object Expired : ResumableStatus()
    }


    override suspend fun uploadThumbnail(videoId: String, file: File, approval: CreatorYouTubeChannelActionApproval) = withContext(Dispatchers.IO) {
        val t = auth(MANAGE); require(file.isFile && file.length() in 1..2_000_000L)
        approve(approval, CreatorYouTubeActionKind.UPLOAD_THUMBNAIL, videoId, sha("thumbnail:$videoId:${fileSha(file)}"))
        require(videoId.isNotBlank())
        val c = URL("$UPLOAD_URL/thumbnails/set?videoId=${enc(videoId)}").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.instanceFollowRedirects = false
        c.setRequestProperty("Authorization", "Bearer $t")
        require(file.extension.lowercase() in setOf("jpg", "jpeg", "png")) { "Thumbnail must be JPG or PNG." }
        c.setRequestProperty("Content-Type", if (file.extension.equals("png", true)) "image/png" else "image/jpeg")
        try {
            file.inputStream().use { i -> c.outputStream.use { o -> i.copyTo(o) } }
            check(c.responseCode in 200..299) { apiError(c) }
        } finally { c.disconnect() }
    }

    override suspend fun analytics(startDate: String, endDate: String): CreatorYouTubeAnalyticsSnapshot = withContext(Dispatchers.IO) {
        val t = auth(ANALYTICS)
        require(startDate.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) && endDate.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        val j = get(t, "$ANALYTICS_API/reports?ids=channel==MINE&startDate=$startDate&endDate=$endDate&metrics=views,estimatedMinutesWatched,averageViewDuration,averageViewPercentage,subscribersGained,subscribersLost")
        val row = j.optJSONArray("rows")?.optJSONArray(0)
        CreatorYouTubeAnalyticsSnapshot(row?.optLong(0) ?: 0, row?.optDouble(1) ?: 0.0, row?.optDouble(2) ?: 0.0,
            row?.optDouble(3) ?: 0.0, row?.optLong(4) ?: 0, row?.optLong(5) ?: 0, now())
    }

    private suspend fun auth(scope: String): String {
        val token = session.accessToken()?.takeIf { it.isNotBlank() }
            ?: error("OAuth access token unavailable; reconnect your Google/YouTube account.")
        check(session.isConnected()) { "Google/YouTube authorization is not connected; reopen Security and reconnect." }
        check(scope in session.grantedScopes()) { "Missing OAuth scope: $scope. Reconnect and grant this permission." }
        return token
    }
    private fun approve(a: CreatorYouTubeChannelActionApproval, action: CreatorYouTubeActionKind, id: String, hash: String) {
        check(a.matches(action, id, hash, now())) { "Fresh owner approval for this exact YouTube action is required." }
    }
    private fun get(t: String, u: String) = request(t, u, "GET")
    private fun post(t: String, u: String, b: JSONObject = JSONObject()) = request(t, u, "POST", b)
    private fun put(t: String, u: String, b: JSONObject) = request(t, u, "PUT", b)
    private fun delete(t: String, u: String) { request(t, u, "DELETE") }
    private fun request(t: String, u: String, method: String, body: JSONObject? = null): JSONObject {
        val c = URL(u).openConnection() as HttpURLConnection
        c.requestMethod = method; c.instanceFollowRedirects = false; c.connectTimeout = 15000; c.readTimeout = 60000
        c.setRequestProperty("Authorization", "Bearer $t")
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json; charset=UTF-8") }
        try {
            if (body != null) c.outputStream.use { it.write(body.toString().toByteArray()) }
            check(c.responseCode in 200..299) { apiError(c) }
            val text = c.inputStream.bufferedReader().use { it.readText() }
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        } finally { c.disconnect() }
    }
    private fun apiError(c: HttpURLConnection): String {
        val detail = runCatching { (c.errorStream ?: c.inputStream).bufferedReader().use { it.readText() } }.getOrNull().orEmpty()
        return "YouTube API error ${c.responseCode}: ${detail.take(500)}"
    }
    private fun fileSha(f: File): String = f.inputStream().use { input ->
        val d = MessageDigest.getInstance("SHA-256"); val b = ByteArray(256 * 1024)
        while (true) { val n = input.read(b); if (n < 0) break; d.update(b, 0, n) }
        d.digest().joinToString("") { "%02x".format(it) }
    }
    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun JSONObject.arr(k: String) = optJSONArray(k) ?: JSONArray()
    private fun JSONObject.num(k: String): Long? = if (has(k) && !isNull(k)) optLong(k) else null
    private fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONArray.strings(parent: String, key: String) = objects().mapNotNull { it.optJSONObject(parent)?.optString(key)?.takeIf(String::isNotBlank) }
    private fun String.visibility() = when (this) { "public" -> CreatorYouTubeVisibility.PUBLIC; "unlisted" -> CreatorYouTubeVisibility.UNLISTED; else -> CreatorYouTubeVisibility.PRIVATE }
    private fun CreatorYouTubeVisibility.api() = when (this) { CreatorYouTubeVisibility.PRIVATE -> "private"; CreatorYouTubeVisibility.UNLISTED -> "unlisted"; CreatorYouTubeVisibility.PUBLIC -> "public" }

    private companion object {
        const val DATA = "https://www.googleapis.com/youtube/v3"
        const val UPLOAD_URL = "https://www.googleapis.com/upload/youtube/v3"
        const val ANALYTICS_API = "https://youtubeanalytics.googleapis.com/v2"
        const val READ = "https://www.googleapis.com/auth/youtube.readonly"
        const val SCOPE_UPLOAD = "https://www.googleapis.com/auth/youtube.upload"
        const val MANAGE = "https://www.googleapis.com/auth/youtube"
        const val ANALYTICS = "https://www.googleapis.com/auth/yt-analytics.readonly"
        const val UPLOAD_CHUNK_BYTES = 4L * 1024L * 1024L
        const val MAX_EXPIRED_SESSION_RESTARTS = 1
    }
}
