package com.deadshot.ai

import com.deadshot.ai.core.superpowers.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OmegaCognitiveKernelTest {
    @Test fun counterfactualPlannerCalculatesExpectedAndRiskAdjustedUtility() {
        val result = CounterfactualScenarioPlanner.assess(
            listOf(
                CounterfactualScenario("success", 0.7, 10.0, listOf("Provider remains available"), listOf("https://example.org/uptime"), ScenarioProbabilityBasis.MEASURED),
                CounterfactualScenario("failure", 0.3, -10.0, listOf("Provider outage"), emptyList(), ScenarioProbabilityBasis.MODEL_ESTIMATE)
            ),
            riskAversion = 0.5
        )
        assertEquals(4.0, result.expectedUtility, 0.000001)
        assertEquals(-10.0, result.worstCaseUtility, 0.000001)
        assertEquals(0.5, result.evidenceCoverage, 0.000001)
        assertTrue(result.robustUtility < result.expectedUtility)
        assertEquals(setOf(ScenarioProbabilityBasis.MEASURED, ScenarioProbabilityBasis.MODEL_ESTIMATE), result.probabilityBases)
    }

    @Test fun counterfactualPlannerRejectsInventedOrMalformedProbabilityMass() {
        val invalid = listOf(
            CounterfactualScenario("a", 0.2, 1.0, listOf("assumption"), emptyList(), ScenarioProbabilityBasis.OWNER_ESTIMATE),
            CounterfactualScenario("b", 0.2, -1.0, listOf("assumption"), emptyList(), ScenarioProbabilityBasis.OWNER_ESTIMATE)
        )
        try {
            CounterfactualScenarioPlanner.assess(invalid)
            fail("Probability mass must sum to one.")
        } catch (_: IllegalArgumentException) {
            // Expected fail-closed behavior.
        }
    }

    @Test fun digitalTwinReturnsConditionalScenarioAnalysisWithoutCallingItCertainty() = runBlocking {
        val receipt = DigitalTwinSimulationEngine().execute(
            SuperpowerContext(),
            SuperpowerRequest(
                requestId = "omega-twin-001",
                proposedSteps = listOf(SimulatedStep("research"), SimulatedStep("draft", dependsOn = listOf("research"))),
                counterfactualScenarios = listOf(
                    CounterfactualScenario("best", 0.6, 8.0, listOf("Sources are available"), listOf("https://example.org/a"), ScenarioProbabilityBasis.OWNER_ESTIMATE),
                    CounterfactualScenario("blocked", 0.4, -6.0, listOf("Provider unavailable"), emptyList(), ScenarioProbabilityBasis.MODEL_ESTIMATE)
                )
            )
        )
        assertEquals(SuperpowerStatus.COMPLETED, receipt.status)
        assertEquals("2", receipt.output["scenario_count"])
        assertEquals("0.500", receipt.output["scenario_evidence_coverage"])
        assertTrue(receipt.warnings.any { it.contains("model estimate") })
        assertTrue(receipt.warnings.any { it.contains("does not guarantee") })
    }

    @Test fun recoveryPlannerRetriesOnlyWithAuthenticatedCheckpointAndNoExternalAmbiguity() {
        val safe = CognitiveRecoveryPlanner.recommend(
            RecoverySignal(true, true, true, false, false, 1, 3)
        )
        assertEquals(RecoveryAction.AUTO_RETRY_SAME_CHECKPOINT, safe.action)
        assertTrue(safe.mayExecuteAutomatically)

        val ambiguousExternalWrite = CognitiveRecoveryPlanner.recommend(
            RecoverySignal(true, true, true, true, false, 1, 3)
        )
        assertEquals(RecoveryAction.RECONCILE_EXTERNAL_EFFECT, ambiguousExternalWrite.action)
        assertFalse(ambiguousExternalWrite.mayExecuteAutomatically)

        val missingCheckpoint = CognitiveRecoveryPlanner.recommend(
            RecoverySignal(true, true, false, false, false, 1, 3)
        )
        assertEquals(RecoveryAction.ESCALATE_NO_SAFE_AUTOMATION, missingCheckpoint.action)
    }

    @Test fun recoveryPlannerNeverTurnsApprovalIntoAutomaticAction() {
        val result = CognitiveRecoveryPlanner.recommend(
            RecoverySignal(true, true, true, false, true, 1, 3)
        )
        assertEquals(RecoveryAction.REQUEST_OWNER_APPROVAL, result.action)
        assertFalse(result.mayExecuteAutomatically)
    }
}
