# DEADSHOT AI

DEADSHOT AI is one Android-first AI assistant with one local Master Brain. All specialist, research, phone-control, coding and documentary-production capabilities are backend tools invoked through natural-language chat.

## Product interface contract

The ordinary user-facing experience keeps the DEADSHOT identity and a compact set of destinations:
- **Chat** — the single assistant surface and entry point for every capability, including research and documentary-production workflows.
- **Chat History** — resume, inspect and manage conversations and saved workflows.
- **Security / Settings** — configure local Qwen, optional cloud provider consent, voice, phone-control permissions and privacy.
- **AI Orb** — the assistant's visual interaction state. Tapping the Orb triggers only its press/pulse animation; it never opens Chat, a panel, popup, menu or task. The separate Talk control is the explicit voice-entry action.

There is no user-facing Content Studio destination or screen. Research, channel context, documentary creation, Shorts production, specialist agents and workflow orchestration remain backend capabilities invoked through natural-language Chat or voice. Qwen3-1.7B remains the sole local Master Brain.
## Architecture

- **Only local Master Brain:** Qwen3-1.7B Q4_K_M through the pinned llama.cpp Android runtime. No retired model or alternate local fallback is permitted.
- **Supplementary online provider:** Gemini is optional and user-keyed. AUTO tries Qwen3-1.7B first; it may fall back to Gemini only for PUBLIC requests by default, or PERSONAL requests when the existing explicit personal-data consent is enabled. CONFIDENTIAL requests never go to cloud. CLOUD_ONLY remains an explicit route for supplementary tasks. Gemini never becomes the default assistant brain.
- **Tool execution:** the Android host owns the allowlisted SkillRegistry. The model can request only registered tools. The host validates tool ID, readiness, input bounds, privacy, action risk and approval before execution.
- **Private data:** conversations, project state and media remain in app-private storage; secrets use Android Keystore-backed storage. Public-source connectors do not receive personal content without explicit consent.
- **Voice input:** Bundled offline Whisper Tiny is primary. If it fails, Android SpeechRecognizer is offered only behind an explicit consent dialog warning that Android 11 may process audio online. Wake-word listening remains a separate owner-enabled foreground service.
- **Phone pilot:** Owner-requested foreground screen reading, Back/Home/Recents/Notifications/Quick Settings, bounded scroll up/down, media volume up/down and battery status are routed through the existing Android device skill. Arbitrary tap, text entry, message sending, purchase and deletion remain blocked pending a dedicated approval UI and action-verification gate.
- **Background work:** WorkManager checkpoints long jobs. Android/OEM scheduling, force-stop, Doze and low-memory behavior remain best-effort and require device validation.
- **Target:** Android 11+, arm64-v8a, no root; physical acceptance target is Infinix HOT 11S class hardware.

## Implemented foundations (not equivalent to release acceptance)

- Local Qwen3 chat/provider routing with per-provider deadlines and cancellation-aware failover, encrypted history/project-memory foundations and a host-controlled tool bridge.
- Offline Whisper-first voice input with an explicit Android SpeechRecognizer fallback consent gate; native Bengali/English wake-command parsing for supported phone actions.
- Read-only GitHub repository inspection, Gradle dependency inventory and security-audit foundations.
- Scholarly metadata intake from Crossref/Europe PMC into a pending-evidence ledger; this is not general-web claim verification.
- Creator timeline materialization, procedural motion, trusted imported-asset references, bounded image/video decoding, H.264/AAC owner-review previews and independent MP4 QA foundations.
- Android platform TTS narration, narration-only PCM mixing, procedural thumbnail PNG output and project-history foundations.
- Sequential three-Short review workflows for Cosmic Lens, including vertical timelines, narration masters, review previews and metadata/thumbnail foundations.
- YouTube OAuth/Data API/Analytics API foundations with owner-approval gates; live account acceptance is still required.
- Coding Engineer isolated-worker and bounded repair-loop foundations; in-app Qwen-to-worker dispatch and end-to-end live acceptance remain separate gates.
- Tiny-Swara six-input ONNX adapter and asset-integrity pipeline. The exact Bengali phonemizer/frontend and end-to-end intelligible audio acceptance remain incomplete.
- Mithi Tiny Safetensors asset classification and upstream pipeline analysis. Native Android inference is not implemented; browser-demo ONNX graphs are not treated as the native runtime.

## Known release blockers

- Tiny-Swara's exact Bengali frontend (normalization, G2P/IPA inventory, lexicon, stress and token mapping) and real model-generated Bengali speech.
- Mithi Tiny's complete native Safetensors execution pipeline and real Bengali audio acceptance.
- Full 42-Superpower source-of-truth reconciliation and executable integration audit. Do not count text-only specialist profiles as production engines.
- General-web claim-level verification, licensed music/ambience/SFX sourcing, multitrack mastering and rights-complete export.
- Fully autonomous documentary rendering and final delivery acceptance: one documentary, exactly three Shorts, validated thumbnails and metadata/references.
- Complete YouTube OAuth, resumable upload/recovery, analytics and approval-based comment workflow against an owner-authorized account.
- Complete app-to-isolated-worker Coding Engineer dispatch, adversarial security testing and rollback acceptance.
- Physical Infinix HOT 11S / Android 11 validation, release signing and install-over-existing acceptance.

## ONNX Runtime dependency alignment

Sherpa-ONNX 1.13.5 uses ONNX Runtime 1.27.1, while Maven Central's Android AAR for that release line is 1.27.0. The CI workflow therefore prepares the matching 1.27.1 Android AAR from the upstream release archive, verifies the published SHA-256, installs it into a temporary local Maven repository and checks that the Sherpa and direct ONNX Runtime native payloads are byte-identical before APK assembly.

For local builds, prepare that verified artifact first:

~~~bash
python3 tools/ci/prepare_onnxruntime_android.py --repo-root .
./gradlew testDebugUnitTest assembleDebug
~~~

The preparer requires network access to the pinned upstream release and rejects any archive whose SHA-256 differs from the published digest.

## Verification and release policy

A CI result applies only to the exact commit SHA shown in that run. Source integration, unit tests, APK assembly, release signing, installation and physical-device acceptance are separate milestones. Do not describe a debug APK as a production-signed release or claim device acceptance without an actual Infinix HOT 11S test.

Keep `main`, historical source snapshots, backups, tags and user data intact. Work on reviewable branches and draft PRs. Never merge, publish publicly, upload to a real channel, alter production accounts or perform destructive operations without the required owner approval.


## Android build source of truth
The tracked repository-root `app/` module is the active Android implementation. CI builds it directly through the root Gradle settings; `migration/` and `source-overlay/` are retained as verified recovery material and are not overlaid onto the current Qwen3-1.7B implementation.
