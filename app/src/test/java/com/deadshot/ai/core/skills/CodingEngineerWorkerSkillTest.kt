package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.workflow.CodingEngineDispatchTransport
import com.deadshot.ai.core.workflow.CodingEngineGitHubTokenProvider
import com.deadshot.ai.core.workflow.CodingEngineValidationProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodingEngineerWorkerSkillTest {
    private val sha = "0123456789abcdef0123456789abcdef01234567"

    @Test
    fun dispatchIsBlockedUntilTaskOrchestratorReceivesOwnerApproval() = runBlocking {
        var dispatches = 0
        val provider = CodingEngineGitHubTokenProvider { "short-lived-token" }
        val transport = CodingEngineDispatchTransport { token, sourceSha, profile ->
            assertEquals("short-lived-token", token)
            assertEquals(sha, sourceSha)
            assertEquals(CodingEngineValidationProfile.FULL, profile)
            dispatches++
            204
        }
        val skill = CodingEngineerWorkerSkill(
            tokenProvider = provider,
            dispatcher = com.deadshot.ai.core.workflow.CodingEngineWorkerDispatcher(provider, transport)
        )
        val registry = SkillRegistry().apply { register(skill) }
        val task = BrainTask(
            id = "coding-worker-test",
            instruction = "ACTION: DISPATCH_FULL_VALIDATION\nSOURCE_SHA: $sha",
            skillId = skill.id,
            actionKind = skill.actionKind
        )
        assertEquals(ActionKind.UNKNOWN, skill.actionKindFor(task))
        assertEquals(TaskStatus.NEEDS_APPROVAL, TaskOrchestrator(registry).execute(task).status)
        assertEquals(0, dispatches)
        val approved = TaskOrchestrator(registry).execute(task, ownerApproved = true)
        assertEquals(TaskStatus.QUEUED, approved.status)
        assertEquals(1, dispatches)
        assertTrue(approved.message.contains("DISPATCH ACCEPTED"))
    }

    @Test
    fun statusLookupDoesNotRequireMutationApproval() = runBlocking {
        val provider = CodingEngineGitHubTokenProvider { "short-lived-token" }
        val skill = CodingEngineerWorkerSkill(
            tokenProvider = provider,
            runMonitor = com.deadshot.ai.core.workflow.CodingEngineRunMonitor(
                provider,
                com.deadshot.ai.core.workflow.CodingEngineRunStatusTransport { _, _ -> null }
            )
        )
        val registry = SkillRegistry().apply { register(skill) }
        val task = BrainTask(
            id = "coding-status-test",
            instruction = "ACTION: CHECK_STATUS\nSOURCE_SHA: $sha",
            skillId = skill.id,
            actionKind = skill.actionKind
        )
        assertEquals(ActionKind.READ_CONNECTED_ACCOUNT, skill.actionKindFor(task))
        val result = TaskOrchestrator(registry).execute(task)
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertTrue(result.message.contains("No Coding Engineer workflow run"))
    }
}
