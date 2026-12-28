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
- **Supplementary online provider:** Gemini is optional and user-keyed. AUTO tries Qwen3-1.7B first; after a verified Gemini connection it may fall back for PUBLIC, PERSONAL and CONFIDENTIAL requests when local inference cannot complete. A saved and verified Gemini API key enables sensitive-context cloud routing without a second per-request consent gate; LOCAL_ONLY explicitly keeps a request on-device. The Settings screen discloses this behavior. Do not submit passwords, API tokens or credentials unless you deliberately intend to send them to the configured cloud provider. Gemini never becomes the default assistant brain.
- **Tool execution:** the Android host owns the allowlisted SkillRegistry. The model can request only registered tools. The host validates tool ID, readiness, input bounds, privacy, action risk and approval before execution.
- **Private data:** conversations, project state and media are stored in app-private storage; API keys and secrets are encrypted with Android Keystore. A configured Gemini provider can process request content, including PERSONAL/CONFIDENTIAL text, under AUTO/CLOUD_ONLY routing; LOCAL_ONLY stays on-device. Public-source research connectors remain limited to PUBLIC-classified requests. For PUBLIC requests, remote synthesis receives results only from explicitly public-source skills; local-file and connected-account tool results stay on-device.
- **Voice input:** Offline Whisper Tiny remains the primary ASR path. Android SpeechRecognizer is an automatic foreground Talk fallback when local transcription is unavailable or fails; Android/system online-processing behavior may apply. Wake-word listening remains a separate owner-enabled foreground service.
- **Chat interaction:** Qwen3 and Gemini responses stream text deltas into the live chat bubble; the owner can edit the latest text message, regenerate the last answer, or stop the active request. Markdown rendering and a keyboard-aware composer are included.
- **Voice output:** OpenUltron-style Android TextToSpeech uses an installed offline system voice, with language/voice selection, interrupt/stop and per-character prosody. Tiny-Swara and Mithi Tiny plus their model loaders, inference adapters, assets and CI bundlers are retired; no separate TTS model download is needed.
- **Screen-share analysis:** the owner starts Android MediaProjection using the system permission prompt. A 64-bit change detector gates bounded frames; a latest-frame-wins coordinator runs Bengali/English OCR locally and wipes frame buffers. Voice screen questions use completed OCR with LOCAL_ONLY Qwen reasoning. The former background Gemini Vision screen-share analyzer is removed; no screen frame or OCR text is sent to a cloud provider.
- **Phone pilot:** Owner-requested foreground screen reading, Back/Home/Recents/Notifications/Quick Settings, bounded scroll, media volume and battery status use the Android device skill. Exact-label taps and text entry into one already-focused, empty, non-sensitive field require a separate owner approval for each action and visible-state verification. Text is never auto-submitted; a Send tap is a separate approval. Coordinate taps, background scraping, passwords/OTP, financial apps, payments, purchases and destructive actions are blocked.
- **Background work:** WorkManager checkpoints long jobs. Android/OEM scheduling, force-stop, Doze and low-memory behavior remain best-effort and require device validation.
- **Target:** Android 11+, arm64-v8a, no root; physical acceptance target is Infinix HOT 11S class hardware.

## Implemented foundations (not equivalent to release acceptance)

- Local Qwen3 chat/provider routing with per-provider deadlines and cancellation-aware failover, encrypted history/project-memory foundations and a host-controlled tool bridge.
- Offline Whisper-first voice input with automatic foreground Android SpeechRecognizer fallback when local ASR is unavailable; native Bengali/English wake-command parsing for supported phone actions.
- Fast deterministic voice routing for stop/pause/resume and explicit registered-skill invocation; a unified host action controller serializes foreground UI work, supports cancellation and verifies host-provided action receipts.
- Android HTTPS WebView automation with exact visible-label actions, sensitive-control blocking, no form submission and changed-page verification.
- Universal MCP Streamable HTTP client with encrypted endpoint credentials, bounded JSON-RPC, tool/resource/prompt discovery, input-schema validation and per-invocation owner approval.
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
