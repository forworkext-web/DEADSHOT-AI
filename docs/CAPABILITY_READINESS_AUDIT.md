# DEADSHOT AI — Capability Readiness Audit

**Target:** `feature/eight-phase-android-execution-2026-12-28` / PR #75  
**Evidence boundary:** repository source and latest available CI evidence. Source presence is not equivalent to live API, account or physical-device acceptance.

## Current source inventory

- 15 `SuperpowerId` engines are registered in `SuperpowerEngineHub`.
- 23 professional skill profiles are defined.
- 15 Superpower adapters are registered in the host SkillRegistry.
- The Universal Workflow Bridge is wired to `McpWorkflowToolConnector`, the encrypted MCP server registry and Streamable HTTP client.
- Qwen3-1.7B Q4_K_M is the only local conversational Master Brain. Gemini and DeepSeek are optional cloud providers.
- CONFIDENTIAL requests and tool results are local-only. PERSONAL data may use a verified cloud provider under routing policy.
- Screen sharing uses changed-frame detection, local Bengali/English OCR and local Qwen text reasoning. No frame/OCR is uploaded through the screen-share feature.

## Eight-phase status

| Phase | Source status | Remaining acceptance |
|---|---|---|
| 1. Fast Decision Engine | Deterministic intent/risk classification and local-first routing are present. | Exact-head tests and latency measurement. |
| 2. Unified Action Execution Controller | Serialized task execution, cancellation and host approvals are wired. | Android UI/accessibility device acceptance. |
| 3. Proof-based Execution and Recovery | Task-bound proof verification, checkpoints and recovery receipts are present. Proof references are scheme-allowlisted. | Real browser/device workflows and process-death recovery. |
| 4. Android Browser and Web Automation | WebView session and proof-backed navigation/action skills are registered. | Real-site compatibility, redirect/DNS edge cases and Android 11 acceptance. |
| 5. Universal MCP and Skill Ecosystem | Encrypted MCP settings, Streamable HTTP discovery/execution, schema validation and Workflow Bridge connector are wired. | Owner-configured MCP server, live tools/list handshake and remote action acceptance. |
| 6. Voice and Changed-frame Screen Intelligence | Offline ASR/wake-word/TTS foundations and changed-frame local OCR are present. | HOT 11S voice, MediaProjection lifecycle, thermal and latency acceptance. Non-text screen recognition is not implemented. |
| 7. Performance, Privacy and Reliability | Local-first routing, Gemini/DeepSeek adapters, CONFIDENTIAL-local gates, bounded payloads and cancellation are present. | Exact-head CI, live provider keys/quotas and physical-device resource tests. |
| 8. Superpowers and Creator Features | 15 engines, 23 professional profiles and Creator pipeline foundations are present. | Creator delivery/rights pipelines and authoritative 42-item blueprint reconciliation remain incomplete. |

## Provider and data policy

- Qwen3-1.7B Q4_K_M is the sole local conversational model.
- Gemini and DeepSeek-V4.1 Flash are optional cloud-only providers; each requires a saved key and successful live verification before routing.
- DeepSeek-V4.1 Flash supports reasoning, built-in web search/URL reading, source citations, explicit JPEG vision, bounded same-session multi-turn server_tool_calls restoration, and Files API parsing for PDF/Office/Excel/ebooks. File uploads require an owner opt-in, are capped at 16 MiB and expire remotely after 24 hours. Document requests receive an extended 420-second provider/450-second UI window. Explicit image/document transfers are classified PERSONAL; CONFIDENTIAL data is blocked. Successful document parsing is billed per page; each chat reference consumes input tokens. Remote parsing may continue after cancellation.
- AUTO is local-first. Images are never uploaded automatically; image and document cloud transfers require explicit owner selection and CLOUD_ONLY routing.
- CONFIDENTIAL content is never sent to cloud models or remote MCP connectors.
- PERSONAL content can use a verified cloud provider under routing policy. Remote MCP actions are additionally approval-gated.
- Screen sharing is deliberately local-only. The retired background Gemini Vision analyzer is not part of the active runtime. The screen adapter does not recognize non-text icons, objects, colours or layouts.

## Engine limitations and external dependencies

- Workflow Bridge readiness follows the presence of configured MCP servers. Each invocation performs live tools/list discovery and JSON Schema validation before calling the selected tool. Every remote call requires exact owner approval.
- Controlled Self-Evolution remains disabled until a trusted code-change applier and independent gate verifier are wired.
- Coding Engineer does not yet provide a complete autonomous patch-generation, independent verification and completed repair-PR lifecycle.
- Creator workflows still need complete licensed audio evidence, final documentary/Shorts delivery, export acceptance and full external account tests.
- YouTube OAuth client setup, real-account acceptance and resumable upload recovery remain external release gates.
- The approved 42-Superpower source list is not fully present in current repository evidence. Entries 1–27 cannot be reconstructed without an authoritative list; do not invent names or mark them implemented.

## Release blockers

1. Latest exact-head CI and Android debug APK build/test pass.
2. Live Gemini/DeepSeek key verification and quota tests.
3. Live MCP server configuration and tools/list acceptance.
4. Infinix HOT 11S / Android 11 tests for model load, voice, MediaProjection, Accessibility, browser, codecs, memory, battery, thermal, process death and WorkManager recovery.
5. YouTube OAuth client and real-account acceptance.
6. Production signing identity and install-over-existing upgrade validation.
7. Creator output rights evidence and owner-approved final export.
8. Authoritative 42-Superpower entries 1–27.

**Release status:** not production-ready until these external and CI gates pass. No APK success or physical-device acceptance is claimed here.
