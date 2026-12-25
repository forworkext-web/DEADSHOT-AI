package com.deadshot.ai.core.workflow

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class CodingEngineRunMonitorTest {
    private val sha = "d1ed92f666855d49ee0348ec861c683d720b95b7"

    @Test fun readsRunForExactImmutableSha() = runBlocking {
        var requestedSha = ""
        val monitor = CodingEngineRunMonitor(
            CodingEngineGitHubTokenProvider { "test-token" },
            CodingEngineRunStatusTransport { _, source ->
                requestedSha = source
                CodingEngineRunStatus(123L, CodingEngineRunState.IN_PROGRESS, null,
                    "https://github.com/forworkext-web/DEADSHOT-AI/actions/runs/123", source)
            }
        )
        val result = monitor.latest(sha)
        assertEquals(sha, requestedSha)
        assertEquals(123L, result?.runId)
        assertEquals(CodingEngineRunState.IN_PROGRESS, result?.state)
        assertEquals(false, result?.isTerminal)
    }

    @Test fun missingRunIsNotReportedAsSuccess() = runBlocking {
        val monitor = CodingEngineRunMonitor(
            CodingEngineGitHubTokenProvider { "test-token" },
            CodingEngineRunStatusTransport { _, _ -> null }
        )
        assertNull(monitor.latest(sha))
    }

    @Test fun rejectsMutableRefsBeforeNetwork() = runBlocking {
        var called = false
        val monitor = CodingEngineRunMonitor(
            CodingEngineGitHubTokenProvider { "test-token" },
            CodingEngineRunStatusTransport { _, _ -> called = true; null }
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { monitor.latest("main") }
        }
        assertEquals(false, called)
    }

    @Test fun runTitleMustContainTheExactInputSha() {
        assertEquals(
            true,
            codingEngineRunMatchesSourceSha(
                displayTitle = "Coding Engineer source $sha",
                runName = "DEADSHOT AI - Coding Engineer Isolated Validation",
                sourceCommitSha = sha
            )
        )
        assertEquals(
            false,
            codingEngineRunMatchesSourceSha(
                displayTitle = "Coding Engineer source aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                runName = "DEADSHOT AI - Coding Engineer Isolated Validation",
                sourceCommitSha = sha
            )
        )
    }

    @Test fun missingTokenFailsClosed() = runBlocking {
        val monitor = CodingEngineRunMonitor(
            CodingEngineGitHubTokenProvider { null },
            CodingEngineRunStatusTransport { _, _ -> throw AssertionError("must not call transport") }
        )
        assertThrows(IOException::class.java) { runBlocking { monitor.latest(sha) } }
        Unit
    }
}
