package com.deadshot.ai.core.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubRepositoryCloneServiceTest {
    @Test
    fun acceptsNormalCodeloadPathsAndNormalizesWindowsSeparators() {
        assertEquals(
            listOf("repository-commit", "app", "src", "MainActivity.kt"),
            normalizeSafeGitHubArchivePath("repository-commit\\app\\src\\MainActivity.kt")
        )
    }

    @Test
    fun rejectsParentTraversalAndAbsolutePaths() {
        listOf(
            "../escape.txt",
            "repo/../../escape.txt",
            "/etc/passwd",
            "C:/Windows/system.ini",
            "repo/C:/Windows/system.ini"
        ).forEach { candidate ->
            assertTrue("Expected unsafe path to be rejected: $candidate",
                runCatching { normalizeSafeGitHubArchivePath(candidate) }.isFailure)
        }
    }

    @Test
    fun rejectsControlCharactersAndEmptyEntries() {
        assertTrue(runCatching { normalizeSafeGitHubArchivePath("") }.isFailure)
        assertTrue(runCatching { normalizeSafeGitHubArchivePath("repo/" + 1.toChar() + "file") }.isFailure)
    }
}
