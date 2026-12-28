package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.DeadshotBrain
import com.deadshot.ai.core.brain.ActionProofVerifier
import com.deadshot.ai.core.brain.ActionVerification
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.SkillRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun adapterUsesHostConnectorClassificationForApproval() {
        val readOnly = object : WorkflowToolConnector {
            override val id = "adapter_read"
            override val isConnected = true
            override val remoteOnly = false
            override val requiredCapabilities = emptySet<String>()
            override fun requiresOwnerApproval(action: String) = action != "list"
            override suspend fun execute(action: String, payload: String) = WorkflowToolResult("ok")
        }
        val hub = SuperpowerEngineHub.standard(connectors = listOf(readOnly))
        val skill = adapter(SuperpowerId.WORKFLOW_BRIDGE, hub)
        assertTrue(skill.description.contains("server_id|tool_name"))
        assertTrue(skill.description.contains("encrypted registry"))
        val readTask = BrainTask(
            id = "adapter-read-001",
            instruction = """{"connector_id":"adapter_read","connector_action":"list","connector_payload":"{}"}""",
            skillId = skill.id,
            sensitivity = DataSensitivity.PUBLIC
        )
        val writeTask = readTask.copy(
            id = "adapter-write-001",
            instruction = """{"connector_id":"adapter_read","connector_action":"update","connector_payload":"{}"}"""
        )
        assertEquals(false, skill.requiresOwnerApproval(readTask))
        assertEquals(true, skill.requiresOwnerApproval(writeTask))
        assertEquals(false, skill.requiresExecutionProof(readTask))
        assertEquals(true, skill.requiresExecutionProof(writeTask))

        val proofTask = writeTask.copy(actionKind = ActionKind.CREATE_LOCAL_DRAFT)
        val hostReceipt = """
            [SUPERPOWER EXECUTION RECEIPT]
            Engine: universal_workflow_bridge
            Status: COMPLETED
            Request: adapter-write-001
            Remote action returned successfully.
        """.trimIndent()
        assertEquals(
            ActionVerification.VERIFIED,
            ActionProofVerifier.verify(proofTask, skill, hostReceipt)
        )
        assertEquals(
            ActionVerification.UNVERIFIED,
            ActionProofVerifier.verify(proofTask, skill, "[SUPERPOWER EXECUTION RECEIPT]\\nStatus: COMPLETED")
        )
    }

    @Test
    fun projectMemoryDeleteProofRequiresAConfirmedDeletion() {
        val store = object : ProjectMemoryStore {
            override fun save(note: ProjectMemoryNote) = note
            override fun search(projectId: String, query: String, tags: Set<String>, limit: Int, offset: Int) =
                emptyList<ProjectMemoryNote>()
            override fun delete(projectId: String, noteId: String) = false
        }
        val skill = adapter(SuperpowerId.PROJECT_MEMORY, SuperpowerEngineHub.standard(memoryStore = store))
        val task = BrainTask(
            id = "memory-delete-proof",
            instruction = """{"memory_operation":"DELETE","memory_query":"missing"}""",
            skillId = skill.id,
            actionKind = ActionKind.CREATE_LOCAL_DRAFT
        )
        assertTrue(skill.requiresExecutionProof(task))
        val notDeleted = """
            [SUPERPOWER EXECUTION RECEIPT]
            Engine: infinite_project_memory
            Status: COMPLETED
            Request: memory-delete-proof
            Memory not found.
            deleted: false
        """.trimIndent()
        assertNull(skill.executionProof(task, notDeleted))
        assertEquals(
            ActionVerification.UNVERIFIED,
            ActionProofVerifier.verify(task, skill, notDeleted)
        )

        val deleted = notDeleted.replace("Memory not found.", "Memory deleted.")
            .replace("deleted: false", "deleted: true")
        assertNotNull(skill.executionProof(task, deleted))
        assertEquals(
            ActionVerification.VERIFIED,
            ActionProofVerifier.verify(task, skill, deleted)
        )
    }

    @Test
    fun workflowBridgeAllowsHostClassifiedReadOnlyConnectorWithoutApproval() = runBlocking {
        val connector = object : WorkflowToolConnector {
            override val id = "local_readonly"
            override val isConnected = true
            override val remoteOnly = false
            override val requiredCapabilities = emptySet<String>()
            override fun requiresOwnerApproval(action: String): Boolean = action != "list"
            override suspend fun execute(action: String, payload: String) =
                WorkflowToolResult("Read-only result: $payload", "receipt-read")
        }
        val hub = SuperpowerEngineHub.standard(connectors = listOf(connector))
        val result = hub.execute(
            SuperpowerId.WORKFLOW_BRIDGE,
            SuperpowerContext(),
            SuperpowerRequest(
                requestId = "readonly-bridge-001",
                connectorId = "local_readonly",
                connectorAction = "list",
                connectorPayload = "{}",
                connectorMutatesExternalState = false
            )
        )
        assertEquals(SuperpowerStatus.COMPLETED, result.status)
        assertEquals("receipt-read", result.output["receipt_reference"])
    }

    @Test
    fun workflowBridgeKeepsUnknownConnectorActionsApprovalGated() = runBlocking {
        val connector = object : WorkflowToolConnector {
            override val id = "safe_default"
            override val isConnected = true
            override val remoteOnly = false
            override val requiredCapabilities = emptySet<String>()
            override suspend fun execute(action: String, payload: String) =
                WorkflowToolResult("must not execute")
        }
        val hub = SuperpowerEngineHub.standard(connectors = listOf(connector))
        val result = hub.execute(
            SuperpowerId.WORKFLOW_BRIDGE,
            SuperpowerContext(),
            SuperpowerRequest(
                requestId = "unknown-action-001",
                connectorId = "safe_default",
                connectorAction = "unclassified",
                connectorPayload = "{}"
            )
        )
        assertEquals(SuperpowerStatus.NEEDS_APPROVAL, result.status)
    }

    @Test
    fun workflowBridgeReadinessTracksConnectorChangesAfterStartup() {
        var connected = false
        val connector = object : WorkflowToolConnector {
            override val id = "dynamic"
            override val isConnected: Boolean get() = connected
            override val requiredCapabilities = emptySet<String>()
            override suspend fun execute(action: String, payload: String) = WorkflowToolResult("ok")
        }
        val engine = UniversalWorkflowBridgeEngine(listOf(connector))
        assertEquals(SuperpowerReadiness.NEEDS_SETUP, engine.readiness)
        connected = true
        assertEquals(SuperpowerReadiness.AVAILABLE, engine.readiness)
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

    @Test
    fun multimodalToolAdvertisesTheExactLocalScreenReferenceAndPrivacyBoundary() {
        val analyzer = object : MultimodalAnalyzer {
            override val remoteOnly = false
            override suspend fun analyze(references: List<String>, prompt: String) =
                MultimodalAnalysis("local screen result", emptyMap())
        }
        val skill = adapter(SuperpowerId.MULTIMODAL, SuperpowerEngineHub.standard(multimodalAnalyzer = analyzer))
        assertTrue(skill.description.contains("deadshot://live-screen"))
        assertTrue(skill.description.contains("local-first"))
        assertTrue(skill.description.contains("only changed frames"))
        assertTrue(skill.description.contains("No screen frame or OCR text is sent to Gemini"))
        assertTrue(skill.description.contains("does not claim to identify non-text icons"))
    }
}
