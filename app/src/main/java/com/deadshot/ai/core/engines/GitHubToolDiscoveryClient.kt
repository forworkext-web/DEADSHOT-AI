package com.deadshot.ai.core.engines

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Public GitHub repository discovery. Search results are treated as untrusted
 * metadata: each result is re-fetched, its default-branch HEAD is pinned to a
 * full commit SHA, and its licence is resolved independently before it can be
 * offered for owner approval. This client never downloads or executes code.
 */
class GitHubToolDiscoveryClient(
    private val transport: GitHubToolHttpTransport = HttpGitHubToolHttpTransport()
) {
    suspend fun discover(
        taskDescription: String,
        platform: GitHubToolExecutionTarget = GitHubToolExecutionTarget.ANDROID_NATIVE,
        limit: Int = DEFAULT_LIMIT
    ): List<GitHubToolCandidate> {
        require(taskDescription.isNotBlank() && taskDescription.length <= MAX_QUERY_CHARS)
        require(limit in 1..MAX_LIMIT)
        val query = buildSearchQuery(taskDescription, platform)
        val search = JSONObject(transport.getJson(
            "https://api.github.com/search/repositories?q=${encode(query)}&sort=stars&order=desc&per_page=$limit"
        ))
        val items = search.optJSONArray("items") ?: JSONArray()
        val candidates = mutableListOf<GitHubToolCandidate>()
        for (index in 0 until minOf(items.length(), limit)) {
            val item = items.optJSONObject(index) ?: continue
            val fullName = item.optString("full_name")
            if (!REPOSITORY.matches(fullName)) continue
            val detail = try {
                transport.getJson("https://api.github.com/repos/$fullName")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
            val repo = runCatching { JSONObject(detail) }.getOrNull() ?: continue
            if (repo.optBoolean("archived", false) || repo.optBoolean("disabled", false)) continue
            val defaultBranch = repo.optString("default_branch")
            if (defaultBranch.isBlank() || defaultBranch.length > 128) continue
            val head = try {
                JSONObject(transport.getJson(
                    "https://api.github.com/repos/$fullName/commits/${encodePath(defaultBranch)}"
                )).optString("sha").lowercase()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ""
            }
            if (!FULL_SHA.matches(head)) continue

            val license = try {
                JSONObject(transport.getJson("https://api.github.com/repos/$fullName/license?ref=$head"))
                    .optJSONObject("license")?.optString("spdx_id")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }?.takeIf { it.isNotBlank() && it != "NOASSERTION" }
            val language = repo.optString("language").lowercase()
            val topics = repo.optJSONArray("topics").asStringList()
            val detected = detectTarget(language, topics, platform)
            val compatible = detected != GitHubToolExecutionTarget.REFERENCE_ONLY &&
                detected != GitHubToolExecutionTarget.REMOTE_WORKER
            val description = repo.optString("description").take(500)
            val sizeKb = repo.optLong("size", -1L)
            val warnings = buildList {
                if (license == null) add("Repository licence could not be independently resolved.")
                if (license != null && !isPermissive(license)) add("Licence requires owner/legal review.")
                if (detected == GitHubToolExecutionTarget.REMOTE_WORKER) add("This project needs a separate remote runtime.")
                if (detected == GitHubToolExecutionTarget.REFERENCE_ONLY) add("No supported Android execution target was detected.")
                if (repo.optInt("open_issues_count", 0) > 500) add("Repository has a high open-issue count; inspect maintenance status.")
                val pushed = repo.optString("pushed_at")
                if (pushed.isNotBlank() && runCatching {
                    java.time.Instant.parse(pushed).isBefore(java.time.Instant.now().minus(java.time.Duration.ofDays(730)))
                }.getOrDefault(false)) add("Repository has not been updated in over two years.")
            }
            val candidate = runCatching {
                GitHubToolCandidate(
                    repository = fullName,
                    repositoryUrl = "https://github.com/$fullName",
                    description = description.ifBlank { "No description supplied." },
                    stars = repo.optInt("stargazers_count", 0).coerceAtLeast(0),
                    archived = repo.optBoolean("archived", false),
                    defaultBranch = defaultBranch,
                    pinnedCommitSha = head,
                    licenseSpdx = license,
                    executionTarget = detected,
                    compatible = compatible,
                    requiresNetwork = false,
                    estimatedDownloadBytes = if (sizeKb >= 0) (sizeKb * 1024L).coerceAtMost(MAX_ARCHIVE_BYTES) else null,
                    capabilities = inferCapabilities(taskDescription, topics, language),
                    warnings = warnings
                ).also(GitHubToolCandidate::validate)
            }.getOrNull()
            if (candidate != null) candidates += candidate
        }
        return GitHubToolAcquisitionPolicy.rank(candidates)
    }

    /** Re-checks repository status, exact commit existence and licence immediately before install. */
    suspend fun revalidate(candidate: GitHubToolCandidate): Boolean {
        candidate.validate()
        val repo = try {
            JSONObject(transport.getJson("https://api.github.com/repos/${candidate.repository}"))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        }
        if (repo.optBoolean("archived", false) || repo.optBoolean("disabled", false)) return false
        val commit = try {
            JSONObject(transport.getJson(
                "https://api.github.com/repos/${candidate.repository}/commits/${candidate.pinnedCommitSha}"
            )).optString("sha").lowercase()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        }
        if (commit != candidate.pinnedCommitSha.lowercase()) return false
        val license = try {
            JSONObject(transport.getJson(
                "https://api.github.com/repos/${candidate.repository}/license?ref=${candidate.pinnedCommitSha}"
            )).optJSONObject("license")?.optString("spdx_id")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }?.takeIf { it.isNotBlank() && it != "NOASSERTION" } ?: return false
        return license.equals(candidate.licenseSpdx, ignoreCase = true)
    }

    private fun buildSearchQuery(task: String, target: GitHubToolExecutionTarget): String {
        // Search broadly across GitHub languages. Platform classification happens
        // after metadata inspection so useful Python/JS/server candidates are not
        // silently hidden from the owner merely because this device is Android.
        val terms = task.trim()
            .replace(Regex("[^\\p{L}\\p{N}\\p{M} +._-]"), " ")
            .split(Regex("\\s+"))
            .filter { it.codePointCount(0, it.length) >= 2 }
            .take(12)
            .joinToString(" ")
        return listOf(terms, "in:name,description,readme", "archived:false")
            .filter { it.isNotBlank() }.joinToString(" ")
    }

    private fun detectTarget(language: String, topics: List<String>, requested: GitHubToolExecutionTarget) =
        when {
            topics.any { it in setOf("android", "android-library", "jetpack-compose") } &&
                language in setOf("kotlin", "java") -> GitHubToolExecutionTarget.ANDROID_NATIVE
            language in setOf("kotlin", "java") && requested != GitHubToolExecutionTarget.ANDROID_NDK ->
                GitHubToolExecutionTarget.ANDROID_NATIVE
            language in setOf("c", "c++") -> GitHubToolExecutionTarget.ANDROID_NDK
            language in setOf("rust") -> GitHubToolExecutionTarget.ANDROID_NDK
            language == "javascript" -> GitHubToolExecutionTarget.JAVASCRIPT_SANDBOX
            language in setOf("python", "typescript", "go", "ruby", "php") ->
                GitHubToolExecutionTarget.REMOTE_WORKER
            else -> GitHubToolExecutionTarget.REFERENCE_ONLY
        }

    private fun inferCapabilities(task: String, topics: List<String>, language: String): Set<String> {
        val words = (task.lowercase().split(Regex("[^a-z0-9]+")) + topics + language)
            .filter { it.matches(CAPABILITY_TOKEN) }
        return words.take(24).map { "github.${it.replace('-', '_')}" }.toSet()
            .ifEmpty { setOf("github.external_tool") }
    }

    private fun isPermissive(spdx: String) = spdx.uppercase() in setOf(
        "MIT", "APACHE-2.0", "BSD-2-CLAUSE", "BSD-3-CLAUSE", "ISC", "0BSD"
    )

    private fun encode(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    private fun encodePath(value: String) = value.split('/').joinToString("/") { encode(it) }

    private fun JSONArray?.asStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (index in 0 until minOf(length(), 50)) {
                optString(index).takeIf { it.isNotBlank() }?.let(::add)
            }
        }
    }

    companion object {
        const val DEFAULT_LIMIT = 8
        const val MAX_LIMIT = 20
        const val MAX_QUERY_CHARS = 240
        const val MAX_ARCHIVE_BYTES = 100L * 1024L * 1024L
        private val REPOSITORY = Regex("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$")
        private val FULL_SHA = Regex("^[a-f0-9]{40}$")
        private val CAPABILITY_TOKEN = Regex("^[a-z0-9][a-z0-9_-]{1,39}$")
    }
}

fun interface GitHubToolHttpTransport {
    suspend fun getJson(url: String): String
}

private class HttpGitHubToolHttpTransport : GitHubToolHttpTransport {
    override suspend fun getJson(url: String): String = withContext(Dispatchers.IO) {
        val uri = URI(url)
        require(uri.scheme == "https" && uri.host == "api.github.com" && uri.userInfo == null) {
            "GitHub API request URL is not allowed."
        }
        withTimeout(20_000L) {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "DEADSHOT-AI-GitHub-Tool-Discovery")
            }
            try {
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (output.size() + count > MAX_RESPONSE_BYTES) {
                            throw IOException("GitHub API response exceeded the 2 MiB limit.")
                        }
                        output.write(buffer, 0, count)
                    }
                    output.toString("UTF-8")
                }.orEmpty()
                if (status !in 200..299) {
                    throw IOException("GitHub API returned HTTP $status: ${body.take(400)}")
                }
                body
            } finally {
                connection.disconnect()
            }
        }
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    }
}
