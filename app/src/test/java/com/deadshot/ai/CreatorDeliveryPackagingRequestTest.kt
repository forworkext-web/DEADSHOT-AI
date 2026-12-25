package com.deadshot.ai

import com.deadshot.ai.core.skills.parseCreatorDeliveryPackagingRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorDeliveryPackagingRequestTest {
    private val sha1 = "1".repeat(64)
    private val sha2 = "2".repeat(64)
    private val sha3 = "3".repeat(64)
    private val sha4 = "4".repeat(64)

    private fun validRequest() = """
        DOCUMENTARY_PROJECT_ID: documentary_001
        DOCUMENTARY_SHA256: $sha1
        SHORT_1_PROJECT_ID: short_001
        SHORT_1_SHA256: $sha2
        SHORT_2_PROJECT_ID: short_002
        SHORT_2_SHA256: $sha3
        SHORT_3_PROJECT_ID: short_003
        SHORT_3_SHA256: $sha4
        METADATA_PATH: exports/metadata-and-references.txt
        THUMBNAIL_1_PATH: thumbnails/thumb-1.png
        THUMBNAIL_2_PATH: thumbnails/thumb-2.png
        THUMBNAIL_3_PATH: thumbnails/thumb-3.webp
    """.trimIndent()

    @Test fun parsesExactlyOneDocumentaryThreeShortsAndThreeThumbnails() {
        val result = parseCreatorDeliveryPackagingRequest(validRequest())
        assertEquals("documentary_001", result.documentaryProjectId)
        assertEquals(3, result.shortProjectIds.size)
        assertEquals(3, result.thumbnailRelativePaths.size)
        assertEquals("exports/metadata-and-references.txt", result.metadataRelativePath)
    }


    @Test fun autoModeSelectsGeneratedDocumentaryThumbnailSetAndMetadataComposer() {
        val automatic = validRequest()
            .replace("METADATA_PATH: exports/metadata-and-references.txt", "METADATA_PATH: AUTO")
            .replace("THUMBNAIL_1_PATH: thumbnails/thumb-1.png\n        THUMBNAIL_2_PATH: thumbnails/thumb-2.png\n        THUMBNAIL_3_PATH: thumbnails/thumb-3.webp", "THUMBNAILS: AUTO")
        val result = parseCreatorDeliveryPackagingRequest(automatic)
        assertEquals("AUTO", result.metadataRelativePath)
        assertEquals(
            listOf(
                "documentary_001/generated/thumbnails/thumbnail-01.png",
                "documentary_001/generated/thumbnails/thumbnail-02.png",
                "documentary_001/generated/thumbnails/thumbnail-03.png"
            ),
            result.thumbnailRelativePaths
        )
    }

    @Test fun acceptsFiveThumbnailOptions() {
        val request = validRequest().replace(
            "THUMBNAIL_3_PATH: thumbnails/thumb-3.webp",
            """THUMBNAIL_3_PATH: thumbnails/thumb-3.webp
THUMBNAIL_4_PATH: thumbnails/thumb-4.jpg
THUMBNAIL_5_PATH: thumbnails/thumb-5.png"""
        )
        assertEquals(5, parseCreatorDeliveryPackagingRequest(request).thumbnailRelativePaths.size)
    }

    @Test fun rejectsMissingShortsMetadataAndUnsafePaths() {
        assertFalse(runCatching {
            parseCreatorDeliveryPackagingRequest(validRequest().replace("SHORT_3_SHA256: $sha4", ""))
        }.isSuccess)
        assertFalse(runCatching {
            parseCreatorDeliveryPackagingRequest(validRequest().replace(
                "METADATA_PATH: exports/metadata-and-references.txt", "METADATA_PATH: ../private.txt"
            ))
        }.isSuccess)
        assertFalse(runCatching {
            parseCreatorDeliveryPackagingRequest(validRequest().replace(
                "SHORT_2_PROJECT_ID: short_002", "SHORT_2_PROJECT_ID: short_001"
            ))
        }.isSuccess)
    }

    @Test fun rejectsFourOrSixThumbnailFiles() {
        val four = validRequest().replace(
            "THUMBNAIL_3_PATH: thumbnails/thumb-3.webp",
            """THUMBNAIL_3_PATH: thumbnails/thumb-3.webp
THUMBNAIL_4_PATH: thumbnails/thumb-4.jpg"""
        )
        assertTrue(runCatching { parseCreatorDeliveryPackagingRequest(four) }.isFailure)
    }

    @Test fun rejectsMalformedHashes() {
        assertTrue(runCatching {
            parseCreatorDeliveryPackagingRequest(validRequest().replace("DOCUMENTARY_SHA256: $sha1", "DOCUMENTARY_SHA256: bad"))
        }.isFailure)
    }
}
