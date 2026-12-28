package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.browser.BrowserAutomation
import com.deadshot.ai.core.domain.ActionKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserAutomationSkillTest {
    private class FakeBrowser : BrowserAutomation {
        val calls = mutableListOf<String>()
        override suspend fun navigate(url: String): String { calls += "navigate:$url"; return "loaded" }
        override suspend fun snapshot(): String { calls += "snapshot"; return "UNTRUSTED WEB PAGE CONTENT" }
        override suspend fun clickExact(label: String): String { calls += "click:$label"; return "CLICK_DISPATCHED" }
        override suspend fun fillEmptyField(label: String, value: String): String { calls += "fill:$label"; return "FIELD_FILLED_NOT_SUBMITTED" }
        override suspend fun close() { calls += "close" }
    }

    private fun task(json: String) = BrainTask("browser-test-001", json, "browser_automation", ActionKind.READ_CONNECTED_ACCOUNT)

    @Test fun publicNavigationDoesNotRequireInteractionApproval() = runBlocking {
        val browser = FakeBrowser()
        val skill = BrowserAutomationSkill(browser)
        val request = task("""{"action":"navigate","url":"https://example.com"}""")
        assertTrue(!skill.requiresOwnerApproval(request))
        assertTrue(skill.executeWithOwnerApproval(request, false).isSuccess)
        assertEquals(listOf("navigate:https://example.com"), browser.calls)
    }

    @Test fun clickRequiresOwnerApprovalAndCannotRunWithoutIt() = runBlocking {
        val browser = FakeBrowser()
        val skill = BrowserAutomationSkill(browser)
        val request = task("""{"action":"click","label":"Open settings"}""")
        assertTrue(skill.requiresOwnerApproval(request))
        val blocked = skill.executeWithOwnerApproval(request, false)
        assertEquals(TaskStatus.NEEDS_APPROVAL, (blocked.exceptionOrNull() as com.deadshot.ai.core.brain.SkillExecutionStatusException).taskStatus)
        assertTrue(browser.calls.isEmpty())
        assertTrue(skill.executeWithOwnerApproval(request, true).isSuccess)
        assertEquals(listOf("click:Open settings"), browser.calls)
    }

    @Test fun fillRequiresApprovalAndIsNeverSubmittedByTheSkill() = runBlocking {
        val browser = FakeBrowser()
        val skill = BrowserAutomationSkill(browser)
        val request = task("""{"action":"fill","label":"Search","value":"deadshot"}""")
        assertTrue(skill.requiresOwnerApproval(request))
        assertTrue(skill.executeWithOwnerApproval(request, true).getOrThrow().contains("FIELD_FILLED_NOT_SUBMITTED"))
        assertEquals(listOf("fill:Search"), browser.calls)
    }

    @Test fun unknownJsonFieldsAreRejected() {
        val skill = BrowserAutomationSkill(object : BrowserAutomation {
            override suspend fun navigate(url: String) = "loaded"
            override suspend fun snapshot() = "snapshot"
            override suspend fun clickExact(label: String) = "clicked"
            override suspend fun fillEmptyField(label: String, value: String) = "filled"
            override suspend fun close() = Unit
        })
        assertTrue(skill.executeWithOwnerApproval(task("""{"action":"snapshot","owner_approved":true}"""), true).isFailure)
    }
}
