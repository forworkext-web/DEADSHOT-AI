package com.deadshot.ai

import com.deadshot.ai.core.workflow.parseYouTubeAcknowledgedUploadOffset
import com.deadshot.ai.core.workflow.validateYouTubeUploadSessionUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class CreatorYouTubeApiClientTest {
    @Test fun acceptsOnlyExpectedGoogleResumableUploadSessionUrl() {
        val raw = "https://www.googleapis.com/upload/youtube/v3/videos?upload_id=session-123"
        assertEquals(raw, validateYouTubeUploadSessionUrl(raw).toString())
    }

    @Test fun rejectsUntrustedUploadSessionUrls() {
        val invalid = listOf(
            "http://www.googleapis.com/upload/youtube/v3/videos?upload_id=x",
            "https://attacker.example/upload/youtube/v3/videos?upload_id=x",
            "https://www.googleapis.com.evil.example/upload/youtube/v3/videos?upload_id=x",
            "https://user@www.googleapis.com/upload/youtube/v3/videos?upload_id=x",
            "https://www.googleapis.com:444/upload/youtube/v3/videos?upload_id=x",
            "https://www.googleapis.com/upload/other/v3/videos?upload_id=x",
            "https://www.googleapis.com/upload/youtube/v3/videos",
            "https://www.googleapis.com/upload/youtube/v3/videos?upload_id="
        )
        invalid.forEach { raw ->
            try {
                validateYouTubeUploadSessionUrl(raw)
                fail("Expected unsafe upload URL to be rejected: $raw")
            } catch (_: IllegalArgumentException) {
                // Expected: the upload URL must be pinned to Google's exact HTTPS endpoint.
            }
        }
    }

    @Test fun convertsInclusiveServerRangeToNextByteOffset() {
        assertEquals(0L, parseYouTubeAcknowledgedUploadOffset(null, 1_000L))
        assertEquals(0L, parseYouTubeAcknowledgedUploadOffset("", 1_000L))
        assertEquals(1L, parseYouTubeAcknowledgedUploadOffset("bytes=0-0", 1_000L))
        assertEquals(524_288L, parseYouTubeAcknowledgedUploadOffset("bytes=0-524287", 1_000_000L))
        assertEquals(1_000L, parseYouTubeAcknowledgedUploadOffset("bytes=0-999", 1_000L))
    }

    @Test fun rejectsMalformedOrOutOfBoundsServerRanges() {
        val invalid = listOf("bytes=1-10", "bytes=0-x", "bytes=0-1000", "items=0-1", "bytes=0--1")
        invalid.forEach { range ->
            try {
                parseYouTubeAcknowledgedUploadOffset(range, 1_000L)
                fail("Expected invalid Range header to be rejected: $range")
            } catch (_: IOException) {
                // Expected: malformed server acknowledgements must not control file offsets.
            }
        }
        try {
            parseYouTubeAcknowledgedUploadOffset(null, 0L)
            fail("Zero-byte uploads are invalid.")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
