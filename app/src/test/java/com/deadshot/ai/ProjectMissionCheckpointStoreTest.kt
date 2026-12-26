package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.superpowers.LongTermMissionExecutorEngine
import com.deadshot.ai.core.superpowers.ProjectMemoryNote
import com.deadshot.ai.core.superpowers.ProjectMemoryStore
import com.deadshot.ai.core.superpowers.ProjectMissionCheckpointStore
import com.deadshot.ai.core.superpowers.SuperpowerContext
import com.deadshot.ai.core.superpowers.SuperpowerRequest
import com.deadshot.ai.core.superpowers.SuperpowerStatus
import com.deadshot.ai.core.workflow.WorkflowOrchestrator
import com.deadshot.ai.core.workflow.WorkflowPlan
import com.deadshot.ai.core.workflow.WorkflowStepResult
import com.deadshot.ai.core.workflow.WorkflowStepSpec
import com.deadshot.ai.core.workflow.WorkflowStepStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectMissionCheckpointStoreTest {
    private val plan = WorkflowPlan(
        "mission-checkpoint-01",
        "Long horizon mission",
        listOf(
            WorkflowStepSpec("research", "research_adapter", "Collect public source evidence", actionKind = ActionKind.CREATE_LOCAL_DRAFT),
            WorkflowStepSpec("script", "script_adapter", "Write a verified script", listOf("research"), ActionKind.CREATE_LOCAL_DRAFT)
        )
    )

    @Test
    fun savesAndRestoresSuccessfulStepsAndExactInterruptedStep() {
        val memory = InMemoryProjectMemoryStore()
        val checkpoints = ProjectMissionCheckpointStore(memory)
        val completed = WorkflowStepResult(
            "research", "research_adapter", WorkflowStepStatus.SUCCEEDED, "Research ledger saved."
        )

        checkpoints.save("project-1234", plan, listOf(completed), inProgressStepId = "script")
        val loaded = checkpoints.load("project-1234", plan, setOf("research_adapter", "script_adapter"))

        assertEquals(listOf(completed), loaded?.completedSteps)
        assertEquals("script", loaded?.inProgressStepId)
    }

    @Test
    fun explicitOwnerRecoveryClearsOnlyTheExactInterruptedStepMarker() {
        val memory = InMemoryProjectMemoryStore()
        val checkpoints = ProjectMissionCheckpointStore(memory)
        val completed = WorkflowStepResult(
            "research", "research_adapter", WorkflowStepStatus.SUCCEEDED, "Research ledger saved."
        )
        checkpoints.save("project-1234", plan, listOf(completed), inProgressStepId = "script")

        val resolved = checkpoints.approveReplayOfInterruptedStep(
            "project-1234", plan, setOf("research_adapter", "script_adapter"), exactStepId = "script"
        )
        val loaded = checkpoints.load("project-1234", plan, setOf("research_adapter", "script_adapter"))

        assertEquals(listOf(completed), resolved.completedSteps)
        assertEquals(null, resolved.inProgressStepId)
        assertEquals(null, loaded?.inProgressStepId)
    }

    @Test
    fun refusesRecoveryApprovalForADifferentInterruptedStep() {
        val checkpoints = ProjectMissionCheckpointStore(InMemoryProjectMemoryStore())
        checkpoints.save("project-1234", plan, emptyList(), inProgressStepId = "script")

        assertThrows(IllegalArgumentException::class.java) {
            checkpoints.approveReplayOfInterruptedStep(
                "project-1234", plan, setOf("research_adapter", "script_adapter"), exactStepId = "research"
            )
        }
    }

    @Test
    fun refusesToLoadWhenACommittedChunkIsMissing() {
        val memory = InMemoryProjectMemoryStore()
        val checkpoints = ProjectMissionCheckpointStore(memory)
        checkpoints.save("project-1234", plan, emptyList(), inProgressStepId = null)
        val chunk = memory.search(
            "project-1234", "MISSION_ID=${plan.id}", setOf("mission_checkpoint_chunk"), 100, 0
        ).single()
        memory.delete("project-1234", chunk.id)

        assertThrows(IllegalArgumentException::class.java) {
            checkpoints.load("project-1234", plan, setOf("research_adapter", "script_adapter"))
        }
    }

    @Test
    fun refusesToReuseCheckpointWhenThePlanChanges() {
        val checkpoints = ProjectMissionCheckpointStore(InMemoryProjectMemoryStore())
        checkpoints.save("project-1234", plan, emptyList())
        val changed = plan.copy(title = "Changed mission instructions")

        assertThrows(IllegalArgumentException::class.java) {
            checkpoints.load("project-1234", changed, setOf("research_adapter", "script_adapter"))
        }
    }

    @Test
    fun preservesWhitespaceAtChunkBoundariesAfterMemoryStoreTrimming() {
        val memory = InMemoryProjectMemoryStore()
        val checkpoints = ProjectMissionCheckpointStore(memory)
        val prefixPlan = WorkflowPlan(
            "mission-whitespace-01",
            "Chunk whitespace preservation",
            listOf(
                WorkflowStepSpec("research", "research_adapter", "x".repeat(3_000), actionKind = ActionKind.CREATE_LOCAL_DRAFT),
                WorkflowStepSpec("script", "research_adapter", "y".repeat(3_000), actionKind = ActionKind.CREATE_LOCAL_DRAFT),
                WorkflowStepSpec("quality", "research_adapter", "x", actionKind = ActionKind.CREATE_LOCAL_DRAFT)
            )
        )
        val prefix = com.deadshot.ai.core.workflow.WorkflowCheckpointCodec.encode(prefixPlan, emptyList())
        val instructionStart = prefix.lastIndexOf("\\"instruction\\":\\"") + "\\"instruction\\":\\"".length
        val xCount = 8_000 - 1 - instructionStart
        assertTrue(xCount in 1..3_000)
        val exactBoundaryPlan = prefixPlan.copy(
            steps = prefixPlan.steps.toMutableList().also {
                it[2] = it[2].copy(instruction = "x".repeat(xCount) + " ")
            }
        )
        val encoded = com.deadshot.ai.core.workflow.WorkflowCheckpointCodec.encode(exactBoundaryPlan, emptyList())
        assertEquals(' ', encoded[7_999])

        checkpoints.save("project-1234", exactBoundaryPlan, emptyList(), inProgressStepId = "quality")
        val restored = checkpoints.load(
            "project-1234", exactBoundaryPlan, setOf("research_adapter")
        )

        assertEquals("quality", restored?.inProgressStepId)
        assertTrue(memory.search(
            "project-1234", "MISSION_ID=${exactBoundaryPlan.id}", setOf("mission_checkpoint_chunk"), 100, 0
        ).size >= 2)
    }

    @Test
    fun missionExecutorResumesOnlyUnfinishedStepsFromHostSelectedEncryptedMemory() = runBlocking {
        val memory = InMemoryProjectMemoryStore()
        val first = WorkflowStepResult(
            "research", "research_adapter", WorkflowStepStatus.SUCCEEDED, "Verified source ledger output."
        )
        ProjectMissionCheckpointStore(memory).save("project-1234", plan, listOf(first))

        var researchCalls = 0
        var scriptCalls = 0
        val registry = SkillRegistry().apply {
            register(testSkill("research_adapter") { researchCalls++; Result.success("should remain skipped") })
            register(testSkill("script_adapter") { scriptCalls++; Result.success("script completed") })
        }
        val workflow = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val engine = LongTermMissionExecutorEngineForTest.create(workflow, memory)

        val result = engine.execute(
            SuperpowerContext(projectId = "project-1234"),
            SuperpowerRequest("mission-resume-request", workflowPlan = plan)
        )

        assertEquals(SuperpowerStatus.COMPLETED, result.status)
        assertEquals("ENCRYPTED_PROJECT_MEMORY", result.output["checkpoint_mode"])
        assertEquals("1", result.output["resumed_step_count"])
        assertEquals("2", result.output["persisted_completed_step_count"])
        assertEquals(0, researchCalls)
        assertEquals(1, scriptCalls)
        val saved = ProjectMissionCheckpointStore(memory).load(
            "project-1234", plan, setOf("research_adapter", "script_adapter")
        )
        assertEquals(2, saved?.completedSteps?.size)
        assertEquals(null, saved?.inProgressStepId)
    }

    @Test
    fun missionExecutorDoesNotReplayInterruptedStepWithoutOwnerRecovery() = runBlocking {
        val memory = InMemoryProjectMemoryStore()
        ProjectMissionCheckpointStore(memory).save(
            "project-1234", plan,
            listOf(WorkflowStepResult(
                "research", "research_adapter", WorkflowStepStatus.SUCCEEDED, "Research was saved."
            )),
            inProgressStepId = "script"
        )
        var anySkillCalled = false
        val registry = SkillRegistry().apply {
            register(testSkill("research_adapter") { anySkillCalled = true; Result.success("unexpected") })
            register(testSkill("script_adapter") { anySkillCalled = true; Result.success("unexpected") })
        }
        val workflow = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val engine = LongTermMissionExecutorEngineForTest.create(workflow, memory)

        val result = engine.execute(
            SuperpowerContext(projectId = "project-1234"),
            SuperpowerRequest("mission-interrupted-request", workflowPlan = plan)
        )

        assertEquals(SuperpowerStatus.BLOCKED, result.status)
        assertEquals("INTERRUPTED_STEP_REQUIRES_OWNER_RECOVERY", result.output["checkpoint_status"])
        assertEquals("script", result.output["interrupted_step_id"])
        assertFalse(anySkillCalled)
    }

    @Test
    fun runningMarkerIsDurableBeforeTheStepAdapterIsInvoked() = runBlocking {
        val memory = InMemoryProjectMemoryStore()
        val checkpoints = ProjectMissionCheckpointStore(memory)
        var markerObservedBeforeSideEffect = false
        val registry = SkillRegistry().apply {
            register(testSkill("research_adapter") { Result.success("research done") })
            register(testSkill("script_adapter") {
                markerObservedBeforeSideEffect =
                    checkpoints.load("project-1234", plan, setOf("research_adapter", "script_adapter"))
                        ?.inProgressStepId == "script"
                Result.success("script done")
            })
        }
        val workflow = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val engine = LongTermMissionExecutorEngineForTest.create(workflow, memory)

        val result = engine.execute(
            SuperpowerContext(projectId = "project-1234"),
            SuperpowerRequest("mission-marker-request", workflowPlan = plan)
        )

        assertEquals(SuperpowerStatus.COMPLETED, result.status)
        assertTrue(markerObservedBeforeSideEffect)
    }

    private fun testSkill(
        id: String,
        action: suspend (BrainTask) -> Result<String>
    ): DeadshotSkill = object : DeadshotSkill {
        override val id = id
        override val displayName = id
        override suspend fun execute(task: BrainTask): Result<String> = action(task)
    }
}

/** Small deterministic fake; production runtime injects Android-Keystore-backed storage. */
private class InMemoryProjectMemoryStore : ProjectMemoryStore {
    private val notes = linkedMapOf<Pair<String, String>, ProjectMemoryNote>()

    @Synchronized
    override fun save(note: ProjectMemoryNote): ProjectMemoryNote {
        val normalized = note.copy(text = note.text.trim(), tags = note.tags.map { it.trim() }.toSet())
        notes[note.projectId to note.id] = normalized
        return normalized
    }

    @Synchronized
    override fun search(
        projectId: String,
        query: String,
        tags: Set<String>,
        limit: Int,
        offset: Int
    ): List<ProjectMemoryNote> {
        require(limit in 1..100 && offset >= 0)
        val normalized = query.lowercase()
        return notes.values
            .filter { it.projectId == projectId }
            .filter { it.text.lowercase().contains(normalized) }
            .filter { it.tags.containsAll(tags) }
            .sortedByDescending { it.createdAtEpochMillis }
            .drop(offset)
            .take(limit)
    }

    @Synchronized
    override fun delete(projectId: String, noteId: String): Boolean =
        notes.remove(projectId to noteId) != null
}

/** Keeps the production engine constructor behind a tiny test-local factory. */
private object LongTermMissionExecutorEngineForTest {
    fun create(
        workflow: WorkflowOrchestrator,
        memory: ProjectMemoryStore
    ) = com.deadshot.ai.core.superpowers.LongTermMissionExecutorEngine(workflow, memory)
}
