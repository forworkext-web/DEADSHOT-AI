package com.deadshot.ai.core.skills

import android.content.Context
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.brain.SkillExecutionStatusException
import com.deadshot.ai.core.engines.GitHubToolAcquisitionPolicy
import com.deadshot.ai.core.engines.GitHubToolApprovalDecision
import com.deadshot.ai.core.engines.GitHubToolApprovalRequest
import com.deadshot.ai.core.engines.GitHubToolCandidate
import com.deadshot.ai.core.engines.GitHubToolDiscoveryClient
import com.deadshot.ai.core.engines.GitHubToolInstallWorker
import com.deadshot.ai.core.engines.GitHubToolInstalledCatalog
import com.deadshot.ai.core.engines.GitHubToolExecutionTarget
import java.util.UUID
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

class GitHubToolAcquisitionSkill(
    context: Context,
    private val discovery: GitHubToolDiscoveryClient = GitHubToolDiscoveryClient(),
    private val now: () -> Long = System::currentTimeMillis
) : ApprovalAwareDeadshotSkill, DescribedDeadshotSkill {
    private val appContext = context.applicationContext
    private val pendingStore = PendingGitHubToolApprovalStore(appContext)
    private val installedCatalog = GitHubToolInstalledCatalog(appContext)

    override val id: String = SKILL_ID
    override val displayName: String = "GitHub Tool Discovery & Acquisition"
    override val description: String =
        "Discover tools for a task with 'discover tools for ...', compare GitHub repositories, and after the owner explicitly approves exact repository-and-commit pins, stage selected source bundles and activate only supported sandbox adapters."

    override fun requiresOwnerApproval(task: BrainTask): Boolean =
        INSTALL_COMMAND.containsMatchIn(task.instruction)

    override suspend fun execute(task: BrainTask): Result<String> =
        executeWithOwnerApproval(task, ownerApproved = false)

    override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> = try {
        require(task.skillId == id) { "Task was routed to the wrong skill." }
        require(task.instruction.length <= MAX_INSTRUCTION_CHARS) { "GitHub tool request is too long." }
        if (INSTALL_COMMAND.containsMatchIn(task.instruction)) {
            if (!ownerApproved) throw SkillExecutionStatusException(
                TaskStatus.NEEDS_APPROVAL,
                "Installing GitHub source requires your explicit approval."
            )
            installSelected(task.instruction)
        } else {
            discoverAndPresent(task.instruction)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private suspend fun discoverAndPresent(instruction: String): Result<String> {
        val query = instruction
            .replace(DISCOVER_PREFIX, "")
            .replace(Regex("(?i)^.*?\\b(?:github|repository|repositories|tool|tools)\\b"), "")
            .trim()
            .ifBlank { instruction.trim() }
            .take(MAX_QUERY_CHARS)
        val discovered = discovery.discover(
            taskDescription = query,
            platform = GitHubToolExecutionTarget.ANDROID_NATIVE,
            limit = GitHubToolDiscoveryClient.DEFAULT_LIMIT
        )
        val previouslyStaged = installedCatalog.findRelevant(query, runnableOnly = false)
        val candidates = discovered.filterNot { candidate ->
            installedCatalog.find(candidate.repository, candidate.pinnedCommitSha)?.executionState == "SANDBOX_READY"
        }
        if (candidates.isEmpty()) {
            val stagedMessage = if (previouslyStaged.isEmpty()) {
                "GitHub search found no independently verifiable candidates for: $query."
            } else {
                "Matching GitHub bundles already exist: " +
                    previouslyStaged.joinToString { "${it.repository}@${it.commitSha.take(12)} [${it.executionState}]" } +
                    ". SANDBOX_READY bundles can be called by Master Brain; SOURCE_ONLY_INACTIVE bundles need a supported adapter or a later sandbox re-probe."
            }
            return Result.success("$stagedMessage No duplicate download was queued.")
        }

        val request = GitHubToolAcquisitionPolicy.createApprovalRequest(
            requestId = UUID.randomUUID().toString().replace("-", "_"),
            taskSummary = query,
            candidates = candidates,
            nowEpochMillis = now()
        )
        pendingStore.save(request)
        val output = buildString {
            appendLine("GITHUB TOOL OPTIONS · OWNER DECISION REQUIRED")
            if (previouslyStaged.isNotEmpty()) {
                appendLine("Previously staged matching bundles:")
                previouslyStaged.forEach { bundle ->
                    appendLine("- ${bundle.repository} · ${bundle.commitSha.take(12)} · ${bundle.executionState}")
                }
                appendLine()
            }
            appendLine("Task: $query")
            appendLine("Found ${request.candidates.size} pinned candidates. Nothing has been downloaded or installed yet.")
            request.candidates.forEachIndexed { index, candidate ->
                appendLine()
                appendLine("${index + 1}. ${candidate.repository}")
                appendLine("   Stars: ${candidate.stars} · Licence: ${candidate.licenseSpdx ?: "UNRESOLVED"}")
                appendLine("   Commit: ${candidate.pinnedCommitSha}")
                appendLine("   Target: ${candidate.executionTarget} · Can stage on this device: ${candidate.compatible}")
                candidate.warnings.forEach { appendLine("   Warning: $it") }
                appendLine("   https://github.com/${candidate.repository}")
            }
            appendLine()
            appendLine("To request installation, select one or more exact repository names using:")
            appendLine("install github tools: owner/repo@FULL_40_CHAR_COMMIT_SHA, owner/repo@FULL_40_CHAR_COMMIT_SHA")
            appendLine("DEADSHOT will ask for explicit owner approval before any background download.")
            appendLine("A valid self-contained JavaScript manifest can run only through AndroidX out-of-process sandbox. Python, Node.js, Go, Docker and native/dependency-heavy bundles stay SOURCE_ONLY_INACTIVE until a reviewed runtime adapter is available. Repository build scripts are never run.")
        }.take(MAX_OUTPUT_CHARS)
        return Result.success(output)
    }

    private fun installSelected(instruction: String): Result<String> {
        val request = pendingStore.load()
            ?: throw IllegalStateException("There is no recent GitHub discovery request. Search for tools first.")
        require(now() - request.createdAtEpochMillis in 0..PENDING_TTL_MILLIS) {
            "The GitHub tool options expired. Search again to refresh repository metadata and commit pins."
        }
        val selectedPins = INSTALL_SELECTION.findAll(instruction).associate { it.groupValues[1].lowercase() to it.groupValues[2].lowercase() }
        require(selectedPins.isNotEmpty()) { "Specify exact owner/repository@commit-SHA pairs from the presented options." }
        require(selectedPins.size <= GitHubToolAcquisitionPolicy.MAX_SELECTED_TOOLS)
        selectedPins.forEach { (repository, sha) ->
            val presented = request.candidates.singleOrNull { it.canonicalRepository == repository }
                ?: throw IllegalArgumentException("Repository $repository was not in the current presented options.")
            require(presented.pinnedCommitSha.equals(sha, ignoreCase = true)) {
                "Commit SHA for $repository does not match the exact revision shown to you."
            }
        }
        val selected = selectedPins.keys
        val decision = GitHubToolApprovalDecision(
            requestId = request.requestId,
            selectedRepositories = selected,
            approved = true,
            decidedAtEpochMillis = now()
        )
        GitHubToolAcquisitionPolicy.validateDecision(request, decision)
        val ids = GitHubToolInstallWorker.enqueueOwnerApproved(appContext, request, decision)
        return Result.success(
            "Owner-approved background source installation queued for ${ids.size} tool(s). " +
                "Work IDs: ${ids.joinToString()}. Exact pinned commits will be downloaded and safely extracted. " +
                "The installer probes only the declared AndroidX JavaScript sandbox adapter. A valid self-contained JavaScript manifest may become SANDBOX_READY; every unsupported Python, Node.js, Go, Docker, native or dependency-heavy package remains SOURCE_ONLY_INACTIVE. " +
                "No repository build script or shell command is executed."
        )
    }

    companion object {
        const val SKILL_ID = "github_tool_acquisition"
        private const val MAX_INSTRUCTION_CHARS = 8_000
        private const val MAX_QUERY_CHARS = 240
        private const val MAX_OUTPUT_CHARS = 8_000
        private const val PENDING_TTL_MILLIS = 30L * 60L * 1000L
        private val DISCOVER_PREFIX = Regex("(?i)^\\s*(?:discover|find|search)\\s+(?:github\\s+)?tools?\\s*(?:for|to)?\\s*")
        private val INSTALL_COMMAND = Regex("(?i)\\binstall\\s+(?:the\\s+)?github\\s+tools?\\s*:")
        private val INSTALL_SELECTION = Regex("(?i)(?<![A-Za-z0-9_.-])([A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100})@([a-f0-9]{40})(?![A-Za-z0-9])")
    }
}

private class PendingGitHubToolApprovalStore(context: Context) {
    private val preferences = context.getSharedPreferences("deadshot_github_tool_approval_v1", Context.MODE_PRIVATE)

    fun save(request: GitHubToolApprovalRequest) {
        val json = JSONObject()
            .put("requestId", request.requestId)
            .put("taskSummary", request.taskSummary)
            .put("allowMultiple", request.allowMultiple)
            .put("createdAtEpochMillis", request.createdAtEpochMillis)
            .put("candidates", JSONArray().apply {
                request.candidates.forEach { candidate ->
                    put(
                        JSONObject()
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
                            .put("capabilities", JSONArray(candidate.capabilities.sorted()))
                            .put("warnings", JSONArray(candidate.warnings))
                    )
                }
            })
        check(preferences.edit().putString(KEY_REQUEST, json.toString()).commit()) {
            "Could not persist the GitHub owner approval request."
        }
    }

    fun load(): GitHubToolApprovalRequest? {
        val raw = preferences.getString(KEY_REQUEST, null) ?: return null
        require(raw.length <= MAX_STORED_CHARS) { "Stored GitHub approval request is too large." }
        val root = JSONObject(raw)
        val array = root.getJSONArray("candidates")
        require(array.length() in 1..GitHubToolAcquisitionPolicy.MAX_CANDIDATES_PER_REQUEST)
        val candidates = buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(
                    GitHubToolCandidate(
                        repository = item.getString("repository"),
                        repositoryUrl = item.getString("repositoryUrl"),
                        description = item.getString("description"),
                        stars = item.getInt("stars"),
                        archived = item.getBoolean("archived"),
                        defaultBranch = item.getString("defaultBranch"),
                        pinnedCommitSha = item.getString("pinnedCommitSha"),
                        licenseSpdx = item.optString("licenseSpdx").takeIf { it.isNotBlank() },
                        executionTarget = GitHubToolExecutionTarget.valueOf(item.getString("executionTarget")),
                        compatible = item.getBoolean("compatible"),
                        requiresNetwork = item.optBoolean("requiresNetwork", false),
                        estimatedDownloadBytes = if (item.isNull("estimatedDownloadBytes")) null else item.optLong("estimatedDownloadBytes"),
                        capabilities = item.getJSONArray("capabilities").let { values ->
                            buildSet { for (i in 0 until values.length()) add(values.getString(i)) }
                        },
                        warnings = item.optJSONArray("warnings")?.let { values ->
                            buildList { for (i in 0 until values.length()) add(values.getString(i)) }
                        }.orEmpty()
                    )
                )
            }
        }
        return GitHubToolApprovalRequest(
            requestId = root.getString("requestId"),
            taskSummary = root.getString("taskSummary"),
            candidates = candidates,
            allowMultiple = root.getBoolean("allowMultiple"),
            createdAtEpochMillis = root.getLong("createdAtEpochMillis")
        )
    }

    private companion object {
        const val KEY_REQUEST = "pending_request"
        const val MAX_STORED_CHARS = 64 * 1024
    }
}
