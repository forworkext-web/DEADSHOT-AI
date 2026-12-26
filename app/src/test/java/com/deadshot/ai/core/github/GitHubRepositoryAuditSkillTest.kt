package com.deadshot.ai.core.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubRepositoryAuditSkillTest {
    @Test
    fun parsesPublicRepositoryUrl() {
        val target = parseGitHubRepositoryTarget("Inspect https://github.com/example/photo-engine")
        assertEquals("example", target.owner)
        assertEquals("photo-engine", target.repository)
    }

    @Test
    fun parsesOwnerRepositoryPairAndGitSuffix() {
        val target = parseGitHubRepositoryTarget("Audit example/android-engine.git")
        assertEquals("example", target.owner)
        assertEquals("android-engine", target.repository)
    }

    @Test
    fun rejectsInstructionsWithoutRepositoryTarget() {
        assertTrue(runCatching { parseGitHubRepositoryTarget("Search for photo tools") }.isFailure)
    }
}
