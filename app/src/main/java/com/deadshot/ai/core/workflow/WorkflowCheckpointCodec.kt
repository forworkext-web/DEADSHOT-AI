package com.deadshot.ai.core.workflow

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.brain.ActionProofVerifier
import com.deadshot.ai.core.brain.ActionVerification
import com.deadshot.ai.core.brain.BrainTaskResult
import com.deadshot.ai.core.brain.TaskStatus
import org.json.JSONArray
import org.json.JSONObject

data class WorkflowCheckpoint(
    val plan: WorkflowPlan,
    val completedSteps: List<WorkflowStepResult>
)

/**
 * Strict, versioned representation of a resumable workflow.
 * Only successful steps and their bounded outputs are persisted. Running,
 * failed, skipped and approval-pending stages are deliberately retried/reviewed.
 */
object WorkflowCheckpointCodec {
    private const val SCHEMA_VERSION = 3
    private const val MAX_CHECKPOINT_CHARS = 48_000
    private const val MAX_PLAN_JSON_CHARS = 16_000
    private const val MAX_STEP_OUTPUT_CHARS = 1_000
    private const val MAX_STEPS = 20

    fun encode(plan: WorkflowPlan, completedSteps: List<WorkflowStepResult>): String {
        require(plan.id.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Workflow ID is invalid." }
        require(plan.title.isNotBlank() && plan.title.length <= 160) { "Workflow title is invalid." }
        require(plan.steps.size in 1..MAX_STEPS) { "Workflow step count is invalid." }
        val originalPlanIds = plan.steps.associateBy { it.id }
        require(originalPlanIds.size == plan.steps.size) { "Workflow contains duplicate step IDs." }
        val resultKinds = completedSteps.associate { result ->
            result.stepId to (result.actionKind ?: originalPlanIds[result.stepId]?.actionKind
                ?: throw IllegalArgumentException("Checkpoint references an unknown step: ${result.stepId}."))
        }
        // A completed result can carry a host-resolved action kind that was not present
        // in the model's original plan. Persist the host-normalized plan for safe resume.
        val persistedPlan = plan.copy(
            steps = plan.steps.map { step ->
                step.copy(actionKind = resultKinds[step.id] ?: step.actionKind)
            }
        )
        val planIds = persistedPlan.steps.associateBy { it.id }

        val stepsJson = JSONArray()
        persistedPlan.steps.forEach { step ->
            stepsJson.put(
                JSONObject()
                    .put("id", step.id)
                    .put("skill_id", step.skillId)
                    .put("instruction", step.instruction)
                    .put("depends_on", JSONArray(step.dependsOn))
                    .put("action_kind", step.actionKind.name)
            )
        }
        require(stepsJson.toString().length <= MAX_PLAN_JSON_CHARS) {
            "Workflow plan exceeds the supported checkpoint size."
        }

        val completedById = completedSteps.associateBy { it.stepId }
        require(completedById.size == completedSteps.size) { "Checkpoint contains duplicate completed steps." }
        completedSteps.forEach { result ->
            require(result.status == WorkflowStepStatus.SUCCEEDED) {
                "Only successful workflow steps can be stored as resumable results."
            }
            val spec = planIds[result.stepId]
                ?: throw IllegalArgumentException("Checkpoint references an unknown step: ${result.stepId}.")
            require(spec.skillId == result.skillId) { "Checkpoint specialist does not match the workflow plan." }
            validateProofReceipt(plan.id, result.actionKind ?: spec.actionKind, result)
            require(spec.dependsOn.all { it in completedById }) {
                "Checkpoint cannot mark ${result.stepId} complete before all dependencies are complete."
            }
        }

        val completedJson = JSONArray()
        completedSteps.forEach { result ->
            val item = JSONObject()
                .put("id", result.stepId)
                .put("skill_id", result.skillId)
                .put("message", result.message.take(MAX_STEP_OUTPUT_CHARS))
            result.taskResult?.let { taskResult ->
                item.put(
                    "task_result",
                    JSONObject()
                        .put("task_id", taskResult.taskId)
                        .put("status", taskResult.status.name)
                        .put("verification", taskResult.verification.name)
                        .put("proof_reference", taskResult.proofReference.orEmpty())
                        .put("verified_by", taskResult.verifiedBy.orEmpty())
                )
            }
            completedJson.put(item)
        }
        val encoded = JSONObject()
            .put("schema_version", SCHEMA_VERSION)
            .put("plan", JSONObject()
                .put("workflow_id", persistedPlan.id)
                .put("title", persistedPlan.title)
                .put("steps", stepsJson))
            .put("completed_steps", completedJson)
            .toString()
        require(encoded.length <= MAX_CHECKPOINT_CHARS) { "Workflow checkpoint exceeds the supported storage limit." }
        return encoded
    }

    fun decode(encoded: String, allowedSkillIds: Set<String>): WorkflowCheckpoint {
        require(encoded.isNotBlank() && encoded.length <= MAX_CHECKPOINT_CHARS) {
            "Workflow checkpoint is empty or too large."
        }
        val root = JSONObject(encoded)
        require(keys(root) == setOf("schema_version", "plan", "completed_steps")) {
            "Workflow checkpoint contains unsupported fields."
        }
        val version = root.optInt("schema_version", -1)
        require(version in 1..SCHEMA_VERSION) {
            "Workflow checkpoint version is not supported."
        }

        val planJson = root.getJSONObject("plan")
        val parsed = WorkflowPlanParser.parse(
            WorkflowPlanParser.START + planJson.toString() + WorkflowPlanParser.END,
            allowedSkillIds
        )
        val plan = parsed.plan ?: throw IllegalArgumentException(
            parsed.warning ?: "Saved workflow plan failed validation."
        )
        val byId = plan.steps.associateBy { it.id }
        val completedArray = root.getJSONArray("completed_steps")
        require(completedArray.length() <= plan.steps.size) {
            "Workflow checkpoint contains more completed steps than the plan."
        }
        val completed = mutableListOf<WorkflowStepResult>()
        val seen = mutableSetOf<String>()
        for (index in 0 until completedArray.length()) {
            val item = completedArray.optJSONObject(index)
                ?: throw IllegalArgumentException("Completed checkpoint entry $index is invalid.")
            val itemKeys = keys(item)
            require(
                itemKeys == setOf("id", "skill_id", "message") ||
                    (version >= 2 && itemKeys == setOf("id", "skill_id", "message", "task_result"))
            ) {
                "Completed checkpoint entry contains unsupported fields."
            }
            val id = item.optString("id").trim()
            val skillId = item.optString("skill_id").trim()
            val message = item.optString("message")
            require(seen.add(id)) { "Workflow checkpoint repeats a completed step." }
            val spec = byId[id] ?: throw IllegalArgumentException("Workflow checkpoint references unknown step $id.")
            require(spec.skillId == skillId) { "Workflow checkpoint specialist does not match step $id." }
            require(message.length <= MAX_STEP_OUTPUT_CHARS) { "Workflow checkpoint output is too long." }
            val taskResult = if (item.has("task_result")) {
                require(version >= 2) { "Legacy checkpoints cannot contain task proof receipts." }
                val receipt = item.getJSONObject("task_result")
                val receiptKeys = keys(receipt)
                require(
                    (version == 2 && receiptKeys == setOf("task_id", "status", "verification")) ||
                        (version >= 3 && receiptKeys == setOf(
                            "task_id", "status", "verification", "proof_reference", "verified_by"
                        ))
                ) {
                    "Workflow checkpoint task receipt contains unsupported fields."
                }
                val proofReference = receipt.optString("proof_reference").takeIf { it.isNotBlank() }
                val verifiedBy = receipt.optString("verified_by").takeIf { it.isNotBlank() }
                val taskId = receipt.optString("task_id")
                val status = runCatching { TaskStatus.valueOf(receipt.optString("status")) }
                    .getOrElse { throw IllegalArgumentException("Workflow checkpoint task status is invalid.") }
                val verification = runCatching { ActionVerification.valueOf(receipt.optString("verification")) }
                    .getOrElse { throw IllegalArgumentException("Workflow checkpoint proof status is invalid.") }
                require(taskId == "${plan.id}.$id" && status == TaskStatus.SUCCEEDED) {
                    "Workflow checkpoint task receipt does not match its successful step."
                }
                BrainTaskResult(
                    taskId, status, message,
                    verification = verification,
                    proofReference = proofReference,
                    verifiedBy = verifiedBy
                )
            } else null
            val result = WorkflowStepResult(
                id, skillId, WorkflowStepStatus.SUCCEEDED, message, taskResult, spec.actionKind
            )
            validateProofReceipt(plan.id, spec.actionKind, result)
            completed += result
        }
        val completedIds = completed.map { it.stepId }.toSet()
        completed.forEach { result ->
            val spec = byId.getValue(result.stepId)
            require(spec.dependsOn.all { it in completedIds }) {
                "Workflow checkpoint is not dependency-complete at step ${result.stepId}."
            }
        }
        return WorkflowCheckpoint(plan, completed)
    }

    private fun validateProofReceipt(
        workflowId: String,
        actionKind: ActionKind,
        result: WorkflowStepResult
    ) {
        val taskResult = result.taskResult
        if (ActionProofVerifier.requiresProof(actionKind)) {
            require(
                taskResult != null &&
                    taskResult.taskId == "$workflowId.${result.stepId}" &&
                    taskResult.status == TaskStatus.SUCCEEDED &&
                    taskResult.verification == ActionVerification.VERIFIED &&
                    taskResult.proofReference?.matches(
                        Regex("^[a-z][a-z0-9-]{1,40}:[A-Za-z0-9._:-]{8,180}$")
                    ) == true &&
                    !taskResult.verifiedBy.isNullOrBlank() && taskResult.verifiedBy.length <= 200
            ) {
                "Sensitive or external step ${result.stepId} cannot be checkpointed or resumed without a verified host proof receipt."
            }
        } else if (taskResult != null) {
            require(
                taskResult.taskId == "$workflowId.${result.stepId}" &&
                    taskResult.status == TaskStatus.SUCCEEDED &&
                    taskResult.verification == ActionVerification.NOT_REQUIRED &&
                    taskResult.proofReference == null && taskResult.verifiedBy == null
            ) {
                "Routine workflow step ${result.stepId} contains an invalid task receipt."
            }
        }
    }

    private fun keys(json: JSONObject): Set<String> {
        val result = mutableSetOf<String>()
        val iterator = json.keys()
        while (iterator.hasNext()) result += iterator.next()
        return result
    }
}
