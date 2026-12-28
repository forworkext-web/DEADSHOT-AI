package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class BoardScopedSkillExecutionTest {
    private class TestSkill(override val id: String) : DeadshotSkill {
        override val displayName: String = id
        override val actionKind: ActionKind = ActionKind.READ_LOCAL_FILE
        override suspend fun execute(task: BrainTask): Result<String> = Result.success("executed:$id")
    }

    @Test fun normalBoardCannotInvokeDarkOnlySecuritySkill() = runBlocking {
        val registry = SkillRegistry().apply { register(TestSkill("defensive_threat_intelligence")) }
        val result = TaskOrchestrator(registry).execute(
            BrainTask("normal-test", "Review supplied indicators", "defensive_threat_intelligence",
                actionKind = ActionKind.READ_LOCAL_FILE, boardMode = "NORMAL")
        )
        assertEquals(TaskStatus.BLOCKED, result.status)
    }

    @Test fun darkBoardCanInvokeSharedNormalPublishingSkill() = runBlocking {
        val registry = SkillRegistry().apply { register(TestSkill("intelligent_data_analyst")) }
        val result = TaskOrchestrator(registry).execute(
            BrainTask("dark-test", "Review channel metrics", "intelligent_data_analyst",
                actionKind = ActionKind.READ_LOCAL_FILE, boardMode = "DARK")
        )
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals("executed:intelligent_data_analyst", result.message)
    }

    @Test fun allowedDarkEvidenceSkillCanExecuteOnDarkBoard() = runBlocking {
        val registry = SkillRegistry().apply { register(TestSkill("defensive_static_security_review")) }
        val result = TaskOrchestrator(registry).execute(
            BrainTask("dark-allowed", "Review owner-provided source text", "defensive_static_security_review",
                actionKind = ActionKind.READ_LOCAL_FILE, boardMode = "DARK")
        )
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertEquals("executed:defensive_static_security_review", result.message)
    }
}
