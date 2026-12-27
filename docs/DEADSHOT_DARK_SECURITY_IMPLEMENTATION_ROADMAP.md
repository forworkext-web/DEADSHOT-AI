# DEADSHOT AI — Dark Security Capability Implementation Roadmap

**Status:** Research-backed implementation specification; not a claim that all engines are already executable.  
**Branch:** `fix/adaptive-dual-brain-runtime-2026-12-27`  
**Scope:** All seven supplied dossier sections and all 19 explicitly named training modules.  
**Product UI:** Chat / History / Settings only. All capabilities are invoked from Chat by text or voice.  
**Architecture rule:** Dual-Brain (Gemini + Qwen provider routing) remains separate from Dual Character (Normal / Dark personality and specialist layer). One shared Master Brain; Dark mode does not create or select another brain.

## 1. Research baseline

The implementation should be aligned to:
- OWASP Top 10 for LLM Applications (2025): prompt injection, insecure output handling, sensitive information disclosure, insecure plugin design and excessive agency.
- OWASP API Security Top 10 (2023): especially object-level authorization, broken authentication, property/function authorization, unrestricted resource consumption and SSRF.
- OWASP IoT guidance: weak credentials, insecure network services and insecure ecosystem interfaces.
- NIST SP 800-61 Rev. 3 (April 2025): incident response integrated with CSF 2.0 risk management.
- MITRE ATT&CK: Enterprise, Mobile and ICS knowledge bases for threat modelling and detection mapping.

These references are design inputs, not proof that DEADSHOT implements a scanner. Every result must state what was actually inspected and what was not.

## 2. Seven dossier workstreams

| Dossier | Required product capability | First implementation boundary |
|---|---|---|
| 001 Stark domains | One defensive security workbench spanning AI, IoT, wireless, cloud, API and hardware | Shared typed capability registry; domain adapters remain separate |
| 002 Inside JARVIS | AI threat model, prompt-injection regression, data-boundary tests, tool permission and output validation | Test the actual host tool boundary; never rely on prompt text as authorization |
| 003 Connected Lab | Device/firmware inventory, configuration review, provenance and secure-update checks | Offline metadata and user-supplied reports first; no arbitrary radio or hardware probing |
| 004 Stark Industries | Enterprise identity, network-zone, cloud and configuration posture review | Read-only exports and explicit cloud connectors; no live domain actions by default |
| 005 Hidden Communication/API | OpenAPI review, endpoint inventory, authz matrix, BOLA/BFLA/SSRF regression cases | Local fixtures by default; approved staging target only after scope and approval |
| 006 Defence System | SOC triage, ATT&CK mapping, log correlation, evidence timeline, incident report | Import logs read-only, preserve hashes and chain-of-custody |
| 007 Master Hacking Training | 19 named modules with curriculum, safe labs, working defensive adapters and test evidence | Each module receives an independent readiness state; text-only learning is not engine completion |

## 3. Shared execution architecture

1. **Chat intent parser** classifies the request and asks for missing target/scope only when required.
2. **Authorization and scope gate** binds owner, asset, permitted methods, time window and expiry. A model cannot grant or expand scope.
3. **Capability registry** resolves only installed and enabled adapters. Unknown IDs fail closed.
4. **Policy engine** classifies passive/read-only, active testing, data export and consequential remediation.
5. **Execution host** runs bounded Android-safe local analysis or an explicitly approved remote job. No arbitrary shell or repository build execution in the Android app.
6. **Evidence collector** records input hashes, tool/version, timestamps, target scope, findings and limitations.
7. **Independent verifier** checks result structure and evidence references; it does not rubber-stamp model claims.
8. **Mission store** persists status, checkpoint, cancel/retry and final report in History.
9. **Approval broker** requires explicit owner confirmation for active tests, writes, exports and external actions.

All adapters use typed requests/results, strict input bounds, timeouts, cancellation, rate limits, output sanitization and append-only audit receipts.

## 4. Engine delivery order

### Phase A — harden the platform
- Formalize the capability contract and authorization receipt.
- Add prompt-injection and tool-boundary tests around the real registry and action dispatcher.
- Add audit receipts, evidence hashes, cancellation and bounded output to every existing bridge.
- Verify the four existing bridge actions: fixed Android diagnostics, OSV dependency audit, public GitHub repository audit and exact-SHA engineering status.

### Phase B — deterministic offline engines
- Android APK/manifest and source static review.
- Secure code review and dependency/SBOM audit.
- OpenAPI schema linting and local authorization fixtures.
- Firmware and container manifest metadata review.
- Cryptographic configuration review using synthetic test vectors.
- Forensic evidence intake, hash verification and timeline normalization.
- Log normalization, Sigma/YARA rule linting and ATT&CK mapping.

### Phase C — controlled connectors
- Cloud IAM/config read-only connectors.
- Enterprise/AD exported-policy analysis.
- Approved staging API test adapter.
- Authorized wireless/IoT lab import and test adapter.
- External malware sandbox handoff, never in-process execution.

### Phase D — 19-module acceptance
For each module: implementation, integration, unit tests, negative authorization tests, evidence test, CI verification and device/runtime test where applicable. A module remains `RESEARCHED_SPEC_ONLY` or `BLOCKED` until all required gates pass.

## 5. Module-level acceptance

The machine-readable source of truth is `config/dark_security_module_registry.json`. It lists all 19 names, domains, engine requirements, execution guardrails and acceptance criteria. Do not add invented module names to reach the dossier's “35+” roadmap; only 19 core modules were explicitly named.

## 6. Existing code versus missing implementation

At the latest inspected PR #60 head:
- The dossier document and Dark-mode context injection exist.
- Regression assertions verify that Dark council prompts receive dossier context.
- Four host bridge capabilities are present: fixed read-only Android diagnostics, OSV dependency audit, public GitHub repository audit and exact-SHA Coding Engineer status.
- The other named tools in the dossier (for example Wireshark, Splunk, Sentinel, Volatility, Sysmon, YARA, binwalk and Ghidra) are not thereby installed or callable in the Android app.
- A curriculum entry, prompt, agent role or workflow plan is not an executable engine.

## 7. Release gates

A workstream can be marked **DEVICE_VERIFIED** only after:
- Android build and unit/instrumentation tests pass for the exact commit.
- The APK is installed and tested on the target device.
- No-root, permission, memory, thermal, battery and cancellation behavior are checked.
- The owner sees the exact scope and approves any active/high-impact action.
- Findings contain reproducible evidence and clear limitations.

The current PR's CI must finish before its code is called CI-verified. Physical phone testing is a separate gate. Do not merge this draft PR or claim a production-ready security suite merely because this specification has been committed.

## 8. Primary references

- OWASP LLM Top 10: https://owasp.org/projects/top-10-for-large-language-model-applications/
- OWASP API Security Top 10: https://owasp.org/www-project-api-security/
- OWASP API1:2023 BOLA: https://api-security.owasp.org/editions/2023/en/0xa1-broken-object-level-authorization/
- OWASP Internet of Things: https://owasp.org/www-project-internet-of-things/
- NIST SP 800-61 Rev. 3: https://csrc.nist.gov/pubs/sp/800/61/r3/final
- MITRE ATT&CK: https://attack.mitre.org/

---
**Truthfulness rule:** Only mark an engine integrated after a real host adapter exists; only mark it tested after tests execute; only mark it device-verified after physical-device acceptance.
