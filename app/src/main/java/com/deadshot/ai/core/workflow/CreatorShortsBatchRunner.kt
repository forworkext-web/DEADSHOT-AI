package com.deadshot.ai.core.workflow

/**
 * Backend-only three-Short batch. Each Short owns an independent workflow/project ID and vertical timeline. The host may supply
 * previously journaled successful step results when resuming; this class does not persist them itself.
 */
data class CreatorShortsBatchPlan(
    val id: String,
    val documentaryTopic: String,
    val plans: List<WorkflowPlan>
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9._-]{4,48}"))) { "Shorts batch ID is invalid." }
        require(documentaryTopic.isNotBlank() && documentaryTopic.length <= 180)
        require(plans.size == 3) { "A Shorts batch must contain exactly three workflows." }
        val expectedIds = (1..3).map { "$id-short-$it" }.toSet()
        require(plans.map { it.id }.toSet() == expectedIds) {
            "Shorts workflow IDs must be the three reserved project IDs belonging to this batch."
        }
        require(plans.all { plan ->
            plan.steps.any { it.id == "timeline" &&
                it.instruction.contains("CANVAS_PROFILE: VERTICAL_1080X1920") }
        }) { "Every Short must compile a vertical 1080x1920 timeline." }
    }
}

data class CreatorShortsBatchExecutionResult(
    val batchId: String,
    val documentaryTopic: String,
    val shorts: List<WorkflowExecutionResult>
) {
    val completedShortCount: Int
        get() = shorts.count { it.status == WorkflowStatus.COMPLETED }

    val isFullyComplete: Boolean
        get() = shorts.size == 3 && shorts.all { it.status == WorkflowStatus.COMPLETED }
}

/**
 * Executes the three independent Shorts plans sequentially through the real skill registry.
 * The completion callback is invoked after each Short so the host can journal its result
 * before beginning the next project. A blocked/failed Short does not erase other completed work.
 */
class CreatorShortsBatchRunner(
    private val workflowOrchestrator: WorkflowOrchestrator
) {
    suspend fun execute(
        batch: CreatorShortsBatchPlan,
        ownerApprovedStepIdsByWorkflow: Map<String, Set<String>> = emptyMap(),
        resumeResultsByWorkflow: Map<String, List<WorkflowStepResult>> = emptyMap(),
        stopAfterRetryableFailure: Boolean = false,
        onStep: suspend (String, WorkflowStepResult) -> Unit = { _, _ -> },
        onShortFinished: suspend (WorkflowExecutionResult) -> Unit = {}
    ): CreatorShortsBatchExecutionResult {
        val completed = mutableListOf<WorkflowExecutionResult>()
        batch.plans.forEach { plan ->
            val result = workflowOrchestrator.execute(
                plan = plan,
                ownerApprovedStepIds = ownerApprovedStepIdsByWorkflow[plan.id].orEmpty(),
                resumeResults = resumeResultsByWorkflow[plan.id].orEmpty(),
                onStep = { step -> onStep(plan.id, step) }
            )
            completed += result
            onShortFinished(result)
            if (stopAfterRetryableFailure && result.shortsRetryableFailure()) break
        }
        return CreatorShortsBatchExecutionResult(batch.id, batch.documentaryTopic, completed)
    }
}
