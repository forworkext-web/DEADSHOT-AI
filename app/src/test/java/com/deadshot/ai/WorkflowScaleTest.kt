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

    @Test fun parserAcceptsMoreThanTheOldTwentyStepLimit() {
        val parsed = WorkflowPlanParser.parse(
            WorkflowPlanParser.START + planJson(32) + WorkflowPlanParser.END,
            setOf("noop")
        )
        assertNotNull(parsed.plan)
        assertEquals(32, parsed.plan?.steps?.size)
        assertNull(parsed.warning)
    }

    @Test fun parserRejectsOnlyWhenTheMobileSafetyCeilingIsExceeded() {
        val parsed = WorkflowPlanParser.parse(
            WorkflowPlanParser.START + planJson(65) + WorkflowPlanParser.END,
            setOf("noop")
        )
        assertNull(parsed.plan)
        assertTrue(parsed.warning.orEmpty().contains("step count"))
    }

    @Test fun orchestratorExecutesACommandComposedWorkflowBeyondTwentySteps() = runBlocking {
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
            (0 until 30).map { index ->
                WorkflowStepSpec(
                    id = "step-$index",
                    skillId = "noop",
                    instruction = "Run requested independent operation $index"
                )
            }
        )
        val result = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList()).execute(plan)
        assertEquals(30, calls)
        assertEquals(WorkflowStatus.COMPLETED, result.status)
        assertEquals(30, result.steps.count { it.status == WorkflowStepStatus.SUCCEEDED })
    }

    @Test fun checkpointCanPersistAndRestoreMoreThanTwentySteps() {
        val plan = WorkflowPlan(
            "scale-save01",
            "Twenty-five-step saved workflow",
            (0 until 25).map { index ->
                WorkflowStepSpec("step-$index", "noop", "Step $index")
            }
        )
        val completed = plan.steps.map { step ->
            WorkflowStepResult(step.id, step.skillId, WorkflowStepStatus.SUCCEEDED, "output ${step.id}")
        }
        val encoded = WorkflowCheckpointCodec.encode(plan, completed)
        val restored = WorkflowCheckpointCodec.decode(encoded, setOf("noop"))
        assertEquals(25, restored.plan.steps.size)
        assertEquals(25, restored.completedSteps.size)
    }
}
