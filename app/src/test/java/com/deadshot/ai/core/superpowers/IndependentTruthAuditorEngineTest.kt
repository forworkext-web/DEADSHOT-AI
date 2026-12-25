package com.deadshot.ai.core.superpowers

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class IndependentTruthAuditorEngineTest {
    private val engine = IndependentTruthAuditorEngine(ClaimEvidenceVerifier { true })

    @Test fun multipleUrlsOnOneHostDoNotCountAsIndependentSources() = runBlocking {
        val receipt = engine.execute(
            SuperpowerContext(),
            SuperpowerRequest(
                requestId = "same-host",
                claimId = "claim-1",
                evidence = listOf(
                    evidence("claim-1", "journal.example.org", "Study A", true),
                    evidence("claim-1", "journal.example.org", "Study B", true)
                )
            )
        )
        assertEquals("INSUFFICIENT_EVIDENCE", receipt.output["verdict"])
        assertEquals("1", receipt.output["independent_support_sources"])
    }

    @Test fun siblingSubdomainsOfOnePublisherDoNotCountAsIndependent() = runBlocking {
        val receipt = engine.execute(
            SuperpowerContext(),
            SuperpowerRequest(
                requestId = "sibling-subdomains",
                claimId = "claim-siblings",
                evidence = listOf(
                    evidence("claim-siblings", "journal-a.example.org", "Study A", true),
                    evidence("claim-siblings", "journal-b.example.org", "Study B", true)
                )
            )
        )
        assertEquals("INSUFFICIENT_EVIDENCE", receipt.output["verdict"])
        assertEquals("1", receipt.output["independent_support_sources"])
    }

    @Test fun differentDoisFromOneRegistrantAreNotIndependent() = runBlocking {
        val receipt = engine.execute(
            SuperpowerContext(),
            SuperpowerRequest(
                requestId = "same-doi-registrant",
                claimId = "claim-doi-prefix",
                evidence = listOf(
                    evidence("claim-doi-prefix", "doi.org/10.1234/first-paper", "Study A", true),
                    evidence("claim-doi-prefix", "doi.org/10.1234/second-paper", "Study B", true)
                )
            )
        )
        assertEquals("INSUFFICIENT_EVIDENCE", receipt.output["verdict"])
        assertEquals("1", receipt.output["independent_support_sources"])
    }

    @Test fun twoIndependentHostsCanCorroborateAClaim() = runBlocking {
        val receipt = engine.execute(
            SuperpowerContext(),
            SuperpowerRequest(
                requestId = "two-supports",
                claimId = "claim-2",
                evidence = listOf(
                    evidence("claim-2", "journal-a.example.org", "Study A", true),
                    evidence("claim-2", "journal-b.example.net", "Study B", true)
                )
            )
        )
        assertEquals("CORROBORATED", receipt.output["verdict"])
        assertEquals("2", receipt.output["independent_support_sources"])
    }

    @Test fun supportingAndContradictingHostsProduceContestedVerdict() = runBlocking {
        val receipt = engine.execute(
            SuperpowerContext(),
            SuperpowerRequest(
                requestId = "contested",
                claimId = "claim-3",
                evidence = listOf(
                    evidence("claim-3", "journal-a.example.org", "Study A", true),
                    evidence("claim-3", "journal-b.example.net", "Study B", false)
                )
            )
        )
        assertEquals("CONTESTED", receipt.output["verdict"])
    }

    @Test fun twoIndependentContradictingHostsProduceContradictedVerdict() = runBlocking {
        val receipt = engine.execute(
            SuperpowerContext(),
            SuperpowerRequest(
                requestId = "contradicted",
                claimId = "claim-4",
                evidence = listOf(
                    evidence("claim-4", "journal-a.example.org", "Study A", false),
                    evidence("claim-4", "journal-b.example.net", "Study B", false)
                )
            )
        )
        assertEquals("CONTRADICTED", receipt.output["verdict"])
    }

    private fun evidence(claimId: String, host: String, sourceId: String, supports: Boolean) =
        ClaimEvidence(
            claimId = claimId,
            sourceId = sourceId,
            reference = "https://$host/article",
            supportsClaim = supports,
            authorityScore = 1.0,
            excerpt = "An exact owner-reviewed source excerpt."
        )
}
