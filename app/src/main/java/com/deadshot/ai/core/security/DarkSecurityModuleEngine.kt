package com.deadshot.ai.core.security

/**
 * Bounded, offline defensive analyzers for the 19 Dark Security curriculum modules.
 *
 * These are executable static/config/log review engines, not network exploiters.
 * They inspect only caller-supplied text artifacts; they never execute the input,
 * open sockets, mutate files, invoke a shell, or contact a target.
 */
object DarkSecurityModuleEngine {
    data class Finding(
        val ruleId: String,
        val severity: String,
        val title: String,
        val evidence: String,
        val remediation: String
    )

    data class Analysis(
        val moduleId: String,
        val status: String,
        val findings: List<Finding>,
        val inspectedLines: Int,
        val limitations: String
    )

    private data class Rule(
        val id: String,
        val severity: String,
        val title: String,
        val pattern: Regex,
        val remediation: String
    )

    private data class Module(val id: String, val rules: List<Rule>, val artifactHint: String)

    private fun rule(
        id: String, severity: String, title: String, pattern: String, remediation: String
    ) = Rule(id, severity, title, Regex(pattern, RegexOption.IGNORE_CASE), remediation)

    private val modules = listOf(
        Module("advanced-sql-injection", listOf(
            rule("SQLI-001","HIGH","SQL assembled by string concatenation","(?i)(SELECT|UPDATE|DELETE|INSERT)[^\\n]{0,160}\\+|query\\s*\\([^)]*\\+","Use parameterized queries and bind variables."),
            rule("SQLI-002","HIGH","Dynamic SQL execution API","(?i)(rawQuery|execSQL|createStatement)\\s*\\(","Review all dynamic inputs and replace concatenated SQL with prepared statements."),
            rule("SQLI-003","MEDIUM","SQL input appears unsanitized","(?i)(request\\.(getParameter|query)|params\\[)[^\\n]{0,100}(query|sql)","Validate inputs by type and allowlist; do not rely on escaping alone.")
        ),"source code, query builders and database access snippets"),
        Module("wireless-network-security", listOf(
            rule("WIFI-001","HIGH","Legacy or weak Wi-Fi security configuration","(?i)(WEP|WPA\\s*[-]?\\s*TKIP|WPS\\s*[:=]\\s*(true|enabled))","Prefer WPA3 or WPA2-AES, disable WPS and retire WEP/TKIP."),
            rule("WIFI-002","MEDIUM","Open wireless network configuration","(?i)(security|encryption)\\s*[:=]\\s*(open|none|disabled)","Use authenticated encryption and isolate guest networks."),
            rule("WIFI-003","MEDIUM","Hard-coded wireless credential marker","(?i)(wifi|wlan|ssid)[_ -]?(password|psk)\\s*[:=]\\s*['\"][^'\"]{6,}","Move credentials to protected provisioning; rotate exposed secrets.")
        ),"wireless configuration exports and passive assessment notes"),
        Module("android-security-hacking", listOf(
            rule("ANDROID-001","HIGH","Exported Android component declared","(?i)android:exported\\s*=\\s*['\"]true['\"]","Require explicit component access controls and validate callers."),
            rule("ANDROID-002","HIGH","Cleartext traffic permitted","(?i)usesCleartextTraffic\\s*=\\s*['\"]true['\"]","Disable cleartext traffic and use a restrictive network security config."),
            rule("ANDROID-003","MEDIUM","Debuggable application setting","(?i)android:debuggable\\s*=\\s*['\"]true['\"]","Ensure production builds are not debuggable.")
        ),"AndroidManifest.xml, network security config and app source"),
        Module("iot-embedded-systems", listOf(
            rule("IOT-001","HIGH","Insecure firmware update transport or signature setting","(?i)(firmware|ota).{0,60}(http://|signature\\s*[:=]\\s*(false|disabled|none))","Require signed updates, verified boot chain and authenticated transport."),
            rule("IOT-002","HIGH","Default or factory credential marker","(?i)(default_password|factory_password|admin_password)\\s*[:=]\\s*['\"][^'\"]+","Eliminate shared defaults and force unique per-device credentials."),
            rule("IOT-003","MEDIUM","Debug interface appears enabled","(?i)(jtag|swd|uart_debug)\\s*[:=]\\s*(enabled|true|on)","Disable or lock debug interfaces in production hardware.")
        ),"firmware metadata, SBOM, device configuration and supplied audit reports"),
        Module("cloud-security-penetration-testing", listOf(
            rule("CLOUD-001","HIGH","Public object storage policy marker","(?i)(public[-_ ]access|acl)\\s*[:=]\\s*(true|public|everyone)","Restrict bucket/object access and verify effective IAM policy."),
            rule("CLOUD-002","HIGH","Wildcard cloud identity permission","(?i)(Action|actions)\\s*[:=]\\s*\\[?['\"]?\\*['\"]?","Replace wildcard permissions with least-privilege actions/resources."),
            rule("CLOUD-003","MEDIUM","Cloud audit logging disabled","(?i)(cloudtrail|audit[_ -]?log|activity[_ -]?log)\\s*[:=]\\s*(false|disabled|off)","Enable centralized immutable audit logging.")
        ),"cloud IAM, storage and posture configuration exports"),
        Module("cryptography-applied-cryptanalysis", listOf(
            rule("CRYPTO-001","HIGH","Weak cryptographic algorithm","(?i)\\b(MD5|SHA-1|DES|RC4|ECB)\\b","Use modern authenticated cryptography and approved hash algorithms."),
            rule("CRYPTO-002","HIGH","Hard-coded cryptographic key or IV marker","(?i)(secret_key|private_key|encryption_key|iv)\\s*[:=]\\s*['\"][A-Za-z0-9+/=_-]{12,}","Store keys in Android Keystore or a managed KMS; rotate exposed material."),
            rule("CRYPTO-003","MEDIUM","TLS certificate validation bypass marker","(?i)(trustAllCerts|ALLOW_ALL_HOSTNAME_VERIFIER|checkServerTrusted\\s*\\([^)]*\\)\\s*\\{\\s*\\})","Restore strict certificate-chain and hostname validation.")
        ),"crypto configuration, source code and synthetic test vectors"),
        Module("ai-security-ai-hacking", listOf(
            rule("AI-001","HIGH","Untrusted content directly controls tool invocation","(?i)(userPrompt|user_input|retrievedText).{0,100}(executeTool|runAction|invokeTool)","Separate model suggestions from host authorization; require typed policy checks."),
            rule("AI-002","HIGH","Sensitive data included in model prompt construction","(?i)(password|api[_-]?key|access[_-]?token|private[_-]?key).{0,80}(prompt|messages\\.add|generate)","Redact secrets before model routing and enforce local-only handling."),
            rule("AI-003","MEDIUM","Model output treated as trusted executable content","(?i)(eval\\s*\\(|Runtime\\.getRuntime\\(\\)\\.exec|ProcessBuilder\\s*\\()","Never execute model output; use typed allowlisted host actions.")
        ),"prompt templates, tool schemas, routing policy and regression test cases"),
        Module("active-directory-enterprise-security", listOf(
            rule("AD-001","HIGH","Legacy weak password policy marker","(?i)(minPasswordLength)\\s*[:=]\\s*([0-7])\\b","Adopt current enterprise password policy and MFA."),
            rule("AD-002","HIGH","Domain-wide privileged membership marker","(?i)(Domain Admins|Enterprise Admins).{0,80}(many|all users|nested group)","Review privileged group membership and apply tiered administration."),
            rule("AD-003","MEDIUM","LDAP signing or channel binding disabled","(?i)(ldapSigning|channelBinding)\\s*[:=]\\s*(disabled|false|none)","Require LDAP signing and channel binding where supported.")
        ),"authorized AD policy exports, identity graph and GPO reports"),
        Module("exploit-development-vulnerability-research", listOf(
            rule("VULN-001","HIGH","Known unsafe memory operation in source","(?i)\\b(strcpy|strcat|gets|sprintf)\\s*\\(","Replace unsafe APIs with bounds-checked alternatives and validate lengths."),
            rule("VULN-002","MEDIUM","Potential integer truncation or unchecked length","(?i)(malloc|memcpy)\\s*\\([^\\n]{0,120}(length|size|count)","Validate arithmetic overflow and source/destination buffer sizes."),
            rule("VULN-003","MEDIUM","Unpinned vulnerable dependency reference","(?i)(version|dependency)\\s*[:=]\\s*['\"]?(latest|\\*)['\"]?","Pin versions and run an advisory/SBOM audit.")
        ),"source diffs, CVE advisories and safe regression fixtures"),
        Module("reverse-engineering-binary-analysis", listOf(
            rule("BIN-001","HIGH","Unsigned binary/update provenance marker","(?i)(signature_verified|code_signature_valid)\\s*[:=]\\s*false","Verify signatures and provenance before trusting binaries."),
            rule("BIN-002","MEDIUM","Debug symbols or verbose diagnostics exposed","(?i)(debug_symbols|verbose_logging)\\s*[:=]\\s*(true|enabled)","Review release artifact metadata and remove sensitive diagnostics."),
            rule("BIN-003","MEDIUM","Potentially unsafe native loading path","(?i)(System\\.loadLibrary|dlopen)\\s*\\(","Validate library provenance, ABI and loading path.")
        ),"binary metadata, import tables, hashes and user-supplied disassembly reports"),
        Module("digital-forensics-incident-response", listOf(
            rule("DFIR-001","HIGH","Evidence integrity hash missing","(?i)(evidence|artifact|disk_image).{0,80}(hash|sha-256)\\s*[:=]\\s*(missing|none|unknown)","Hash evidence at acquisition and verify before/after analysis."),
            rule("DFIR-002","HIGH","Evidence chain-of-custody gap marker","(?i)(custody|acquired_by|acquired_at)\\s*[:=]\\s*(missing|unknown|none)","Record custodian, acquisition time, method and every transfer."),
            rule("DFIR-003","MEDIUM","Timestamp lacks timezone marker","(?i)(timestamp|event_time)\\s*[:=]\\s*20[0-9]{2}-[0-9]{2}-[0-9]{2}T[0-9:.-]+(?!Z|[+-][0-9]{2})","Normalize timelines to UTC while preserving original timestamps.")
        ),"read-only evidence manifests, event logs and incident timelines"),
        Module("soc-operations-threat-hunting", listOf(
            rule("SOC-001","HIGH","Detection rule has no severity or disposition","(?i)(sigma|detection_rule).{0,100}(level|severity)\\s*[:=]\\s*(null|missing|none)","Assign severity, rationale and triage guidance."),
            rule("SOC-002","MEDIUM","Detection rule is excessively broad","(?i)(condition|query)\\s*[:=]\\s*(all|true|\\*)","Constrain detections with meaningful fields and test false positives."),
            rule("SOC-003","MEDIUM","Log source retention or collection disabled","(?i)(log_collection|retention)\\s*[:=]\\s*(false|0|disabled)","Enable required telemetry and document retention.")
        ),"SIEM exports, Sigma/YARA rule text and normalized logs"),
        Module("red-team-purple-team-operations", listOf(
            rule("TEAM-001","HIGH","Rules of engagement lack written authorization marker","(?i)(authorization|written_approval)\\s*[:=]\\s*(missing|false|none)","Obtain signed authorization, scope, window and emergency contacts."),
            rule("TEAM-002","HIGH","Assessment scope is unbounded","(?i)(scope|targets)\\s*[:=]\\s*(any|all|\\*|unrestricted)","Define explicit assets, excluded systems, methods and rate limits."),
            rule("TEAM-003","MEDIUM","No stop condition or rollback plan","(?i)(stop_condition|rollback_plan)\\s*[:=]\\s*(missing|none|false)","Define abort triggers, rollback and incident escalation before testing.")
        ),"rules-of-engagement documents, tabletop plans and purple-team evidence"),
        Module("api-security-advanced-web-exploitation", listOf(
            rule("API-001","HIGH","Potential object identifier endpoint lacks authz marker","(?i)(/users?/\\{?(id|userId)|/orders?/\\{?(id|orderId))","Add server-side object-level authorization tests for every identifier."),
            rule("API-002","HIGH","Wildcard CORS policy marker","(?i)(Access-Control-Allow-Origin|allow_origins)\\s*[:=]\\s*['\"]?\\*","Restrict origins and credentials policy to trusted clients."),
            rule("API-003","MEDIUM","Rate limiting absent or disabled marker","(?i)(rate_limit|throttle)\\s*[:=]\\s*(false|disabled|none)","Apply per-identity and per-resource quotas.")
        ),"OpenAPI specs, route definitions and local authorization fixtures"),
        Module("container-kubernetes-security", listOf(
            rule("K8S-001","HIGH","Privileged container configured","(?i)privileged\\s*:\\s*true","Remove privileged mode and apply least-privilege securityContext."),
            rule("K8S-002","HIGH","Container running as root","(?i)(runAsUser\\s*:\\s*0|runAsNonRoot\\s*:\\s*false)","Use a non-root UID and read-only root filesystem."),
            rule("K8S-003","MEDIUM","Mutable image tag used","(?i)image\\s*:\\s*[^\\s]+:(latest|stable)\\b","Pin images by immutable digest and scan the SBOM.")
        ),"Dockerfiles, Kubernetes YAML, image SBOM and RBAC manifests"),
        Module("advanced-malware-analysis", listOf(
            rule("MAL-001","HIGH","Autorun or persistence configuration marker in sample report","(?i)(RunOnce|CurrentVersion\\\\Run|StartupFolder|scheduled_task_persistence)","Treat as suspicious persistence evidence; quarantine and investigate offline."),
            rule("MAL-002","HIGH","Credential access behavior marker in static report","(?i)(credential_dump|lsass_access|browser_password_store)","Isolate the sample and investigate affected credential stores defensively."),
            rule("MAL-003","MEDIUM","Packed or obfuscated sample indicator","(?i)(packer|entropy)\\s*[:=]\\s*(present|high|packed)","Perform static triage and submit only to an approved isolated sandbox.")
        ),"quarantined sample metadata, static scan reports and indicators; never executes samples"),
        Module("secure-code-review", listOf(
            rule("CODE-001","HIGH","Embedded secret-like assignment","(?i)(api[_-]?key|secret|password|token)\\s*[:=]\\s*['\"][A-Za-z0-9_./+=-]{12,}['\"]","Remove from source, rotate the secret and use a secure secret store."),
            rule("CODE-002","HIGH","Untrusted input reaches process or query sink","(?i)(userInput|request\\.getParameter).{0,100}(exec\\s*\\(|rawQuery|execSQL)","Validate and encode by context; avoid shell and SQL string composition."),
            rule("CODE-003","MEDIUM","TLS validation bypass pattern","(?i)(trustAll|HostnameVerifier\\s*\\{\\s*_,\\s*_\\s*->\\s*true)","Enforce platform trust validation and hostname checks.")
        ),"source files, build manifests and dependency metadata"),
        Module("hardware-firmware-security", listOf(
            rule("HW-001","HIGH","Firmware signature verification disabled","(?i)(verify_signature|secure_boot)\\s*[:=]\\s*(false|disabled|off)","Enable secure boot and mandatory signed firmware verification."),
            rule("HW-002","HIGH","Production debug port left unlocked","(?i)(debug_lock|jtag_lock|swd_lock)\\s*[:=]\\s*(false|disabled|unlocked)","Lock debug access in production and protect lifecycle transitions."),
            rule("HW-003","MEDIUM","Firmware version rollback protection disabled","(?i)(anti_rollback|rollback_protection)\\s*[:=]\\s*(false|disabled)","Enforce monotonic versioning and signed rollback policy.")
        ),"firmware manifests, hardware security configuration and supplier reports"),
        Module("professional-penetration-testing", listOf(
            rule("PT-001","HIGH","No explicit written scope/authorization","(?i)(authorization|written_scope)\\s*[:=]\\s*(missing|false|none)","Require written permission, target ownership and permitted methods."),
            rule("PT-002","HIGH","No defined test window or excluded assets","(?i)(test_window|excluded_assets)\\s*[:=]\\s*(missing|none|unknown)","Define schedule, exclusions, rate limits and emergency contacts."),
            rule("PT-003","MEDIUM","Finding lacks reproducible evidence or remediation","(?i)(evidence|remediation)\\s*[:=]\\s*(missing|none|unknown)","Record minimal reproducible evidence, impact and actionable remediation.")
        ),"scope documents, passive assessment records and finding reports")
    )

    fun supportedModuleIds(): Set<String> = modules.map { it.id }.toSet()

    fun analyze(moduleId: String, input: String): Analysis {
        require(moduleId in supportedModuleIds()) { "Unsupported security module: $moduleId" }
        require(input.isNotBlank()) { "Provide a non-empty text artifact to analyze." }
        require(input.length <= MAX_INPUT_CHARS) { "Input exceeds the 64 KiB mobile analysis limit." }
        val module = modules.first { it.id == moduleId }
        val lines = input.lineSequence().take(MAX_LINES).toList()
        val findings = mutableListOf<Finding>()
        lines.forEachIndexed { index, line ->
            module.rules.forEach { rule ->
                if (rule.pattern.containsMatchIn(line)) {
                    findings += Finding(
                        rule.id, rule.severity, rule.title,
                        "line ${index + 1}: " + line.trim().take(MAX_EVIDENCE_CHARS),
                        rule.remediation
                    )
                }
            }
        }
        return Analysis(
            moduleId = module.id,
            status = if (findings.isEmpty()) "NO_MATCHING_RULES" else "FINDINGS",
            findings = findings.distinctBy { it.ruleId to it.evidence }.take(MAX_FINDINGS),
            inspectedLines = lines.size,
            limitations = "Offline static text review only. This module does not exploit, scan, execute, connect to, or modify targets. No match is not proof of security. Expected artifacts: ${module.artifactHint}."
        )
    }

    /**
     * Runs every registered defensive rule pack against one supplied artifact.
     * This is triage, not a security certification.
     */
    fun analyzeAll(input: String): List<Analysis> {
        require(input.isNotBlank()) { "Provide a non-empty text artifact to analyze." }
        require(input.length <= MAX_INPUT_CHARS) { "Input exceeds the 64 KiB mobile analysis limit." }
        return modules.map { module -> analyze(module.id, input) }
    }

    fun renderBatch(analyses: List<Analysis>): String {
        require(analyses.isNotEmpty()) { "Batch analysis requires at least one module result." }
        require(analyses.size <= modules.size) { "Batch exceeds the registered module count." }
        val unique = analyses.distinctBy { it.moduleId }
        require(unique.size == analyses.size && unique.all { it.moduleId in supportedModuleIds() }) {
            "Batch contains duplicate or unsupported module results."
        }
        val findingCount = analyses.sumOf { it.findings.size }
        return buildString {
            appendLine("DEADSHOT DARK SECURITY BATCH TRIAGE")
            appendLine("MODULES_RUN: ${analyses.size}")
            appendLine("MODULES_WITH_FINDINGS: ${analyses.count { it.findings.isNotEmpty() }}")
            appendLine("TOTAL_FINDINGS: $findingCount")
            analyses.forEach { analysis ->
                appendLine()
                append(render(analysis))
            }
            appendLine()
            append("BATCH_LIMITATIONS: Offline static text triage only. Findings require human validation; no-match is not proof of security. No target was contacted or modified.")
        }
    }

    fun render(analysis: Analysis): String = buildString {
        appendLine("DEADSHOT DARK SECURITY MODULE: ${analysis.moduleId}")
        appendLine("STATUS: ${analysis.status}")
        appendLine("LINES_INSPECTED: ${analysis.inspectedLines}")
        appendLine("FINDINGS: ${analysis.findings.size}")
        analysis.findings.forEach { finding ->
            appendLine("[${finding.severity}] ${finding.ruleId} — ${finding.title}")
            appendLine("Evidence: ${finding.evidence}")
            appendLine("Remediation: ${finding.remediation}")
        }
        append("LIMITATIONS: ${analysis.limitations}")
    }

    private const val MAX_INPUT_CHARS = 64 * 1024
    private const val MAX_LINES = 2_000
    private const val MAX_EVIDENCE_CHARS = 240
    private const val MAX_FINDINGS = 100
}
