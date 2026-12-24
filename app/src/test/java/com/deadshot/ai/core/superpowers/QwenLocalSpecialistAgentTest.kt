package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.brain.ProviderMode
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QwenLocalSpecialistAgentTest {
    @Test
    fun privateReviewUsesTheLocalOnlyMasterBrainAndKeepsEvidenceReferences() = runBlocking {
        var captured: ModelRequest? = null
        val agent = QwenLocalSpecialistAgent(
            agentId = "evidence_research",
            roleInstruction = "Check evidence quality.",
            inferenceMutex = Mutex(),
            generate = { request ->
                captured = request
                Result.success(ModelResponse("Two source gaps require review.", "local-qwen3-1.7b"))
            }
        )
        val result = agent.review(
            SuperpowerRequest(
                requestId = "swarm-local-0001",
                text = "Review this private project research.",
                privateDataIncluded = true,
                sensitivity = DataSensitivity.CONFIDENTIAL,
                evidence = listOf(
                    ClaimEvidence("claim-1", "source-1", "https://example.org/source-1", true, 0.9, "Exact excerpt"),
                    ClaimEvidence("claim-1", "source-2", "http://example.org/insecure", true, 0.7, "Untrusted")
                )
            )
        )
        assertEquals(ProviderMode.LOCAL_ONLY, captured?.providerMode)
        assertEquals(DataSensitivity.CONFIDENTIAL, captured?.sensitivity)
        assertEquals("evidence_research", result.agentId)
        assertEquals("Two source gaps require review.", result.finding)
        assertEquals(listOf("https://example.org/source-1"), result.evidenceReferences)
    }

    @Test
    fun agentInstancesSharingTheMasterMutexNeverGenerateConcurrently() = runBlocking {
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val mutex = Mutex()
        val generate: suspend (ModelRequest) -> Result<ModelResponse> = {
            val now = active.incrementAndGet()
            peak.updateAndGet { previous -> maxOf(previous, now) }
            delay(20)
            active.decrementAndGet()
            Result.success(ModelResponse("review complete", "local-qwen3-1.7b"))
        }
        val agents = listOf(
            QwenLocalSpecialistAgent("evidence_research", "Review evidence.", mutex, generate),
            QwenLocalSpecialistAgent("narrative_review", "Review narrative.", mutex, generate),
            QwenLocalSpecialistAgent("production_risk", "Review risks.", mutex, generate)
        )
        val results = coroutineScope {
            agents.mapIndexed { index, agent ->
                async { agent.review(SuperpowerRequest("swarm-local-000${index + 2}", text = "Review $index")) }
            }.map { it.await() }
        }
        assertEquals(3, results.size)
        assertEquals(1, peak.get())
        assertTrue(results.all { it.finding == "review complete" })
    }

    @Test
    fun localQwenAgentsMakeTheSwarmEngineAvailable() {
        val mutex = Mutex()
        val generate: suspend (ModelRequest) -> Result<ModelResponse> = {
            Result.success(ModelResponse("review complete", "local-qwen3-1.7b"))
        }
        val engine = AgentSwarmEngine(
            listOf(QwenLocalSpecialistAgent("evidence_research", "Review evidence.", mutex, generate))
        )
        assertEquals(SuperpowerReadiness.AVAILABLE, engine.readiness)
    }
}
