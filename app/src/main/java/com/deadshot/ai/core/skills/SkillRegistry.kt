package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind

interface DeadshotSkill {
    val id: String
    val displayName: String
    val actionKind: ActionKind get() = ActionKind.CREATE_LOCAL_DRAFT
    suspend fun execute(task: BrainTask): Result<String>
}

interface DescribedDeadshotSkill : DeadshotSkill {
    val description: String
}

/**
 * Lets a trusted host adapter classify the exact task before approval, serialization,
 * proof and retry policy are evaluated. The model cannot set this value through JSON.
 */
interface ActionKindAwareDeadshotSkill : DeadshotSkill {
    fun actionKindFor(task: BrainTask): ActionKind
}

/** A trusted host adapter can explicitly report that work was durably queued but is not complete. */
interface DeferredExecutionAwareSkill : DeadshotSkill {
    fun isDeferredExecution(task: BrainTask, output: String): Boolean
}

/** Lets the host enforce skill-specific approval without accepting approval from model input. */
interface ApprovalAwareDeadshotSkill : DeadshotSkill {
    fun requiresOwnerApproval(task: BrainTask): Boolean
    suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String>
}

/** Optional live execution-readiness signal for tools backed by dynamic engine registries. */
interface ReadinessAwareDeadshotSkill : DeadshotSkill {
    val executionReadiness: String
}

/** Host adapter may provide a verifiable receipt for an action that changed external/device state. */
interface ProofAwareDeadshotSkill : DeadshotSkill {
    fun executionProof(task: BrainTask, output: String): com.deadshot.ai.core.brain.SkillExecutionProof?
}

/**
 * Explicit opt-in contract for bounded automatic retries.
 *
 * Implementers must guarantee idempotency for the same BrainTask.id and return true
 * only for transient failures that occurred before a non-repeatable side effect.
 * Unknown skills and ordinary exceptions are never retried.
 */
interface SafeRetryDeadshotSkill : DeadshotSkill {
    /** Total attempts including the first call. Must stay between 2 and 3. */
    val maxAutomaticAttempts: Int
    fun isRetryableFailure(error: Throwable): Boolean
}

class SkillRegistry {
    private val skills = LinkedHashMap<String, DeadshotSkill>()

    @Synchronized
    fun register(skill: DeadshotSkill) {
        require(skill.id.isNotBlank()) { "Skill id cannot be blank." }
        require(!skills.containsKey(skill.id)) { "A skill with id '${skill.id}' is already registered." }
        skills[skill.id] = skill
    }

    @Synchronized
    fun find(id: String): DeadshotSkill? = skills[id]

    @Synchronized
    fun all(): List<DeadshotSkill> = skills.values.toList()
}
