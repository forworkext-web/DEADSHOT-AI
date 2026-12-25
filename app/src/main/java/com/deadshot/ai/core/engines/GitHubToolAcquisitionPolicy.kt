package com.deadshot.ai.core.engines

import java.net.URI
import java.util.Locale

/**
 * Owner-controlled admission policy for tools discovered in public GitHub repositories.
 *
 * Discovery is intentionally separate from installation and execution. A repository
 * candidate can be presented to the owner, but it cannot become an installed or
 * executable engine merely because Qwen requested it or a search result ranked highly.
 */
enum class GitHubToolExecutionTarget {
    ANDROID_NATIVE,
    ANDROID_NDK,
    JAVASCRIPT_SANDBOX,
    BACKGROUND_WORKER,
    REMOTE_WORKER,
    REFERENCE_ONLY
}

enum class GitHubToolInstallState {
    DISCOVERED,
    AWAITING_OWNER_APPROVAL,
    APPROVED,
    DOWNLOADING,
    VERIFYING,
    BUILDING,
    INSTALLED_INACTIVE,
    ACTIVE,
    REJECTED,
    FAILED,
    ROLLED_BACK
}

data class GitHubToolCandidate(
    val repository: String,
    val repositoryUrl: String,
    val description: String,
    val stars: Int,
    val archived: Boolean,
    val defaultBranch: String,
    val pinnedCommitSha: String,
    val licenseSpdx: String?,
    val executionTarget: GitHubToolExecutionTarget,
    val compatible: Boolean,
    val requiresNetwork: Boolean,
    val estimatedDownloadBytes: Long?,
    val capabilities: Set<String>,
    val warnings: List<String> = emptyList()
) {
    fun validate() {
        require(REPOSITORY.matches(repository)) { "Repository identity is invalid." }
        val uri = URI(repositoryUrl)
        require(uri.scheme.equals("https", true) && uri.host.equals("github.com", true)) {
            "Tool source must be an HTTPS GitHub repository."
        }
        require(uri.userInfo == null && uri.port == -1 && uri.query == null && uri.fragment == null &&
            uri.path.trimEnd('/') == "/$repository") {
            "Repository URL must identify the exact repository without credentials or query parameters."
        }
        require(COMMIT.matches(pinnedCommitSha)) { "Candidate must be pinned to a full commit SHA." }
        require(defaultBranch.matches(BRANCH) && !defaultBranch.contains("..")) { "Default branch is invalid." }
        require(stars >= 0) { "Repository star count is invalid." }
        require(description.length <= 500 && (licenseSpdx == null || licenseSpdx.length <= 100)) {
            "Candidate description or licence metadata exceeds its limit."
        }
        require(estimatedDownloadBytes == null || estimatedDownloadBytes in 0..MAX_ARCHIVE_BYTES) {
            "Repository archive exceeds the acquisition size policy."
        }
        require(capabilities.isNotEmpty() && capabilities.size <= 64 &&
            capabilities.all { CAPABILITY.matches(it) }) { "Candidate capabilities are invalid." }
        require(warnings.size <= 16 && warnings.all { it.isNotBlank() && it.length <= 300 }) {
            "Candidate warnings exceed their safety limit."
        }
    }

    val canonicalRepository: String get() = repository.lowercase(Locale.ROOT)

    private companion object {
        const val MAX_ARCHIVE_BYTES = 500L * 1024L * 1024L
        val REPOSITORY = Regex("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$")
        val COMMIT = Regex("(?i)^[a-f0-9]{40}$")
        val BRANCH = Regex("^[A-Za-z0-9._/-]{1,128}$")
        val CAPABILITY = Regex("^github\\.[a-z0-9_]{2,40}$")
    }
}

data class GitHubToolApprovalRequest(
    val requestId: String,
    val taskSummary: String,
    val candidates: List<GitHubToolCandidate>,
    val allowMultiple: Boolean,
    val createdAtEpochMillis: Long
) {
    init {
        require(requestId.matches(Regex("^[A-Za-z0-9_-]{12,80}$")))
        require(taskSummary.isNotBlank() && taskSummary.length <= 1_000)
        require(candidates.isNotEmpty() && candidates.size <= 8)
        require(candidates.map { it.canonicalRepository }.distinct().size == candidates.size)
        candidates.forEach(GitHubToolCandidate::validate)
    }
}

data class GitHubToolApprovalDecision(
    val requestId: String,
    val selectedRepositories: Set<String>,
    val approved: Boolean,
    val decidedAtEpochMillis: Long
)

/**
 * Pure policy used by the host before it schedules acquisition work.
 * The caller must persist the approval decision and pass it to a separate
 * downloader/isolated build worker. Model output is never an approval signal.
 */
object GitHubToolAcquisitionPolicy {
    const val MAX_CANDIDATES_PER_REQUEST = 8
    const val MAX_SELECTED_TOOLS = 8

    fun rank(candidates: List<GitHubToolCandidate>): List<GitHubToolCandidate> {
        require(candidates.size <= 100) { "Candidate list exceeds the ranking limit." }
        candidates.forEach(GitHubToolCandidate::validate)
        return candidates.distinctBy { it.canonicalRepository }
            .sortedWith(
                compareByDescending<GitHubToolCandidate> { isAutoAllowlisted(it.licenseSpdx) }
                    .thenByDescending { it.compatible && it.executionTarget != GitHubToolExecutionTarget.REFERENCE_ONLY }
                    .thenBy { it.archived }
                    .thenBy { it.executionTarget == GitHubToolExecutionTarget.REFERENCE_ONLY }
                    .thenByDescending { it.stars }
                    .thenBy { it.canonicalRepository }
            )
    }

    fun createApprovalRequest(
        requestId: String,
        taskSummary: String,
        candidates: List<GitHubToolCandidate>,
        nowEpochMillis: Long
    ): GitHubToolApprovalRequest {
        val ranked = rank(candidates).take(MAX_CANDIDATES_PER_REQUEST)
        require(ranked.isNotEmpty()) { "No usable GitHub tool candidates were found." }
        return GitHubToolApprovalRequest(
            requestId = requestId,
            taskSummary = taskSummary,
            candidates = ranked,
            allowMultiple = ranked.size > 1,
            createdAtEpochMillis = nowEpochMillis
        )
    }

    fun validateDecision(
        request: GitHubToolApprovalRequest,
        decision: GitHubToolApprovalDecision
    ) {
        require(decision.requestId == request.requestId) { "Approval does not match the pending request." }
        require(decision.decidedAtEpochMillis >= request.createdAtEpochMillis) { "Approval timestamp is invalid." }
        if (!decision.approved) {
            require(decision.selectedRepositories.isEmpty()) { "Rejected requests cannot select tools." }
            return
        }
        require(decision.selectedRepositories.isNotEmpty()) { "Select at least one tool or reject the request." }
        require(decision.selectedRepositories.size <= MAX_SELECTED_TOOLS) { "Too many tools were selected." }
        require(request.allowMultiple || decision.selectedRepositories.size == 1) {
            "This request permits only one selected tool."
        }
        val available = request.candidates.map { it.canonicalRepository }.toSet()
        require(decision.selectedRepositories.all { it.lowercase(Locale.ROOT) in available }) {
            "Approval contains a repository that was not presented to the owner."
        }
        val selected = request.candidates.filter {
            it.canonicalRepository in decision.selectedRepositories.map { value -> value.lowercase() }.toSet()
        }
        require(selected.all { it.compatible && !it.archived }) {
            "Incompatible or archived repositories cannot be approved for installation."
        }
        require(selected.none { it.executionTarget == GitHubToolExecutionTarget.REFERENCE_ONLY }) {
            "Reference-only repositories cannot be installed as executable tools."
        }
        require(selected.all { isAutoAllowlisted(it.licenseSpdx) }) {
            "A non-allowlisted or unknown licence requires a separate legal review before installation."
        }
    }

    fun nextState(
        current: GitHubToolInstallState,
        event: GitHubToolInstallEvent
    ): GitHubToolInstallState = when (event) {
        GitHubToolInstallEvent.OWNER_APPROVED -> {
            require(current == GitHubToolInstallState.AWAITING_OWNER_APPROVAL)
            GitHubToolInstallState.APPROVED
        }
        GitHubToolInstallEvent.OWNER_REJECTED -> {
            require(current == GitHubToolInstallState.AWAITING_OWNER_APPROVAL)
            GitHubToolInstallState.REJECTED
        }
        GitHubToolInstallEvent.DOWNLOAD_STARTED -> {
            require(current == GitHubToolInstallState.APPROVED)
            GitHubToolInstallState.DOWNLOADING
        }
        GitHubToolInstallEvent.DOWNLOAD_COMPLETED -> {
            require(current == GitHubToolInstallState.DOWNLOADING)
            GitHubToolInstallState.VERIFYING
        }
        GitHubToolInstallEvent.VERIFICATION_PASSED -> {
            require(current == GitHubToolInstallState.VERIFYING)
            GitHubToolInstallState.BUILDING
        }
        GitHubToolInstallEvent.ISOLATED_BUILD_PASSED -> {
            require(current == GitHubToolInstallState.BUILDING)
            GitHubToolInstallState.INSTALLED_INACTIVE
        }
        GitHubToolInstallEvent.OWNER_ACTIVATED -> {
            require(current == GitHubToolInstallState.INSTALLED_INACTIVE)
            GitHubToolInstallState.ACTIVE
        }
        GitHubToolInstallEvent.FAILURE -> {
            require(current in setOf(
                GitHubToolInstallState.DOWNLOADING,
                GitHubToolInstallState.VERIFYING,
                GitHubToolInstallState.BUILDING
            ))
            GitHubToolInstallState.FAILED
        }
        GitHubToolInstallEvent.ROLLBACK_COMPLETED -> {
            require(current in setOf(GitHubToolInstallState.FAILED, GitHubToolInstallState.ACTIVE))
            GitHubToolInstallState.ROLLED_BACK
        }
    }

    private fun isAutoAllowlisted(spdx: String?): Boolean = when (spdx?.trim()?.uppercase()) {
        "MIT", "APACHE-2.0", "BSD-2-CLAUSE", "BSD-3-CLAUSE", "ISC", "0BSD" -> true
        else -> false
    }
}

enum class GitHubToolInstallEvent {
    OWNER_APPROVED,
    OWNER_REJECTED,
    DOWNLOAD_STARTED,
    DOWNLOAD_COMPLETED,
    VERIFICATION_PASSED,
    ISOLATED_BUILD_PASSED,
    OWNER_ACTIVATED,
    FAILURE,
    ROLLBACK_COMPLETED
}
