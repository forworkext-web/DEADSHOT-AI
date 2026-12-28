package com.deadshot.ai.core.workflow

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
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

/** Parses YouTube's server-confirmed inclusive Range header into the next byte offset. */
internal fun parseYouTubeAcknowledgedUploadOffset(range: String?, total: Long): Long {
    require(total > 0L) { "Upload size must be positive." }
    if (range.isNullOrBlank()) return 0L
    val match = Regex("^bytes=0-(\\d+)$").matchEntire(range.trim())
        ?: throw IOException("YouTube returned an invalid resumable upload range.")
    val lastByte = match.groupValues[1].toLongOrNull()
        ?: throw IOException("YouTube returned an invalid resumable upload offset.")
    if (lastByte == Long.MAX_VALUE) throw IOException("YouTube returned an invalid resumable upload offset.")
    val next = lastByte + 1L
    if (next !in 0L..total) throw IOException("YouTube acknowledged an offset outside the upload.")
    return next
}

/** Real YouTube Data API v3 and Analytics API v2 adapter. Requires an injected, authorized OAuth session. */
class CreatorYouTubeApiClient(
    private val session: CreatorYouTubeOAuthSession,
    private val now: () -> Long = System::currentTimeMillis
) : CreatorYouTubeChannelManager {

    override suspend fun grantedCapabilities(): Set<CreatorYouTubeCapability> {
        val scopes = session.grantedScopes()
        return buildSet {
            if (READ in scopes) addAll(setOf(CreatorYouTubeCapability.READ_CHANNEL, CreatorYouTubeCapability.READ_VIDEOS, CreatorYouTubeCapability.READ_COMMENTS))
            if (ANALYTICS in scopes) add(CreatorYouTubeCapability.READ_ANALYTICS)
            if (SCOPE_UPLOAD in scopes) add(CreatorYouTubeCapability.UPLOAD_VIDEO)
            if (MANAGE in scopes) addAll(setOf(CreatorYouTubeCapability.UPLOAD_THUMBNAIL, CreatorYouTubeCapability.EDIT_VIDEO, CreatorYouTubeCapability.CHANGE_VISIBILITY, CreatorYouTubeCapability.SCHEDULE_VIDEO, CreatorYouTubeCapability.REPLY_COMMENT, CreatorYouTubeCapability.MODERATE_COMMENT, CreatorYouTubeCapability.MANAGE_PLAYLIST))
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
    ): CreatorYouTubeVideoSummary = uploadVideoResumable(file, metadata, visibility, approval, null) { }

    override suspend fun uploadVideoResumable(
        file: File,
        metadata: CreatorYouTubeMetadata,
        visibility: CreatorYouTubeVisibility,
        approval: CreatorYouTubeChannelActionApproval,
        checkpoint: CreatorYouTubeUploadCheckpoint?,
        onCheckpoint: (CreatorYouTubeUploadCheckpoint) -> Unit
    ): CreatorYouTubeVideoSummary = withContext(Dispatchers.IO) {
        val t = auth(SCOPE_UPLOAD)
        require(file.isFile && file.length() > 0 && file.extension.equals("mp4", ignoreCase = true)) {
            "YouTube upload requires a verified MP4 file."
        }
        require(metadata.validate().isEmpty())
        require(visibility == CreatorYouTubeVisibility.PRIVATE) {
            "New uploads must be staged as private. Use a separate fresh owner approval to publish or schedule the uploaded video."
        }
        val fileHash = fileSha(file)
        val payload = sha("upload:$fileHash:${metadata.sha256()}:$visibility")
        approve(approval, CreatorYouTubeActionKind.UPLOAD, fileHash, payload)
        val total = file.length()
        val sessionUrl: URL
        val startOffset: Long
        if (checkpoint == null) {
            val body = JSONObject().put("snippet", JSONObject().put("title", metadata.title).put("description", metadata.youtubeDescription())
                .put("tags", JSONArray(metadata.tags)).put("categoryId", metadata.categoryId))
                .put("status", JSONObject().put("privacyStatus", visibility.api()).put("selfDeclaredMadeForKids", metadata.madeForKids))
            val init = URL("$UPLOAD_URL/videos?uploadType=resumable&part=snippet,status").openConnection() as HttpURLConnection
            init.requestMethod = "POST"; init.doOutput = true; init.instanceFollowRedirects = false; init.connectTimeout = 15_000; init.readTimeout = 60_000
            init.setRequestProperty("Authorization", "Bearer $t")
            init.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            init.setRequestProperty("X-Upload-Content-Type", "video/mp4")
            init.setRequestProperty("X-Upload-Content-Length", total.toString())
            val location = try {
                init.outputStream.use { it.write(body.toString().toByteArray()) }
                check(init.responseCode in 200..299) { apiError(init) }
                init.getHeaderField("Location") ?: error("YouTube did not return a resumable upload URL.")
            } finally { init.disconnect() }
            sessionUrl = validateYouTubeUploadSessionUrl(location)
            startOffset = 0L
            onCheckpoint(CreatorYouTubeUploadCheckpoint(sessionUrl.toString(), 0L, total))
        } else {
            require(checkpoint.totalBytes == total) { "Saved YouTube session belongs to a different video size." }
            sessionUrl = validateYouTubeUploadSessionUrl(checkpoint.sessionUrl)
            startOffset = checkpoint.nextOffsetBytes
            require(startOffset in 0L..total) { "Saved YouTube upload offset is outside the current video." }
        }

        val result = uploadResumableChunks(sessionUrl, t, file, startOffset) { offset ->
            onCheckpoint(CreatorYouTubeUploadCheckpoint(sessionUrl.toString(), offset, total))
        }
        val id = result.optString("id")
        check(id.isNotBlank()) { "YouTube returned no video ID." }
        CreatorYouTubeVideoSummary(id, metadata.title, metadata.description, visibility, null, null, null, null, null)
    }

    /**
     * Uploads aligned chunks and queries the server-confirmed offset after transient I/O failures.
     * A checkpoint is emitted only from a server-acknowledged offset, never from bytes merely written locally.
     */
    private fun uploadResumableChunks(
        sessionUrl: URL,
        token: String,
        file: File,
        startOffset: Long,
        onOffsetAcknowledged: (Long) -> Unit
    ): JSONObject {
        val total = file.length()
        require(startOffset in 0L..total)
        var offset = startOffset
        var failures = 0
        fun persistAcknowledgedOffset(value: Long) {
            try {
                onOffsetAcknowledged(value)
            } catch (error: Exception) {
                throw IllegalStateException("Could not persist the acknowledged YouTube upload checkpoint.", error)
            }
        }
        if (offset == total) {
            val status = queryResumableUploadStatus(sessionUrl, token, total)
            status.completed?.let { return it }
            offset = status.nextOffset
            persistAcknowledgedOffset(offset)
        }
        RandomAccessFile(file, "r").use { source ->
            while (offset < total) {
                val length = minOf(UPLOAD_CHUNK_BYTES.toLong(), total - offset).toInt()
                val bytes = ByteArray(length)
                source.seek(offset)
                source.readFully(bytes)
                val connection = sessionUrl.openConnection() as HttpURLConnection
                connection.requestMethod = "PUT"
                connection.doOutput = true
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 120_000
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Content-Type", "video/mp4")
                connection.setRequestProperty("Content-Range", "bytes $offset-${offset + length - 1}/$total")
                connection.setFixedLengthStreamingMode(length)
                try {
                    connection.outputStream.use { it.write(bytes) }
                    when (val code = connection.responseCode) {
                        200, 201 -> return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                        308 -> {
                            val acknowledged = parseYouTubeAcknowledgedUploadOffset(connection.getHeaderField("Range"), total)
                            if (acknowledged <= offset) throw IOException("YouTube did not acknowledge forward upload progress.")
                            offset = acknowledged
                            persistAcknowledgedOffset(offset)
                            failures = 0
                        }
                        else -> {
                            val detail = apiError(connection)
                            if (code == 429 || code >= 500) throw IOException(detail)
                            throw IllegalStateException(detail)
                        }
                    }
                } catch (io: IOException) {
                    if (++failures > MAX_UPLOAD_CHUNK_RETRIES) throw io
                    val status = queryResumableUploadStatus(sessionUrl, token, total)
                    status.completed?.let { return it }
                    offset = status.nextOffset
                    persistAcknowledgedOffset(offset)
                } finally {
                    connection.disconnect()
                }
            }
        }
        throw IOException("YouTube upload ended without a completed video response.")
    }

    private data class UploadStatus(val nextOffset: Long, val completed: JSONObject? = null)

    private fun queryResumableUploadStatus(sessionUrl: URL, token: String, total: Long): UploadStatus {
        val connection = sessionUrl.openConnection() as HttpURLConnection
        connection.requestMethod = "PUT"
        connection.doOutput = true
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 15_000
        connection.readTimeout = 60_000
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Content-Range", "bytes */$total")
        connection.setFixedLengthStreamingMode(0)
        try {
            connection.outputStream.use { }
            return when (connection.responseCode) {
                308 -> UploadStatus(acknowledgedUploadOffset(connection.getHeaderField("Range"), total))
                200, 201 -> UploadStatus(total, JSONObject(connection.inputStream.bufferedReader().use { it.readText() }))
                else -> {
                    val detail = apiError(connection)
                    if (connection.responseCode == 429 || connection.responseCode >= 500) throw IOException(detail)
                    throw IllegalStateException(detail)
                }
            }
        } finally {
            connection.disconnect()
        }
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
        check(session.isConnected()) { "Connect your Google/YouTube account first." }
        check(scope in session.grantedScopes()) { "Missing OAuth scope: $scope. Reconnect and grant this permission." }
        return session.accessToken()?.takeIf { it.isNotBlank() } ?: error("OAuth access token unavailable; reconnect.")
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
        const val UPLOAD_CHUNK_BYTES = 8 * 1024 * 1024
        const val MAX_UPLOAD_CHUNK_RETRIES = 3
    }
}
