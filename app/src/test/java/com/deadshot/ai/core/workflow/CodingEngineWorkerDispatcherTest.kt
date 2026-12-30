package com.deadshot.ai.core.workflow

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class CodingEngineWorkerDispatcherTest {
    private val sha = "d1ed92f666855d49ee0348ec861c683d720b95b7"

    @Test fun dispatchRequiresExplicitOwnerApproval() = runBlocking {
        var called = false
        val dispatcher = CodingEngineWorkerDispatcher(
            CodingEngineGitHubTokenProvider { "test-token" },
            CodingEngineDispatchTransport { _, _, _ -> called = true; 204 }
        )
        assertThrows(IllegalStateException::class.java) {
            runBlocking { dispatcher.dispatch(sha, CodingEngineValidationProfile.FULL, false) }
        }
        assertFalse(called)
    }

    @Test fun dispatchRejectsMutableOrInvalidSourceRefsBeforeNetwork() = runBlocking {
        var called = false
        val dispatcher = CodingEngineWorkerDispatcher(
            CodingEngineGitHubTokenProvider { "test-token" },
            CodingEngineDispatchTransport { _, _, _ -> called = true; 204 }
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { dispatcher.dispatch("main", CodingEngineValidationProfile.FULL, true) }
        }
        assertFalse(called)
    }

    @Test fun successfulDispatchReturnsImmutableReceipt() = runBlocking {
        var receivedSha = ""
        var receivedProfile: CodingEngineValidationProfile? = null
        val dispatcher = CodingEngineWorkerDispatcher(
            CodingEngineGitHubTokenProvider { "test-token" },
            CodingEngineDispatchTransport { _, source, profile ->
                receivedSha = source
                receivedProfile = profile
                204
            },
            now = { 1234L }
        )
        val receipt = dispatcher.dispatch(sha, CodingEngineValidationProfile.FULL, true)
        assertEquals(sha, receivedSha)
        assertEquals(CodingEngineValidationProfile.FULL, receivedProfile)
        assertEquals(sha, receipt.sourceCommitSha)
        assertEquals(1234L, receipt.acceptedAtEpochMillis)
        assertEquals("forworkext-web/DEADSHOT-AI", receipt.repository)
    }

    @Test fun missingTokenFailsClosed() = runBlocking {
        val dispatcher = CodingEngineWorkerDispatcher(
            CodingEngineGitHubTokenProvider { null },
            CodingEngineDispatchTransport { _, _, _ -> throw AssertionError("must not dispatch") }
        )
        assertThrows(IOException::class.java) {
            runBlocking { dispatcher.dispatch(sha, CodingEngineValidationProfile.FAST, true) }
        }
        Unit
    }

    @Test fun githubPermissionFailureIsReportedWithoutLeakingToken() = runBlocking {
        val dispatcher = CodingEngineWorkerDispatcher(
            CodingEngineGitHubTokenProvider { "never-print-this-token" },
            CodingEngineDispatchTransport { _, _, _ -> 403 }
        )
        val error = assertThrows(IOException::class.java) {
            runBlocking { dispatcher.dispatch(sha, CodingEngineValidationProfile.FAST, true) }
        }
        assertFalse(error.message.orEmpty().contains("never-print-this-token"))
    }
}
