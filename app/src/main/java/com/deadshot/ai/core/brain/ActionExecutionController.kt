package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.ProofAwareDeadshotSkill
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import com.deadshot.ai.core.telemetry.ExecutionClockStage
import com.deadshot.ai.core.telemetry.ExecutionTelemetry

/**
 * Serializes foreground Android UI actions, tracks active task jobs and supports
 * targeted cancellation. Non-UI read/analysis tasks are not unnecessarily serialized.
 */
class ActionExecutionController {
    private val uiMutex = Mutex()
    private val externalMutationMutex = Mutex()
    private val activeJobs = ConcurrentHashMap<String, Job>()

    suspend fun <T> execute(taskId: String, actionKind: ActionKind, block: suspend () -> T): T {
        require(taskId.matches(Regex("[A-Za-z0-9._:-]{1,128}"))) { "Action task ID is invalid." }
        val job = requireNotNull(currentCoroutineContext()[Job]) { "Action execution requires a cancellable coroutine." }
        check(activeJobs.putIfAbsent(taskId, job) == null) { "This action is already executing." }
        return try {
            when {
                requiresExclusiveForegroundUi(actionKind) -> uiMutex.withLock {
                    currentCoroutineContext().ensureActive()
                    block()
                }
                requiresExclusiveMutation(actionKind) -> externalMutationMutex.withLock {
                    currentCoroutineContext().ensureActive()
                    block()
                }
                else -> {
                    currentCoroutineContext().ensureActive()
                    block()
                }
            }
        } finally {
            activeJobs.remove(taskId, job)
        }
    }

    fun cancel(taskId: String): Boolean {
        val job = activeJobs[taskId] ?: return false
        job.cancel(kotlinx.coroutines.CancellationException("Owner cancelled action $taskId."))
        return true
    }

    fun cancelAll(): Int {
        val snapshot = activeJobs.values.toSet()
        snapshot.forEach { job ->
            job.cancel(kotlinx.coroutines.CancellationException("Owner cancelled active DEADSHOT actions."))
        }
        return snapshot.size
    }

    fun activeTaskCount(): Int = activeJobs.size

    private fun requiresExclusiveForegroundUi(kind: ActionKind): Boolean = kind in setOf(
        ActionKind.OPEN_APP,
        ActionKind.NAVIGATE_UI,
        ActionKind.INTERACT_WITH_UI
    )

    /** Prevent duplicate/racing writes to connected services and destructive resources. */
    private fun requiresExclusiveMutation(kind: ActionKind): Boolean = kind in setOf(
        ActionKind.SEND_MESSAGE,
        ActionKind.PUBLISH_CONTENT,
        ActionKind.PURCHASE_OR_TRANSFER,
        ActionKind.CHANGE_ACCOUNT_SECURITY,
        ActionKind.SHARE_PRIVATE_DATA,
        ActionKind.DELETE_OR_OVERWRITE_DATA,
        ActionKind.INSTALL_CODE_OR_APP,
        ActionKind.GRANT_PERMISSION,
        ActionKind.UNKNOWN
    )
}

enum class ActionVerification { VERIFIED, UNVERIFIED, NOT_REQUIRED }

data class SkillExecutionProof(
    val taskId: String,
    val evidenceReference: String,
    val verifiedBy: String
)

/** Host-owned proof adapter; model-generated prose cannot implement this contract. */
object ActionProofVerifier {
    fun requiresProof(actionKind: ActionKind): Boolean = actionKind in setOf(
        ActionKind.OPEN_APP,
        ActionKind.NAVIGATE_UI,
        ActionKind.INTERACT_WITH_UI,
        ActionKind.SEND_MESSAGE,
        ActionKind.PUBLISH_CONTENT,
        ActionKind.PURCHASE_OR_TRANSFER,
        ActionKind.CHANGE_ACCOUNT_SECURITY,
        ActionKind.SHARE_PRIVATE_DATA,
        ActionKind.DELETE_OR_OVERWRITE_DATA,
        ActionKind.INSTALL_CODE_OR_APP,
        ActionKind.GRANT_PERMISSION,
        ActionKind.UNKNOWN
    )

    fun verify(task: BrainTask, skill: DeadshotSkill, output: String): ActionVerification =
        verifyWithReceipt(task, skill, output).verification

    fun verifyWithReceipt(
        task: BrainTask,
        skill: DeadshotSkill,
        output: String
    ): ActionVerificationReceipt {
        val startedAt = System.nanoTime()
        // A broken verifier is an unverified outcome, not an exception that can
        // accidentally bypass the controller's failure/recovery state machine.
        val proof = if (requiresProof(task.actionKind)) {
            try {
                (skill as? ProofAwareDeadshotSkill)?.executionProof(task, output)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        } else null
        val verification = when {
            !requiresProof(task.actionKind) -> ActionVerification.NOT_REQUIRED
            proof == null -> ActionVerification.UNVERIFIED
            proof.taskId != task.id || proof.verifiedBy != skill.javaClass.name ->
                ActionVerification.UNVERIFIED
            !proof.evidenceReference.matches(Regex("^[a-z][a-z0-9-]{1,40}:[A-Za-z0-9._:-]{8,180}$")) ->
                ActionVerification.UNVERIFIED
            else -> ActionVerification.VERIFIED
        }
        ExecutionTelemetry.record(
            ExecutionClockStage.FEEDBACK,
            ((System.nanoTime() - startedAt) / 1_000_000L).coerceAtLeast(0L)
        )
        return ActionVerificationReceipt(
            verification = verification,
            proofReference = proof?.evidenceReference.takeIf { verification == ActionVerification.VERIFIED },
            verifiedBy = proof?.verifiedBy.takeIf { verification == ActionVerification.VERIFIED }
        )
    }
}

data class ActionVerificationReceipt(
    val verification: ActionVerification,
    val proofReference: String?,
    val verifiedBy: String?
)
}
