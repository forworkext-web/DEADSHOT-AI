package com.deadshot.ai.core.workflow

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubTokenFreshnessTest {
    @Test fun tokenMustHaveAtLeastOneMinuteRemaining() {
        assertTrue(isGitHubTokenFresh(expiresAtEpochMillis = 200_001L, nowEpochMillis = 100_000L))
        assertFalse(isGitHubTokenFresh(expiresAtEpochMillis = 160_000L, nowEpochMillis = 100_000L))
        assertFalse(isGitHubTokenFresh(expiresAtEpochMillis = 99_999L, nowEpochMillis = 100_000L))
    }
}
