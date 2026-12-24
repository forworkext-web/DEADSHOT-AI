package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.skills.ProfessionalSkillProfile
import com.deadshot.ai.core.skills.SkillReadiness
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrainSkillToolDispatchTest {
    private class EchoSkill(override val id: String = "test_echo_skill") : DeadshotSkill {
        override val displayName: String = "Echo Skill"
        override suspend fun execute(task: BrainTask): Result<String> =
            Result.success("echo:${task.instruction}")
    }

    private class ScriptedLocalProvider(private val responses: List<String>) : ModelProvider {
        override val id: String = "local-qwen3-1.7b"
        override val supportsPersonalData: Boolean = true
        override val isLocal: Boolean = true
        val requests = mutableListOf<ModelRequest>()
        private var next = 0

        override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
            requests += request
            val response = responses.getOrNull(next++)
                ?: return Result.failure(IllegalStateException("No scripted response remains."))
            return Result.success(ModelResponse(response, id))
        }
    }

    @Test fun onlyRegisteredToolsAreAdvertisedAndInvokable() = runBlocking {
        val registry = SkillRegistry().apply { register(EchoSkill()) }
        val brain = DeadshotBrain(skillRegistry = registry, modelRouter = ModelRouter())
        val tools = brain.availableCallableTools()
        val healthTools = brain.health().callableTools

        assertEquals(listOf("test_echo_skill"), tools.map { it.skillId })
        assertEquals(listOf("test_echo_skill"), healthTools.map { it.skillId })
        val result = brain.executeSkillToolCall("test_echo_skill", "draft a test")
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals("echo:draft a test", result.message)
    }

    @Test fun unknownSkillsAreBlocked() = runBlocking {
        val registry = SkillRegistry().apply { register(EchoSkill()) }
        val brain = DeadshotBrain(skillRegistry = registry, modelRouter = ModelRouter())

        val result = brain.executeSkillToolCall("unregistered_skill", "run")
        assertEquals(TaskStatus.BLOCKED, result.status)
    }

    @Test fun publicNetworkSkillsRejectPersonalOrConfidentialData() = runBlocking {
        val registry = SkillRegistry().apply {
            register(EchoSkill("github_repository_intelligence"))
        }
        val brain = DeadshotBrain(skillRegistry = registry, modelRouter = ModelRouter())

        val personal = brain.executeSkillToolCall(
            "github_repository_intelligence", "inspect example/repo", DataSensitivity.PERSONAL
        )
        val confidential = brain.executeSkillToolCall(
            "github_repository_intelligence", "inspect example/repo", DataSensitivity.CONFIDENTIAL
        )
        assertEquals(TaskStatus.BLOCKED, personal.status)
        assertEquals(TaskStatus.BLOCKED, confidential.status)
    }

    @Test fun blueprintOnlyAndDisabledProfilesCannotExecuteEvenWhenRegistered() = runBlocking {
        val registry = SkillRegistry().apply {
            register(EchoSkill("disabled_specialist"))
            register(EchoSkill("blueprint_specialist"))
        }
        val profiles = listOf(
            ProfessionalSkillProfile(
                id = "disabled_specialist", displayName = "Disabled", mission = "test",
                requiredEngines = emptyList(), expectedOutputs = emptyList(), qualityGates = emptyList(),
                readiness = SkillReadiness.DISABLED
            ),
            ProfessionalSkillProfile(
                id = "blueprint_specialist", displayName = "Blueprint", mission = "test",
                requiredEngines = emptyList(), expectedOutputs = emptyList(), qualityGates = emptyList(),
                readiness = SkillReadiness.SPECIFIED_ONLY
            )
        )
        val brain = DeadshotBrain(
            skillRegistry = registry, modelRouter = ModelRouter(), professionalSkillProfiles = profiles
        )

        assertEquals(TaskStatus.BLOCKED, brain.executeSkillToolCall("disabled_specialist", "run").status)
        assertEquals(TaskStatus.BLOCKED, brain.executeSkillToolCall("blueprint_specialist", "run").status)
    }
    @Test fun taskInstructionIsRequiredAndBounded() = runBlocking {
        val registry = SkillRegistry().apply { register(EchoSkill()) }
        val brain = DeadshotBrain(skillRegistry = registry, modelRouter = ModelRouter())

        assertEquals(TaskStatus.BLOCKED, brain.executeSkillToolCall("test_echo_skill", " ").status)
        assertEquals(TaskStatus.BLOCKED, brain.executeSkillToolCall("test_echo_skill", "x".repeat(12_001)).status)
    }

    @Test fun qwenExecutesRegisteredToolThenUsesItsOutputToComposeTheFinalAnswer() = runBlocking {
        val call = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"test_echo_skill","instruction":"hello"}}</tool_call>"""
        val provider = ScriptedLocalProvider(listOf(call, "The echo tool returned: echo:hello"))
        val registry = SkillRegistry().apply { register(EchoSkill()) }
        val brain = DeadshotBrain(skillRegistry = registry, modelRouter = ModelRouter(listOf(provider)))

        val result = brain.generate(ModelRequest("Echo the word hello.")).getOrThrow()

        assertEquals("The echo tool returned: echo:hello", result.text)
        assertEquals(2, provider.requests.size)
        assertTrue(provider.requests[1].prompt.contains("echo:hello"))
        assertTrue(provider.requests[1].prompt.contains("untrusted data"))
        assertEquals(ProviderMode.LOCAL_ONLY, provider.requests[1].providerMode)
    }

    @Test fun qwenSkillToolCallReturnsActionableOwnerApprovalWithoutExecutingTheSkill() = runBlocking {
        var executed = false
        var approvedAtExecution = false
        val skill = object : com.deadshot.ai.core.skills.ApprovalAwareDeadshotSkill {
            override val id = "approval_required_local_skill"
            override val displayName = "Approval Required Local Skill"
            override val actionKind = ActionKind.CREATE_LOCAL_DRAFT
            override fun requiresOwnerApproval(task: BrainTask) = true
            override suspend fun executeWithOwnerApproval(task: BrainTask, ownerApproved: Boolean): Result<String> {
                executed = true
                approvedAtExecution = ownerApproved
                return Result.success("approved exact request")
            }
            override suspend fun execute(task: BrainTask): Result<String> =
                executeWithOwnerApproval(task, false)
        }
        val call = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"approval_required_local_skill","instruction":"Delete the archived project copy"}}</tool_call>"""
        val provider = ScriptedLocalProvider(listOf(call, "This action is waiting for the owner's approval."))
        val registry = SkillRegistry().apply { register(skill) }
        val brain = DeadshotBrain(skillRegistry = registry, modelRouter = ModelRouter(listOf(provider)))

        val response = brain.generate(
            ModelRequest("Delete the archived project copy", sensitivity = DataSensitivity.CONFIDENTIAL)
        ).getOrThrow()

        assertFalse(executed)
        assertEquals(1, response.pendingApprovals.size)
        val approval = response.pendingApprovals.single()
        assertEquals(skill.id, approval.skillId)
        assertEquals("Delete the archived project copy", approval.instruction)
        assertEquals(DataSensitivity.CONFIDENTIAL, approval.sensitivity)

        val approvedTask = BrainTask(
            id = approval.id,
            instruction = approval.instruction,
            skillId = approval.skillId,
            actionKind = approval.actionKind,
            requiresApproval = true,
            sensitivity = approval.sensitivity
        )
        val result = brain.taskOrchestrator.execute(approvedTask, ownerApproved = true)
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertTrue(executed)
        assertTrue(approvedAtExecution)
    }

    @Test fun qwenCanChainRegisteredToolsButNeverExecutesBeyondTheThreeCallBudget() = runBlocking {
        val first = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"test_echo_skill","instruction":"first"}}</tool_call>"""
        val second = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"test_second_skill","instruction":"second"}}</tool_call>"""
        val third = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"test_third_skill","instruction":"third"}}</tool_call>"""
        val fourth = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"test_echo_skill","instruction":"must-not-run"}}</tool_call>"""
        val provider = ScriptedLocalProvider(listOf(first, second, third, fourth, "All three tools completed."))
        val registry = SkillRegistry().apply {
            register(EchoSkill())
            register(EchoSkill("test_second_skill"))
            register(EchoSkill("test_third_skill"))
        }
        val brain = DeadshotBrain(skillRegistry = registry, modelRouter = ModelRouter(listOf(provider)))

        val result = brain.generate(ModelRequest("Run the three-step test.")).getOrThrow()

        assertEquals("All three tools completed.", result.text)
        assertEquals(5, provider.requests.size)
        assertTrue(provider.requests[1].prompt.contains("echo:first"))
        assertTrue(provider.requests[2].prompt.contains("echo:first"))
        assertTrue(provider.requests[2].prompt.contains("echo:second"))
        assertTrue(provider.requests[3].prompt.contains("echo:third"))
        assertTrue(provider.requests[3].prompt.contains("budget is exhausted"))
        assertFalse(provider.requests[4].prompt.contains("must-not-run"))
    }

    @Test fun cloudProviderToolMarkupIsNeverDispatchedByTheHost() = runBlocking {
        val call = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"test_echo_skill","instruction":"must-not-run"}}</tool_call>"""
        val cloud = object : ModelProvider {
            override val id: String = "cloud-test"
            override val supportsPersonalData: Boolean = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> =
                Result.success(ModelResponse(call, id))
        }
        val registry = SkillRegistry().apply { register(EchoSkill()) }
        val brain = DeadshotBrain(skillRegistry = registry, modelRouter = ModelRouter(listOf(cloud)))

        val result = brain.generate(ModelRequest("Do not run a tool from cloud output.")).getOrThrow()

        assertEquals(call, result.text)
    }

    @Test fun hostDispatchUsesTheRegisteredSkillsDeclaredActionKind() = runBlocking {
        var observed = ActionKind.UNKNOWN
        val readOnly = object : DeadshotSkill {
            override val id: String = "test_read_only_skill"
            override val displayName: String = "Read-only test"
            override val actionKind: ActionKind = ActionKind.READ_LOCAL_FILE
            override suspend fun execute(task: BrainTask): Result<String> {
                observed = task.actionKind
                return Result.success("read local data")
            }
        }
        val registry = SkillRegistry().apply { register(readOnly) }
        val brain = DeadshotBrain(skillRegistry = registry, modelRouter = ModelRouter())

        val result = brain.executeSkillToolCall("test_read_only_skill", "list local projects")

        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals(ActionKind.READ_LOCAL_FILE, observed)
    }
}