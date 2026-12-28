package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.workflow.CodingEngineGitHubTokenProvider
import com.deadshot.ai.core.workflow.CodingEngineRunMonitor
import com.deadshot.ai.core.workflow.CodingEngineValidationProfile
import com.deadshot.ai.core.workflow.CodingEngineWorkerDispatcher
import kotlinx.coroutines.CancellationException

/**
 * Qwen-callable bridge to the isolated GitHub Actions Coding Engineer worker.
 *
 * The only mutating operation is a fixed FULL validation dispatch for an
 * immutable source SHA. The host requires explicit approval in the owner's
 * original message; the model cannot set or forge that approval bit.
 */
class CodingEngineerWorkerSkill(
    tokenProvider: CodingEngineGitHubTokenProvider,
    private val dispatcher: CodingEngineWorkerDispatcher = CodingEngineWorkerDispatcher(tokenProvider),
    private val runMonitor: CodingEngineRunMonitor = CodingEngineRunMonitor(tokenProvider)
) : ApprovalAwareDeadshotSkill, DescribedDeadshotSkill, ReadinessAwareDeadshotSkill,
    ActionKindAwareDeadshotSkill, DeferredExecutionAwareSkill {
    override val id: String = SKILL_ID
    override val displayName: String = "Coding Engineer Worker"
    override val description: String =
        "Use exactly ACTION: CHECK_STATUS\\nSOURCE_SHA: <40-hex> to read a run, or ACTION: DISPATCH_FULL_VALIDATION\\nSOURCE_SHA: <40-hex> to request fixed FULL validation. Dispatch requires the owner to explicitly approve the same 40-character SHA in the original message."
    override val actionKind: ActionKind = ActionKind.READ_CONNECTED_ACCOUNT

    override fun actionKindFor(task: BrainTask): ActionKind {
        val command = task.instruction.uppercase(java.util.Locale.ROOT)
        return if (
            command.contains("CHECK_STATUS") ||
            command.contains("READ_WORKFLOW_STATUS")
        ) ActionKind.READ_CONNECTED_ACCOUNT else ActionKind.UNKNOWN
    }

    override fun isDeferredExecution(task: BrainTask, output: String): Boolean {
        val command = task.instruction.uppercase(java.util.Locale.ROOT)
        return (command.contains("DISPATCH_FULL_VALIDATION") ||
            command.contains("DISPATCH_WORKFLOW")) &&
            output.startsWith("CODING ENGINEER DISPATCH ACCEPTED") &&
            (output.contains("RUN ID:", ignoreCase = true) ||
                output.contains("REQUEST ID:", ignoreCase = true))
    }
    override val executionReadiness: String = "GITHUB_APP_TOKEN_REQUIRED · DISPATCH_REQUIRES_OWNER_APPROVAL"

    override fun requiresOwnerApproval(task: BrainTask): Boolean =
        action(task.instruction) == ACTION_DISPATCH

    override suspend fun executeWithOwnerApproval(
        task: BrainTask,
        ownerApproved: Boolean
    ): Result<String> {
        if (requiresOwnerApproval(task) && !ownerApproved) {
            return Result.failure(IllegalStateException(
                "The Coding Engineer FULL validation dispatch requires explicit owner approval for this exact source SHA."
            ))
        }
        return executeInternal(task, ownerApproved)
    }

    override suspend fun execute(task: BrainTask): Result<String> =
        executeInternal(task, ownerApproved = false)

    private suspend fun executeInternal(task: BrainTask, ownerApproved: Boolean): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match the Coding Engineer worker." }
        val action = action(task.instruction)
            ?: throw IllegalArgumentException("Use ACTION: CHECK_STATUS or ACTION: DISPATCH_FULL_VALIDATION.")
        val sha = SOURCE_SHA.find(task.instruction)?.groupValues?.get(1)?.lowercase()
            ?: throw IllegalArgumentException("A full 40-character SOURCE_SHA is required.")
        when (action) {
            ACTION_STATUS -> {
                val run = runMonitor.latest(sha)
                if (run == null) {
                    Result.success("No Coding Engineer workflow run currently matches source SHA $sha.")
                } else {
                    Result.success(
                        "CODING ENGINEER RUN · ${run.state} · ${run.conclusion ?: "WAITING"} · " +
                            "run #${run.runId} · exact source SHA $sha · ${run.htmlUrl}"
                    )
                }
            }
            ACTION_DISPATCH -> {
                check(ownerApproved) {
                    "Owner approval is required. Ask for approval of the exact SHA before dispatch."
                }
                val receipt = dispatcher.dispatch(
                    sourceCommitSha = sha,
                    profile = CodingEngineValidationProfile.FULL,
                    ownerApproved = true
                )
                Result.success(
                    "CODING ENGINEER DISPATCH ACCEPTED · FULL validation · exact source SHA $sha · " +
                        "accepted at ${receipt.acceptedAtEpochMillis}. Acceptance is not build success; check the run result."
                )
            }
            else -> error("Unsupported Coding Engineer action.")
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun action(instruction: String): String? =
        ACTION.find(instruction)?.groupValues?.get(1)

    private companion object {
        const val SKILL_ID = "coding_engineer_worker"
        const val ACTION_STATUS = "CHECK_STATUS"
        const val ACTION_DISPATCH = "DISPATCH_FULL_VALIDATION"
        val ACTION = Regex("(?im)^ACTION:[ \\t]*(CHECK_STATUS|DISPATCH_FULL_VALIDATION)[ \\t]*$")
        val SOURCE_SHA = Regex("(?im)^SOURCE_SHA:[ \\t]*([0-9a-fA-F]{40})[ \\t]*$")
    }
}
