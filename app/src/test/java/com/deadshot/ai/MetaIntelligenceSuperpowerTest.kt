package com.deadshot.ai

import com.deadshot.ai.core.superpowers.*
import com.deadshot.ai.core.workflow.CreatorProjectDataProtector
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class MetaIntelligenceSuperpowerTest {
    @Test fun standardHubRegistersAllFifteenWithHonestReadiness() {
        val readiness = SuperpowerEngineHub.standard().readiness()
        assertEquals(15, readiness.size)
        assertEquals(SuperpowerReadiness.AVAILABLE, readiness[SuperpowerId.INTENT_PREDICTION])
        assertEquals(SuperpowerReadiness.NEEDS_PROVIDER, readiness[SuperpowerId.AGENT_SWARM])
        assertEquals(SuperpowerReadiness.NEEDS_PROVIDER, readiness[SuperpowerId.UNIVERSAL_LANGUAGE])
        assertEquals(SuperpowerReadiness.NEEDS_SETUP, readiness[SuperpowerId.PROJECT_MEMORY])
        assertEquals(SuperpowerReadiness.NEEDS_SETUP, readiness[SuperpowerId.MISSION_EXECUTOR])
        assertEquals(SuperpowerReadiness.NEEDS_SETUP, readiness[SuperpowerId.TRUTH_AUDITOR])
        assertEquals(SuperpowerReadiness.NEEDS_PROVIDER, readiness[SuperpowerId.SELF_EVOLUTION])
    }

    @Test fun liveScreenMultimodalProviderIsAdvertisedOnlyWhenAnAdapterIsWired() {
        val analyzer = object : MultimodalAnalyzer {
            override val remoteOnly = true
            override suspend fun analyze(references: List<String>, prompt: String) =
                MultimodalAnalysis("screen summary", mapOf("provider" to "test"))
        }
        val hub = SuperpowerEngineHub.standard(multimodalAnalyzer = analyzer)
        assertEquals(SuperpowerReadiness.AVAILABLE, hub.readiness()[SuperpowerId.MULTIMODAL])
    }

    @Test fun privateMultimodalRequestIsBlockedWithoutHostCloudTransferConsent() = runBlocking {
        var invoked = false
        val analyzer = object : MultimodalAnalyzer {
            override val remoteOnly = true
            override suspend fun analyze(references: List<String>, prompt: String): MultimodalAnalysis {
                invoked = true
                return MultimodalAnalysis("should not execute", emptyMap())
            }
        }
        val hub = SuperpowerEngineHub.standard(multimodalAnalyzer = analyzer)
        val receipt = hub.execute(
            SuperpowerId.MULTIMODAL,
            SuperpowerContext(cloudDataTransferAllowed = false),
            SuperpowerRequest(
                requestId = "live-screen-test",
                text = "Describe current screen",
                mediaReferences = listOf("deadshot://live-screen"),
                privateDataIncluded = true
            )
        )
        assertEquals(SuperpowerStatus.BLOCKED, receipt.status)
        assertFalse(invoked)
    }

    @Test fun intentPredictionSuggestsButNeverExecutes() = runBlocking {
        val result = IntentPredictionEngine().execute(SuperpowerContext(), SuperpowerRequest("intent-0001", text = "Research sources and competitor topics"))
        assertEquals(SuperpowerStatus.COMPLETED, result.status)
        assertEquals("research", result.output["suggested_intent"])
    }

    @Test fun digitalTwinDetectsCyclesAndRequiresExactApproval() = runBlocking {
        val engine = DigitalTwinSimulationEngine()
        val cycle = engine.execute(SuperpowerContext(), SuperpowerRequest("twin-cycle-1", proposedSteps = listOf(
            SimulatedStep("a", dependsOn = listOf("b")), SimulatedStep("b", dependsOn = listOf("a"))
        )))
        assertEquals(SuperpowerStatus.BLOCKED, cycle.status)
        val request = SuperpowerRequest("twin-safe-1", proposedSteps = listOf(
            SimulatedStep("research"), SimulatedStep("upload", listOf("research"), risk = SuperpowerActionRisk.EXTERNAL_WRITE)
        ))
        assertEquals(SuperpowerStatus.NEEDS_APPROVAL, engine.execute(SuperpowerContext(), request).status)
        assertEquals(SuperpowerStatus.COMPLETED, engine.execute(SuperpowerContext(ownerApproved = true, approvedActionIds = setOf("upload")), request).status)
    }

    @Test fun cyberGuardianBlocksArbitraryCodeAndPrivateTransferWithoutConsent() = runBlocking {
        val engine = CyberGuardianEngine()
        assertEquals(SuperpowerStatus.BLOCKED, engine.execute(SuperpowerContext(), SuperpowerRequest("cyber-code-1", arbitraryCodeExecutionRequested = true)).status)
        assertEquals(SuperpowerStatus.BLOCKED, engine.execute(SuperpowerContext(), SuperpowerRequest("cyber-data-1", dataTransferRequested = true, privateDataIncluded = true)).status)
    }

    @Test fun truthAuditorIgnoresUnverifiedModelSuppliedSources() = runBlocking {
        val evidence = listOf(
            ClaimEvidence("claim-1", "src-a", "https://example.org/a", true, 0.9),
            ClaimEvidence("claim-1", "src-b", "https://example.net/b", true, 0.9)
        )
        val untrustedEngine = IndependentTruthAuditorEngine(ClaimEvidenceVerifier { false })
        val pending = untrustedEngine.execute(SuperpowerContext(), SuperpowerRequest("truth-pend-1", claimId = "claim-1", evidence = evidence))
        assertEquals("INSUFFICIENT_EVIDENCE", pending.output["verdict"])
        val trustedEngine = IndependentTruthAuditorEngine(ClaimEvidenceVerifier { true })
        val verified = trustedEngine.execute(SuperpowerContext(), SuperpowerRequest("truth-pass-1", claimId = "claim-1", evidence = evidence))
        assertEquals("CORROBORATED", verified.output["verdict"])
    }

    @Test fun failurePreventionRetriesOnlyRetryableIdempotentOperations() = runBlocking {
        val engine = FailurePreventionEngine()
        val unsafe = engine.execute(SuperpowerContext(), SuperpowerRequest("failure-0001", failure = FailureObservation("upload", "network timeout", true, false, 1)))
        val safe = engine.execute(SuperpowerContext(), SuperpowerRequest("failure-0002", failure = FailureObservation("render", "network timeout", true, true, 1, checkpointAuthenticated = true)))
        assertEquals("false", unsafe.output["retry_recommended"])
        assertEquals("true", safe.output["retry_recommended"])
    }

    @Test fun resourcePlannerDoesNotUseCloudWithoutConsent() = runBlocking {
        val result = AdaptiveResourceIntelligenceEngine().execute(
            SuperpowerContext(resources = DeviceResourceSnapshot(6144, 300, 4096, 80, false, 0, true)),
            SuperpowerRequest("resource-001")
        )
        assertEquals(SuperpowerStatus.BLOCKED, result.status)
        assertEquals("DEFER_UNTIL_RESOURCES_AVAILABLE", result.output["mode"])
    }

    @Test fun encryptedMemoryIsProjectIsolatedAndSupportsSearchDelete() {
        val root = Files.createTempDirectory("deadshot-memory-test").toFile()
        val protector = object : CreatorProjectDataProtector {
            override fun encrypt(plaintext: ByteArray) = byteArrayOf(0x44.toByte()) + plaintext
            override fun decrypt(ciphertext: ByteArray): ByteArray {
                require(ciphertext.isNotEmpty() && ciphertext[0] == 0x44.toByte())
                return ciphertext.copyOfRange(1, ciphertext.size)
            }
        }
        try {
            val store = EncryptedProjectMemoryStore(root, protector)
            store.save(ProjectMemoryNote("memory-0001", "project-alpha", "Narrator voice stays consistent", setOf("voice")))
            store.save(ProjectMemoryNote("memory-0002", "project-beta", "Different project notes", setOf("private")))
            assertEquals(1, store.search("project-alpha", "narrator", emptySet(), 10, 0).size)
            assertTrue(store.search("project-alpha", "", emptySet(), 10, 0).none { it.projectId == "project-beta" })
            assertTrue(store.delete("project-alpha", "memory-0001"))
            assertTrue(store.search("project-alpha", "", emptySet(), 10, 0).isEmpty())
        } finally { root.deleteRecursively() }
    }

    @Test fun workflowBridgeRequiresApprovalByDefault() = runBlocking {
        var calls = 0
        val connector = object : WorkflowToolConnector {
            override val id = "test_connector"
            override val isConnected = true
            override val remoteOnly = false
            override val requiredCapabilities = setOf("write_scope")
            override suspend fun execute(action: String, payload: String): WorkflowToolResult {
                calls++
                return WorkflowToolResult("done", "receipt-1")
            }
        }
        val request = SuperpowerRequest("bridge-0001", connectorId = "test_connector", connectorAction = "create",
            connectorPayload = "{\"title\":\"Draft\"}", connectorMutatesExternalState = false)
        val engine = UniversalWorkflowBridgeEngine(listOf(connector))
        val context = SuperpowerContext(grantedCapabilities = setOf("write_scope"))
        assertEquals(SuperpowerStatus.NEEDS_APPROVAL, engine.execute(context, request).status)
        assertEquals(0, calls)
        assertEquals(SuperpowerStatus.COMPLETED, engine.execute(context.copy(ownerApproved = true, approvedActionIds = setOf("bridge-0001")), request).status)
        assertEquals(1, calls)
    }

    @Test fun privateMediaCannotReachRemoteAnalyzerWithoutConsent() = runBlocking {
        var calls = 0
        val analyzer = object : MultimodalAnalyzer {
            override val remoteOnly = true
            override suspend fun analyze(references: List<String>, prompt: String): MultimodalAnalysis {
                calls++
                return MultimodalAnalysis("analysed", emptyMap())
            }
        }
        val result = MultimodalUnderstandingEngine(analyzer).execute(
            SuperpowerContext(), SuperpowerRequest("vision-0001", mediaReferences = listOf("private-screen-ref"), privateDataIncluded = true)
        )
        assertEquals(SuperpowerStatus.BLOCKED, result.status)
        assertEquals(0, calls)
    }

    @Test fun codeEvolutionCannotApplyWithoutApproval() = runBlocking {
        var applied = false
        val applier = object : CodeChangeApplier {
            override val remoteOnly = false
            override suspend fun apply(proposal: CodeChangeProposal): String { applied = true; return "test-commit" }
        }
        val proposal = CodeChangeProposal(
            "proposal-01",
            listOf("app/src/main/java/com/deadshot/ai/Example.kt"),
            """
                diff --git a/app/src/main/java/com/deadshot/ai/Example.kt b/app/src/main/java/com/deadshot/ai/Example.kt
                --- a/app/src/main/java/com/deadshot/ai/Example.kt
                +++ b/app/src/main/java/com/deadshot/ai/Example.kt
                @@ -1 +1 @@
                -old
                +new
            """.trimIndent(),
            "unit-test-receipt", "ci-receipt", "security-receipt"
        )
        val verifier = CodeChangeGateVerifier { _, _, gate, receiptId ->
            receiptId == when (gate) {
                CodeChangeGate.UNIT_TESTS -> "unit-test-receipt"
                CodeChangeGate.CI -> "ci-receipt"
                CodeChangeGate.SECURITY_REVIEW -> "security-receipt"
            }
        }
        val engine = ControlledSelfEvolutionEngine(applier, verifier)
        val pending = engine.execute(SuperpowerContext(), SuperpowerRequest("evolve-0001", codeProposal = proposal))
        assertEquals(SuperpowerStatus.NEEDS_APPROVAL, pending.status)
        assertFalse(applied)
        val mismatched = engine.execute(
            SuperpowerContext(ownerApproved = true, approvedActionIds = setOf("evolve-0003")),
            SuperpowerRequest(
                "evolve-0003",
                codeProposal = proposal.copy(
                    targetPaths = listOf("app/src/main/java/com/deadshot/ai/Other.kt")
                )
            )
        )
        assertEquals(SuperpowerStatus.BLOCKED, mismatched.status)
        assertFalse(applied)
        val approved = engine.execute(SuperpowerContext(ownerApproved = true, approvedActionIds = setOf("evolve-0002")),
            SuperpowerRequest("evolve-0002", codeProposal = proposal))
        assertEquals(SuperpowerStatus.COMPLETED, approved.status)
        assertTrue(applied)
    }

    @Test fun agentSwarmRunsOnlyTheConfiguredBoundedAgentSet() = runBlocking {
        var firstCalls = 0
        var secondCalls = 0
        val agents = listOf(
            object : SpecialistAgent {
                override suspend fun review(request: SuperpowerRequest): SpecialistFinding {
                    firstCalls++
                    return SpecialistFinding("research", "Evidence candidates found.", listOf("source-1"))
                }
            },
            object : SpecialistAgent {
                override suspend fun review(request: SuperpowerRequest): SpecialistFinding {
                    secondCalls++
                    return SpecialistFinding("visual", "Visual treatment proposed.")
                }
            }
        )
        val result = AgentSwarmEngine(agents).execute(
            SuperpowerContext(maxParallelAgents = 1),
            SuperpowerRequest("swarm-0001")
        )
        assertEquals(SuperpowerStatus.COMPLETED, result.status)
        assertTrue(result.output["agent_findings"].orEmpty().contains("[research]"))
        assertFalse(result.output["agent_findings"].orEmpty().contains("[visual]"))
        assertEquals(1, firstCalls)
        assertEquals(0, secondCalls)
    }

    @Test fun projectMemoryEngineSupportsSaveSearchAndApprovalGatedDelete() = runBlocking {
        val notes = linkedMapOf<String, ProjectMemoryNote>()
        val backend = object : ProjectMemoryStore {
            override fun save(note: ProjectMemoryNote): ProjectMemoryNote {
                notes[note.id] = note
                return note
            }
            override fun search(projectId: String, query: String, tags: Set<String>, limit: Int, offset: Int): List<ProjectMemoryNote> =
                notes.values.filter { it.projectId == projectId && (query.isBlank() || it.text.contains(query, ignoreCase = true)) }
                    .drop(offset).take(limit)
            override fun delete(projectId: String, noteId: String): Boolean =
                notes[noteId]?.takeIf { it.projectId == projectId }?.let { notes.remove(noteId) != null } ?: false
        }
        val engine = ProjectMemoryEngine(backend)
        val projectId = "project-memory-01"
        val saved = engine.execute(
            SuperpowerContext(projectId = projectId),
            SuperpowerRequest("memory-save-001", memoryOperation = MemoryOperation.SAVE, memoryText = "Keep the same primary narrator.")
        )
        assertEquals(SuperpowerStatus.COMPLETED, saved.status)
        val search = engine.execute(
            SuperpowerContext(projectId = projectId),
            SuperpowerRequest("memory-search-01", memoryOperation = MemoryOperation.SEARCH, memoryQuery = "narrator")
        )
        assertEquals(SuperpowerStatus.COMPLETED, search.status)
        assertTrue(search.output["memories"].orEmpty().contains("primary narrator"))
        val deleteRequest = SuperpowerRequest(
            "memory-delete-01", memoryOperation = MemoryOperation.DELETE, memoryQuery = "memory-save-001"
        )
        val pending = engine.execute(SuperpowerContext(projectId = projectId), deleteRequest)
        assertEquals(SuperpowerStatus.NEEDS_APPROVAL, pending.status)
        val deleted = engine.execute(
            SuperpowerContext(projectId = projectId, ownerApproved = true, approvedActionIds = setOf("memory-delete-01")),
            deleteRequest
        )
        assertEquals(SuperpowerStatus.COMPLETED, deleted.status)
        assertTrue(notes.isEmpty())
    }

    @Test fun languageEngineBlocksPrivateTextTransferWithoutConsent() = runBlocking {
        var calls = 0
        val translator = object : TranslationProvider {
            override val remoteOnly = true
            override suspend fun translate(text: String, sourceLanguage: String, targetLanguage: String): String {
                calls++
                return "বাংলা অনুবাদ"
            }
        }
        val engine = UniversalLanguageEngine(translator)
        val request = SuperpowerRequest(
            "language-0001", text = "Private project notes", sourceLanguage = "en",
            targetLanguage = "bn", privateDataIncluded = true
        )
        val blocked = engine.execute(SuperpowerContext(cloudDataTransferAllowed = false), request)
        assertEquals(SuperpowerStatus.BLOCKED, blocked.status)
        assertEquals(0, calls)
        val permitted = engine.execute(SuperpowerContext(cloudDataTransferAllowed = true), request)
        assertEquals(SuperpowerStatus.COMPLETED, permitted.status)
        assertEquals("বাংলা অনুবাদ", permitted.output["translation"])
        assertEquals(1, calls)
    }

    @Test fun scientificDiscoveryRequiresValidatedNetworkAndLabelsResultsAsCandidates() = runBlocking {
        var calls = 0
        val provider = object : ScientificResearchProvider {
            override val remoteOnly = false
            override suspend fun search(query: String): List<ResearchFinding> {
                calls++
                return listOf(ResearchFinding("crossref", "https://doi.org/10.0000/example", "Abstract excerpt", "2025"))
            }
        }
        val engine = ScientificDiscoveryEngine(provider)
        val request = SuperpowerRequest("science-0001", researchQuery = "Venus cloud chemistry")
        val offline = engine.execute(SuperpowerContext(networkValidated = false), request)
        assertEquals(SuperpowerStatus.BLOCKED, offline.status)
        assertEquals(0, calls)
        val online = engine.execute(SuperpowerContext(networkValidated = true), request)
        assertEquals(SuperpowerStatus.COMPLETED, online.status)
        assertTrue(online.summary.contains("evidence candidates"))
        assertTrue(online.output["findings"].orEmpty().contains("crossref"))
        assertEquals(1, calls)
    }

    @Test fun strategicDecisionEngineRanksOnlyOwnerSuppliedMetrics() = runBlocking {
        val engine = StrategicDecisionEngine()
        val result = engine.execute(
            SuperpowerContext(),
            SuperpowerRequest(
                "strategy-0001",
                decisionOptions = listOf(
                    StrategyOption("option-A", value = 100.0, cost = 10.0, risk = 1.0, effort = 2.0, confidence = 0.9),
                    StrategyOption("option-B", value = 50.0, cost = 5.0, risk = 2.0, effort = 1.0, confidence = 0.6)
                )
            )
        )
        assertEquals(SuperpowerStatus.COMPLETED, result.status)
        assertTrue(result.output["ranking"].orEmpty().startsWith("option-A:"))
    }

    @Test fun longTermMissionExecutorRunsTheExistingValidatedWorkflowEngine() = runBlocking {
        var executed = false
        val registry = com.deadshot.ai.core.skills.SkillRegistry()
        registry.register(object : com.deadshot.ai.core.skills.DeadshotSkill {
            override val id = "mission-local-skill"
            override val displayName = "Mission Local Skill"
            override suspend fun execute(task: com.deadshot.ai.core.brain.BrainTask): Result<String> {
                executed = true
                return Result.success("mission stage completed")
            }
        })
        val workflow = com.deadshot.ai.core.workflow.WorkflowOrchestrator(
            com.deadshot.ai.core.brain.TaskOrchestrator(registry), registry, emptyList()
        )
        val plan = com.deadshot.ai.core.workflow.WorkflowPlan(
            "mission-project-01",
            "Mission execution test",
            listOf(com.deadshot.ai.core.workflow.WorkflowStepSpec(
                id = "stage-1",
                skillId = "mission-local-skill",
                instruction = "Run a local mission stage."
            ))
        )
        val result = LongTermMissionExecutorEngine(workflow).execute(
            SuperpowerContext(),
            SuperpowerRequest("mission-request-01", workflowPlan = plan)
        )
        assertEquals(SuperpowerStatus.COMPLETED, result.status)
        assertEquals("COMPLETED", result.output["workflow_status"])
        assertTrue(executed)
    }

    @Test fun digitalTwinReportsLayersCriticalPathAndExplicitRiskEnvelope() = runBlocking {
        val result = DigitalTwinSimulationEngine().execute(
            SuperpowerContext(),
            SuperpowerRequest(
                "twin-metrics-01",
                proposedSteps = listOf(
                    SimulatedStep("research", risk = SuperpowerActionRisk.READ_ONLY),
                    SimulatedStep("prepare", risk = SuperpowerActionRisk.LOCAL_WRITE),
                    SimulatedStep("outline", dependsOn = listOf("research"), risk = SuperpowerActionRisk.LOCAL_WRITE),
                    SimulatedStep("publish", dependsOn = listOf("outline"), risk = SuperpowerActionRisk.EXTERNAL_WRITE)
                )
            )
        )

        assertEquals(SuperpowerStatus.NEEDS_APPROVAL, result.status)
        assertEquals("research,prepare -> outline -> publish", result.output["execution_layers"])
        assertEquals("3", result.output["critical_path_step_count"])
        assertEquals("2", result.output["max_parallel_width"])
        assertEquals("5", result.output["risk_points"])
        assertEquals("publish", result.output["high_risk_step_ids"])
        assertTrue(result.warnings.any { it.contains("not probabilities") })
    }

    @Test fun missionExecutorBlocksUnavailableDynamicAdapterDuringPreflight() = runBlocking {
        var executed = false
        val unavailable = object : com.deadshot.ai.core.skills.DeadshotSkill,
            com.deadshot.ai.core.skills.ReadinessAwareDeadshotSkill {
            override val id = "research_adapter"
            override val displayName = "Research Adapter"
            override val executionReadiness = "NEEDS_PROVIDER"
            override suspend fun execute(task: com.deadshot.ai.core.brain.BrainTask): Result<String> {
                executed = true
                return Result.success("should not execute")
            }
        }
        val registry = com.deadshot.ai.core.skills.SkillRegistry().apply { register(unavailable) }
        val workflow = com.deadshot.ai.core.workflow.WorkflowOrchestrator(
            com.deadshot.ai.core.brain.TaskOrchestrator(registry), registry, emptyList()
        )
        val plan = com.deadshot.ai.core.workflow.WorkflowPlan(
            "mission-preflight-01", "Unavailable adapter mission",
            listOf(com.deadshot.ai.core.workflow.WorkflowStepSpec("research", "research_adapter", "Research a topic"))
        )

        val result = LongTermMissionExecutorEngine(workflow).execute(
            SuperpowerContext(),
            SuperpowerRequest("mission-preflight-01", workflowPlan = plan)
        )

        assertEquals(SuperpowerStatus.BLOCKED, result.status)
        assertEquals("BLOCKED", result.output["preflight_status"])
        assertTrue(result.output["preflight_blockers"].orEmpty().contains("NEEDS_PROVIDER"))
        assertFalse(executed)
    }

    @Test fun missionExecutorDefersHeavyWorkWhenLiveMemoryIsTooLow() = runBlocking {
        var executed = false
        val renderer = object : com.deadshot.ai.core.skills.DeadshotSkill {
            override val id = "video_renderer"
            override val displayName = "Video Renderer"
            override suspend fun execute(task: com.deadshot.ai.core.brain.BrainTask): Result<String> {
                executed = true
                return Result.success("rendered")
            }
        }
        val registry = com.deadshot.ai.core.skills.SkillRegistry().apply { register(renderer) }
        val workflow = com.deadshot.ai.core.workflow.WorkflowOrchestrator(
            com.deadshot.ai.core.brain.TaskOrchestrator(registry), registry, emptyList()
        )
        val plan = com.deadshot.ai.core.workflow.WorkflowPlan(
            "mission-resource-01", "Heavy mission",
            listOf(com.deadshot.ai.core.workflow.WorkflowStepSpec("render", "video_renderer", "Render a video"))
        )
        val context = SuperpowerContext(
            resources = DeviceResourceSnapshot(
                totalMemoryMb = 6144, availableMemoryMb = 400, availableStorageMb = 4096,
                batteryPercent = 80, charging = false, thermalSeverity = 0, networkAvailable = true
            )
        )

        val result = LongTermMissionExecutorEngine(workflow).execute(
            context,
            SuperpowerRequest("mission-resource-01", workflowPlan = plan)
        )

        assertEquals(SuperpowerStatus.BLOCKED, result.status)
        assertEquals("DEFER_UNTIL_RESOURCES_AVAILABLE", result.output["resource_mode"])
        assertFalse(executed)
    }

    @Test fun missionApprovalPropagatesOnlyToExactAdapterGatedStep() = runBlocking {
        var ownerApprovalReceived: Boolean? = null
        val guarded = object : com.deadshot.ai.core.skills.DeadshotSkill,
            com.deadshot.ai.core.skills.ApprovalAwareDeadshotSkill {
            override val id = "approval_skill"
            override val displayName = "Approval Skill"
            override fun requiresOwnerApproval(task: com.deadshot.ai.core.brain.BrainTask): Boolean = true
            override suspend fun execute(task: com.deadshot.ai.core.brain.BrainTask): Result<String> =
                Result.failure(IllegalStateException("owner approval required"))
            override suspend fun executeWithOwnerApproval(
                task: com.deadshot.ai.core.brain.BrainTask,
                ownerApproved: Boolean
            ): Result<String> {
                ownerApprovalReceived = ownerApproved
                return if (ownerApproved) Result.success("approved exact mission step")
                else Result.failure(IllegalStateException("owner approval required"))
            }
        }
        val registry = com.deadshot.ai.core.skills.SkillRegistry().apply { register(guarded) }
        val workflow = com.deadshot.ai.core.workflow.WorkflowOrchestrator(
            com.deadshot.ai.core.brain.TaskOrchestrator(registry), registry, emptyList()
        )
        val hub = SuperpowerEngineHub.standard(workflowOrchestrator = workflow)
        val adapter = SuperpowerSkillAdapter(SuperpowerId.MISSION_EXECUTOR, hub) { SuperpowerContext() }
        val task = com.deadshot.ai.core.brain.BrainTask(
            id = "mission-approval-request",
            skillId = adapter.id,
            actionKind = com.deadshot.ai.core.domain.ActionKind.CREATE_LOCAL_DRAFT,
            instruction = """{"workflow_plan":{"id":"mission-approval-01","title":"Nested approval test","steps":[{"id":"guarded-step","skill_id":"approval_skill","instruction":"Run guarded work","depends_on":[],"action_kind":"CREATE_LOCAL_DRAFT"}]}}"""
        )

        assertTrue(adapter.requiresOwnerApproval(task))
        val denied = adapter.executeWithOwnerApproval(task, ownerApproved = false)
        assertTrue(denied.isFailure)
        assertEquals(null, ownerApprovalReceived)

        val approved = adapter.executeWithOwnerApproval(task, ownerApproved = true)
        assertTrue(approved.isSuccess)
        assertEquals(true, ownerApprovalReceived)
    }

    @Test fun remoteResourceRecommendationDoesNotRunHeavyTaskWithoutRemoteExecutor() = runBlocking {
        var localRendererRan = false
        val renderer = object : com.deadshot.ai.core.skills.DeadshotSkill {
            override val id = "video_renderer"
            override val displayName = "Video Renderer"
            override suspend fun execute(task: com.deadshot.ai.core.brain.BrainTask): Result<String> {
                localRendererRan = true
                return Result.success("must remain deferred")
            }
        }
        val registry = com.deadshot.ai.core.skills.SkillRegistry().apply { register(renderer) }
        val workflow = com.deadshot.ai.core.workflow.WorkflowOrchestrator(
            com.deadshot.ai.core.brain.TaskOrchestrator(registry), registry, emptyList()
        )
        val engine = LongTermMissionExecutorEngine(workflow)
        val plan = com.deadshot.ai.core.workflow.WorkflowPlan(
            "mission-remote-01", "Remote heavy mission",
            listOf(com.deadshot.ai.core.workflow.WorkflowStepSpec("render", "video_renderer", "Render a large video"))
        )
        val context = SuperpowerContext(
            cloudDataTransferAllowed = true,
            resources = DeviceResourceSnapshot(
                totalMemoryMb = 6144, availableMemoryMb = 400, availableStorageMb = 4096,
                batteryPercent = 80, charging = false, thermalSeverity = 0, networkAvailable = true
            )
        )

        val result = engine.execute(
            context,
            SuperpowerRequest("mission-remote-01", workflowPlan = plan)
        )

        assertEquals(SuperpowerStatus.NEEDS_PROVIDER, result.status)
        assertEquals("REMOTE_WITH_CONSENT", result.output["resource_mode"])
        assertFalse(localRendererRan)
    }

}
