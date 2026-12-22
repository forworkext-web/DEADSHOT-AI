package com.deadshot.ai

import com.deadshot.ai.core.workflow.validateYouTubeUploadSessionUrl
import org.junit.Assert.*
import org.junit.Test

class YouTubeUploadSessionUrlSecurityTest {
    @Test fun acceptsOnlyGoogleResumableUploadSessionUrls() {
        val url = validateYouTubeUploadSessionUrl(
            "https://www.googleapis.com/upload/youtube/v3/videos?upload_id=abc123"
        )
        assertEquals("https", url.protocol)
        assertEquals("www.googleapis.com", url.host)
        assertEquals("/upload/youtube/v3/videos", url.path)
    }

    @Test fun rejectsNonHttpsAndLookalikeHosts() {
        val invalid = listOf(
            "http://www.googleapis.com/upload/youtube/v3/videos?upload_id=abc",
            "https://www.googleapis.com.evil.test/upload/youtube/v3/videos?upload_id=abc",
            "https://evil.test/upload/youtube/v3/videos?upload_id=abc",
            "https://user@www.googleapis.com/upload/youtube/v3/videos?upload_id=abc",
            "https://www.googleapis.com:8443/upload/youtube/v3/videos?upload_id=abc"
        )
        invalid.forEach { raw ->
            try {
                validateYouTubeUploadSessionUrl(raw)
                fail("Unsafe upload session URL must be rejected: $raw")
            } catch (_: IllegalArgumentException) {
                // Expected fail-closed behavior.
            }
        }
    }

    @Test fun rejectsWrongPathOrMissingUploadId() {
        val invalid = listOf(
            "https://www.googleapis.com/upload/youtube/v3/channels?upload_id=abc",
            "https://www.googleapis.com/upload/youtube/v3/videos",
            "https://www.googleapis.com/upload/youtube/v3/videos?upload_id="
        )
        invalid.forEach { raw ->
            try {
                validateYouTubeUploadSessionUrl(raw)
                fail("Malformed upload session URL must be rejected: $raw")
            } catch (_: IllegalArgumentException) {
                // Expected fail-closed behavior.
            }
        }
    }
}
