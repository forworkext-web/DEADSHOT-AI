package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectVoiceSkillCommandTest {
    private class EchoSkill(
        override val id: String,
        override val displayName: String = id
    ) : DeadshotSkill {
        override val actionKind: ActionKind = ActionKind.READ_LOCAL_FILE
        override suspend fun execute(task: BrainTask): Result<String> =
            Result.success("executed:" + task.instruction)
    }

    @Test
    fun explicitVoiceSkillCommandExecutesWithoutAnyModelProvider() = runBlocking {
        val brain = DeadshotBrain(
            skillRegistry = SkillRegistry().apply { register(EchoSkill("test_echo_skill", "Echo Skill")) },
            modelRouter = ModelRouter(emptyList())
        )
        assertFalse(brain.modelRouter.hasReadyProvider())

        val result = brain.executeDirectVoiceSkillCommand("run skill Echo Skill with inspect this file")

        assertNotNull(result)
        assertEquals(TaskStatus.SUCCEEDED, result?.status)
        assertEquals("executed:inspect this file", result?.message)
    }

    @Test
    fun explicitVoiceSkillCommandStillExecutesWhenAModelProviderIsReady() = runBlocking {
        var modelCalls = 0
        val readyProvider = object : ModelProvider {
            override val id = "test-local-provider"
            override val isLocal = true
            override val supportsPersonalData = true
            override val isReady = true
            override suspend fun generate(request: ModelRequest): Result<ModelResponse> {
                modelCalls++
                return Result.success(ModelResponse("The deterministic skill should run directly.", id))
            }
        }
        val brain = DeadshotBrain(
            skillRegistry = SkillRegistry().apply { register(EchoSkill("test_echo_skill", "Echo Skill")) },
            modelRouter = ModelRouter(listOf(readyProvider))
        )
        assertTrue(brain.modelRouter.hasReadyProvider())

        val result = brain.executeDirectVoiceSkillCommand("run skill Echo Skill with inspect this file")

        assertNotNull(result)
        assertEquals(TaskStatus.SUCCEEDED, result?.status)
        assertEquals("executed:inspect this file", result?.message)
        assertEquals("Direct skill dispatch must not invoke the language model.", 0, modelCalls)
    }

    @Test
    fun BengaliExplicitSkillPrefixAlsoWorksOffline() = runBlocking {
        val brain = DeadshotBrain(
            skillRegistry = SkillRegistry().apply { register(EchoSkill("test_echo_skill")) },
            modelRouter = ModelRouter(emptyList())
        )

        val result = brain.executeDirectVoiceSkillCommand("স্কিল চালাও test_echo_skill এই লগ বিশ্লেষণ করো")

        assertEquals(TaskStatus.SUCCEEDED, result?.status)
        assertEquals("executed:এই লগ বিশ্লেষণ করো", result?.message)
    }

    @Test
    fun ordinaryConversationDoesNotAccidentallyInvokeASkill() = runBlocking {
        val brain = DeadshotBrain(
            skillRegistry = SkillRegistry().apply { register(EchoSkill("test_echo_skill")) },
            modelRouter = ModelRouter(emptyList())
        )
        assertNull(brain.executeDirectVoiceSkillCommand("Can you help me with this?"))
    }

    @Test
    fun publicOnlyDirectVoiceSkillRequiresExplicitPublicLookupIntent() = runBlocking {
        val brain = DeadshotBrain(
            skillRegistry = SkillRegistry().apply {
                register(EchoSkill("github_repository_intelligence"))
                register(EchoSkill("research_verification"))
            },
            modelRouter = ModelRouter(emptyList()),
            professionalSkillProfiles = ProfessionalSkillCatalog.runtimeProfiles()
        )

        val ambiguous = brain.executeDirectVoiceSkillCommand(
            "run skill github_repository_intelligence with inspect this repository"
        )
        val explicitPublic = brain.executeDirectVoiceSkillCommand(
            "run skill github_repository_intelligence with inspect this public repository"
        )
        val skillNameMustNotSetPublic = brain.executeDirectVoiceSkillCommand(
            "run skill research_verification with gather evidence"
        )
        val explicitPublicResearch = brain.executeDirectVoiceSkillCommand(
            "run skill research_verification with find public sources about climate change"
        )

        assertEquals(TaskStatus.BLOCKED, ambiguous?.status)
        assertEquals(TaskStatus.SUCCEEDED, explicitPublic?.status)
        assertEquals("executed:inspect this public repository", explicitPublic?.message)
        assertEquals(TaskStatus.BLOCKED, skillNameMustNotSetPublic?.status)
        assertEquals(TaskStatus.SUCCEEDED, explicitPublicResearch?.status)
    }

    @Test
    fun darkOnlySkillRequiresDarkBoardScopeEvenForDirectVoiceCalls() = runBlocking {
        val brain = DeadshotBrain(
            skillRegistry = SkillRegistry().apply { register(EchoSkill("defensive_threat_intelligence")) },
            modelRouter = ModelRouter(emptyList())
        )
        val blocked = brain.executeDirectVoiceSkillCommand(
            "run skill defensive_threat_intelligence with inspect these indicators"
        )
        val allowed = brain.executeDirectVoiceSkillCommand(
            "run skill defensive_threat_intelligence with inspect these indicators",
            boardMode = "DARK"
        )
        assertEquals(TaskStatus.BLOCKED, blocked?.status)
        assertEquals(TaskStatus.SUCCEEDED, allowed?.status)
    }

    @Test
    fun incompleteSpecialistCannotBeInvokedAsAnOfflineDirectSkill() = runBlocking {
        val brain = DeadshotBrain(
            skillRegistry = SkillRegistry().apply { register(EchoSkill("engine_forge_dependency_audit")) },
            modelRouter = ModelRouter(emptyList())
        )
        assertNull(
            brain.executeDirectVoiceSkillCommand(
                "run skill engine_forge_dependency_audit with inspect this repository"
            )
        )
    }
}
