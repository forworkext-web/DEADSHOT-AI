package com.deadshot.ai.core.github

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

enum class RepositoryLicenseDisposition { ALLOWLISTED, REVIEW_REQUIRED, PROHIBITED }
enum class RepositoryRecommendation { ANDROID_CANDIDATE, REFERENCE_ONLY, REVIEW_REQUIRED, REJECT }

data class GitHubRepositoryAudit(
    val fullName: String, val isPrivate: Boolean, val archived: Boolean,
    val defaultBranch: String, val licenseSpdx: String?,
    val licenseDisposition: RepositoryLicenseDisposition, val primaryLanguage: String?,
    val kotlinFileCount: Int, val javaFileCount: Int, val nativeCppFileCount: Int,
    val hasAndroidManifest: Boolean, val hasGradleBuild: Boolean, val hasGradleWrapper: Boolean,
    val sourceTreeTruncated: Boolean, val recommendation: RepositoryRecommendation,
    val warnings: List<String>
)

/** Read-only public GitHub metadata/tree inspection. It never clones or executes repository code. */
class GitHubRepositoryInspector {
    suspend fun inspectPublicRepository(owner: String, repository: String): GitHubRepositoryAudit =
        withContext(Dispatchers.IO) {
            require(OWNER_REPO_PART.matches(owner) && OWNER_REPO_PART.matches(repository)) {
                "GitHub owner/repository name is invalid."
            }
            val base = "https://api.github.com/repos/$owner/$repository"
            val metadata = readJson(base)
            require(!metadata.optBoolean("private", false)) {
                "This inspector currently audits public repositories only."
            }
            val branch = metadata.optString("default_branch").takeIf { it.isNotBlank() }
                ?: throw IOException("GitHub did not expose a default branch.")
            val tree = readJson("$base/git/trees/${encodePathSegment(branch)}?recursive=1")
            summarize(metadata, tree)
        }

    companion object {
        private val OWNER_REPO_PART = Regex("^[A-Za-z0-9_.-]{1,100}$")
        private const val MAX_RESPONSE_BYTES = 3 * 1024 * 1024
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000

        internal fun summarize(metadata: JSONObject, tree: JSONObject): GitHubRepositoryAudit {
            val fullName = metadata.optString("full_name")
            require(fullName.contains("/") && fullName.length <= 220) { "GitHub repository metadata is invalid." }
            val isPrivate = metadata.optBoolean("private", false)
            val archived = metadata.optBoolean("archived", false)
            val branch = metadata.optString("default_branch")
            val license = metadata.optJSONObject("license")?.optString("spdx_id")
                ?.takeIf { it.isNotBlank() && !it.equals("NOASSERTION", true) }
            val licenseDisposition = licenseDisposition(license)
            val entries = tree.optJSONArray("tree") ?: JSONArray()
            val paths = buildList {
                for (index in 0 until entries.length()) {
                    val entry = entries.optJSONObject(index) ?: continue
                    if (entry.optString("type") == "blob") {
                        entry.optString("path").takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }
            val lower = paths.map { it.lowercase() }
            val hasManifest = lower.any { it.endsWith("androidmanifest.xml") }
            val hasGradle = lower.any {
                it == "build.gradle" || it == "build.gradle.kts" ||
                    it.endsWith("/build.gradle") || it.endsWith("/build.gradle.kts")
            }
            val hasWrapper = lower.any { it == "gradlew" || it.endsWith("/gradlew") }
            val truncated = tree.optBoolean("truncated", false)
            val warnings = buildList {
                if (archived) add("Repository is archived and may not receive security fixes.")
                if (license == null) add("No recognised SPDX license was declared.")
                if (licenseDisposition == RepositoryLicenseDisposition.REVIEW_REQUIRED) add("License requires review.")
                if (licenseDisposition == RepositoryLicenseDisposition.PROHIBITED) add("License is blocked by an explicit integration policy.")
                if (licenseDisposition == RepositoryLicenseDisposition.REVIEW_REQUIRED && license?.startsWith("GPL", true) == true ||
                    license?.startsWith("AGPL", true) == true
                ) add("Copyleft license requires compatibility/legal review before integration.")
                if (!hasManifest || !hasGradle) add("Android manifest/Gradle markers are incomplete; porting may be required.")
                if (truncated) add("GitHub returned a truncated tree; the inventory is incomplete.")
                add("Metadata/tree inspection is not a source-code security audit or build verification.")
            }
            val recommendation = when {
                isPrivate -> RepositoryRecommendation.REVIEW_REQUIRED
                licenseDisposition == RepositoryLicenseDisposition.PROHIBITED -> RepositoryRecommendation.REJECT
                licenseDisposition != RepositoryLicenseDisposition.ALLOWLISTED -> RepositoryRecommendation.REVIEW_REQUIRED
                archived || truncated -> RepositoryRecommendation.REFERENCE_ONLY
                hasManifest && hasGradle -> RepositoryRecommendation.ANDROID_CANDIDATE
                else -> RepositoryRecommendation.REFERENCE_ONLY
            }
            return GitHubRepositoryAudit(
                fullName = fullName, isPrivate = isPrivate, archived = archived,
                defaultBranch = branch, licenseSpdx = license, licenseDisposition = licenseDisposition,
                primaryLanguage = metadata.optString("language").takeIf { it.isNotBlank() && it != "null" },
                kotlinFileCount = lower.count { it.endsWith(".kt") },
                javaFileCount = lower.count { it.endsWith(".java") },
                nativeCppFileCount = lower.count { it.endsWith(".cpp") || it.endsWith(".cc") || it.endsWith(".h") || it.endsWith(".hpp") },
                hasAndroidManifest = hasManifest, hasGradleBuild = hasGradle, hasGradleWrapper = hasWrapper,
                sourceTreeTruncated = truncated, recommendation = recommendation, warnings = warnings
            )
        }

        private fun licenseDisposition(spdx: String?): RepositoryLicenseDisposition {
            if (spdx.isNullOrBlank()) return RepositoryLicenseDisposition.REVIEW_REQUIRED
            // Never decide legal compatibility from the license family alone.
            // Copyleft, source-available, commercial and unknown terms require
            // explicit review; only the small permissive allowlist is auto-cleared.
            return when (spdx.uppercase()) {
                "MIT", "APACHE-2.0", "BSD-2-CLAUSE", "BSD-3-CLAUSE", "ISC", "0BSD" ->
                    RepositoryLicenseDisposition.ALLOWLISTED
                else -> RepositoryLicenseDisposition.REVIEW_REQUIRED
            }
        }

        private fun encodePathSegment(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

        private fun readJson(url: String): JSONObject {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "DEADSHOT-AI-Repository-Inspector/1.0")
            }
            try {
                val status = connection.responseCode
                val input = if (status in 200..299) connection.inputStream else connection.errorStream
                val payload = input?.use { stream ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8 * 1024)
                    var total = 0
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_RESPONSE_BYTES) throw IOException("GitHub response exceeded the 3 MiB limit.")
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                } ?: ByteArray(0)
                if (status !in 200..299) {
                    val detail = runCatching {
                        JSONObject(String(payload, StandardCharsets.UTF_8)).optString("message")
                    }.getOrNull().orEmpty()
                    throw IOException("GitHub inspection failed (HTTP $status): ${detail.take(300)}")
                }
                return JSONObject(String(payload, StandardCharsets.UTF_8))
            } finally {
                connection.disconnect()
            }
        }
    }
}
