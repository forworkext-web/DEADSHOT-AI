package com.deadshot.ai.core.engines

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.util.UUID

/**
 * WorkManager-backed source acquisition. Only the owner-approved scheduler below
 * can enqueue this worker. The worker independently re-checks the approval marker,
 * candidate identity, commit pin and permissive licence before it downloads.
 */
class GitHubToolInstallWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            setProgress(Data.Builder().putString("phase", "VERIFYING_OWNER_APPROVAL").build())
            require(inputData.getBoolean(KEY_APPROVED, false)) {
                "Owner approval is missing; source installation was blocked."
            }
            val requestId = inputData.getString(KEY_REQUEST_ID).orEmpty()
            require(requestId.matches(Regex("^[A-Za-z0-9_-]{12,80}$"))) { "Approval request ID is invalid." }
            val candidate = decodeCandidate(inputData.getString(KEY_CANDIDATE).orEmpty())
            candidate.validate()
            require(candidate.compatible && !candidate.archived)
            require(candidate.executionTarget in setOf(
                GitHubToolExecutionTarget.ANDROID_NATIVE,
                GitHubToolExecutionTarget.ANDROID_NDK,
                GitHubToolExecutionTarget.JAVASCRIPT_SANDBOX
            )) { "Only Android-compatible repositories can be staged on this device." }
            require(candidate.licenseSpdx?.uppercase() in AUTO_INSTALL_LICENSES) {
                "Licence is not on the automatic-install allowlist."
            }
            require(candidate.pinnedCommitSha.length == 40) { "Candidate is not pinned to an immutable commit." }

            setProgress(Data.Builder().putString("phase", "DOWNLOADING_PINNED_SOURCE").build())
            val receipt = GitHubToolSourceInstaller(applicationContext).install(candidate)
            setProgress(
                Data.Builder()
                    .putString("phase", "SOURCE_STAGED_${receipt.executionState}")
                    .putInt("files", receipt.extractedFiles)
                    .putLong("bytes", receipt.extractedBytes)
                    .build()
            )
            Result.success(
                Data.Builder()
                    .putString("repository", receipt.repository)
                    .putString("commit_sha", receipt.commitSha)
                    .putString("archive_sha256", receipt.archiveSha256)
                    .putString("license_spdx", receipt.licenseSpdx)
                    .putInt("extracted_files", receipt.extractedFiles)
                    .putLong("extracted_bytes", receipt.extractedBytes)
                    .putString("install_directory", receipt.installDirectory)
                    .putString("execution_state", receipt.executionState)
                    .build()
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(
                Data.Builder()
                    .putString("error", error.message?.take(500) ?: "GitHub tool source installation failed.")
                    .putString("phase", "FAILED")
                    .build()
            )
        }
    }

    private fun decodeCandidate(raw: String): GitHubToolCandidate {
        require(raw.length in 1..MAX_CANDIDATE_JSON_CHARS) { "Candidate metadata is missing or too large." }
        val json = JSONObject(raw)
        return GitHubToolCandidate(
            repository = json.getString("repository"),
            repositoryUrl = json.getString("repositoryUrl"),
            description = json.optString("description"),
            stars = json.getInt("stars"),
            archived = json.getBoolean("archived"),
            defaultBranch = json.getString("defaultBranch"),
            pinnedCommitSha = json.getString("pinnedCommitSha"),
            licenseSpdx = json.optString("licenseSpdx").takeIf { it.isNotBlank() },
            executionTarget = GitHubToolExecutionTarget.valueOf(json.getString("executionTarget")),
            compatible = json.getBoolean("compatible"),
            requiresNetwork = json.optBoolean("requiresNetwork", false),
            estimatedDownloadBytes = if (json.isNull("estimatedDownloadBytes")) null else json.optLong("estimatedDownloadBytes"),
            capabilities = json.getJSONArray("capabilities").let { array ->
                buildSet { for (i in 0 until array.length()) add(array.getString(i)) }
            },
            warnings = json.optJSONArray("warnings")?.let { array ->
                buildList { for (i in 0 until array.length()) add(array.getString(i)) }
            }.orEmpty()
        )
    }

    companion object {
        const val WORK_TAG = "deadshot-github-tool-install"
        private const val KEY_APPROVED = "owner_approved"
        private const val KEY_REQUEST_ID = "approval_request_id"
        private const val KEY_CANDIDATE = "candidate_json"
        private const val MAX_CANDIDATE_JSON_CHARS = 12_000
        private val AUTO_INSTALL_LICENSES = setOf(
            "MIT", "APACHE-2.0", "BSD-2-CLAUSE", "BSD-3-CLAUSE", "ISC", "0BSD"
        )

        fun encodeCandidate(candidate: GitHubToolCandidate): String = JSONObject()
            .put("repository", candidate.repository)
            .put("repositoryUrl", candidate.repositoryUrl)
            .put("description", candidate.description)
            .put("stars", candidate.stars)
            .put("archived", candidate.archived)
            .put("defaultBranch", candidate.defaultBranch)
            .put("pinnedCommitSha", candidate.pinnedCommitSha)
            .put("licenseSpdx", candidate.licenseSpdx)
            .put("executionTarget", candidate.executionTarget.name)
            .put("compatible", candidate.compatible)
            .put("requiresNetwork", candidate.requiresNetwork)
            .put("estimatedDownloadBytes", candidate.estimatedDownloadBytes)
            .put("capabilities", org.json.JSONArray(candidate.capabilities.sorted()))
            .put("warnings", org.json.JSONArray(candidate.warnings))
            .toString()

        /**
         * Call only after a user-interface event confirms this exact request.
         * The decision is revalidated here rather than trusting model-generated flags.
         */
        fun enqueueOwnerApproved(
            context: Context,
            request: GitHubToolApprovalRequest,
            decision: GitHubToolApprovalDecision
        ): List<UUID> {
            GitHubToolAcquisitionPolicy.validateDecision(request, decision)
            require(decision.approved) { "Rejected GitHub tool request cannot be enqueued." }
            val selected = request.candidates.filter {
                it.canonicalRepository in decision.selectedRepositories.map { value -> value.lowercase() }.toSet()
            }
            require(selected.isNotEmpty())
            val manager = WorkManager.getInstance(context.applicationContext)
            return selected.map { candidate ->
                val input = Data.Builder()
                    .putBoolean(KEY_APPROVED, true)
                    .putString(KEY_REQUEST_ID, request.requestId)
                    .putString(KEY_CANDIDATE, encodeCandidate(candidate))
                    .build()
                val work = OneTimeWorkRequestBuilder<GitHubToolInstallWorker>()
                    .setInputData(input)
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .setRequiresBatteryNotLow(true)
                            .setRequiresStorageNotLow(true)
                            .build()
                    )
                    .addTag(WORK_TAG)
                    .addTag("deadshot-github-tool:${candidate.canonicalRepository.replace('/', '_')}")
                    .build()
                manager.enqueueUniqueWork(
                    "deadshot-github-tool:${candidate.canonicalRepository}:${candidate.pinnedCommitSha}",
                    ExistingWorkPolicy.KEEP,
                    work
                )
                work.id
            }
        }
    }
}
