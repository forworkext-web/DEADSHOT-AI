# DEADSHOT AI — Runtime and Integration Status

**Candidate:** `feature/eight-phase-android-execution-2026-12-28` / PR #75  
**Release status:** source implementation under validation; not production-ready.

## Local brain and providers

Qwen3-1.7B Q4_K_M remains the sole local conversational Master Brain. AUTO is local-first. Gemini and DeepSeek-V4.1 Flash are optional cloud providers and require successful live key verification before use. CONFIDENTIAL requests remain local-only. PERSONAL data may use a verified provider according to routing policy. Images and documents require explicit owner opt-in and CLOUD_ONLY routing and are classified PERSONAL; CONFIDENTIAL data remains blocked. Successful document parsing is billed per page and chat references consume input tokens; remote parsing may continue after cancellation.

DeepSeek uses the OpenAI-compatible Chat Completions endpoint and supports streaming, reasoning-delta filtering, JPEG image payloads, built-in public web search/URL-reading tools, source citation extraction, bounded in-memory multi-turn restoration of assistant server_tool_calls signatures (four prior turns per active session), explicit Files API parsing for PDF/Office/Excel/ebooks (16 MiB mobile cap; 24-hour remote expiry), bounded responses, retry and cancellation. Document requests receive a 420-second provider window and up to 450 seconds at the UI boundary to accommodate upload and remote parsing. Successful document parsing is billed per page and chat references consume input tokens. Session switch or process restart clears opaque server signatures; transcript source URLs remain available for re-reading. No user API key or quota is assumed.

## Execution, proof and recovery

TaskOrchestrator routes actions through the serialized ActionExecutionController. Owner approvals are bound to exact task/action IDs. Side-effecting actions require host proof from an allowlisted evidence scheme; model-generated prose cannot prove an action. Cancellation propagates through provider and tool execution.

## Browser and MCP

Browser automation is exposed through the registered WebView session and proof-aware skills. UI-changing actions require exact owner approval and verified browser state.

MCP server settings use encrypted bearer-token storage. The Streamable HTTP client performs live initialization and tools/list discovery, bounded JSON-RPC requests, DNS-resolved public-address checks and per-call schema validation. The registered `McpWorkflowToolConnector` exposes configured MCP servers through the Workflow Bridge. Every remote call requires exact owner approval. CONFIDENTIAL data is blocked from remote MCP connectors.

## Voice and screen sharing

Offline Whisper/wake-word ASR and Android platform TTS are the active foundations. Android SpeechRecognizer is a foreground fallback when local ASR is unavailable; platform online-processing behavior may apply. Bengali offline TTS depends on an installed offline Bengali system voice.

Screen sharing requires Android MediaProjection and a visible foreground service. A difference-hash detector forwards changed frames to local Bengali/English OCR. The Multimodal Superpower reads only the latest fresh frame using on-device OCR and local Qwen text reasoning. Raw frames and OCR text are never sent to Gemini, DeepSeek, MCP or another cloud provider. The adapter does not identify non-text icons, objects, colours or layouts. The retired background Gemini Vision analyzer is absent from the active runtime.

## Self-evolution and creator workflows

Controlled Self-Evolution remains disabled until a trusted CodeChangeApplier and independent CodeChangeGateVerifier are connected. Coding Engineer has worker dispatch/monitoring foundations but not a complete Qwen-driven repair, independent verification and completed PR lifecycle.

Creator pipeline foundations include research intake, evidence ledger, documentary planning, narration, timelines, procedural animation, preview rendering, thumbnails, QA, packaging and Shorts review batches. Full rights-evidence acquisition, final delivery and owner-approved exports remain incomplete. YouTube OAuth and real-account upload acceptance remain external gates.

## Release acceptance

Exact-head CI, debug APK build, live provider verification, owner-configured MCP server tests and Infinix HOT 11S / Android 11 acceptance remain required. A successful source compile alone does not prove device performance, MediaProjection lifecycle, Accessibility, voice, thermal, memory or process-death recovery. A debug APK is not a production-signed release.
