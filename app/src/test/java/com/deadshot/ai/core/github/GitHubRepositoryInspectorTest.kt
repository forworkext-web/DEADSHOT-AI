package com.deadshot.ai.core.github

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubRepositoryInspectorTest {
    private fun metadata(license: String = "Apache-2.0", archived: Boolean = false) =
        JSONObject().put("full_name", "example/android-engine").put("private", false)
            .put("archived", archived).put("default_branch", "main").put("language", "Kotlin")
            .put("license", JSONObject().put("spdx_id", license))

    private fun tree(truncated: Boolean = false) = JSONObject().put("truncated", truncated).put(
        "tree", JSONArray()
            .put(JSONObject().put("type", "blob").put("path", "app/src/main/AndroidManifest.xml"))
            .put(JSONObject().put("type", "blob").put("path", "app/build.gradle.kts"))
            .put(JSONObject().put("type", "blob").put("path", "app/src/main/java/Main.kt"))
            .put(JSONObject().put("type", "blob").put("path", "native/engine.cpp"))
            .put(JSONObject().put("type", "blob").put("path", "gradlew"))
    )

    @Test fun compatibleAndroidRepositoryIsOnlyACandidate() {
        val result = GitHubRepositoryInspector.summarize(metadata(), tree())
        assertEquals(RepositoryRecommendation.ANDROID_CANDIDATE, result.recommendation)
        assertEquals(1, result.kotlinFileCount)
        assertEquals(1, result.nativeCppFileCount)
        assertTrue(result.hasAndroidManifest && result.hasGradleBuild && result.hasGradleWrapper)
        assertFalse(result.warnings.isEmpty())
    }

    @Test fun copyleftRepositoryRequiresLegalReviewAndIsNotAutoApproved() {
        val result = GitHubRepositoryInspector.summarize(metadata("GPL-3.0"), tree())
        assertEquals(RepositoryLicenseDisposition.REVIEW_REQUIRED, result.licenseDisposition)
        assertEquals(RepositoryRecommendation.REVIEW_REQUIRED, result.recommendation)
        assertTrue(result.warnings.any { it.contains("Copyleft license") })
    }

    @Test fun commercialAndUnknownLicensesRequireReview() {
        for (license in listOf("AGPL-3.0-only", "BUSL-1.1", "LicenseRef-Commercial")) {
            val result = GitHubRepositoryInspector.summarize(metadata(license), tree())
            assertEquals(RepositoryLicenseDisposition.REVIEW_REQUIRED, result.licenseDisposition)
            assertEquals(RepositoryRecommendation.REVIEW_REQUIRED, result.recommendation)
        }
    }

    @Test fun missingLicenseRequiresReview() {
        val root = metadata().put("license", JSONObject().put("spdx_id", "NOASSERTION"))
        val result = GitHubRepositoryInspector.summarize(root, tree())
        assertEquals(RepositoryRecommendation.REVIEW_REQUIRED, result.recommendation)
    }

    @Test fun archivedOrTruncatedRepositoryIsReferenceOnly() {
        assertEquals(RepositoryRecommendation.REFERENCE_ONLY,
            GitHubRepositoryInspector.summarize(metadata(archived = true), tree()).recommendation)
        assertEquals(RepositoryRecommendation.REFERENCE_ONLY,
            GitHubRepositoryInspector.summarize(metadata(), tree(true)).recommendation)
    }

    @Test fun invalidRepositoryNameIsRejectedBeforeNetworkAccess() = runBlocking {
        assertTrue(runCatching {
            GitHubRepositoryInspector().inspectPublicRepository("../owner", "repo")
        }.isFailure)
    }
}
