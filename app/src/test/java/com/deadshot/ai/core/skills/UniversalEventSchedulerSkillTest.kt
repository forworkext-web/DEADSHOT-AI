package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.workflow.CreatorProjectRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class UniversalEventSchedulerSkillTest {
    private val activeProject = CreatorProjectRecord(
        id = "project-0001", title = "Test project", format = "documentary",
        topic = "A test topic", status = "READY", content = "", workflowStateJson = "{}"
    )

    private class FakeScheduler : EventScheduleGateway {
        var lastCall: String? = null
        var lastProjectId: String? = null
        var network = false
        var unmetered = false
        var hour = -1
        var minute = -1
        var day: DayOfWeek? = null
        override fun scheduleOnce(projectId: String, runAtEpochMillis: Long, requiresNetwork: Boolean, unmetered: Boolean): String {
            lastCall = "once:$runAtEpochMillis"; lastProjectId = projectId
            network = requiresNetwork; this.unmetered = unmetered
            return "123e4567-e89b-12d3-a456-426614174000"
        }
        override fun scheduleDaily(projectId: String, hour: Int, minute: Int, requiresNetwork: Boolean, unmetered: Boolean): String {
            lastCall = "daily"; lastProjectId = projectId
            this.hour = hour; this.minute = minute; network = requiresNetwork; this.unmetered = unmetered
            return "123e4567-e89b-12d3-a456-426614174001"
        }
        override fun scheduleWeekly(projectId: String, day: DayOfWeek, hour: Int, minute: Int, requiresNetwork: Boolean, unmetered: Boolean): String {
            lastCall = "weekly"; lastProjectId = projectId
            this.day = day; this.hour = hour; this.minute = minute; network = requiresNetwork; this.unmetered = unmetered
            return "123e4567-e89b-12d3-a456-426614174002"
        }
        override fun cancel(projectId: String) { lastCall = "cancel"; lastProjectId = projectId }
        override fun hasScheduledRequest(projectId: String, requestId: String) = true
        override fun cancelAndVerify(projectId: String): Boolean {
            lastCall = "cancel"; lastProjectId = projectId
            return true
        }
    }

    private fun task(instruction: String) = BrainTask(
        id = "schedule-0001", instruction = instruction,
        skillId = "universal_event_scheduler", actionKind = ActionKind.EDIT_LOCAL_DRAFT
    )

    @Test
    fun schedulingRequiresOwnerApprovalAndRunsOnlyAgainstSavedCheckpoint() = runBlocking {
        val gateway = FakeScheduler()
        val skill = UniversalEventSchedulerSkill({ id -> activeProject.takeIf { it.id == id } }, gateway)
        val orchestrator = TaskOrchestrator(SkillRegistry().apply { register(skill) })
        val request = task("ACTION: SCHEDULE_ONCE\nPROJECT_ID: project-0001\nRUN_AT_EPOCH_MILLIS: 1800000000000")
        assertEquals(TaskStatus.NEEDS_APPROVAL, orchestrator.execute(request).status)
        assertEquals(null, gateway.lastCall)
        val approved = orchestrator.execute(request, ownerApproved = true)
        assertEquals(TaskStatus.SUCCEEDED, approved.status)
        assertEquals("once:1800000000000", gateway.lastCall)
        assertEquals("project-0001", gateway.lastProjectId)
    }

    @Test
    fun dailyAndWeeklySchedulesKeepExactLocalTimeAndNetworkConstraints() = runBlocking {
        val gateway = FakeScheduler()
        val skill = UniversalEventSchedulerSkill({ id -> activeProject.takeIf { it.id == id } }, gateway)
        val daily = skill.executeWithOwnerApproval(
            task("ACTION: SCHEDULE_DAILY\nPROJECT_ID: project-0001\nHOUR: 8\nMINUTE: 30\nREQUIRES_NETWORK: true\nREQUIRES_UNMETERED_NETWORK: true"),
            ownerApproved = true
        )
        assertTrue(daily.isSuccess)
        assertEquals("daily", gateway.lastCall)
        assertEquals(8, gateway.hour); assertEquals(30, gateway.minute)
        assertTrue(gateway.network); assertTrue(gateway.unmetered)

        val weekly = skill.executeWithOwnerApproval(
            task("ACTION: SCHEDULE_WEEKLY\nPROJECT_ID: project-0001\nDAY_OF_WEEK: FRIDAY\nHOUR: 19\nMINUTE: 15"),
            ownerApproved = true
        )
        assertTrue(weekly.isSuccess)
        assertEquals("weekly", gateway.lastCall)
        assertEquals(DayOfWeek.FRIDAY, gateway.day)
        assertEquals(19, gateway.hour); assertEquals(15, gateway.minute)
    }

    @Test
    fun archivedDeletedOrUncheckpointedProjectsCannotBeScheduled() = runBlocking {
        val gateway = FakeScheduler()
        val projects = mapOf(
            "archived-0001" to activeProject.copy(id = "archived-0001", archived = true),
            "deleted-0001" to activeProject.copy(id = "deleted-0001", deletedAtEpochMs = 10L),
            "empty-0001" to activeProject.copy(id = "empty-0001", workflowStateJson = null)
        )
        val skill = UniversalEventSchedulerSkill({ id -> projects[id] }, gateway)
        for (id in projects.keys) {
            val result = skill.executeWithOwnerApproval(
                task("ACTION: SCHEDULE_DAILY\nPROJECT_ID: $id\nHOUR: 8\nMINUTE: 0"),
                ownerApproved = true
            )
            assertFalse(result.isSuccess)
        }
        assertEquals(null, gateway.lastCall)
    }

    @Test
    fun cancellationIsAlsoApprovalGatedAndScopedToOneProject() = runBlocking {
        val gateway = FakeScheduler()
        val skill = UniversalEventSchedulerSkill({ null }, gateway)
        val orchestrator = TaskOrchestrator(SkillRegistry().apply { register(skill) })
        val request = task("ACTION: CANCEL\nPROJECT_ID: project-0001")
        assertEquals(TaskStatus.NEEDS_APPROVAL, orchestrator.execute(request).status)
        assertEquals(null, gateway.lastCall)
        assertEquals(TaskStatus.SUCCEEDED, orchestrator.execute(request, ownerApproved = true).status)
        assertEquals("cancel", gateway.lastCall)
        assertEquals("project-0001", gateway.lastProjectId)
    }
}
