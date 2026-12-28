package com.deadshot.ai

import com.deadshot.ai.core.skills.parseYouTubeCommunityReadRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class YouTubeCommunityReadRequestTest {
    @Test fun parsesBoundedReadOnlyRequest() {
        val parsed = parseYouTubeCommunityReadRequest(
            "VIDEO_ID: abcdef_1234\nPAGE_SIZE: 40\nPAGE_TOKEN: opaque-page-token"
        )
        assertEquals("abcdef_1234", parsed.videoId)
        assertEquals(40, parsed.pageSize)
        assertEquals("opaque-page-token", parsed.pageToken)
    }

    @Test fun appliesSafeDefaultPageSize() {
        assertEquals(25, parseYouTubeCommunityReadRequest("VIDEO_ID: abcdef12345").pageSize)
    }

    @Test fun rejectsMissingMalformedAndOversizedRequests() {
        assertFalse(runCatching { parseYouTubeCommunityReadRequest("PAGE_SIZE: 20") }.isSuccess)
        assertFalse(runCatching { parseYouTubeCommunityReadRequest("VIDEO_ID: https://evil.example") }.isSuccess)
        assertFalse(runCatching { parseYouTubeCommunityReadRequest("VIDEO_ID: abcdef1234\nPAGE_SIZE: 51") }.isSuccess)
        assertFalse(runCatching { parseYouTubeCommunityReadRequest("x".repeat(2_001)) }.isSuccess)
    }
}
