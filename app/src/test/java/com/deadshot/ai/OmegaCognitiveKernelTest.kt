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
        assertEquals(0.5, result.evidenceReferenceCoverage, 0.000001)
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
        assertEquals("0.500", receipt.output["scenario_reference_coverage"])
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

        val approvalAndAmbiguousExternalWrite = CognitiveRecoveryPlanner.recommend(
            RecoverySignal(true, true, true, true, true, 1, 3)
        )
        assertEquals(RecoveryAction.RECONCILE_EXTERNAL_EFFECT, approvalAndAmbiguousExternalWrite.action)

        val missingCheckpoint = CognitiveRecoveryPlanner.recommend(
            RecoverySignal(true, true, false, false, false, 1, 3)
        )
        assertEquals(RecoveryAction.ESCALATE_NO_SAFE_AUTOMATION, missingCheckpoint.action)
    }

    @Test fun operationalSelfModelReportsActualWiringAndGaps() = runBlocking {
        val hub = SuperpowerEngineHub.standard()
        val assessment = OperationalSelfModel.assess(hub.readiness())
        assertTrue(assessment.readyIds.contains(SuperpowerId.DIGITAL_TWIN))
        assertTrue(assessment.providerRequiredIds.contains(SuperpowerId.AGENT_SWARM))
        assertTrue(assessment.setupRequiredIds.contains(SuperpowerId.PROJECT_MEMORY))

        val receipt = hub.execute(
            SuperpowerId.INTENT_PREDICTION,
            SuperpowerContext(),
            SuperpowerRequest("omega-self-001", text = "capability report")
        )
        assertEquals(SuperpowerStatus.COMPLETED, receipt.status)
        assertTrue(receipt.output["available_engines"].orEmpty().contains("digital_twin_simulator"))
        assertTrue(receipt.output["provider_required_engines"].orEmpty().contains("agent_swarm_intelligence"))
        assertTrue(receipt.warnings.any { it.contains("does not guarantee task quality") })
    }

    @Test fun operationalSelfModelRejectsPartialOrUntrustedInventory() {
        try {
            OperationalSelfModel.assess(mapOf(SuperpowerId.INTENT_PREDICTION to SuperpowerReadiness.AVAILABLE))
            fail("A partial inventory must not be reported as the system self-model.")
        } catch (_: IllegalArgumentException) {
            // Expected fail-closed behavior.
        }
    }


    @Test fun qwenParserAcceptsAttributedScenarioInputsButNeverTrustsModelCheckpointClaims() {
        val request = SuperpowerRequestJsonParser.parse(
            """{"counterfactual_scenarios":[{"id":"best","probability":0.8,"utility":5.0,"assumptions":["provider remains available"],"evidence_references":["https://example.org/status"],"probability_basis":"MEASURED"},{"id":"failure","probability":0.2,"utility":-4.0,"assumptions":["provider outage"],"evidence_references":[],"probability_basis":"MODEL_ESTIMATE"}],"failure":{"stage_id":"upload","message":"network timeout","retryable":true,"idempotent":true,"attempt":1,"max_attempts":3}}""",
            "omega-parser-001",
            com.deadshot.ai.core.brain.DataSensitivity.PUBLIC
        )
        assertEquals(2, request.counterfactualScenarios.size)
        assertEquals(0.5, request.scenarioRiskAversion, 0.000001)
        assertFalse(request.failure!!.checkpointAuthenticated)
        assertTrue(request.failure.externalEffectMayHaveOccurred)
    }


    @Test fun recoveryPlannerNeverTurnsApprovalIntoAutomaticAction() {
        val result = CognitiveRecoveryPlanner.recommend(
            RecoverySignal(true, true, true, false, true, 1, 3)
        )
        assertEquals(RecoveryAction.REQUEST_OWNER_APPROVAL, result.action)
        assertFalse(result.mayExecuteAutomatically)
    }
}
