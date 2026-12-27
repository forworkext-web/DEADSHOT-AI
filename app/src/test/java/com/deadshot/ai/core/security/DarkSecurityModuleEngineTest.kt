package com.deadshot.ai.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DarkSecurityModuleEngineTest {
    @Test
    fun allNineteenModulesAreExecutableAndReturnBoundedAnalysis() {
        val samples = mapOf(
            "advanced-sql-injection" to "SELECT * FROM users WHERE id = 7 + userId",
            "wireless-network-security" to "security=WEP",
            "android-security-hacking" to "android:exported=\"true\"",
            "iot-embedded-systems" to "firmware_signature=false",
            "cloud-security-penetration-testing" to "Action=*",
            "cryptography-applied-cryptanalysis" to "algorithm=MD5",
            "ai-security-ai-hacking" to "userPrompt executeTool",
            "active-directory-enterprise-security" to "minPasswordLength=6",
            "exploit-development-vulnerability-research" to "strcpy(buffer, input)",
            "reverse-engineering-binary-analysis" to "signature_verified=false",
            "digital-forensics-incident-response" to "evidence hash=missing",
            "soc-operations-threat-hunting" to "detection_rule severity=missing",
            "red-team-purple-team-operations" to "authorization=missing",
            "api-security-advanced-web-exploitation" to "/users/{id}",
            "container-kubernetes-security" to "privileged: true",
            "advanced-malware-analysis" to "credential_dump detected",
            "secure-code-review" to "api_key='Abcdefghijklmnop123'",
            "hardware-firmware-security" to "secure_boot=false",
            "professional-penetration-testing" to "written_scope=missing"
        )
        assertEquals(19, DarkSecurityModuleEngine.supportedModuleIds().size)
        samples.forEach { (moduleId, sample) ->
            val result = DarkSecurityModuleEngine.analyze(moduleId, sample)
            assertEquals(moduleId, result.moduleId)
            assertTrue("Expected a finding for $moduleId", result.findings.isNotEmpty())
            assertTrue(DarkSecurityModuleEngine.render(result).contains("LIMITATIONS:"))
        }
    }

    @Test
    fun rejectsUnknownModuleAndOversizedInput() {
        try {
            DarkSecurityModuleEngine.analyze("not-a-module", "sample")
            throw AssertionError("unknown module must fail")
        } catch (_: IllegalArgumentException) { }
        try {
            DarkSecurityModuleEngine.analyze("secure-code-review", "x".repeat(65 * 1024))
            throw AssertionError("oversized input must fail")
        } catch (_: IllegalArgumentException) { }
    }

    @Test
    fun noMatchIsNotReportedAsProofOfSecurity() {
        val result = DarkSecurityModuleEngine.analyze("secure-code-review", "fun main() = Unit")
        assertEquals("NO_MATCHING_RULES", result.status)
        assertTrue(result.limitations.contains("No match is not proof of security"))
    }

    @Test
    fun batchTriageRunsAllRegisteredModulesWithIndependentStatuses() {
        val results = DarkSecurityModuleEngine.analyzeAll("security=none\\nsecure_boot=false")
        assertEquals(19, results.size)
        assertEquals(19, results.map { it.moduleId }.distinct().size)
        assertTrue(results.any { it.findings.isNotEmpty() })
        val report = DarkSecurityModuleEngine.renderBatch(results)
        assertTrue(report.contains("MODULES_RUN: 19"))
        assertTrue(report.contains("BATCH_LIMITATIONS:"))
    }

    @Test
    fun batchRejectsDuplicateAndUnsupportedResults() {
        val one = DarkSecurityModuleEngine.analyze("secure-code-review", "safe source")
        try {
            DarkSecurityModuleEngine.renderBatch(listOf(one, one))
            throw AssertionError("duplicate module results must fail")
        } catch (_: IllegalArgumentException) { }
        try {
            DarkSecurityModuleEngine.renderBatch(listOf(one.copy(moduleId = "unknown")))
            throw AssertionError("unsupported module results must fail")
        } catch (_: IllegalArgumentException) { }
    }

    @Test
    fun analysisCapsInspectedLinesAndFindings() {
        val input = (1..2_100).joinToString("\\n") { "secure_boot=false" }
        val result = DarkSecurityModuleEngine.analyze("hardware-firmware-security", input)
        assertEquals(2_000, result.inspectedLines)
        assertTrue(result.findings.size <= 100)
    }
}
