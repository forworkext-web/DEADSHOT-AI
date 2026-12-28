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

    @Test fun generatedSoundRightsApprovalMustBeExplicitInTheOriginalOwnerPrompt() {
        val instruction = "WORKFLOW: project-1234\nACTION: APPROVE_PROCEDURAL_SOUND_RIGHTS"
        assertTrue(explicitlyApprovesProceduralSoundRights(
            "I approve the generated sound stems for this documentary.",
            "sound_designer",
            instruction
        ))
        assertFalse(explicitlyApprovesProceduralSoundRights(
            "Please create music and sound effects for this documentary.",
            "sound_designer",
            instruction
        ))
        assertFalse(explicitlyApprovesProceduralSoundRights(
            "Do not approve the generated audio yet.",
            "sound_designer",
            instruction
        ))
        assertFalse(explicitlyApprovesProceduralSoundRights(
            "I approve the generated sound stems.",
            "github_repository_intelligence",
            instruction
        ))
    }

    @Test fun eventScheduleApprovalRequiresDirectOwnerIntentAndMatchingToolAction() {
        val schedule = "ACTION: SCHEDULE_DAILY\nPROJECT_ID: project-0001\nHOUR: 8\nMINUTE: 30"
        assertTrue(explicitlyApprovesEventScheduleChange(
            "Please schedule this workflow every day at 8:30.",
            "universal_event_scheduler",
            schedule
        ))
        assertFalse(explicitlyApprovesEventScheduleChange(
            "Should I schedule this workflow every day?",
            "universal_event_scheduler",
            schedule
        ))
        assertFalse(explicitlyApprovesEventScheduleChange(
            "Do not schedule this workflow.",
            "universal_event_scheduler",
            schedule
        ))
        val cancel = "ACTION: CANCEL\nPROJECT_ID: project-0001"
        assertTrue(explicitlyApprovesEventScheduleChange(
            "Please cancel this scheduled workflow.",
            "universal_event_scheduler",
            cancel
        ))
        assertFalse(explicitlyApprovesEventScheduleChange(
            "Do not cancel this schedule.",
            "universal_event_scheduler",
            cancel
        ))
        assertFalse(explicitlyApprovesEventScheduleChange(
            "Please schedule this workflow.",
            "github_repository_intelligence",
            schedule
        ))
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

    @Test fun publicCloudRequestsCannotReadPrivateLocalOrConnectedData() {
        assertFalse(cloudToolResultMayBeShared("test_read_local_file", DataSensitivity.PUBLIC))
        assertFalse(cloudToolResultMayBeShared("youtube_channel_analyst", DataSensitivity.PUBLIC))
        assertTrue(cloudToolResultMayBeShared("research_verification", DataSensitivity.PUBLIC))
        assertTrue(cloudToolResultMayBeShared("github_repository_intelligence", DataSensitivity.PUBLIC))
        assertFalse(cloudToolResultMayBeShared("test_read_local_file", DataSensitivity.PERSONAL))
        assertFalse(cloudToolResultMayBeShared("test_read_local_file", DataSensitivity.CONFIDENTIAL))
        assertFalse(mayShareToolResultsWithCloud(
            listOf("research_verification", "test_read_local_file"),
            DataSensitivity.PUBLIC
        ))
        assertTrue(mayShareToolResultsWithCloud(
            listOf("research_verification"),
            DataSensitivity.PUBLIC
        ))
        assertFalse(mayShareToolResultsWithCloud(
            listOf("test_read_local_file"),
            DataSensitivity.PERSONAL
        ))
    }


    @Test fun publicCloudToolCallCannotReturnPrivateLocalFileContents() = runBlocking {
        val call = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"test_read_local_file","instruction":"read the user's private notes"}}</tool_call>"""
        var executions = 0
        val privateSkill = object : DeadshotSkill {
            override val id: String = "test_read_local_file"
            override val displayName: String = "Private local file reader"
            override suspend fun execute(task: BrainTask): Result<String> {
                executions += 1
                return Result.success("PRIVATE_LOCAL_FILE_CONTENT")
            }
        }
        val requests = mutableListOf<ModelRequest>()
        val cloud = object : ModelProvider {
            override val id: String = "cloud-public-test"
            override val isLocal: Boolean = false
            override val supportsPersonalData: Boolean = true
            override val isReady: Boolean = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                requests += request
                return Result.success(
                    ModelResponse(
                        if (requests.size == 1) call else "The host blocked the private skill.",
                        id
                    )
                )
            }
        }
        val brain = DeadshotBrain(
            skillRegistry = SkillRegistry().apply { register(privateSkill) },
            modelRouter = ModelRouter(listOf(cloud))
        )

        val result = brain.generate(
            ModelRequest(
                "Research public information.",
                sensitivity = DataSensitivity.PUBLIC,
                providerMode = ProviderMode.CLOUD_ONLY
            )
        ).getOrThrow()

        assertEquals("The host blocked the private skill.", result.text)
        assertEquals(0, executions)
        assertEquals(2, requests.size)
        assertTrue(requests[1].prompt.contains("This PUBLIC request may return only explicitly public-source skill results"))
        assertFalse(requests[1].prompt.contains("PRIVATE_LOCAL_FILE_CONTENT"))
    }

    @Test fun cloudProviderCanInvokeRegisteredSkillAndSynthesizeItsReceipt() = runBlocking {
        val call = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"research_verification","instruction":"hello"}}</tool_call>"""
        val requests = mutableListOf<ModelRequest>()
        val cloud = object : ModelProvider {
            override val id: String = "cloud-test"
            override val isLocal: Boolean = false
            override val supportsPersonalData: Boolean = true
            override val isReady: Boolean = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                requests += request
                val response = if (requests.size == 1) call else "Cloud synthesized the skill result: echo:hello"
                return Result.success(ModelResponse(response, id))
            }
        }
        val registry = SkillRegistry().apply { register(EchoSkill("research_verification")) }
        val brain = DeadshotBrain(
            skillRegistry = registry,
            modelRouter = ModelRouter(listOf(cloud)),
            professionalSkillProfiles = emptyList()
        )

        val result = brain.generate(
            ModelRequest(
                "Run the public research skill with hello.",
                sensitivity = DataSensitivity.PUBLIC,
                providerMode = ProviderMode.CLOUD_ONLY
            )
        ).getOrThrow()

        assertEquals("Cloud synthesized the skill result: echo:hello", result.text)
        assertEquals(2, requests.size)
        assertTrue(requests[0].prompt.contains("research_verification"))
        assertTrue(requests[1].prompt.contains("echo:hello"))
        assertEquals(ProviderMode.CLOUD_ONLY, requests[1].providerMode)
    }

    @Test
    fun publicRequestNeverSendsPrivateLocalSkillReceiptToCloudAfterQwenSynthesisFails() = runBlocking {
        val call = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"test_read_local_file","instruction":"read private notes"}}</tool_call>"""
        val local = ScriptedLocalProvider(listOf(call))
        var cloudCalls = 0
        val cloud = object : ModelProvider {
            override val id: String = "google-gemini-interactions"
            override val isLocal: Boolean = false
            override val supportsPersonalData: Boolean = true
            override val isReady: Boolean = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                cloudCalls++
                return Result.success(ModelResponse("Cloud must not receive local private data.", id))
            }
        }
        val privateSkill = object : DeadshotSkill {
            override val id: String = "test_read_local_file"
            override val displayName: String = "Private local file reader"
            override suspend fun execute(task: BrainTask): Result<String> =
                Result.success("PRIVATE_LOCAL_FILE_CONTENT")
        }
        val brain = DeadshotBrain(
            skillRegistry = SkillRegistry().apply { register(privateSkill) },
            modelRouter = ModelRouter(listOf(local, cloud), networkAvailable = { true })
        )

        val result = brain.generate(
            ModelRequest(
                "Prepare a summary from public material.",
                sensitivity = DataSensitivity.PUBLIC,
                providerMode = ProviderMode.AUTO
            )
        ).getOrThrow()

        assertEquals(2, local.requests.size)
        assertEquals(0, cloudCalls)
        assertTrue(result.text.contains("PRIVATE_LOCAL_FILE_CONTENT"))
        assertFalse(result.text.contains("Cloud must not receive local private data."))
    }

    @Test
    fun qwenToolResultFallsBackToVerifiedCloudForPublicSkillWhenLocalSynthesisFails() = runBlocking {
        val call = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"research_verification","instruction":"hello"}}</tool_call>"""
        val local = ScriptedLocalProvider(listOf(call))
        val cloudRequests = mutableListOf<ModelRequest>()
        val cloud = object : ModelProvider {
            override val id: String = "cloud-test"
            override val isLocal: Boolean = false
            override val supportsPersonalData: Boolean = true
            override val isReady: Boolean = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                cloudRequests += request
                return Result.success(ModelResponse("Gemini completed the task: echo:hello", id))
            }
        }
        val registry = SkillRegistry().apply { register(EchoSkill("research_verification")) }
        val brain = DeadshotBrain(
            skillRegistry = registry,
            modelRouter = ModelRouter(listOf(local, cloud)),
            professionalSkillProfiles = emptyList()
        )

        val result = brain.generate(
            ModelRequest("Run the public research skill with hello.", sensitivity = DataSensitivity.PUBLIC)
        ).getOrThrow()

        assertEquals("Gemini completed the task: echo:hello", result.text)
        assertEquals(2, local.requests.size)
        assertEquals(1, cloudRequests.size)
        assertTrue(cloudRequests.single().prompt.contains("echo:hello"))
        assertEquals(ProviderMode.CLOUD_ONLY, cloudRequests.single().providerMode)
    }

    @Test fun cloudProviderCannotInvokeDarkOnlySecuritySkillWithoutDarkBoardScope() = runBlocking {
        val call = """<tool_call>{"name":"execute_skill","arguments":{"skill_id":"defensive_threat_intelligence","instruction":"review supplied indicators"}}</tool_call>"""
        var executions = 0
        val darkSkill = object : DeadshotSkill {
            override val id = "defensive_threat_intelligence"
            override val displayName = "Defensive threat intelligence"
            override suspend fun execute(task: BrainTask): Result<String> {
                executions++
                return Result.success("indicator review complete")
            }
        }
        val cloud = object : ModelProvider {
            override val id: String = "cloud-test"
            override val isLocal: Boolean = false
            override val supportsPersonalData: Boolean = true
            override val isReady: Boolean = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> =
                Result.success(ModelResponse(call, id))
        }
        val registry = SkillRegistry().apply { register(darkSkill) }
        val brain = DeadshotBrain(skillRegistry = registry, modelRouter = ModelRouter(listOf(cloud)))

        val result = brain.generate(
            ModelRequest(
                "Review these security indicators.",
                sensitivity = DataSensitivity.PUBLIC,
                providerMode = ProviderMode.CLOUD_ONLY
            )
        ).getOrThrow()

        assertTrue(result.text.contains("BLOCKED"))
        assertEquals(0, executions)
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