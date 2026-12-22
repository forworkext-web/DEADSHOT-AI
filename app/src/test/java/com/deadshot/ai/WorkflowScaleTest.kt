package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.workflow.*
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WorkflowScaleTest {
    private fun planJson(count: Int): String {
        val steps = JSONArray()
        repeat(count) { index ->
            steps.put(
                JSONObject()
                    .put("id", "step-$index")
                    .put("skill_id", "noop")
                    .put("instruction", "Execute independent step $index")
                    .put("depends_on", JSONArray())
                    .put("action_kind", ActionKind.CREATE_LOCAL_DRAFT.name)
            )
        }
        return JSONObject()
            .put("workflow_id", "scale-test01")
            .put("title", "Dynamic workflow with $count steps")
            .put("steps", steps)
            .toString()
    }

    @Test fun parserAcceptsWorkflowsBeyondTheFormerSixtyFourStepCeiling() {
        val parsed = WorkflowPlanParser.parse(
            WorkflowPlanParser.START + planJson(128) + WorkflowPlanParser.END,
            setOf("noop")
        )
        assertNotNull(parsed.plan)
        assertEquals(128, parsed.plan?.steps?.size)
        assertNull(parsed.warning)
    }

    @Test fun parserUsesAPlanSizeSafetyBoundaryInsteadOfAFixedStepCount() {
        val parsed = WorkflowPlanParser.parse(
            WorkflowPlanParser.START + planJson(10_000) + WorkflowPlanParser.END,
            setOf("noop")
        )
        assertNull(parsed.plan)
        assertTrue(parsed.warning.orEmpty().contains("size limit"))
    }

    @Test fun orchestratorExecutesACommandComposedWorkflowBeyondSixtyFourSteps() = runBlocking {
        var calls = 0
        val registry = SkillRegistry().apply {
            register(object : DeadshotSkill {
                override val id = "noop"
                override val displayName = "No-op test engine"
                override suspend fun execute(task: BrainTask): Result<String> {
                    calls++
                    return Result.success("completed ${task.id}")
                }
            })
        }
        val plan = WorkflowPlan(
            "scale-run01",
            "Thirty-step command workflow",
            (0 until 100).map { index ->
                WorkflowStepSpec(
                    id = "step-$index",
                    skillId = "noop",
                    instruction = "Run requested independent operation $index"
                )
            }
        )
        val result = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList()).execute(plan)
        assertEquals(100, calls)
        assertEquals(WorkflowStatus.COMPLETED, result.status)
        assertEquals(100, result.steps.count { it.status == WorkflowStepStatus.SUCCEEDED })
    }

    @Test fun checkpointCanPersistAndRestoreMoreThanSixtyFourSteps() {
        val plan = WorkflowPlan(
            "scale-save01",
            "One-hundred-step saved workflow",
            (0 until 100).map { index ->
                WorkflowStepSpec("step-$index", "noop", "Step $index")
            }
        )
        val completed = plan.steps.map { step ->
            WorkflowStepResult(step.id, step.skillId, WorkflowStepStatus.SUCCEEDED, "output ${step.id}")
        }
        val encoded = WorkflowCheckpointCodec.encode(plan, completed)
        val restored = WorkflowCheckpointCodec.decode(encoded, setOf("noop"))
        assertEquals(100, restored.plan.steps.size)
        assertEquals(100, restored.completedSteps.size)
    }
}
