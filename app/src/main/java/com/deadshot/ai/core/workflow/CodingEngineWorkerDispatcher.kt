package com.deadshot.ai.core.workflow

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Explicitly approved app-to-GitHub Actions dispatch for the isolated Coding Engineer
 * validation worker. The app sends only an immutable source SHA and a fixed profile;
 * it never sends model-authored shell commands, patches, arbitrary workflow names,
 * repository names, or credentials in WorkManager input.
 */
fun interface CodingEngineGitHubTokenProvider {
    /** Return a short-lived GitHub token with Actions: write for the DEADSHOT repository. */
    suspend fun accessToken(): String?
}

enum class CodingEngineValidationProfile(val wireValue: String) {
    FAST("fast"),
    FULL("full")
}

data class CodingEngineDispatchReceipt(
    val repository: String,
    val workflow: String,
    val sourceCommitSha: String,
    val profile: CodingEngineValidationProfile,
    val acceptedAtEpochMillis: Long
)

/** Public because it is an injectable constructor dependency of the public dispatcher. */
fun interface CodingEngineDispatchTransport {
    fun dispatch(token: String, sourceCommitSha: String, profile: CodingEngineValidationProfile): Int
}

class CodingEngineWorkerDispatcher(
    private val tokenProvider: CodingEngineGitHubTokenProvider,
    private val transport: CodingEngineDispatchTransport = GitHubActionsDispatchTransport(),
    private val now: () -> Long = System::currentTimeMillis
) {
    /**
     * Must be called only from the explicit owner-approved action in the app.
     * The worker validates a commit; it does not merge, publish, sign, or deploy.
     */
    suspend fun dispatch(
        sourceCommitSha: String,
        profile: CodingEngineValidationProfile,
        ownerApproved: Boolean
    ): CodingEngineDispatchReceipt = withContext(Dispatchers.IO) {
        check(ownerApproved) { "Owner approval is required before dispatching the Coding Engineer worker." }
        require(SHA_PATTERN.matches(sourceCommitSha)) {
            "Coding Engineer dispatch requires a full 40-character commit SHA."
        }
        val token = tokenProvider.accessToken()?.takeIf { it.isNotBlank() }
            ?: throw IOException("GitHub is not connected or its Actions permission is unavailable.")
        val status = transport.dispatch(token, sourceCommitSha.lowercase(), profile)
        if (status != HttpURLConnection.HTTP_NO_CONTENT) {
            throw IOException(
                when (status) {
                    HttpURLConnection.HTTP_UNAUTHORIZED -> "GitHub authorization expired. Reconnect GitHub."
                    HttpURLConnection.HTTP_FORBIDDEN -> "GitHub denied Actions dispatch. Check repository Actions: write permission."
                    HttpURLConnection.HTTP_NOT_FOUND -> "The approved Coding Engineer workflow was not found."
                    else -> "GitHub rejected Coding Engineer dispatch (HTTP $status)."
                }
            )
        }
        CodingEngineDispatchReceipt(
            repository = REPOSITORY,
            workflow = WORKFLOW_FILE,
            sourceCommitSha = sourceCommitSha.lowercase(),
            profile = profile,
            acceptedAtEpochMillis = now()
        )
    }

    private companion object {
        val SHA_PATTERN = Regex("^[0-9a-fA-F]{40}$")
        const val REPOSITORY = "forworkext-web/DEADSHOT-AI"
        const val WORKFLOW_FILE = "coding-engine-sandbox.yml"
    }
}

private class GitHubActionsDispatchTransport : CodingEngineDispatchTransport {
    override fun dispatch(
        token: String,
        sourceCommitSha: String,
        profile: CodingEngineValidationProfile
    ): Int {
        val endpoint = URL(
            "https://api.github.com/repos/forworkext-web/DEADSHOT-AI/actions/workflows/" +
                "coding-engine-sandbox.yml/dispatches"
        )
        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = false
            doOutput = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        return try {
            val body = JSONObject()
                .put("ref", "main")
                .put(
                    "inputs",
                    JSONObject()
                        .put("source_ref", sourceCommitSha)
                        .put("profile", profile.wireValue)
                )
                .toString()
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }
}
