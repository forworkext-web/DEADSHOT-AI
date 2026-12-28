package com.deadshot.ai.core.brain

import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.ProofProvidingDeadshotSkill

enum class ExecutionProofLevel { HOST_RECEIPT_VALIDATED, ACTION_STATE_VERIFIED }
data class TaskExecutionProof(val level: ExecutionProofLevel, val evidenceReference: String, val summary: String)

/** A generic host receipt never claims that an external side effect occurred. */
object ActionProofChecker {
    fun verify(task: BrainTask, skill: DeadshotSkill, output: String): TaskExecutionProof? {
        if (task.id.isBlank() || task.skillId != skill.id || output.isBlank() || output.length > MAX_OUTPUT_CHARS) return null
        if (skill is ProofProvidingDeadshotSkill) {
            val proof = runCatching { skill.verifyExecutionEvidence(task, output) }.getOrNull() ?: return null
            if (proof.evidenceReference.isBlank() || proof.summary.isBlank() ||
                proof.level != ExecutionProofLevel.ACTION_STATE_VERIFIED) return null
            return proof.copy(
                evidenceReference = proof.evidenceReference.take(MAX_REFERENCE_CHARS),
                summary = proof.summary.take(MAX_SUMMARY_CHARS)
            )
        }
        return TaskExecutionProof(
            ExecutionProofLevel.HOST_RECEIPT_VALIDATED, "host-skill:" + skill.id + ":" + task.id,
            "Registered host skill returned a non-empty result; external state was not independently verified."
        )
    }
    private const val MAX_OUTPUT_CHARS = 24_000
    private const val MAX_REFERENCE_CHARS = 240
    private const val MAX_SUMMARY_CHARS = 500
}
