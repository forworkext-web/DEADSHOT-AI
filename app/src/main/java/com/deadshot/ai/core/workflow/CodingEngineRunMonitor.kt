package com.deadshot.ai.core.workflow

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class CodingEngineRunState { QUEUED, IN_PROGRESS, COMPLETED, UNKNOWN }

data class CodingEngineRunStatus(
    val runId: Long,
    val state: CodingEngineRunState,
    val conclusion: String?,
    val htmlUrl: String,
    val sourceCommitSha: String
) {
    val isSuccessful: Boolean get() = state == CodingEngineRunState.COMPLETED && conclusion == "success"
    val isTerminal: Boolean get() = state == CodingEngineRunState.COMPLETED
}

fun interface CodingEngineRunStatusTransport {
    fun latestRun(token: String, sourceCommitSha: String): CodingEngineRunStatus?
}

/** Reads only the fixed repository/workflow and exact immutable source SHA dispatched by the app. */
class CodingEngineRunMonitor(
    private val tokenProvider: CodingEngineGitHubTokenProvider,
    private val transport: CodingEngineRunStatusTransport = GitHubActionsRunStatusTransport()
) {
    suspend fun latest(sourceCommitSha: String): CodingEngineRunStatus? = withContext(Dispatchers.IO) {
        require(sourceCommitSha.matches(Regex("^[0-9a-fA-F]{40}$"))) {
            "Coding Engineer status lookup requires the exact 40-character source commit SHA."
        }
        val token = tokenProvider.accessToken()?.takeIf(String::isNotBlank)
            ?: throw IOException("GitHub is not connected or its Actions permission is unavailable.")
        transport.latestRun(token, sourceCommitSha.lowercase())
    }
}

private class GitHubActionsRunStatusTransport : CodingEngineRunStatusTransport {
    override fun latestRun(token: String, sourceCommitSha: String): CodingEngineRunStatus? {
        val query = "branch=main&event=workflow_dispatch&per_page=100"
        val endpoint = URL(
            "https://api.github.com/repos/forworkext-web/DEADSHOT-AI/actions/workflows/" +
                "coding-engine-sandbox.yml/runs?$query"
        )
        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        return try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val payload = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status == HttpURLConnection.HTTP_NOT_FOUND) {
                throw IOException("Coding Engineer workflow is not available on the repository default branch yet.")
            }
            if (status == HttpURLConnection.HTTP_UNAUTHORIZED) throw IOException("GitHub authorization expired. Reconnect GitHub.")
            if (status == HttpURLConnection.HTTP_FORBIDDEN) throw IOException("GitHub denied Actions read access. Check the GitHub App permissions.")
            if (status !in 200..299) throw IOException("GitHub run status lookup failed (HTTP $status).")
            val runs = runCatching { JSONObject(payload).optJSONArray("workflow_runs") }
                .getOrElse { throw IOException("GitHub returned invalid workflow-run JSON.") }
                ?: return null
            (0 until runs.length())
                .mapNotNull { runs.optJSONObject(it) }
                .firstOrNull { run ->
                    codingEngineRunMatchesSourceSha(
                        displayTitle = run.optString("display_title"),
                        runName = run.optString("run_name"),
                        sourceCommitSha = sourceCommitSha
                    )
                }
                ?.let { run ->
                    val state = when (run.optString("status")) {
                        "queued", "waiting", "requested" -> CodingEngineRunState.QUEUED
                        "in_progress" -> CodingEngineRunState.IN_PROGRESS
                        "completed" -> CodingEngineRunState.COMPLETED
                        else -> CodingEngineRunState.UNKNOWN
                    }
                    CodingEngineRunStatus(
                        runId = run.optLong("id", 0L).takeIf { it > 0L }
                            ?: throw IOException("GitHub returned a workflow run without a valid ID."),
                        state = state,
                        conclusion = run.optString("conclusion").takeIf(String::isNotBlank),
                        htmlUrl = run.optString("html_url").takeIf { it.startsWith("https://github.com/") }
                            ?: throw IOException("GitHub returned an invalid workflow run URL."),
                        sourceCommitSha = sourceCommitSha
                    )
                }
        } finally {
            connection.disconnect()
        }
    }
}

/** GitHub's head_sha identifies the workflow ref (main), not the checked-out input SHA. */
internal fun codingEngineRunMatchesSourceSha(
    displayTitle: String,
    runName: String,
    sourceCommitSha: String
): Boolean {
    val title = displayTitle.ifBlank { runName }
    return sourceCommitSha.matches(Regex("^[0-9a-f]{40}$")) &&
        title.contains(sourceCommitSha, ignoreCase = true)
}
