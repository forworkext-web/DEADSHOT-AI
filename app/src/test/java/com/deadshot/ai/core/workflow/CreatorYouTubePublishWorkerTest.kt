package com.deadshot.ai.core.workflow

import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorYouTubePublishWorkerTest {
    @Test
    fun directIoFailureIsRetryable() {
        assertTrue(IOException("socket closed").hasIoCause())
    }

    @Test
    fun wrappedIoFailureIsRetryable() {
        val failure = IllegalStateException(
            "Upload outcome is uncertain.",
            IOException("connection reset")
        )
        assertTrue(failure.hasIoCause())
    }

    @Test
    fun permissionAndApiValidationFailuresAreNotRetryable() {
        assertFalse(IllegalStateException("Missing OAuth scope").hasIoCause())
        assertFalse(IllegalArgumentException("Invalid metadata").hasIoCause())
    }

    @Test
    fun nestedCauseChainIsInspected() {
        val failure = IllegalStateException(
            "outer",
            RuntimeException("middle", IOException("timeout"))
        )
        assertTrue(failure.hasIoCause())
    
    @Test
    fun uploadRetriesOnlyWhenTheSameSessionWasPersisted() {
        assertTrue(canRetryYouTubeOperation(
            "UPLOAD_PRIVATE",
            CreatorYouTubeJobState.UPLOAD_PENDING,
            hasUploadSession = true,
            hasUploadedVideo = false,
            visibility = CreatorYouTubeVisibility.PRIVATE
        ))
        assertFalse(canRetryYouTubeOperation(
            "UPLOAD_PRIVATE",
            CreatorYouTubeJobState.UPLOAD_PENDING,
            hasUploadSession = false,
            hasUploadedVideo = false,
            visibility = CreatorYouTubeVisibility.PRIVATE
        ))
    }

    @Test
    fun visibilityRetryRequiresAnExistingVideoAndNonPrivateApprovedState() {
        assertTrue(canRetryYouTubeOperation(
            "PUBLISH_VISIBILITY",
            CreatorYouTubeJobState.APPROVED,
            hasUploadSession = false,
            hasUploadedVideo = true,
            visibility = CreatorYouTubeVisibility.PUBLIC
        ))
        assertFalse(canRetryYouTubeOperation(
            "PUBLISH_VISIBILITY",
            CreatorYouTubeJobState.APPROVED,
            hasUploadSession = false,
            hasUploadedVideo = false,
            visibility = CreatorYouTubeVisibility.PUBLIC
        ))
        assertFalse(canRetryYouTubeOperation(
            "PUBLISH_VISIBILITY",
            CreatorYouTubeJobState.APPROVED,
            hasUploadSession = false,
            hasUploadedVideo = true,
            visibility = CreatorYouTubeVisibility.PRIVATE
        ))
    }

}
}
