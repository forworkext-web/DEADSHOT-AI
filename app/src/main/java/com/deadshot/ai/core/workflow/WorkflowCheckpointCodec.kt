package com.deadshot.ai.core.workflow

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.brain.ExecutionProof
import com.deadshot.ai.core.brain.ExecutionProofChecker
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
    private const val SCHEMA_VERSION = 2
    private const val MAX_CHECKPOINT_CHARS = 48_000
    private const val MAX_PLAN_JSON_CHARS = 16_000
    private const val MAX_STEP_OUTPUT_CHARS = 1_000
    private const val MAX_STEPS = 20

    fun encode(plan: WorkflowPlan, completedSteps: List<WorkflowStepResult>): String {
        require(plan.id.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Workflow ID is invalid." }
        require(plan.title.isNotBlank() && plan.title.length <= 160) { "Workflow title is invalid." }
        require(plan.steps.size in 1..MAX_STEPS) { "Workflow step count is invalid." }
        val planIds = plan.steps.associateBy { it.id }
        require(planIds.size == plan.steps.size) { "Workflow contains duplicate step IDs." }

        val stepsJson = JSONArray()
        plan.steps.forEach { step ->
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
            require(spec.dependsOn.all { it in completedById }) {
                "Checkpoint cannot mark ${result.stepId} complete before all dependencies are complete."
            }
            require(ExecutionProofChecker.verify(
                "${plan.id}.${result.stepId}", result.skillId, result.message, result.executionProof
            )) { "Checkpoint step ${result.stepId} has no valid host execution proof." }
        }

        val completedJson = JSONArray()
        completedSteps.forEach { result ->
            val storedMessage = result.message.take(MAX_STEP_OUTPUT_CHARS)
            val originalProof = requireNotNull(result.executionProof)
            val storedProof = ExecutionProofChecker.issue(
                "${plan.id}.${result.stepId}", result.skillId, storedMessage,
                originalProof.issuedAtEpochMillis
            )
            completedJson.put(
                JSONObject()
                    .put("id", result.stepId)
                    .put("skill_id", result.skillId)
                    .put("message", storedMessage)
                    .put("execution_proof", JSONObject()
                        .put("task_id", storedProof.taskId)
                        .put("output_sha256", storedProof.outputSha256)
                        .put("issued_at_epoch_millis", storedProof.issuedAtEpochMillis)
                        .put("issuer", storedProof.issuer)
                        .put("schema_version", storedProof.schemaVersion))
            )
        }
        val encoded = JSONObject()
            .put("schema_version", SCHEMA_VERSION)
            .put("plan", JSONObject()
                .put("workflow_id", plan.id)
                .put("title", plan.title)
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
        require(root.optInt("schema_version", -1) == SCHEMA_VERSION) {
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
            require(keys(item) == setOf("id", "skill_id", "message", "execution_proof")) {
                "Completed checkpoint entry is missing its host execution proof or contains unsupported fields."
            }
            val id = item.optString("id").trim()
            val skillId = item.optString("skill_id").trim()
            val message = item.optString("message")
            require(seen.add(id)) { "Workflow checkpoint repeats a completed step." }
            val spec = byId[id] ?: throw IllegalArgumentException("Workflow checkpoint references unknown step $id.")
            require(spec.skillId == skillId) { "Workflow checkpoint specialist does not match step $id." }
            require(message.length <= MAX_STEP_OUTPUT_CHARS) { "Workflow checkpoint output is too long." }
            val proofJson = item.getJSONObject("execution_proof")
            require(keys(proofJson) == setOf("task_id", "output_sha256", "issued_at_epoch_millis", "issuer", "schema_version")) {
                "Workflow checkpoint execution proof contains unsupported fields."
            }
            val proof = ExecutionProof(
                taskId = proofJson.getString("task_id"),
                skillId = skillId,
                outputSha256 = proofJson.getString("output_sha256"),
                issuedAtEpochMillis = proofJson.getLong("issued_at_epoch_millis"),
                issuer = proofJson.getString("issuer"),
                schemaVersion = proofJson.getInt("schema_version")
            )
            require(ExecutionProofChecker.verify("${plan.id}.${id}", skillId, message, proof)) {
                "Workflow checkpoint execution proof failed verification."
            }
            completed += WorkflowStepResult(id, skillId, WorkflowStepStatus.SUCCEEDED, message, executionProof = proof)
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

    private fun keys(json: JSONObject): Set<String> {
        val result = mutableSetOf<String>()
        val iterator = json.keys()
        while (iterator.hasNext()) result += iterator.next()
        return result
    }
}
