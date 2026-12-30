# DEADSHOT AI

DEADSHOT AI is one Android-first AI assistant with one local Master Brain. All specialist, research, phone-control, coding and documentary-production capabilities are backend tools invoked through natural-language chat.

## Product interface contract

The ordinary user-facing experience keeps three primary destinations:
- **Chat** — the single assistant surface and entry point for every capability.
- **Chat History** — resume, inspect and manage conversations and saved workflows.
- **Settings** — model/provider, voice, character-mode, privacy and device controls.

The AI Orb is visual feedback only. Tapping it triggers animation and never opens a screen, menu or panel; the separate Talk control starts voice input.

Specialist agents, skills and documentary-production workflows remain backend implementation details invoked through Chat or voice. There is no Content Studio screen or separate production destination.
## Architecture

- **Only local Master Brain:** Qwen3-1.7B Q4_K_M through the pinned llama.cpp Android runtime. No retired model or alternate local fallback is permitted.
- **Supplementary online providers:** Gemini and DeepSeek are optional and owner-keyed. AUTO tries Qwen3-1.7B first; after a live provider test, a cloud provider may be used for PUBLIC and PERSONAL requests when permitted by modality and routing policy. CONFIDENTIAL requests are strictly local-only. LOCAL_ONLY explicitly keeps a request on-device. DeepSeek-V4.1 Flash supports owner-approved JPEG vision input, built-in public web search/URL reading, source citation extraction, bounded same-session multi-turn server_tool_calls restoration, and explicit Files API parsing for PDF, Word, PowerPoint, Excel and ebooks (16 MiB mobile cap; 24-hour remote expiry; extended 420-second provider/450-second UI window). Explicit image/document transfers are classified PERSONAL (CONFIDENTIAL is blocked). Successful document parsing is billed per page and chat references consume input tokens; remote parsing may continue after client cancellation. Images default to local OCR; a separate checkbox is required for DeepSeek Vision upload. The retired background Gemini Vision analyzer is not part of the active screen-share pipeline. Cloud image requests require explicit CLOUD_ONLY routing; screen-share frames remain local-only. API keys are encrypted with Android Keystore and never embedded in the APK. Neither cloud provider replaces the local Master Brain.
- **Tool execution:** the Android host owns the allowlisted SkillRegistry. The model can request only registered tools. The host validates tool ID, readiness, input bounds, privacy, action risk and approval before execution. The Universal Workflow Bridge is backed by the registered `McpWorkflowToolConnector` and configured Streamable HTTP MCP registry; tools are rediscovered and JSON Schema is revalidated before every invocation; browser and MCP requests reject DNS answers resolving to private or special-purpose addresses, and every remote call requires exact owner approval.
- **Private data:** conversations, project state and media are stored in app-private storage; API keys and secrets are encrypted with Android Keystore. A verified Gemini or DeepSeek provider can process eligible PERSONAL text under AUTO/CLOUD_ONLY routing; CONFIDENTIAL content is never sent to cloud providers. LOCAL_ONLY stays on-device. Public-source research connectors remain limited to PUBLIC-classified requests. For PUBLIC requests, remote synthesis receives results only from explicitly public-source skills; local-file and connected-account tool results stay on-device.
- **Voice input:** Offline Whisper Tiny remains the primary ASR path. Android SpeechRecognizer is an automatic foreground Talk fallback when local transcription is unavailable or fails; Android/system online-processing behavior may apply. Wake-word listening remains a separate owner-enabled foreground service.
- **Chat interaction:** Qwen3, Gemini and DeepSeek responses stream text deltas into the live chat bubble; the owner can edit the latest text message, regenerate the last answer, or stop the active request. Markdown rendering and a keyboard-aware composer are included.
- **Voice output:** OpenUltron-style Android TextToSpeech uses an installed offline system voice, with language/voice selection, interrupt/stop and per-character prosody. Tiny-Swara and Mithi Tiny plus their model loaders, inference adapters, assets and CI bundlers are retired; no separate TTS model download is needed.
- **Screen-share analysis:** the owner starts Android MediaProjection using the system permission prompt; Bengali/English OCR runs locally first. A changed-frame detector forwards only meaningful changes to local Bengali/English OCR and local Qwen text reasoning. Raw frames and OCR text are never sent to Gemini, DeepSeek or another cloud provider. The adapter reads visible text only and does not identify non-text icons, objects or colours.
- **Phone pilot:** Owner-requested foreground screen reading, Back/Home/Recents/Notifications/Quick Settings, bounded scroll, media volume and battery status use the Android device skill. Exact-label taps and text entry into one already-focused, empty, non-sensitive field require a separate owner approval for each action and visible-state verification. Text is never auto-submitted; a Send tap is a separate approval. Coordinate taps, background scraping, passwords/OTP, financial apps, payments, purchases and destructive actions are blocked.
- **Background work:** WorkManager checkpoints long jobs. Android/OEM scheduling, force-stop, Doze and low-memory behavior remain best-effort and require device validation.
- **Target:** Android 11+, arm64-v8a, no root; physical acceptance target is Infinix HOT 11S class hardware.

## Online text and vision provider setup

DeepSeek uses the official OpenAI-compatible `https://api.deepseek.com/chat/completions` endpoint with `deepseek-flash` by default. A key is not eligible for routing until a real cloud-only probe succeeds. The adapter enables reasoning, high-level provider safety checks, built-in public web search/URL reading, streaming, citation/source extraction, compressed JPEG vision input, and explicit Files API uploads for PDF/Office/Excel/ebooks. AUTO remains local-first and never uploads images; image requests require an explicit CLOUD_ONLY route. Screen-share analysis stays local OCR-only. PUBLIC and eligible PERSONAL routing is subject to the same confidentiality rules as other cloud providers; CONFIDENTIAL data is never transmitted.

## Implemented foundations (not equivalent to release acceptance)

- Local Qwen3 chat/provider routing with per-provider deadlines and cancellation-aware failover, encrypted history/project-memory foundations and a host-controlled tool bridge.
- Offline Whisper-first voice input with automatic foreground Android SpeechRecognizer fallback when local ASR is unavailable; native Bengali/English wake-command parsing for supported phone actions.
- Read-only GitHub repository inspection, Gradle dependency inventory and security-audit foundations.
- Scholarly metadata intake from Crossref/Europe PMC into a pending-evidence ledger; this is not general-web claim verification.
- Creator timeline materialization, procedural motion, trusted imported-asset references, bounded image/video decoding, H.264/AAC owner-review previews and independent MP4 QA foundations.
- Android platform TTS narration, narration-only PCM mixing, procedural thumbnail PNG output and project-history foundations.
- Sequential three-Short review workflows for Cosmic Lens, including vertical timelines, narration masters, review previews and metadata/thumbnail foundations.
- YouTube OAuth/Data API/Analytics API foundations with owner-approval gates; live account acceptance is still required.
- Coding Engineer isolated-worker and bounded repair-loop foundations; in-app Qwen-to-worker dispatch and end-to-end live acceptance remain separate gates.

## Known release blockers

- Full 42-Superpower source-of-truth reconciliation and executable integration audit. Do not count text-only specialist profiles as production engines.
- General-web claim-level verification, licensed music/ambience/SFX sourcing, multitrack mastering and rights-complete export.
- Fully autonomous documentary rendering and final delivery acceptance: one documentary, exactly three Shorts, validated thumbnails and metadata/references.
- Complete YouTube OAuth, resumable upload/recovery, analytics and approval-based comment workflow against an owner-authorized account.
- Complete app-to-isolated-worker Coding Engineer dispatch, adversarial security testing and rollback acceptance.
- Physical Infinix HOT 11S / Android 11 validation, release signing and install-over-existing acceptance.

## Speech runtime

Sherpa-ONNX remains only for offline speech recognition and wake-word components. Text-to-speech uses Android's installed platform engine; DEADSHOT does not bundle a second TTS model or a separate ONNX TTS runtime.

## Verification and release policy

A CI result applies only to the exact commit SHA shown in that run. Source integration, unit tests, APK assembly, release signing, installation and physical-device acceptance are separate milestones. Do not describe a debug APK as a production-signed release or claim device acceptance without an actual Infinix HOT 11S test.

Keep `main`, historical source snapshots, backups, tags and user data intact. Work on reviewable branches and draft PRs. Never merge, publish publicly, upload to a real channel, alter production accounts or perform destructive operations without the required owner approval.
