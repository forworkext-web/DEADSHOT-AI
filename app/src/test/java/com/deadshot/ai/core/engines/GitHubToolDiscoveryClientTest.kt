package com.deadshot.ai.core.engines

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubToolDiscoveryClientTest {
    private val sha = "0123456789abcdef0123456789abcdef01234567"

    @Test
    fun discoversAndPinsAndroidRepositoryAndItsCommitLicence() = runBlocking {
        val requested = mutableListOf<String>()
        val transport = GitHubToolHttpTransport { url ->
            requested += url
            when {
                url.contains("/search/repositories?") ->
                    """{"items":[{"full_name":"sample/pdf-tool"}]}"""
                url.endsWith("/repos/sample/pdf-tool") ->
                    """{"full_name":"sample/pdf-tool","archived":false,"disabled":false,"default_branch":"main","language":"Kotlin","topics":["android","pdf"],"stargazers_count":120,"size":512,"description":"PDF extraction for Android","open_issues_count":3,"pushed_at":"2026-01-01T00:00:00Z"}"""
                url.contains("/commits/main") ->
                    """{"sha":"$sha"}"""
                url.contains("/license?ref=$sha") ->
                    """{"license":{"spdx_id":"Apache-2.0"}}"""
                url.contains("/commits/$sha") ->
                    """{"sha":"$sha"}"""
                else -> error("Unexpected GitHub API request: $url")
            }
        }
        val client = GitHubToolDiscoveryClient(transport)
        val results = client.discover("PDF extraction Android")
        assertEquals(1, results.size)
        assertEquals("sample/pdf-tool", results.single().repository)
        assertEquals(sha, results.single().pinnedCommitSha)
        assertEquals("Apache-2.0", results.single().licenseSpdx)
        assertTrue(results.single().compatible)
        assertTrue(requested.any { it.contains("/license?ref=$sha") })
        assertTrue(client.revalidate(results.single()))
    }

    @Test
    fun doesNotOfferArchivedRepository() = runBlocking {
        val transport = GitHubToolHttpTransport { url ->
            when {
                url.contains("/search/repositories?") ->
                    """{"items":[{"full_name":"sample/archived-tool"}]}"""
                url.endsWith("/repos/sample/archived-tool") ->
                    """{"full_name":"sample/archived-tool","archived":true,"default_branch":"main"}"""
                else -> error("Archived repo should not be inspected further.")
            }
        }
        assertTrue(GitHubToolDiscoveryClient(transport).discover("archive parser").isEmpty())
    }

    @Test
    fun classifiesNonAndroidLanguageAsRemoteAndNotLocallyCompatible() = runBlocking {
        val transport = GitHubToolHttpTransport { url ->
            when {
                url.contains("/search/repositories?") ->
                    """{"items":[{"full_name":"sample/python-tool"}]}"""
                url.endsWith("/repos/sample/python-tool") ->
                    """{"full_name":"sample/python-tool","archived":false,"disabled":false,"default_branch":"main","language":"Python","topics":["automation"],"stargazers_count":10,"size":10,"description":"A Python automation tool","open_issues_count":0}"""
                url.contains("/commits/main") -> """{"sha":"$sha"}"""
                url.contains("/license?ref=$sha") -> """{"license":{"spdx_id":"MIT"}}"""
                else -> error("Unexpected request: $url")
            }
        }
        val result = GitHubToolDiscoveryClient(transport).discover("automation helper").single()
        assertEquals(GitHubToolExecutionTarget.REMOTE_WORKER, result.executionTarget)
        assertFalse(result.compatible)
    }
    @Test
    fun preservesBengaliSearchTermsWhenBuildingGitHubQuery() = runBlocking {
        var searchUrl = ""
        val transport = GitHubToolHttpTransport { url ->
            searchUrl = url
            """{"items":[]}"""
        }
        GitHubToolDiscoveryClient(transport).discover("বাংলা OCR টুল")
        val decodedQuery = java.net.URLDecoder.decode(searchUrl.substringAfter("q=").substringBefore("&"), "UTF-8")
        assertTrue(decodedQuery.contains("বাংলা OCR টুল"))
        assertTrue(decodedQuery.contains("in:name,description,readme"))
    }

}
