package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserAutomationSkillTest {
    private val skill = BrowserAutomationSkill()

    private fun task(command: String) = BrainTask(
        id = "browser-action-test",
        skillId = skill.id,
        instruction = command
    )

    @Test fun snapshotIsReadOnlyAndDoesNotRequireApproval() {
        val task = task("snapshot current page")
        assertEquals(ActionKind.READ_LOCAL_FILE, skill.actionKindFor(task))
        assertFalse(skill.requiresOwnerApproval(task))
    }

    @Test fun navigationUsesUiNavigationProofWithoutSensitiveClickApproval() {
        val task = task("navigate to https://example.com")
        assertEquals(ActionKind.NAVIGATE_UI, skill.actionKindFor(task))
        assertFalse(skill.requiresOwnerApproval(task))
    }

    @Test fun backNavigationIsClassifiedAsNavigation() {
        val task = task("go back")
        assertEquals(ActionKind.NAVIGATE_UI, skill.actionKindFor(task))
        assertFalse(skill.requiresOwnerApproval(task))
    }

    @Test fun exactClicksAndFieldEntryRequireOwnerApproval() {
        val click = task("click exact visible label: Continue")
        val fill = task("fill empty field labelled: Search | documentary topic")
        assertEquals(ActionKind.INTERACT_WITH_UI, skill.actionKindFor(click))
        assertEquals(ActionKind.INTERACT_WITH_UI, skill.actionKindFor(fill))
        assertTrue(skill.requiresOwnerApproval(click))
        assertTrue(skill.requiresOwnerApproval(fill))
    }
}
