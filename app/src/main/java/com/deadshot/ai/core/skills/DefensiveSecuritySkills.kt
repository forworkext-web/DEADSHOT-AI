package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask

/**
 * Local-only defensive evidence adapters for Dark Board.
 * They inspect only text supplied in the task; they never scan networks,
 * execute binaries, contact hosts, or modify evidence.
 */
class DefensiveThreatIntelligenceSkill : DeadshotSkill {
    override val id = "defensive_threat_intelligence"
    override val displayName = "Defensive threat-indicator extraction"

    override suspend fun execute(task: BrainTask): Result<String> = runCatching {
        val source = requireEvidence(task.instruction)
        val patterns = listOf(
            "CVE" to Regex("\\bCVE-\\d{4}-\\d{4,}\\b", RegexOption.IGNORE_CASE),
            "IPv4" to Regex("\\b(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\b"),
            "SHA-256" to Regex("\\b[a-fA-F0-9]{64}\\b"),
            "URL" to Regex("https?://[^\\s\\]\\[<>\"']+", RegexOption.IGNORE_CASE),
            "Domain" to Regex("\\b(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)+[A-Za-z]{2,}\\b")
        )
        val findings = patterns.flatMap { (kind, regex) ->
            regex.findAll(source).map { match -> "$kind: ${match.value} (character ${match.range.first})" }.toList()
        }.distinct().take(MAX_FINDINGS)
        buildString {
            appendLine("LOCAL DEFENSIVE INDICATOR EXTRACTION")
            appendLine("Source: owner-supplied task text only. No reputation lookup or attribution was performed.")
            if (findings.isEmpty()) appendLine("No supported indicator pattern was found. This does not establish that the evidence is clean.")
            else findings.forEach { appendLine("- $it") }
        }
    }

    private fun requireEvidence(text: String): String {
        require(text.isNotBlank()) { "No owner-supplied evidence was provided." }
        require(text.length <= MAX_INPUT_CHARS) { "Evidence exceeds the local analysis limit." }
        return text
    }

    private companion object {
        const val MAX_INPUT_CHARS = 24_000
        const val MAX_FINDINGS = 120
    }
}

class StaticSecurityReviewSkill : DeadshotSkill {
    override val id = "defensive_static_security_review"
    override val displayName = "Defensive source and configuration review"

    private data class Rule(val id: String, val description: String, val pattern: Regex)

    private val rules = listOf(
        Rule("ANDROID_CLEAR_TEXT", "Android cleartext traffic is explicitly enabled.", Regex("usesCleartextTraffic\\s*=\\s*\"true\"", RegexOption.IGNORE_CASE)),
        Rule("DEBUGGABLE_RELEASE", "Application debuggable flag is enabled.", Regex("android:debuggable\\s*=\\s*\"true\"", RegexOption.IGNORE_CASE)),
        Rule("EXPORTED_COMPONENT", "Exported Android component needs an explicit intent-filter and permission review.", Regex("android:exported\\s*=\\s*\"true\"", RegexOption.IGNORE_CASE)),
        Rule("HARDCODED_SECRET", "Possible hard-coded credential or API key assignment.", Regex("(api[_-]?key|secret|password|access[_-]?token)\\s*[:=]\\s*[\"'][^\"']{8,}[\"']", RegexOption.IGNORE_CASE)),
        Rule("INSECURE_TLS", "Trust-all TLS or hostname-verifier bypass pattern detected.", Regex("ALLOW_ALL_HOSTNAME_VERIFIER|TrustAllCerts|X509TrustManager\\s*\\(\\s*\\)", RegexOption.IGNORE_CASE)),
        Rule("WEBVIEW_FILE_ACCESS", "WebView file access is enabled; review origin and content exposure.", Regex("allowFileAccess\\s*=\\s*true", RegexOption.IGNORE_CASE)),
        Rule("WORLD_READABLE", "Legacy world-readable or world-writable file mode detected.", Regex("MODE_WORLD_(READABLE|WRITEABLE)", RegexOption.IGNORE_CASE)),
        Rule("SHELL_EXEC", "Shell command execution API detected; validate command construction and trust boundaries.", Regex("Runtime\\.getRuntime\\(\\)\\.exec|ProcessBuilder\\s*\\(", RegexOption.IGNORE_CASE))
    )

    override suspend fun execute(task: BrainTask): Result<String> = runCatching {
        val source = task.instruction
        require(source.isNotBlank()) { "No source or configuration text was supplied for review." }
        require(source.length <= MAX_INPUT_CHARS) { "Source text exceeds the local review limit." }
        val findings = source.lineSequence().take(MAX_LINES).mapIndexedNotNull { index, line ->
            val matched = rules.filter { it.pattern.containsMatchIn(line) }
            if (matched.isEmpty()) null else matched.map { rule ->
                "Line ${index + 1} · ${rule.id}: ${rule.description} Evidence: ${line.trim().take(220)}"
            }
        }.flatten().take(MAX_FINDINGS).toList()
        buildString {
            appendLine("LOCAL STATIC SECURITY REVIEW")
            appendLine("This is heuristic triage of supplied text, not a full SAST scan or penetration test.")
            if (findings.isEmpty()) appendLine("No configured rule matched the supplied lines. This is not proof of security.")
            else findings.forEach { appendLine("- $it") }
            appendLine("Review every finding manually; context can make a pattern safe or unsafe.")
        }
    }

    private companion object {
        const val MAX_INPUT_CHARS = 48_000
        const val MAX_LINES = 2_000
        const val MAX_FINDINGS = 100
    }
}

class IncidentEvidenceTriageSkill : DeadshotSkill {
    override val id = "defensive_incident_evidence_triage"
    override val displayName = "Defensive incident log triage"

    private val indicators = Regex(
        "failed password|authentication failure|invalid user|unauthorized|access denied|privilege escalation|malware|ransomware|suspicious|quarantin|blocked connection|segmentation fault|integrity violation",
        RegexOption.IGNORE_CASE
    )

    override suspend fun execute(task: BrainTask): Result<String> = runCatching {
        val source = task.instruction
        require(source.isNotBlank()) { "No incident logs or evidence text was supplied." }
        require(source.length <= MAX_INPUT_CHARS) { "Incident evidence exceeds the local triage limit." }
        val matches = source.lineSequence().take(MAX_LINES).mapIndexedNotNull { index, line ->
            if (indicators.containsMatchIn(line)) "Line ${index + 1}: ${line.trim().take(300)}" else null
        }.take(MAX_FINDINGS).toList()
        buildString {
            appendLine("LOCAL INCIDENT EVIDENCE TRIAGE")
            appendLine("Only owner-supplied text was inspected. No process, device, file system or network was accessed.")
            if (matches.isEmpty()) appendLine("No configured incident indicators were found. Absence of matches does not rule out compromise.")
            else matches.forEach { appendLine("- $it") }
            appendLine("Preserve original evidence and timestamps; this adapter does not determine attribution or confirm malware.")
        }
    }

    private companion object {
        const val MAX_INPUT_CHARS = 48_000
        const val MAX_LINES = 3_000
        const val MAX_FINDINGS = 120
    }
}
