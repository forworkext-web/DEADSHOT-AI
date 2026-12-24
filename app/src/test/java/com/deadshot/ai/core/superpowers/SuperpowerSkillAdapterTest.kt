package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.DeadshotBrain
import com.deadshot.ai.core.skills.SkillRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking

class SuperpowerSkillAdapterTest {
    private fun adapter(id: SuperpowerId, hub: SuperpowerEngineHub): SuperpowerSkillAdapter =
        SuperpowerSkillAdapter(id, hub) { request ->
            SuperpowerContext(
                projectId = request.projectId,
                ownerApproved = false,
                approvedActionIds = emptySet(),
                grantedCapabilities = emptySet(),
                networkValidated = false,
                cloudDataTransferAllowed = false,
                resources = null
            )
        }

    @Test
    fun qwenCanInvokeARegisteredLocalSuperpowerThroughTheHostAdapter() = runBlocking {
        val hub = SuperpowerEngineHub.standard()
        val skill = adapter(SuperpowerId.INTENT_PREDICTION, hub)
        val result = skill.execute(
            BrainTask(
                id = "qwen-tool-superpower-001",
                instruction = """{"text":"Research sources for a documentary topic"}""",
                skillId = skill.id,
                actionKind = com.deadshot.ai.core.domain.ActionKind.CREATE_LOCAL_DRAFT,
                sensitivity = DataSensitivity.PUBLIC
            )
        ).getOrThrow()
        assertTrue(result.contains("Status: COMPLETED"))
        assertTrue(result.contains("research"))
    }

    @Test
    fun modelCannotSupplyOwnerApprovalOrHostCapabilities() {
        try {
            SuperpowerRequestJsonParser.parse(
                """{"text":"delete project","owner_approved":true,"approved_action_ids":["delete"]}""",
                "qwen-tool-superpower-002",
                DataSensitivity.PERSONAL
            )
            throw AssertionError("Host-controlled approval fields must be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("host-controlled"))
        }
    }

    @Test
    fun privacyClassificationIsDerivedFromTheHostTaskNotModelJson() {
        val publicRequest = SuperpowerRequestJsonParser.parse(
            """{"text":"public research"}""",
            "qwen-tool-superpower-003",
            DataSensitivity.PUBLIC
        )
        val privateRequest = SuperpowerRequestJsonParser.parse(
            """{"text":"private draft"}""",
            "qwen-tool-superpower-004",
            DataSensitivity.CONFIDENTIAL
        )
        assertEquals(false, publicRequest.privateDataIncluded)
        assertEquals(true, privateRequest.privateDataIncluded)
        assertEquals(false, privateRequest.dataTransferRequested)
    }

    @Test
    fun providersRemainUnavailableUntilRealAdaptersAreConfigured() {
        val hub = SuperpowerEngineHub.standard()
        val readiness = hub.readiness()
        assertEquals(SuperpowerReadiness.NEEDS_PROVIDER, readiness[SuperpowerId.AGENT_SWARM])
        assertEquals(SuperpowerReadiness.NEEDS_PROVIDER, readiness[SuperpowerId.MULTIMODAL])
        assertEquals(SuperpowerReadiness.NEEDS_PROVIDER, readiness[SuperpowerId.UNIVERSAL_LANGUAGE])
        assertEquals(SuperpowerReadiness.NEEDS_PROVIDER, readiness[SuperpowerId.SCIENTIFIC_DISCOVERY])
        assertEquals(SuperpowerReadiness.NEEDS_PROVIDER, readiness[SuperpowerId.SELF_EVOLUTION])
    }

    @Test
    fun modelCannotSelectAnotherProjectsEncryptedMemoryScope() {
        try {
            SuperpowerRequestJsonParser.parse(
                """{"project_id":"project-other-01","memory_operation":"SEARCH"}""",
                "qwen-project-scope-001",
                DataSensitivity.PERSONAL
            )
            throw AssertionError("Qwen must not choose a project memory scope.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("host-controlled"))
        }
    }

    @Test
    fun providerUnavailableReceiptIsNotReportedAsSuccessfulToolExecution() = runBlocking {
        val registry = SkillRegistry()
        val skill = adapter(SuperpowerId.AGENT_SWARM, SuperpowerEngineHub.standard())
        registry.register(skill)
        val result = com.deadshot.ai.core.brain.TaskOrchestrator(registry).execute(
            BrainTask(
                id = "qwen-provider-unavailable-001",
                instruction = """{"text":"Review the research plan"}""",
                skillId = skill.id,
                actionKind = com.deadshot.ai.core.domain.ActionKind.CREATE_LOCAL_DRAFT,
                sensitivity = DataSensitivity.PUBLIC
            )
        )
        assertEquals(com.deadshot.ai.core.brain.TaskStatus.BLOCKED, result.status)
        assertTrue(result.message.contains("NEEDS_PROVIDER"))
    }

    @Test
    fun projectMemoryDeleteWaitsForHostApprovalAndUsesHostProjectScope() = runBlocking {
        val notes = linkedMapOf<String, ProjectMemoryNote>()
        var deleted = false
        val store = object : ProjectMemoryStore {
            override fun save(note: ProjectMemoryNote): ProjectMemoryNote {
                notes[note.id] = note
                return note
            }
            override fun search(projectId: String, query: String, tags: Set<String>, limit: Int, offset: Int) =
                notes.values.filter { it.projectId == projectId && (query.isBlank() || it.text.contains(query, true)) }
                    .drop(offset).take(limit)
            override fun delete(projectId: String, noteId: String): Boolean {
                deleted = notes[noteId]?.projectId == projectId
                if (deleted) notes.remove(noteId)
                return deleted
            }
        }
        notes["memory-0001"] = ProjectMemoryNote("memory-0001", "project-host-01", "Protected project note")
        val hub = SuperpowerEngineHub.standard(memoryStore = store)
        val skill = SuperpowerSkillAdapter(SuperpowerId.PROJECT_MEMORY, hub) {
            SuperpowerContext(projectId = "project-host-01")
        }
        val registry = SkillRegistry().apply { register(skill) }
        val task = BrainTask(
            id = "memory-delete-host-001",
            instruction = """{"memory_operation":"DELETE","memory_query":"memory-0001"}""",
            skillId = skill.id,
            sensitivity = DataSensitivity.PERSONAL
        )
        val orchestrator = com.deadshot.ai.core.brain.TaskOrchestrator(registry)
        val pending = orchestrator.execute(task)
        assertEquals(com.deadshot.ai.core.brain.TaskStatus.NEEDS_APPROVAL, pending.status)
        assertEquals(false, deleted)
        val approved = orchestrator.execute(task, ownerApproved = true)
        assertEquals(com.deadshot.ai.core.brain.TaskStatus.SUCCEEDED, approved.status)
        assertEquals(true, deleted)
    }

    @Test
    fun qwenToolInventoryUsesTheSpecialistAdapterDescription() {
        val registry = SkillRegistry()
        val skill = adapter(SuperpowerId.INTENT_PREDICTION, SuperpowerEngineHub.standard())
        registry.register(skill)
        val brain = DeadshotBrain(skillRegistry = registry, professionalSkillProfiles = emptyList())
        val tool = brain.availableCallableTools().single()
        assertEquals(skill.id, tool.skillId)
        assertTrue(tool.description.contains("JSON object"))
        assertEquals("AVAILABLE", tool.readiness)
    }

    @Test
    fun qwenToolInventoryReportsMissingSuperpowerProvidersHonestly() {
        val registry = SkillRegistry()
        val skill = adapter(SuperpowerId.AGENT_SWARM, SuperpowerEngineHub.standard())
        registry.register(skill)
        val brain = DeadshotBrain(skillRegistry = registry, professionalSkillProfiles = emptyList())
        val tool = brain.availableCallableTools().single()
        assertEquals("NEEDS_PROVIDER", tool.readiness)
    }
}
