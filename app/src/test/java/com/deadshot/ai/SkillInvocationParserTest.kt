package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.FunctionCallableSkill
import com.deadshot.ai.core.skills.FunctionToolContract
import com.deadshot.ai.core.skills.SkillInvocationParser
import com.deadshot.ai.core.skills.SkillRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillInvocationParserTest {
    @Test
    fun plainAssistantTextDoesNotCreateAToolTask() {
        val parsed = SkillInvocationParser.parse("Here is the answer.", registry())
        assertEquals("Here is the answer.", parsed.visibleText)
        assertNull(parsed.task)
        assertNull(parsed.warning)
    }

    @Test
    fun legacyCatalogFunctionRemainsCompatible() {
        val parsed = SkillInvocationParser.parse(
            "<start_function_call>call:local_capability_catalog_search{query:<escape>video editor setup<escape>}<end_function_call>",
            registry()
        )
        assertNotNull(parsed.task)
        assertEquals("video editor setup", parsed.task?.instruction)
        assertEquals(ActionKind.READ_LOCAL_FILE, parsed.task?.actionKind)
        assertFalse(parsed.task?.requiresApproval ?: true)
        assertNull(parsed.warning)
    }

    @Test
    fun genericFunctionGemmaCallUsesRegisteredSkillContract() {
        val parsed = SkillInvocationParser.parse(
            "<start_function_call>call:deadshot_run_local_skill{skill_id:<escape>professional_video_editor<escape>,instruction:<escape>WORKFLOW: project-1234<escape>}<end_function_call>",
            registryWithCallable(
                skillId = "professional_video_editor",
                kind = ActionKind.DELETE_OR_OVERWRITE_DATA,
                approval = true
            )
        )
        assertNotNull(parsed.task)
        assertEquals("professional_video_editor", parsed.task?.skillId)
        assertEquals("WORKFLOW: project-1234", parsed.task?.instruction)
        assertEquals(ActionKind.DELETE_OR_OVERWRITE_DATA, parsed.task?.actionKind)
        assertTrue(parsed.task?.requiresApproval == true)
        assertNull(parsed.warning)
    }

    @Test
    fun nativeCallCannotChooseItsOwnRiskOrPermission() {
        val parsed = SkillInvocationParser.parse(
            "<start_function_call>call:deadshot_run_local_skill{skill_id:<escape>read_tool<escape>,instruction:<escape>search skills<escape>}<end_function_call>",
            registryWithCallable("read_tool", ActionKind.READ_LOCAL_FILE, approval = false)
        )
        assertNotNull(parsed.task)
        assertEquals(ActionKind.READ_LOCAL_FILE, parsed.task?.actionKind)
        assertFalse(parsed.task?.requiresApproval ?: true)
    }

    @Test
    fun registeredButNonCallableSkillIsRejected() {
        val registry = SkillRegistry().apply {
            register(object : DeadshotSkill {
                override val id = "not_callable"
                override val displayName = "Not callable"
                override suspend fun execute(task: BrainTask) = Result.success("must not run")
            })
        }
        val parsed = SkillInvocationParser.parse(
            "<start_function_call>call:deadshot_run_local_skill{skill_id:<escape>not_callable<escape>,instruction:<escape>do this<escape>}<end_function_call>",
            registry
        )
        assertNull(parsed.task)
        assertTrue(parsed.warning?.contains("not a registered offline-callable") == true)
    }

    @Test
    fun unknownFunctionIsRejected() {
        val parsed = SkillInvocationParser.parse(
            "<start_function_call>call:execute_shell{command:<escape>do something<escape>}<end_function_call>",
            registry()
        )
        assertNull(parsed.task)
        assertTrue(parsed.warning?.contains("unsupported or malformed") == true)
    }

    @Test
    fun repeatedNativeFunctionGemmaCallsAreRejected() {
        val block = "<start_function_call>call:local_capability_catalog_search{query:<escape>find editor<escape>}<end_function_call>"
        val parsed = SkillInvocationParser.parse("$block\n$block", registry())
        assertNull(parsed.task)
        assertTrue(parsed.warning?.contains("repeated") == true)
    }

    @Test
    fun malformedOrMissingArgumentsAreRejected() {
        val malformed = SkillInvocationParser.parse(
            "<start_function_call>call:deadshot_run_local_skill{skill_id:<escape>read_tool<escape>}<end_function_call>",
            registryWithCallable("read_tool", ActionKind.READ_LOCAL_FILE, false)
        )
        assertNull(malformed.task)
        assertNotNull(malformed.warning)

        val empty = SkillInvocationParser.parse(
            "<start_function_call>call:deadshot_run_local_skill{skill_id:<escape>read_tool<escape>,instruction:<escape><escape>}<end_function_call>",
            registryWithCallable("read_tool", ActionKind.READ_LOCAL_FILE, false)
        )
        assertNull(empty.task)
        assertNotNull(empty.warning)
    }

    @Test
    fun parsedReadOnlyTaskExecutesOnlyTheRegisteredSkill() = runBlocking {
        var executed = false
        val registry = registry {
            executed = true
            Result.success("catalogue result")
        }
        val parsed = SkillInvocationParser.parse(
            "<start_function_call>call:local_capability_catalog_search{query:<escape>sound designer<escape>}<end_function_call>",
            registry
        )
        val task = requireNotNull(parsed.task)
        val result = TaskOrchestrator(registry).execute(task)
        assertTrue(executed)
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals("catalogue result", result.message)
    }

    @Test
    fun destructiveFunctionCallRequiresHostApprovalBeforeExecution() = runBlocking {
        var executed = false
        val registry = registryWithCallable("dangerous_local", ActionKind.DELETE_OR_OVERWRITE_DATA, true) {
            executed = true
            Result.success("changed")
        }
        val parsed = SkillInvocationParser.parse(
            "<start_function_call>call:deadshot_run_local_skill{skill_id:<escape>dangerous_local<escape>,instruction:<escape>WORKFLOW: project-1234<escape>}<end_function_call>",
            registry
        )
        val result = TaskOrchestrator(registry).execute(requireNotNull(parsed.task))
        assertEquals(TaskStatus.NEEDS_APPROVAL, result.status)
        assertFalse(executed)
    }

    @Test
    fun repeatedLegacyToolCallsAreRejected() {
        val block = """<DEADSHOT_TOOL_CALL>{"skill_id":"local_capability_catalog_search","instruction":"one"}</DEADSHOT_TOOL_CALL>"""
        val parsed = SkillInvocationParser.parse("$block\n$block", registry())
        assertNull(parsed.task)
        assertTrue(parsed.warning?.contains("repeated") == true)
    }

    @Test
    fun extraFieldsAreRejected() {
        val parsed = SkillInvocationParser.parse(
            """<DEADSHOT_TOOL_CALL>{"skill_id":"local_capability_catalog_search","instruction":"search","command":"rm -rf"}</DEADSHOT_TOOL_CALL>""",
            registry()
        )
        assertNull(parsed.task)
        assertTrue(parsed.warning?.contains("unsupported fields") == true)
    }

    private fun registry(
        action: suspend () -> Result<String> = { Result.success("catalogue") }
    ): SkillRegistry = registryWithCallable(
        skillId = SkillInvocationParser.READ_ONLY_SKILL_ID,
        kind = ActionKind.READ_LOCAL_FILE,
        approval = false,
        action = action
    )

    private fun registryWithCallable(
        skillId: String,
        kind: ActionKind,
        approval: Boolean,
        action: suspend () -> Result<String> = { Result.success("done") }
    ): SkillRegistry = SkillRegistry().apply {
        register(object : FunctionCallableSkill {
            override val id = skillId
            override val displayName = "Test callable skill"
            override val functionToolContract = FunctionToolContract(
                description = "A test function",
                actionKind = kind,
                requiresApproval = approval
            )
            override suspend fun execute(task: BrainTask): Result<String> = action()
        })
    }
}
