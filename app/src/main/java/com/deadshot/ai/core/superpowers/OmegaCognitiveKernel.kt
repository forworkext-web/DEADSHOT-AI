package com.deadshot.ai.core.superpowers

import kotlin.math.sqrt

/**
 * Explicit counterfactual input. Probabilities are assumptions supplied by a trusted
 * host or explicitly attributed estimate; the planner never invents them.
 */
enum class ScenarioProbabilityBasis { MEASURED, OWNER_ESTIMATE, MODEL_ESTIMATE }

data class CounterfactualScenario(
    val id: String,
    val probability: Double,
    /** Signed utility delta on a common, caller-defined scale. */
    val utility: Double,
    val assumptions: List<String>,
    val evidenceReferences: List<String> = emptyList(),
    val probabilityBasis: ScenarioProbabilityBasis
)

data class CounterfactualAssessment(
    val scenarioCount: Int,
    val expectedUtility: Double,
    val robustUtility: Double,
    val bestCaseUtility: Double,
    val worstCaseUtility: Double,
    val standardDeviation: Double,
    val expectedDownside: Double,
    val evidenceReferenceCoverage: Double,
    val probabilityBases: Set<ScenarioProbabilityBasis>
)

/**
 * Bounded scenario analysis for decision support, not a claim of certain prediction.
 * Caller-supplied probabilities must sum to one; ungrounded estimates remain labelled.
 */
object CounterfactualScenarioPlanner {
    const val MAX_SCENARIOS = 32
    private const val PROBABILITY_TOLERANCE = 0.001

    fun assess(
        scenarios: List<CounterfactualScenario>,
        riskAversion: Double = 0.5
    ): CounterfactualAssessment {
        require(scenarios.size in 2..MAX_SCENARIOS) { "Counterfactual analysis requires 2..$MAX_SCENARIOS scenarios." }
        require(riskAversion.isFinite() && riskAversion in 0.0..2.0) { "Risk aversion must be finite and between 0 and 2." }
        require(scenarios.all { it.id.matches(Regex("[A-Za-z0-9._-]{1,64}")) }) { "Scenario IDs are invalid." }
        require(scenarios.map { it.id }.distinct().size == scenarios.size) { "Scenario IDs must be unique." }
        require(scenarios.all {
            it.probability.isFinite() && it.probability in 0.0..1.0 &&
                it.utility.isFinite() && kotlin.math.abs(it.utility) <= 1_000_000_000.0 &&
                it.assumptions.isNotEmpty() && it.assumptions.size <= 32 &&
                it.assumptions.all { assumption -> assumption.isNotBlank() && assumption.length <= 2_000 } &&
                it.evidenceReferences.size <= 64 &&
                it.evidenceReferences.all { reference -> reference.isNotBlank() && reference.length <= 2_048 }
        }) { "Scenario probabilities, utilities, assumptions or evidence references are invalid." }

        // Never silently normalize caller probabilities: malformed scenario mass is rejected.
        val probabilityTotal = scenarios.sumOf { it.probability }
        require(kotlin.math.abs(probabilityTotal - 1.0) <= PROBABILITY_TOLERANCE) {
            "Scenario probabilities must sum to 1.0; received $probabilityTotal."
        }

        val expected = scenarios.sumOf { it.probability * it.utility }
        val variance = scenarios.sumOf { it.probability * (it.utility - expected) * (it.utility - expected) }
        val standardDeviation = sqrt(variance.coerceAtLeast(0.0))
        val downside = scenarios.sumOf { it.probability * (-it.utility).coerceAtLeast(0.0) }
        val evidenceReferenceCoverage = scenarios.count { it.evidenceReferences.isNotEmpty() }.toDouble() / scenarios.size
        return CounterfactualAssessment(
            scenarioCount = scenarios.size,
            expectedUtility = expected,
            robustUtility = expected - riskAversion * standardDeviation,
            bestCaseUtility = scenarios.maxOf { it.utility },
            worstCaseUtility = scenarios.minOf { it.utility },
            standardDeviation = standardDeviation,
            expectedDownside = downside,
            evidenceReferenceCoverage = evidenceReferenceCoverage,
            probabilityBases = scenarios.map { it.probabilityBasis }.toSet()
        )
    }
}

enum class RecoveryAction {
    AUTO_RETRY_SAME_CHECKPOINT,
    RESUME_FROM_CHECKPOINT,
    RECONCILE_EXTERNAL_EFFECT,
    REPLAN_FROM_LAST_VERIFIED_STATE,
    REQUEST_OWNER_APPROVAL,
    ESCALATE_NO_SAFE_AUTOMATION
}

data class RecoverySignal(
    val transientFailure: Boolean,
    val operationIdempotent: Boolean,
    val checkpointAuthenticated: Boolean,
    val externalEffectMayHaveOccurred: Boolean,
    val approvalRequired: Boolean,
    val attempt: Int,
    val maxAttempts: Int
)

data class RecoveryRecommendation(
    val action: RecoveryAction,
    val mayExecuteAutomatically: Boolean,
    val reason: String
)

/**
 * Recovery advice is deliberately separate from execution. It never performs a retry,
 * grants approval, or assumes an external side effect did not happen.
 */
object CognitiveRecoveryPlanner {
    fun recommend(signal: RecoverySignal): RecoveryRecommendation {
        require(signal.attempt >= 0 && signal.maxAttempts in 1..10) { "Recovery attempt bounds are invalid." }
        // Reconcile uncertain remote state before considering any retry or approval path.
        if (signal.externalEffectMayHaveOccurred) return RecoveryRecommendation(
            RecoveryAction.RECONCILE_EXTERNAL_EFFECT, false,
            "Reconcile the external system's actual state before retrying or resuming."
        )
        if (signal.approvalRequired) return RecoveryRecommendation(
            RecoveryAction.REQUEST_OWNER_APPROVAL, false,
            "A fresh owner approval is required before this operation can continue."
        )
        if (signal.transientFailure && signal.operationIdempotent &&
            signal.checkpointAuthenticated && signal.attempt < signal.maxAttempts
        ) return RecoveryRecommendation(
            RecoveryAction.AUTO_RETRY_SAME_CHECKPOINT, true,
            "The failure is transient, the operation is idempotent, and the checkpoint is authenticated."
        )
        if (signal.checkpointAuthenticated) return RecoveryRecommendation(
            RecoveryAction.RESUME_FROM_CHECKPOINT, false,
            "A verified checkpoint exists, but automatic retry conditions are not all satisfied."
        )
        if (signal.attempt >= signal.maxAttempts || !signal.transientFailure) return RecoveryRecommendation(
            RecoveryAction.REPLAN_FROM_LAST_VERIFIED_STATE, false,
            "Retry is exhausted or the failure is not classified as transient."
        )
        return RecoveryRecommendation(
            RecoveryAction.ESCALATE_NO_SAFE_AUTOMATION, false,
            "No authenticated checkpoint and safe retry contract are available."
        )
    }
}


data class OperationalCapabilityState(
    val id: SuperpowerId,
    val readiness: SuperpowerReadiness
)

data class OperationalSelfAssessment(
    val capabilities: List<OperationalCapabilityState>,
    val readyIds: List<SuperpowerId>,
    val providerRequiredIds: List<SuperpowerId>,
    val setupRequiredIds: List<SuperpowerId>,
    val disabledIds: List<SuperpowerId>
)

/**
 * Evidence-grounded operational self-model. It reports actual host-wired readiness,
 * not consciousness, general intelligence, or an unverified claim of capability.
 */
object OperationalSelfModel {
    fun assess(readiness: Map<SuperpowerId, SuperpowerReadiness>): OperationalSelfAssessment {
        require(readiness.keys == SuperpowerId.entries.toSet()) {
            "Self-assessment requires the complete host-registered Superpower inventory."
        }
        val capabilities = readiness.entries
            .sortedBy { it.key.key }
            .map { OperationalCapabilityState(it.key, it.value) }
        return OperationalSelfAssessment(
            capabilities = capabilities,
            readyIds = capabilities.filter { it.readiness == SuperpowerReadiness.AVAILABLE }.map { it.id },
            providerRequiredIds = capabilities.filter { it.readiness == SuperpowerReadiness.NEEDS_PROVIDER }.map { it.id },
            setupRequiredIds = capabilities.filter { it.readiness == SuperpowerReadiness.NEEDS_SETUP }.map { it.id },
            disabledIds = capabilities.filter { it.readiness == SuperpowerReadiness.DISABLED }.map { it.id }
        )
    }
}
