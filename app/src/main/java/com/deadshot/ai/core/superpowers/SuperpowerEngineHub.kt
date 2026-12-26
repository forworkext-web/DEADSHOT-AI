package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.domain.ActionRisk
import com.deadshot.ai.core.domain.ActionRiskPolicy
import com.deadshot.ai.core.workflow.WorkflowOrchestrator
import com.deadshot.ai.core.workflow.WorkflowPlan
import com.deadshot.ai.core.workflow.WorkflowStatus
import com.deadshot.ai.core.workflow.WorkflowStepResult
import com.deadshot.ai.core.workflow.WorkflowStepStatus
import com.deadshot.ai.core.media.EvidenceSourceHost
import java.util.concurrent.ConcurrentHashMap
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class SuperpowerId(val key: String) {
    INTENT_PREDICTION("intent_prediction"), DIGITAL_TWIN("digital_twin_simulator"),
    AGENT_SWARM("agent_swarm_intelligence"), PROJECT_MEMORY("infinite_project_memory"),
    CYBER_GUARDIAN("autonomous_cyber_guardian"), FAILURE_PREVENTION("predictive_failure_prevention"),
    MULTIMODAL("multimodal_understanding"), UNIVERSAL_LANGUAGE("universal_language_intelligence"),
    SCIENTIFIC_DISCOVERY("scientific_discovery"), STRATEGIC_DECISION("strategic_decision_intelligence"),
    WORKFLOW_BRIDGE("universal_workflow_bridge"), TRUTH_AUDITOR("independent_truth_auditor"),
    RESOURCE_INTELLIGENCE("adaptive_resource_intelligence"), MISSION_EXECUTOR("long_term_mission_executor"),
    SELF_EVOLUTION("controlled_self_evolution")
}
enum class SuperpowerReadiness { AVAILABLE, NEEDS_PROVIDER, NEEDS_SETUP, DISABLED }
enum class SuperpowerStatus { COMPLETED, NEEDS_PROVIDER, NEEDS_SETUP, NEEDS_APPROVAL, BLOCKED, FAILED }
enum class SuperpowerActionRisk { READ_ONLY, LOCAL_WRITE, EXTERNAL_WRITE, DESTRUCTIVE, CODE_CHANGE }

data class SuperpowerReceipt(
    val requestId: String, val superpowerId: SuperpowerId, val status: SuperpowerStatus,
    val summary: String, val output: Map<String, String> = emptyMap(), val warnings: List<String> = emptyList()
)
data class SuperpowerContext(
    val projectId: String? = null, val ownerApproved: Boolean = false,
    /** Approval is bound to exact step/action IDs; a broad approval flag is insufficient. */
    val approvedActionIds: Set<String> = emptySet(), val grantedCapabilities: Set<String> = emptySet(),
    val networkValidated: Boolean = false, val cloudDataTransferAllowed: Boolean = false,
    val maxParallelAgents: Int = 3, val resources: DeviceResourceSnapshot? = null
)
data class SimulatedStep(
    val id: String, val dependsOn: List<String> = emptyList(),
    val requiredCapabilities: Set<String> = emptySet(), val risk: SuperpowerActionRisk = SuperpowerActionRisk.READ_ONLY,
    val estimatedMemoryMb: Int = 0, val estimatedStorageMb: Long = 0
)
data class ClaimEvidence(
    val claimId: String, val sourceId: String, val reference: String, val supportsClaim: Boolean,
    val authorityScore: Double, val excerpt: String = ""
)
fun interface ClaimEvidenceVerifier {
    /** Resolves evidence against a trusted host-side ledger. */
    fun verifies(evidence: ClaimEvidence): Boolean
}
data class StrategyOption(val id: String, val value: Double, val cost: Double, val risk: Double, val effort: Double, val confidence: Double = 0.5)
data class FailureObservation(
    val stageId: String, val message: String, val retryable: Boolean, val idempotent: Boolean,
    val attempt: Int, val maxAttempts: Int = 3, val checkpointAuthenticated: Boolean = false,
    val externalEffectMayHaveOccurred: Boolean = false, val approvalRequired: Boolean = false
)
data class DeviceResourceSnapshot(
    val totalMemoryMb: Int, val availableMemoryMb: Int, val availableStorageMb: Long,
    val batteryPercent: Int, val charging: Boolean, val thermalSeverity: Int, val networkAvailable: Boolean
)
data class ProjectMemoryNote(val id: String, val projectId: String, val text: String, val tags: Set<String> = emptySet(), val createdAtEpochMillis: Long = System.currentTimeMillis())
enum class MemoryOperation { SAVE, SEARCH, DELETE }
data class CodeChangeProposal(
    val id: String,
    val targetPaths: List<String>,
    val unifiedDiff: String,
    val unitTestReceiptId: String,
    val ciReceiptId: String,
    val securityReviewReceiptId: String
)
enum class CodeChangeGate { UNIT_TESTS, CI, SECURITY_REVIEW }
fun interface CodeChangeGateVerifier {
    /** Confirms that a trusted receipt is bound to this proposal, diff hash and specific gate. */
    fun verifies(proposal: CodeChangeProposal, diffSha256: String, gate: CodeChangeGate, receiptId: String): Boolean
}
data class SuperpowerRequest(
    val requestId: String, val text: String = "", val projectId: String? = null,
    val proposedSteps: List<SimulatedStep> = emptyList(), val workflowPlan: WorkflowPlan? = null,
    val claimId: String? = null, val evidence: List<ClaimEvidence> = emptyList(),
    val decisionOptions: List<StrategyOption> = emptyList(), val failure: FailureObservation? = null,
    val counterfactualScenarios: List<CounterfactualScenario> = emptyList(), val scenarioRiskAversion: Double = 0.5,
    val memoryOperation: MemoryOperation? = null, val memoryText: String = "", val memoryQuery: String = "",
    val memoryTags: Set<String> = emptySet(), val memoryLimit: Int = 50, val memoryOffset: Int = 0,
    val mediaReferences: List<String> = emptyList(), val sourceLanguage: String = "", val targetLanguage: String = "",
    val researchQuery: String = "", val connectorId: String = "", val connectorAction: String = "",
    val connectorPayload: String = "", val connectorMutatesExternalState: Boolean = false,
    val privateDataIncluded: Boolean = false, val dataTransferRequested: Boolean = false,
    val destructiveActionRequested: Boolean = false, val arbitraryCodeExecutionRequested: Boolean = false,
    val codeProposal: CodeChangeProposal? = null,
    /** Supplied by the host task wrapper; never parsed from model JSON. */
    val sensitivity: DataSensitivity = DataSensitivity.PERSONAL
)

interface SuperpowerEngine {
    val id: SuperpowerId
    val readiness: SuperpowerReadiness
    suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt
}

class SuperpowerEngineHub(engines: List<SuperpowerEngine>) {
    private val enginesById = engines.associateBy { it.id }
    private val activeRequestIds = ConcurrentHashMap.newKeySet<String>()
    init {
        require(enginesById.size == engines.size) { "Duplicate superpower engine registration." }
        require(engines.size == SuperpowerId.entries.size) { "All 15 superpower engines must be registered." }
    }
    fun readiness(): Map<SuperpowerId, SuperpowerReadiness> = SuperpowerId.entries.associateWith { enginesById.getValue(it).readiness }

    /** Host-side approval classification for an exact connector action; missing connectors fail closed. */
    fun requiresOwnerApproval(id: SuperpowerId, request: SuperpowerRequest): Boolean =
        when (id) {
            SuperpowerId.WORKFLOW_BRIDGE ->
                (enginesById[id] as? UniversalWorkflowBridgeEngine)
                    ?.requiresOwnerApproval(request.connectorId, request.connectorAction) ?: true
            SuperpowerId.MISSION_EXECUTOR ->
                (enginesById[id] as? LongTermMissionExecutorEngine)
                    ?.requiresOwnerApproval(request) ?: true
            else -> true
        }

    /** Exact nested step IDs which the owner is being asked to approve for one mission. */
    fun requiredOwnerApprovalStepIds(id: SuperpowerId, request: SuperpowerRequest): Set<String> =
        if (id == SuperpowerId.MISSION_EXECUTOR) {
            (enginesById[id] as? LongTermMissionExecutorEngine)
                ?.requiredApprovalStepIds(request).orEmpty()
        } else {
            emptySet()
        }
    suspend fun execute(id: SuperpowerId, context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        if (!request.requestId.matches(Regex("[A-Za-z0-9._-]{4,96}"))) return receipt(id, request.requestId, SuperpowerStatus.BLOCKED, "Request ID is invalid.")
        if (request.text.length > MAX_INPUT_CHARS || request.connectorPayload.length > MAX_INPUT_CHARS ||
            request.evidence.size > MAX_EVIDENCE_ITEMS || request.proposedSteps.size > MAX_WORKFLOW_STEPS ||
            request.counterfactualScenarios.size > CounterfactualScenarioPlanner.MAX_SCENARIOS ||
            request.memoryLimit !in 1..100 || request.memoryOffset < 0) {
            return receipt(id, request.requestId, SuperpowerStatus.BLOCKED, "Request exceeds engine input limits.")
        }
        val engine = enginesById[id] ?: return receipt(id, request.requestId, SuperpowerStatus.NEEDS_SETUP, "Engine is not registered.")
        if (id == SuperpowerId.INTENT_PREDICTION && request.text.trim().lowercase() in CAPABILITY_REPORT_COMMANDS) {
            return operationalCapabilityReceipt(request)
        }
        if (!activeRequestIds.add(request.requestId)) return receipt(id, request.requestId, SuperpowerStatus.BLOCKED, "This request is already executing.")
        return try {
            engine.execute(context, request)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            receipt(id, request.requestId, SuperpowerStatus.FAILED, error.message ?: "Engine execution failed.")
        } finally {
            activeRequestIds.remove(request.requestId)
        }
    }
    private fun operationalCapabilityReceipt(request: SuperpowerRequest): SuperpowerReceipt {
        val assessment = OperationalSelfModel.assess(readiness())
        val names = { ids: List<SuperpowerId> -> ids.joinToString(",") { it.key } }
        return SuperpowerReceipt(
            requestId = request.requestId,
            superpowerId = SuperpowerId.INTENT_PREDICTION,
            status = SuperpowerStatus.COMPLETED,
            summary = "Operational self-assessment reflects currently registered host adapters only; it is not a measure of consciousness or general intelligence.",
            output = mapOf(
                "available_engines" to names(assessment.readyIds),
                "provider_required_engines" to names(assessment.providerRequiredIds),
                "setup_required_engines" to names(assessment.setupRequiredIds),
                "disabled_engines" to names(assessment.disabledIds),
                "capability_count" to assessment.capabilities.size.toString()
            ),
            warnings = listOf("AVAILABLE means an adapter is wired; it does not guarantee task quality, independent verification or production readiness.")
        )
    }

    private fun receipt(id: SuperpowerId, requestId: String, status: SuperpowerStatus, summary: String) = SuperpowerReceipt(requestId, id, status, summary)
    companion object {
        private const val MAX_INPUT_CHARS = 24_000
        private val CAPABILITY_REPORT_COMMANDS = setOf("capability report", "self assessment", "system capability status", "what can you do")
        private const val MAX_EVIDENCE_ITEMS = 500
        private const val MAX_WORKFLOW_STEPS = 500
        fun standard(
            memoryStore: ProjectMemoryStore? = null,
            missionCheckpointMemory: ProjectMemoryStore? = null,
            workflowOrchestrator: WorkflowOrchestrator? = null,
            agents: List<SpecialistAgent> = emptyList(), multimodalAnalyzer: MultimodalAnalyzer? = null,
            translator: TranslationProvider? = null, scientificProvider: ScientificResearchProvider? = null,
            connectors: List<WorkflowToolConnector> = emptyList(), codeChangeApplier: CodeChangeApplier? = null,
            claimEvidenceVerifier: ClaimEvidenceVerifier? = null,
            codeChangeGateVerifier: CodeChangeGateVerifier? = null
        ) = SuperpowerEngineHub(listOf(
            IntentPredictionEngine(), DigitalTwinSimulationEngine(), AgentSwarmEngine(agents),
            ProjectMemoryEngine(memoryStore), CyberGuardianEngine(), FailurePreventionEngine(),
            MultimodalUnderstandingEngine(multimodalAnalyzer), UniversalLanguageEngine(translator),
            ScientificDiscoveryEngine(scientificProvider), StrategicDecisionEngine(),
            UniversalWorkflowBridgeEngine(connectors), IndependentTruthAuditorEngine(claimEvidenceVerifier),
            AdaptiveResourceIntelligenceEngine(), LongTermMissionExecutorEngine(workflowOrchestrator, missionCheckpointMemory),
            ControlledSelfEvolutionEngine(codeChangeApplier, codeChangeGateVerifier)
        ))
    }
}

/** Predicts likely follow-up intents from conversational signals; it never executes them. */
class IntentPredictionEngine : SuperpowerEngine {
    override val id = SuperpowerId.INTENT_PREDICTION
    override val readiness = SuperpowerReadiness.AVAILABLE
    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        val text = request.text.lowercase()
        val candidates = listOf(
            "research" to listOf("research", "source", "evidence", "competitor", "topic"),
            "produce" to listOf("documentary", "video", "create", "render", "story"),
            "review" to listOf("check", "inspect", "quality", "verify", "audit"),
            "publish" to listOf("upload", "youtube", "publish", "schedule"),
            "recover" to listOf("resume", "failed", "recover", "retry", "continue")
        ).map { (intent, words) -> intent to words.count(text::contains) }.filter { it.second > 0 }.sortedByDescending { it.second }
        val best = candidates.firstOrNull()
        val confidence = best?.let { it.second.toDouble() / maxOf(1, text.split(Regex("\\W+")).size) } ?: 0.0
        val predicted = if (confidence >= 0.08) best?.first else null
        return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.COMPLETED,
            if (predicted == null) "No strong next intent detected; no action was taken." else "Suggested next intent: $predicted.",
            mapOf("suggested_intent" to (predicted ?: "none"), "confidence" to "%.3f".format(confidence)))
    }
}

/** Side-effect-free workflow simulation of dependencies, permissions and resource estimates. */
class DigitalTwinSimulationEngine : SuperpowerEngine {
    override val id = SuperpowerId.DIGITAL_TWIN
    override val readiness = SuperpowerReadiness.AVAILABLE

    /**
     * Deterministic, side-effect-free workflow simulation. This models graph structure,
     * critical path, fan-out, risk exposure and resource estimates supplied by the host.
     * It does not claim to predict uncertain real-world outcomes.
     */
    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        val steps = request.proposedSteps
        if (steps.isEmpty()) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Simulation needs at least one proposed step.")
        val ids = steps.map { it.id }
        if (ids.any { it.isBlank() } || ids.size != ids.toSet().size) {
            return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Step IDs must be non-empty and unique.")
        }
        val byId = steps.associateBy { it.id }
        if (steps.any { step -> step.dependsOn.distinct().size != step.dependsOn.size ||
                step.dependsOn.any { it !in byId || it == step.id } }) {
            return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "A dependency is missing, duplicated or self-referential.")
        }

        val pending = steps.toMutableList()
        val resolved = mutableSetOf<String>()
        val layers = mutableListOf<List<String>>()
        val depthById = mutableMapOf<String, Int>()
        while (pending.isNotEmpty()) {
            val ready = pending.filter { resolved.containsAll(it.dependsOn) }
            if (ready.isEmpty()) {
                return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Dependency cycle detected.")
            }
            val layer = ready.map { it.id }
            layers += layer
            ready.forEach { step ->
                depthById[step.id] = 1 + (step.dependsOn.maxOfOrNull { depthById[it] ?: 0 } ?: 0)
                resolved += step.id
            }
            pending.removeAll(ready.toSet())
        }

        val missing = steps.flatMap { it.requiredCapabilities }.toSet() - context.grantedCapabilities
        if (missing.isNotEmpty()) {
            return SuperpowerReceipt(
                request.requestId, id, SuperpowerStatus.NEEDS_SETUP,
                "Missing required capabilities: ${missing.sorted().joinToString()}.",
                mapOf("missing_capabilities" to missing.sorted().joinToString(","))
            )
        }

        val approvalIds = steps
            .filter { it.risk in setOf(SuperpowerActionRisk.EXTERNAL_WRITE, SuperpowerActionRisk.DESTRUCTIVE, SuperpowerActionRisk.CODE_CHANGE) }
            .map { it.id }
            .filterNot { context.ownerApproved && it in context.approvedActionIds }

        val memoryMb = steps.sumOf { it.estimatedMemoryMb.coerceAtLeast(0).toLong() }
        val storageMb = steps.sumOf { it.estimatedStorageMb.coerceAtLeast(0L) }
        val resources = context.resources
        if (resources != null && (memoryMb > resources.availableMemoryMb.toLong() || storageMb > resources.availableStorageMb)) {
            return SuperpowerReceipt(
                request.requestId, id, SuperpowerStatus.BLOCKED,
                "Simulation exceeds available memory or storage.",
                mapOf(
                    "estimated_memory_mb" to memoryMb.toString(),
                    "available_memory_mb" to resources.availableMemoryMb.toString(),
                    "estimated_storage_mb" to storageMb.toString(),
                    "available_storage_mb" to resources.availableStorageMb.toString()
                )
            )
        }

        val riskPoints = steps.sumOf { step ->
            when (step.risk) {
                SuperpowerActionRisk.READ_ONLY -> 0
                SuperpowerActionRisk.LOCAL_WRITE -> 1
                SuperpowerActionRisk.EXTERNAL_WRITE -> 3
                SuperpowerActionRisk.CODE_CHANGE -> 4
                SuperpowerActionRisk.DESTRUCTIVE -> 5
            }
        }
        val highRiskIds = steps.filter {
            it.risk in setOf(SuperpowerActionRisk.EXTERNAL_WRITE, SuperpowerActionRisk.CODE_CHANGE, SuperpowerActionRisk.DESTRUCTIVE)
        }.map { it.id }
        val scenarioAssessment = if (request.counterfactualScenarios.isEmpty()) {
            null
        } else {
            try {
                CounterfactualScenarioPlanner.assess(request.counterfactualScenarios, request.scenarioRiskAversion)
            } catch (error: IllegalArgumentException) {
                return SuperpowerReceipt(
                    request.requestId, id, SuperpowerStatus.BLOCKED,
                    "Counterfactual scenario input was rejected: ${error.message ?: "invalid scenario data"}"
                )
            }
        }
        val scenarioOutput = scenarioAssessment?.let { assessment ->
            mapOf(
                "scenario_count" to assessment.scenarioCount.toString(),
                "scenario_expected_utility" to "%.6f".format(java.util.Locale.ROOT, assessment.expectedUtility),
                "scenario_robust_utility" to "%.6f".format(java.util.Locale.ROOT, assessment.robustUtility),
                "scenario_best_case_utility" to "%.6f".format(java.util.Locale.ROOT, assessment.bestCaseUtility),
                "scenario_worst_case_utility" to "%.6f".format(java.util.Locale.ROOT, assessment.worstCaseUtility),
                "scenario_standard_deviation" to "%.6f".format(java.util.Locale.ROOT, assessment.standardDeviation),
                "scenario_expected_downside" to "%.6f".format(java.util.Locale.ROOT, assessment.expectedDownside),
                "scenario_reference_coverage" to "%.3f".format(java.util.Locale.ROOT, assessment.evidenceReferenceCoverage),
                "scenario_probability_bases" to assessment.probabilityBases.joinToString(",") { it.name }
            )
        }.orEmpty()
        val warnings = buildList {
            add("Deterministic workflow dry-run only; scenario analysis is conditional on caller-supplied assumptions and does not guarantee real-world outcomes.")
            if (riskPoints > 0) add("Risk points are ordinal exposure indicators, not probabilities.")
            // Reference presence is reported as coverage only; the host evidence ledger must authenticate each reference separately.
            if (scenarioAssessment != null) add("Scenario provenance labels and attached references are caller-supplied metadata; they are not independently authenticated by this simulation.")
            if (scenarioAssessment != null && scenarioAssessment.evidenceReferenceCoverage < 1.0) {
                add("Some scenario branches have no attached evidence references; probabilities and utilities must be reviewed.")
            }
            if (scenarioAssessment?.probabilityBases?.contains(ScenarioProbabilityBasis.MODEL_ESTIMATE) == true) {
                add("At least one scenario probability is a model estimate, not an independently measured frequency.")
            }
        }
        val status = if (approvalIds.isNotEmpty()) SuperpowerStatus.NEEDS_APPROVAL else SuperpowerStatus.COMPLETED
        return SuperpowerReceipt(
            request.requestId, id, status,
            if (approvalIds.isNotEmpty()) "Workflow graph passed simulation; exact sensitive steps await owner approval."
            else "Workflow graph, critical path and supplied resource envelope passed simulation; counterfactual analysis is conditional on supplied assumptions.",
            mapOf(
                "step_count" to steps.size.toString(),
                "execution_layers" to layers.joinToString(" -> ") { it.joinToString(",") },
                "critical_path_step_count" to (depthById.values.maxOrNull() ?: 0).toString(),
                "max_parallel_width" to (layers.maxOfOrNull { it.size } ?: 0).toString(),
                "risk_points" to riskPoints.toString(),
                "high_risk_step_ids" to highRiskIds.joinToString(","),
                "approval_step_ids" to approvalIds.joinToString(","),
                "estimated_memory_mb" to memoryMb.toString(),
                "estimated_storage_mb" to storageMb.toString()
            ) + scenarioOutput,
            warnings
        )
    }
}

data class SpecialistFinding(val agentId: String, val finding: String, val evidenceReferences: List<String> = emptyList())
interface SpecialistAgent {
    val remoteOnly: Boolean get() = false
    suspend fun review(request: SuperpowerRequest): SpecialistFinding
}
/**
 * Executes a bounded number of role-conditioned specialist passes sequentially
 * through the shared Master Brain runtime and preserves dissenting findings.
 * The legacy maxParallelAgents setting is treated as a pass-count bound, not
 * permission to create parallel local model contexts.
 */
class AgentSwarmEngine(private val agents: List<SpecialistAgent>) : SuperpowerEngine {
    override val id = SuperpowerId.AGENT_SWARM
    override val readiness = if (agents.isEmpty()) SuperpowerReadiness.NEEDS_PROVIDER else SuperpowerReadiness.AVAILABLE

    /** Role passes run sequentially: all local specialists may share one serialized Qwen runtime. */
    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        if (agents.isEmpty()) {
            return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_PROVIDER, "No specialist agents are connected.")
        }
        val selected = agents.take(context.maxParallelAgents.coerceIn(1, 8))
        if (selected.any { it.remoteOnly } && request.privateDataIncluded && !context.cloudDataTransferAllowed) {
            return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Private project data cannot be sent to a remote agent without explicit transfer permission.")
        }

        val findings = mutableListOf<SpecialistFinding>()
        for (agent in selected) {
            findings += agent.review(request)
        }
        return SuperpowerReceipt(
            request.requestId, id, SuperpowerStatus.COMPLETED,
            "${findings.size} bounded specialist passes completed sequentially; disagreements are preserved.",
            mapOf(
                "execution_order" to findings.joinToString(",") { it.agentId },
                "agent_findings" to findings.joinToString("\n") {
                    "[${it.agentId}] ${it.finding} (evidence: ${it.evidenceReferences.joinToString()})"
                }
            )
        )
    }
}

interface ProjectMemoryStore {
    fun save(note: ProjectMemoryNote): ProjectMemoryNote
    fun search(projectId: String, query: String, tags: Set<String>, limit: Int, offset: Int): List<ProjectMemoryNote>
    fun delete(projectId: String, noteId: String): Boolean
}
class ProjectMemoryEngine(private val store: ProjectMemoryStore?) : SuperpowerEngine {
    override val id = SuperpowerId.PROJECT_MEMORY
    override val readiness = if (store == null) SuperpowerReadiness.NEEDS_SETUP else SuperpowerReadiness.AVAILABLE
    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        val backend = store ?: return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_SETUP, "Encrypted project memory store is not configured.")
        val projectId = context.projectId ?: request.projectId ?: return SuperpowerReceipt(
            request.requestId, id, SuperpowerStatus.NEEDS_SETUP,
            "A host-selected active Creator project is required. Model-supplied project IDs are not accepted."
        )
        return when (request.memoryOperation) {
            MemoryOperation.SAVE -> {
                if (request.memoryText.isBlank()) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Memory text is empty.")
                val note = backend.save(ProjectMemoryNote(request.requestId, projectId, request.memoryText.take(12_000), request.memoryTags))
                SuperpowerReceipt(request.requestId, id, SuperpowerStatus.COMPLETED, "Project memory saved.", mapOf("memory_id" to note.id))
            }
            MemoryOperation.SEARCH -> {
                val page = backend.search(projectId, request.memoryQuery, request.memoryTags, request.memoryLimit, request.memoryOffset)
                SuperpowerReceipt(request.requestId, id, SuperpowerStatus.COMPLETED, "${page.size} project memories retrieved.",
                    mapOf("memories" to page.joinToString("\n") { "[${it.id}] ${it.text}" }))
            }
            MemoryOperation.DELETE -> {
                if (!context.ownerApproved || request.requestId !in context.approvedActionIds) SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_APPROVAL, "Deleting project memory requires approval bound to this request.")
                else {
                    val deleted = backend.delete(projectId, request.memoryQuery)
                    SuperpowerReceipt(request.requestId, id, SuperpowerStatus.COMPLETED, if (deleted) "Memory deleted." else "Memory not found.", mapOf("deleted" to deleted.toString()))
                }
            }
            null -> SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Choose SAVE, SEARCH or DELETE memory operation.")
        }
    }
}

/** Host-side policy checks; model prose never grants permission or capability. */
class CyberGuardianEngine : SuperpowerEngine {
    override val id = SuperpowerId.CYBER_GUARDIAN
    override val readiness = SuperpowerReadiness.AVAILABLE
    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        val blocks = mutableListOf<String>()
        val approvals = mutableListOf<String>()
        if (request.arbitraryCodeExecutionRequested) blocks += "Arbitrary code execution is not supported."
        if (request.dataTransferRequested && request.privateDataIncluded && !context.cloudDataTransferAllowed) blocks += "Private data transfer is not authorized."
        if (request.destructiveActionRequested &&
            (!context.ownerApproved || request.requestId !in context.approvedActionIds)
        ) approvals += "Destructive action requires exact owner approval."
        if (request.connectorMutatesExternalState &&
            (!context.ownerApproved || request.requestId !in context.approvedActionIds)
        ) approvals += "External mutation requires exact owner approval."
        val status = when { blocks.isNotEmpty() -> SuperpowerStatus.BLOCKED; approvals.isNotEmpty() -> SuperpowerStatus.NEEDS_APPROVAL; else -> SuperpowerStatus.COMPLETED }
        return SuperpowerReceipt(request.requestId, id, status, (blocks + approvals).ifEmpty { listOf("Request passed policy checks.") }.joinToString(" "),
            mapOf("blocked" to blocks.size.toString(), "approval_gates" to approvals.size.toString()))
    }
}

/** Recommends retries only for explicitly retryable and idempotent operations. */
class FailurePreventionEngine : SuperpowerEngine {
    override val id = SuperpowerId.FAILURE_PREVENTION
    override val readiness = SuperpowerReadiness.AVAILABLE
    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        val f = request.failure ?: return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "No failure observation supplied.")
        val recovery = CognitiveRecoveryPlanner.recommend(
            RecoverySignal(
                transientFailure = f.retryable,
                operationIdempotent = f.idempotent,
                checkpointAuthenticated = f.checkpointAuthenticated,
                externalEffectMayHaveOccurred = f.externalEffectMayHaveOccurred,
                approvalRequired = f.approvalRequired,
                attempt = f.attempt,
                maxAttempts = f.maxAttempts.coerceIn(1, 10)
            )
        )
        val retry = recovery.action == RecoveryAction.AUTO_RETRY_SAME_CHECKPOINT
        val category = when {
            f.message.contains("storage", true) -> "STORAGE"
            f.message.contains("network", true) || f.message.contains("timeout", true) -> "NETWORK"
            f.message.contains("permission", true) || f.message.contains("scope", true) -> "PERMISSION"
            f.message.contains("memory", true) || f.message.contains("oom", true) -> "RESOURCE"
            f.message.contains("codec", true) -> "MEDIA_CODEC"
            else -> "UNKNOWN"
        }
        return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.COMPLETED,
            if (retry) "A bounded retry is permitted by the verified checkpoint/idempotency policy; this engine only recommends it and does not execute it." else recovery.reason,
            mapOf(
                "failure_category" to category,
                "retry_recommended" to retry.toString(),
                "recovery_action" to recovery.action.name,
                "automatic_execution_permitted" to recovery.mayExecuteAutomatically.toString(),
                "recovery_reason" to recovery.reason,
                "attempt" to f.attempt.toString()
            ))
    }
}

data class MultimodalAnalysis(val summary: String, val modalityNotes: Map<String, String>)
interface MultimodalAnalyzer {
    val remoteOnly: Boolean get() = false
    suspend fun analyze(references: List<String>, prompt: String): MultimodalAnalysis
}
class MultimodalUnderstandingEngine(private val analyzer: MultimodalAnalyzer?) : SuperpowerEngine {
    override val id = SuperpowerId.MULTIMODAL
    override val readiness = if (analyzer == null) SuperpowerReadiness.NEEDS_PROVIDER else SuperpowerReadiness.AVAILABLE
    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        val adapter = analyzer ?: return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_PROVIDER, "No image/audio/video/screen understanding adapter is connected.")
        if (request.mediaReferences.isEmpty()) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "No media references supplied.")
        if (adapter.remoteOnly && request.privateDataIncluded && !context.cloudDataTransferAllowed) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Private media cannot be sent to a remote analyzer without explicit data-transfer permission.")
        val result = adapter.analyze(request.mediaReferences, request.text)
        return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.COMPLETED, result.summary, result.modalityNotes)
    }
}

interface TranslationProvider {
    val remoteOnly: Boolean get() = false
    suspend fun translate(text: String, sourceLanguage: String, targetLanguage: String): String
}
class UniversalLanguageEngine(private val provider: TranslationProvider?) : SuperpowerEngine {
    override val id = SuperpowerId.UNIVERSAL_LANGUAGE
    override val readiness = if (provider == null) SuperpowerReadiness.NEEDS_PROVIDER else SuperpowerReadiness.AVAILABLE
    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        val adapter = provider ?: return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_PROVIDER, "No translation provider is connected.")
        if (request.text.isBlank() || request.targetLanguage.isBlank()) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Text and target language are required.")
        if (adapter.remoteOnly && request.privateDataIncluded && !context.cloudDataTransferAllowed) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Private text transfer to a remote translator is not authorized.")
        val translated = adapter.translate(request.text, request.sourceLanguage, request.targetLanguage)
        if (translated.isBlank()) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.FAILED, "Translation provider returned an empty result.")
        return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.COMPLETED, "Translation completed; meaning and named entities still require review.", mapOf("translation" to translated))
    }
}

data class ResearchFinding(val sourceId: String, val reference: String, val excerpt: String, val publishedAt: String? = null)
interface ScientificResearchProvider {
    val remoteOnly: Boolean get() = true
    suspend fun search(query: String): List<ResearchFinding>
}
class ScientificDiscoveryEngine(private val provider: ScientificResearchProvider?) : SuperpowerEngine {
    override val id = SuperpowerId.SCIENTIFIC_DISCOVERY
    override val readiness = if (provider == null) SuperpowerReadiness.NEEDS_PROVIDER else SuperpowerReadiness.AVAILABLE
    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        val adapter = provider ?: return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_PROVIDER, "No scientific literature/search adapter is connected.")
        if (!context.networkValidated) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Validated network is required for this configured research adapter.")
        if (adapter.remoteOnly && request.privateDataIncluded && !context.cloudDataTransferAllowed) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Private research context cannot be sent to a remote provider without consent.")
        val query = request.researchQuery.ifBlank { request.text }
        if (query.isBlank()) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Research question is empty.")
        val findings = adapter.search(query).take(100)
        return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.COMPLETED,
            "${findings.size} research records retrieved. Findings are evidence candidates, not confirmed scientific conclusions.",
            mapOf("findings" to findings.joinToString("\n") { "${it.sourceId} | ${it.reference} | ${it.publishedAt.orEmpty()} | ${it.excerpt}" }))
    }
}

/** Scores only owner-supplied values, costs, risks and effort; does not fabricate market data. */
class StrategicDecisionEngine : SuperpowerEngine {
    override val id = SuperpowerId.STRATEGIC_DECISION
    override val readiness = SuperpowerReadiness.AVAILABLE
    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        if (request.decisionOptions.size < 2) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "At least two options are required for comparison.")
        if (request.decisionOptions.any { o -> o.id.isBlank() || listOf(o.value, o.cost, o.risk, o.effort, o.confidence).any { !it.isFinite() || it < 0.0 } }) {
            return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Option scores must be finite, non-negative values.")
        }
        val maxValue = request.decisionOptions.maxOf { it.value }.coerceAtLeast(1.0)
        val maxCost = request.decisionOptions.maxOf { it.cost }.coerceAtLeast(1.0)
        val maxRisk = request.decisionOptions.maxOf { it.risk }.coerceAtLeast(1.0)
        val maxEffort = request.decisionOptions.maxOf { it.effort }.coerceAtLeast(1.0)
        val ranked = request.decisionOptions.map { o ->
            val score = o.value / maxValue * 0.40 + (1.0 - o.cost / maxCost) * 0.20 +
                (1.0 - o.risk / maxRisk) * 0.20 + (1.0 - o.effort / maxEffort) * 0.10 +
                o.confidence.coerceIn(0.0, 1.0) * 0.10
            o.id to score
        }.sortedByDescending { it.second }
        return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.COMPLETED,
            "Options ranked using normalized owner-supplied value, cost, risk, effort and confidence.",
            mapOf("ranking" to ranked.joinToString("\n") { "${it.first}: %.4f".format(it.second) }))
    }
}

data class WorkflowToolResult(val summary: String, val receiptReference: String? = null)
interface WorkflowToolConnector {
    val id: String
    val isConnected: Boolean
    val remoteOnly: Boolean get() = true
    val requiredCapabilities: Set<String>
    /** Unknown actions default to write-level approval. */
    fun requiresOwnerApproval(action: String): Boolean = true
    suspend fun execute(action: String, payload: String): WorkflowToolResult
}
class UniversalWorkflowBridgeEngine(private val connectors: List<WorkflowToolConnector>) : SuperpowerEngine {
    override val id = SuperpowerId.WORKFLOW_BRIDGE
    fun requiresOwnerApproval(connectorId: String, action: String): Boolean =
        connectors.firstOrNull { it.id == connectorId && it.isConnected }
            ?.requiresOwnerApproval(action) ?: true
    override val readiness = if (connectors.any { it.isConnected }) SuperpowerReadiness.AVAILABLE else SuperpowerReadiness.NEEDS_SETUP
    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        val connector = connectors.firstOrNull { it.id == request.connectorId && it.isConnected }
            ?: return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_SETUP, "Requested connector is not connected.")
        if (connector.remoteOnly && request.privateDataIncluded && !context.cloudDataTransferAllowed) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Private data transfer to this remote connector is not authorized.")
        val missing = connector.requiredCapabilities - context.grantedCapabilities
        if (missing.isNotEmpty()) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_SETUP, "Connector scopes missing: ${missing.sorted().joinToString()}.")
        if (request.connectorAction.isBlank() || request.connectorPayload.isBlank()) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Connector action and payload are required.")
        val needsApproval = request.connectorMutatesExternalState || connector.requiresOwnerApproval(request.connectorAction)
        if (needsApproval && (!context.ownerApproved || request.requestId !in context.approvedActionIds)) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_APPROVAL, "External connector mutation requires fresh approval bound to this request.")
        val result = connector.execute(request.connectorAction, request.connectorPayload)
        return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.COMPLETED, result.summary, mapOf("receipt_reference" to result.receiptReference.orEmpty()))
    }
}

/** Corroborates only evidence independently resolved by a trusted host ledger. */
class IndependentTruthAuditorEngine(
    private val evidenceVerifier: ClaimEvidenceVerifier?
) : SuperpowerEngine {
    override val id = SuperpowerId.TRUTH_AUDITOR
    override val readiness = if (evidenceVerifier == null) SuperpowerReadiness.NEEDS_SETUP else SuperpowerReadiness.AVAILABLE
    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        val verifier = evidenceVerifier
            ?: return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_SETUP, "Trusted claim-evidence ledger verifier is not connected.")
        val claimId = request.claimId ?: return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Claim ID is required.")
        val valid = request.evidence.filter {
            it.claimId == claimId && it.reference.isNotBlank() && it.sourceId.isNotBlank() &&
                it.authorityScore in 0.0..1.0 && independentSourceHost(it.reference) != null &&
                runCatching { verifier.verifies(it) }.getOrDefault(false)
        }
        // Different article titles/URLs on one host are not independent sources.
        val groups = valid.groupBy { independentSourceHost(it.reference)!! }
        val support = groups.values.count { group -> group.any { it.supportsClaim } }
        val refutation = groups.values.count { group -> group.any { !it.supportsClaim } }
        val verdict = when {
            support >= 2 && refutation == 0 -> "CORROBORATED"
            support > 0 && refutation > 0 -> "CONTESTED"
            refutation >= 2 -> "CONTRADICTED"
            else -> "INSUFFICIENT_EVIDENCE"
        }
        return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.COMPLETED,
            "Evidence assessment: $verdict. This is source corroboration, not a guarantee of absolute truth.",
            mapOf("verdict" to verdict, "independent_support_sources" to support.toString(), "independent_refutation_sources" to refutation.toString(), "verified_evidence_count" to valid.size.toString()))
    }

    private fun independentSourceHost(reference: String): String? =
        EvidenceSourceHost.fromUrl(reference)
}

class AdaptiveResourceIntelligenceEngine : SuperpowerEngine {
    override val id = SuperpowerId.RESOURCE_INTELLIGENCE
    override val readiness = SuperpowerReadiness.AVAILABLE
    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        val r = context.resources ?: return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_SETUP, "Live device resource telemetry is not connected.")
        if (r.availableStorageMb < MIN_FREE_STORAGE_MB) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Free storage is below the safe execution threshold.")
        if (r.thermalSeverity >= 4 || (!r.charging && r.batteryPercent < 15)) return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Heavy work paused due to thermal or battery constraints.")
        val mode = when {
            r.availableMemoryMb >= 900 -> "LOCAL_STAGED"
            r.availableMemoryMb >= 500 -> "LOCAL_LIGHTWEIGHT"
            context.cloudDataTransferAllowed && r.networkAvailable -> "REMOTE_WITH_CONSENT"
            else -> "DEFER_UNTIL_RESOURCES_AVAILABLE"
        }
        val warnings = buildList {
            if (r.availableMemoryMb < 900) add("Only one heavyweight model should be active at a time.")
            if (r.thermalSeverity >= 2) add("Thermal pressure detected; prefer smaller batches.")
        }
        return SuperpowerReceipt(request.requestId, id, if (mode == "DEFER_UNTIL_RESOURCES_AVAILABLE") SuperpowerStatus.BLOCKED else SuperpowerStatus.COMPLETED,
            "Recommended execution mode: $mode.", mapOf("mode" to mode, "available_memory_mb" to r.availableMemoryMb.toString(), "available_storage_mb" to r.availableStorageMb.toString()), warnings)
    }
    private companion object { const val MIN_FREE_STORAGE_MB = 1024L }
}

class LongTermMissionExecutorEngine(
    private val workflow: WorkflowOrchestrator?,
    private val checkpointMemory: ProjectMemoryStore? = null
) : SuperpowerEngine {
    override val id = SuperpowerId.MISSION_EXECUTOR
    override val readiness = if (workflow == null) SuperpowerReadiness.NEEDS_SETUP else SuperpowerReadiness.AVAILABLE

    fun requiresOwnerApproval(request: SuperpowerRequest): Boolean {
        val plan = request.workflowPlan ?: return false
        val runner = workflow ?: return false
        return runner.preflight(plan, sensitivity = request.sensitivity).status ==
            com.deadshot.ai.core.workflow.WorkflowPreflightStatus.NEEDS_APPROVAL
    }

    fun requiredApprovalStepIds(request: SuperpowerRequest): Set<String> {
        val plan = request.workflowPlan ?: return emptySet()
        val runner = workflow ?: return emptySet()
        val report = runner.preflight(plan, sensitivity = request.sensitivity)
        if (report.status != com.deadshot.ai.core.workflow.WorkflowPreflightStatus.NEEDS_APPROVAL) return emptySet()
        return report.requiredApprovalStepIds.toSet()
    }

    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        val runner = workflow
            ?: return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_SETUP, "Existing workflow orchestrator is not connected.")
        val plan = request.workflowPlan
            ?: return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "A validated workflow plan is required.")

        // Stage 1: host-owned preflight; no skill may execute before this returns READY.
        val preflight = runner.preflight(
            plan = plan,
            ownerApprovedStepIds = context.approvedActionIds,
            sensitivity = request.sensitivity
        )
        if (preflight.status == com.deadshot.ai.core.workflow.WorkflowPreflightStatus.BLOCKED) {
            return SuperpowerReceipt(
                request.requestId, id, SuperpowerStatus.BLOCKED, preflight.summary(),
                mapOf("preflight_status" to preflight.status.name, "preflight_blockers" to preflight.blockers.joinToString(" | "))
            )
        }
        if (preflight.status == com.deadshot.ai.core.workflow.WorkflowPreflightStatus.NEEDS_APPROVAL) {
            return SuperpowerReceipt(
                request.requestId, id, SuperpowerStatus.NEEDS_APPROVAL, preflight.summary(),
                mapOf("preflight_status" to preflight.status.name, "approval_step_ids" to preflight.requiredApprovalStepIds.joinToString(","))
            )
        }

        // Stage 2: deterministic Digital Twin dry-run of the exact validated graph.
        val simulatedSteps = plan.steps.map { step ->
            val risk = when (ActionRiskPolicy.classify(step.actionKind)) {
                ActionRisk.ROUTINE_REVERSIBLE -> SuperpowerActionRisk.READ_ONLY
                ActionRisk.SENSITIVE_EXTERNAL -> SuperpowerActionRisk.EXTERNAL_WRITE
                ActionRisk.DESTRUCTIVE_OR_IRREVERSIBLE -> SuperpowerActionRisk.DESTRUCTIVE
                ActionRisk.UNKNOWN -> SuperpowerActionRisk.DESTRUCTIVE
            }
            SimulatedStep(id = step.id, dependsOn = step.dependsOn, risk = risk)
        }
        val simulation = DigitalTwinSimulationEngine().execute(
            context,
            request.copy(proposedSteps = simulatedSteps)
        )
        if (simulation.status != SuperpowerStatus.COMPLETED) {
            return SuperpowerReceipt(
                request.requestId, id, simulation.status,
                "Mission execution stopped before side effects: ${simulation.summary}",
                mapOf("simulation_status" to simulation.status.name) + simulation.output,
                simulation.warnings
            )
        }

        // Stage 3: apply stricter live telemetry gating only to resource-heavy media workloads.
        val needsHeavyResources = plan.steps.any { step ->
            val skill = step.skillId.lowercase()
            listOf("video", "render", "timeline", "sound", "shorts", "thumbnail", "voiceover", "multimodal")
                .any(skill::contains)
        }
        var resourceMode = "LIGHTWEIGHT_OR_HOST_MANAGED"
        var resourceWarnings = emptyList<String>()
        if (needsHeavyResources) {
            val resourceReceipt = AdaptiveResourceIntelligenceEngine().execute(context, request)
            if (resourceReceipt.status != SuperpowerStatus.COMPLETED) {
                return SuperpowerReceipt(
                    request.requestId, id, resourceReceipt.status,
                    "Mission paused before heavy work: ${resourceReceipt.summary}",
                    mapOf("resource_mode" to resourceReceipt.output["mode"].orEmpty()) + resourceReceipt.output,
                    resourceReceipt.warnings
                )
            }
            resourceMode = resourceReceipt.output["mode"] ?: resourceMode
            resourceWarnings = resourceReceipt.warnings
            if (resourceMode == "REMOTE_WITH_CONSENT") {
                return SuperpowerReceipt(
                    request.requestId, id, SuperpowerStatus.NEEDS_PROVIDER,
                    "Resource policy recommends remote execution, but no remote workflow executor is connected. The mission remains deferred; it will not run heavy work locally or transfer data.",
                    mapOf("resource_mode" to resourceMode) + resourceReceipt.output,
                    resourceWarnings + "A remote workflow executor must be explicitly integrated before this mode can execute."
                )
            }
        }

        // Stage 4: restore only the host-selected project's authenticated checkpoint.
        // Model-supplied request.projectId is deliberately never used as a storage scope.
        val durableCheckpointStore = checkpointMemory?.let(::ProjectMissionCheckpointStore)
        val hostProjectId = context.projectId?.takeIf {
            it.matches(Regex("^[A-Za-z0-9._-]{4,64}$"))
        }
        var checkpointMode = "IN_MEMORY_ONLY"
        var checkpointWarnings = emptyList<String>()
        var resumedSteps = emptyList<WorkflowStepResult>()
        var interruptedStepId: String? = null
        if (checkpointMemory == null) {
            checkpointWarnings = listOf("No durable mission checkpoint store is configured; this run cannot resume after process death.")
        } else if (hostProjectId == null) {
            checkpointWarnings = listOf("No unambiguous host-selected project is available; durable mission checkpointing is disabled for this run.")
        }
        if (durableCheckpointStore != null && hostProjectId != null) {
            val checkpoint = try {
                withContext(Dispatchers.IO) {
                    durableCheckpointStore.load(hostProjectId, plan, runner.knownSkillIds())
                }
            } catch (error: Exception) {
                return SuperpowerReceipt(
                    request.requestId, id, SuperpowerStatus.BLOCKED,
                    "Saved mission checkpoint failed integrity or plan validation. Nothing was re-executed: ${error.message ?: "invalid checkpoint"}.",
                    mapOf("checkpoint_mode" to "ENCRYPTED_PROJECT_MEMORY", "checkpoint_status" to "INVALID")
                )
            }
            checkpointMode = "ENCRYPTED_PROJECT_MEMORY"
            if (checkpoint != null) {
                resumedSteps = checkpoint.completedSteps
                interruptedStepId = checkpoint.inProgressStepId
            }
            if (interruptedStepId != null) {
                return SuperpowerReceipt(
                    request.requestId, id, SuperpowerStatus.BLOCKED,
                    "Mission stopped at interrupted step '$interruptedStepId'. It may have produced a side effect before process death; owner review and explicit replay approval for this exact step are required.",
                    mapOf(
                        "checkpoint_mode" to checkpointMode,
                        "checkpoint_status" to "INTERRUPTED_STEP_REQUIRES_OWNER_RECOVERY",
                        "interrupted_step_id" to interruptedStepId,
                        "resumed_step_count" to resumedSteps.size.toString()
                    )
                )
            }
        }

        // Stage 5: persist the RUNNING marker before a skill can perform side effects.
        // Every terminal result then atomically advances the encrypted checkpoint.
        val completedSteps = resumedSteps.toMutableList()
        val result = try {
            runner.execute(
                plan = plan,
                ownerApprovedStepIds = context.approvedActionIds,
                sensitivity = request.sensitivity,
                resumeResults = resumedSteps,
                onStep = { step ->
                    if (durableCheckpointStore != null && hostProjectId != null) {
                        if (step.status == WorkflowStepStatus.SUCCEEDED) {
                            completedSteps.removeAll { it.stepId == step.stepId }
                            completedSteps += step
                        }
                        if (step.status == WorkflowStepStatus.RUNNING) {
                            withContext(Dispatchers.IO) {
                                durableCheckpointStore.save(
                                    hostProjectId, plan, completedSteps, inProgressStepId = step.stepId
                                )
                            }
                        } else {
                            withContext(Dispatchers.IO) {
                                durableCheckpointStore.save(
                                    hostProjectId, plan, completedSteps, inProgressStepId = null
                                )
                            }
                        }
                    }
                }
            )
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return SuperpowerReceipt(
                request.requestId, id, SuperpowerStatus.FAILED,
                "Mission execution stopped because its checkpoint or workflow failed: ${error.message ?: "unknown error"}.",
                mapOf(
                    "checkpoint_mode" to checkpointMode,
                    "resumed_step_count" to resumedSteps.size.toString(),
                    "checkpoint_write_failure" to (durableCheckpointStore != null && hostProjectId != null).toString()
                )
            )
        }
        val status = when (result.status) {
            WorkflowStatus.COMPLETED, WorkflowStatus.COMPLETED_WITH_TEXT_ONLY_STEPS -> SuperpowerStatus.COMPLETED
            WorkflowStatus.PAUSED_FOR_APPROVAL -> SuperpowerStatus.NEEDS_APPROVAL
            WorkflowStatus.BLOCKED -> SuperpowerStatus.BLOCKED
            WorkflowStatus.FAILED -> SuperpowerStatus.FAILED
        }
        val output = simulation.output + mapOf(
            "preflight_status" to preflight.status.name,
            "preflight_order" to preflight.orderedStepIds.joinToString(" -> "),
            "resource_mode" to resourceMode,
            "workflow_id" to result.workflowId,
            "workflow_status" to result.status.name,
            "checkpoint_mode" to checkpointMode,
            "resumed_step_count" to resumedSteps.size.toString(),
            "persisted_completed_step_count" to completedSteps.size.toString()
        )
        return SuperpowerReceipt(
            request.requestId, id, status,
            "Preflight and deterministic simulation passed. ${result.summary()}",
            output,
            preflight.warnings + simulation.warnings + resourceWarnings + checkpointWarnings
        )
    }
}

interface CodeChangeApplier {
    val remoteOnly: Boolean get() = true
    suspend fun apply(proposal: CodeChangeProposal): String
}
/** Requires verified gate receipts before a repository adapter can receive a patch. */
class ControlledSelfEvolutionEngine(
    private val applier: CodeChangeApplier?,
    private val gateVerifier: CodeChangeGateVerifier?
) : SuperpowerEngine {
    override val id = SuperpowerId.SELF_EVOLUTION
    override val readiness = if (applier == null || gateVerifier == null) SuperpowerReadiness.NEEDS_PROVIDER else SuperpowerReadiness.AVAILABLE

    override suspend fun execute(context: SuperpowerContext, request: SuperpowerRequest): SuperpowerReceipt {
        val p = request.codeProposal ?: return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "A structured code-change proposal is required.")
        val allowedRoots = listOf("app/src/main/java/", "app/src/test/java/", "docs/")
        val safePaths = p.targetPaths.isNotEmpty() && p.targetPaths.distinct().size == p.targetPaths.size &&
            p.targetPaths.all { path ->
                !path.startsWith("/") && !path.contains('\\') &&
                    path.split('/').none { it.isBlank() || it == "." || it == ".." } &&
                    allowedRoots.any { path.startsWith(it) }
            }
        val diffLines = p.unifiedDiff.lineSequence().toList()
        val diffTargets = diffLines.filter { it.startsWith("+++ b/") }
            .map { it.removePrefix("+++ b/").substringBefore('\t') }
        val diffSources = diffLines.filter { it.startsWith("--- a/") }
            .map { it.removePrefix("--- a/").substringBefore('\t') }
        val unsupportedDiffOperation = diffLines.any {
            it == "+++ /dev/null" || it.startsWith("deleted file mode ") ||
                it.startsWith("rename from ") || it.startsWith("rename to ") ||
                it.startsWith("copy from ") || it.startsWith("copy to ")
        }
        val diffMatchesTargets = diffTargets.isNotEmpty() &&
            diffTargets.distinct().size == diffTargets.size &&
            diffTargets.toSet() == p.targetPaths.toSet() &&
            diffSources.all { it in p.targetPaths } &&
            !unsupportedDiffOperation
        if (!safePaths || !diffMatchesTargets || p.id.isBlank() ||
            p.unifiedDiff.isBlank() || p.unifiedDiff.length > 100_000
        ) {
            return SuperpowerReceipt(
                request.requestId, id, SuperpowerStatus.BLOCKED,
                "Proposal path, diff-to-target binding, operation type or size validation failed."
            )
        }
        if (!context.ownerApproved || request.requestId !in context.approvedActionIds) {
            return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_APPROVAL, "Code changes require fresh approval tied to this proposal.")
        }
        val verifier = gateVerifier
            ?: return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_PROVIDER, "Trusted test/CI/security receipt verifier is not connected.")
        val diffHash = MessageDigest.getInstance("SHA-256")
            .digest(p.unifiedDiff.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val gates = listOf(
            Triple(CodeChangeGate.UNIT_TESTS, p.unitTestReceiptId, "unit-test"),
            Triple(CodeChangeGate.CI, p.ciReceiptId, "CI"),
            Triple(CodeChangeGate.SECURITY_REVIEW, p.securityReviewReceiptId, "security-review")
        )
        val failed = gates.filter { gate ->
            gate.second.isBlank() || !runCatching {
                verifier.verifies(p, diffHash, gate.first, gate.second)
            }.getOrDefault(false)
        }.map { it.third }
        if (failed.isNotEmpty()) {
            return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED,
                "Trusted receipts are missing or invalid for: ${failed.joinToString()}.")
        }
        val adapter = applier
            ?: return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.NEEDS_PROVIDER, "No repository patch-application adapter is connected.")
        if (adapter.remoteOnly && request.privateDataIncluded && !context.cloudDataTransferAllowed) {
            return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.BLOCKED, "Private source code cannot be sent to a remote repository adapter without consent.")
        }
        val receipt = adapter.apply(p)
        return SuperpowerReceipt(request.requestId, id, SuperpowerStatus.COMPLETED,
            "Approved proposal was handed to the repository adapter; verify its commit and CI receipt.",
            mapOf("application_receipt" to receipt, "diff_sha256" to diffHash))
    }
}
