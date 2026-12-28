# DEADSHOT AI — Capability Readiness Audit

Active candidate: `feature/provider-independent-voice-dual-boardroom-2026-12-28`  
Review target: Draft PR #73 into `integration/deadshot-openultron-superpowers-2026-12-27`  
Release state: Not production-ready; exact-head CI and target-device acceptance remain incomplete.

A capability is not marked ready merely because a screen, prompt, catalogue record, downloadable model or workflow plan exists. Readiness requires a real host adapter, a bounded invocation path, output evidence, independent validation and, where required, owner approval and device acceptance.

## 2026-12-25 — Master execution reconciliation

The current integration candidate keeps the ordinary product interface limited to Chat, Chat History and Settings. The AI Orb is visual feedback only: tapping it triggers animation and never opens a screen or panel. Creator, research, coding, media, voice and phone capabilities are backend tools invoked through the single Qwen3-1.7B Master Brain. No Content Studio, Creator Studio, Documentary Studio, Photo Studio or separate production dashboard is part of primary navigation.

The source tree currently has 15 values in `SuperpowerId` (the older Meta-Intelligence adapter family) and 23 profiles in `ProfessionalSkillCatalog`. These are two different registries and must not be counted as the approved 42-Superpower inventory. The 15 Meta-Intelligence IDs are currently routed through `SuperpowerSkillAdapter`; that generic adapter registration does not prove every engine is independently implemented or production-ready.

The retrieved approved 42-Superpower blueprint explicitly identifies entries 28–42:

| No. | Approved name |
|---:|---|
| 28 | GitHub Repository Intelligence |
| 29 | Autonomous Engine Forge |
| 30 | Autonomous Coding Engineer |
| 31 | Safe Code Execution Engine |
| 32 | Multimodal File Intelligence |
| 33 | Intelligent Photo Studio |
| 34 | Image Restoration Guardian |
| 35 | Motion & Animation Director |
| 36 | Real-time Editing Copilot |
| 37 | Social Media Command Center |
| 38 | Community Intelligence |
| 39 | Real-time Voice Intelligence |
| 40 | Screen & UI Operator |
| 41 | Universal Event Scheduler |
| 42 | Intelligent Data Analyst |

### Readiness of recovered approved entries 28–42

| No. | Approved Superpower | Repository evidence | Current classification |
|---:|---|---|---|
| 28 | GitHub Repository Intelligence | Read-only GitHub metadata/tree inspection and compatibility signals; no arbitrary source execution. | PARTIALLY_IMPLEMENTED |
| 29 | Autonomous Engine Forge | OSV dependency audit and registry foundations exist; the full secure build/install/attestation/rollback pipeline is not active in this candidate. | PARTIALLY_IMPLEMENTED |
| 30 | Autonomous Coding Engineer | Keystore-backed GitHub App dispatch and bounded run monitoring are integrated; Qwen-driven patch generation and autonomous repair-to-PR are not integrated. | PARTIALLY_IMPLEMENTED |
| 31 | Safe Code Execution Engine | Local patch worker enforces path allowlists, symlink/traversal checks, resource limits, offline Gradle and mandatory network namespace isolation. It is not a general-purpose arbitrary-code runner and is not yet integrated end-to-end with Qwen. | PARTIALLY_IMPLEMENTED |
| 32 | Multimodal File Intelligence | No general-purpose file-intelligence tool for PDFs/Office and mixed file collections is registered. Screen OCR is a separate capability. | MISSING |
| 33 | Intelligent Photo Studio | Local crop/resize/color operations and bounded image processing exist; semantic selection, generative fill and layer editing are absent. | PARTIALLY_IMPLEMENTED |
| 34 | Image Restoration Guardian | A pinned EDSR x4 super-resolution path exists; a broader restoration/quality guardian with denoise, deblur and validated recovery is absent. | PARTIALLY_IMPLEMENTED |
| 35 | Motion & Animation Director | Editable timelines and procedural Canvas motion render review previews; advanced 3D, motion capture and autonomous animation are absent. | PARTIALLY_IMPLEMENTED |
| 36 | Real-time Editing Copilot | Registered encrypted/reversible timeline editor supports project listing/validation/undo and bounded GRAPHICS-clip move, trim, text and motion edits; it does not edit live playback or narration timing. | PARTIALLY_IMPLEMENTED |
| 37 | Social Media Command Center | YouTube Data/Analytics API foundations exist; other social platforms and cross-platform command orchestration are absent. | PARTIALLY_IMPLEMENTED |
| 38 | Community Intelligence | Bounded YouTube comment reading and approval-based replies exist; cross-platform community intelligence is absent. | PARTIALLY_IMPLEMENTED |
| 39 | Real-time Voice Intelligence | Offline Whisper/wake-word foundations remain; Android SpeechRecognizer is the automatic foreground Talk fallback when local ASR is unavailable/fails, and Android TextToSpeech is the only speech-output engine. Android/system online-processing behavior may apply. No separate neural TTS model is bundled. | PARTIALLY_IMPLEMENTED |
| 40 | Screen & UI Operator | Android Accessibility, MediaProjection and local OCR exist; bounded exact-label taps and focused-field text entry require per-action owner approval and foreground verification. Financial, credential and destructive actions fail closed; target-device acceptance remains pending. | PARTIALLY_IMPLEMENTED |
| 41 | Universal Event Scheduler | Owner-approved WorkManager one-time/daily/weekly scheduling and cancellation for existing saved Creator workflow checkpoints; best-effort timing, not an exact alarm or general external-calendar/event trigger. | PARTIALLY_IMPLEMENTED |
| 42 | Intelligent Data Analyst | Deterministic local bounded CSV descriptive analysis is implemented and unit-tested; broader analytics and device acceptance are not established. | IMPLEMENTED (BOUNDED SCOPE) |

The exact original names/order for entries 1–27 are not present in the repository's recovered blueprint or current conversation evidence. Do not invent replacements, infer them from the 15 Meta-Intelligence IDs, or substitute the 21 earlier U/A feature codes. Continue auditing and implementing all independently evidenced existing engines; keep the 1–27 mapping explicitly unresolved until the original approved source is recovered.

## Master Brain, tools and workflow

Implemented foundations:
- Qwen3-1.7B Q4_K_M is the only active local model. A host policy rejects any second local model or a non-Qwen local provider; optional Gemini remains cloud-only.
- Qwen's callable tool inventory comes from the live SkillRegistry. The host rejects missing/disabled tools, oversized inputs and privacy violations, and enforces action-risk approval.
- The workflow orchestrator validates known specialist IDs, dependencies, cycles, step order, bounded inputs and checkpoints. It executes registered skills sequentially and blocks absent adapters.
- The Qwen tool-call loop is bounded and returns local tool results to local Qwen for synthesis. A cloud provider may receive a tool receipt only for a PUBLIC-classified request and an explicitly public-source skill; PUBLIC requests cannot return local-file or connected-account results to remote synthesis. PERSONAL/CONFIDENTIAL tool receipts are governed by the saved, live-verified Gemini sensitive-cloud route.

Still incomplete:
- Several registered specialists remain model-assisted text/planning adapters, not production engines.
- Workflow authoring, durable cross-process execution, resume UI, cancellation/retry UX and comprehensive health reporting are incomplete.
- Chat source now streams Qwen token flow and Gemini Interactions SSE text deltas; the latest text message can be edited, the last answer regenerated, and active requests stopped. Markdown and adaptive composer behavior are implemented in source.\n- Qwen model loading, inference quality, RAM, thermal and battery behavior have not been accepted on the physical HOT 11S.

## Autonomous Coding Engineer and Safe Code Execution

Available: read-only GitHub repository/tree inspection, compatibility and metadata signals, and an Engine Registry candidate/version model.

Missing: an isolated worker that can inspect an entire repository, propose a patch, run untrusted builds/tests in a disposable sandbox, analyze failures, repair and verify the final patch. The Android runtime does not provide unrestricted shell or repository code execution. This capability is not production-ready.

## Engine Forge

Available: immutable candidate metadata/version records, integrity hashes, ABI/dependency/permission/license gates, runtime-health gates and rollback-oriented registry state.

Missing: safe repository/source intake, complete dependency and vulnerability scanning, sandboxed build, reproducible artifact attestation, installation, live health check and automatic rollback as one validated pipeline. Do not automatically execute arbitrary repository code.

## Photo Studio

Implemented: local crop/rotate, brightness, contrast, saturation, bounded resize, hashed output and scoped Gallery export.

Missing: semantic selection, object removal, generative fill, background segmentation, layers, denoise, deblur and super-resolution restoration. The current image engine is conventional image processing, not generative restoration.

## Animation and Video

Implemented: editable timeline materialization, procedural Canvas motion, imported trusted assets with SHA-256 provenance, bounded still-image decode, scaled video frame retrieval, H.264/AAC review rendering and independent media checks.

Boundaries: rendering is an owner-review preview, not an autonomous generative-video system. Advanced character/3D animation, motion capture, fully data-driven map/chart rendering and final production render optimization are incomplete. Structured chart/map clips must not be presented as real data graphics until their data exists.

## Live Screen Sharing and Local Screen OCR

Implemented on the active candidate branch for Draft PR #73: the One Shot Vision Card and one-frame capture service have been removed. Chat requests Android MediaProjection consent, starts a non-exported visible foreground service, refreshes bounded frames locally and exposes an owner-controlled Stop action. A low-resolution frame-change detector gates a single-flight in-process Bengali/English OCR consumer; only significant changes trigger OCR, frames received while OCR is busy are dropped, and only the latest JPEG is retained in memory and cleared when sharing stops.

The active Qwen3-1.7B Master Brain remains text-only and local. The registered Multimodal Superpower accepts only the host-resolved live-screen reference, checks that the owner-started MediaProjection session is active and that the latest frame is fresh, then runs Bengali/English Tesseract OCR on-device. Only extracted text is passed to Qwen3 with LOCAL_ONLY; the raw frame is never attached to a model request. The background OCR consumer uses low-resolution frame-difference sampling and triggers only after a significant visual change. No screen frame or OCR text is sent to Gemini or another cloud provider. Non-text visual details such as icons, colors and graphics are outside this OCR path.

Still requires exact-head CI for PR #73, MediaProjection lifecycle tests, permission-denial/process-death handling and battery/thermal acceptance on the Infinix HOT 11S. This is local OCR plus local text reasoning, not general-purpose image understanding.

## Voice Intelligence

Implemented in source: offline wake-word/Whisper ASR asset installation paths; a reusable Android SpeechRecognizer automatic foreground Talk fallback when local ASR is unavailable or fails; Android TextToSpeech for chat playback and app-private WAV narration; offline-only voice selection, language routing, interruption and Normal/Dark prosody controls. Android/system online-processing behavior may apply.

Removed: Tiny-Swara, Mithi Tiny, their model weights, phonemizers, inference adapters, eSpeak native build, ONNX TTS runtime and related CI asset pipeline. Bengali speech output depends on an offline Bengali voice being installed in Android's system Text-to-speech settings. Actual Bengali/English intelligibility, voice latency, wake-word accuracy, battery and sustained playback still require HOT 11S device acceptance.

## Documentary workflow backend (no Content Studio UI)

Implemented foundations: Crossref/Europe PMC metadata intake into a pending evidence ledger; script/story planning; one locked narrator identity per channel; Android platform TTS; stereo narration-only PCM mix; editable timeline; procedural animation; H.264/AAC review preview; procedural 1280x720 thumbnails with manifests; project history; media QA and delivery-packaging foundations.

Three-Short batch: sequentially creates three separately identified Cosmic Lens review workflows, each with a vertical timeline, narration master, owner-review MP4, metadata draft and procedural thumbnail set. The batch does not itself create the final approved delivery package or publish the Shorts.

Missing: general-web source triangulation and independent claim verification, fully licensed music/ambience/SFX acquisition, cinematic multitrack mix and loudness mastering, full final documentary + Shorts package orchestration, complete asset-rights evidence and final owner-approved export. Current research metadata is pending evidence, not verified truth.

## Social Intelligence

Implemented foundations: Google OAuth session, YouTube Data API v3 and Analytics API v2 adapter, capability/scope checks, encrypted publishing job state and exact-payload owner-approval records for write actions. Qwen can request a bounded read-only report from the authenticated owner's channel after the required read scopes are granted.

Missing: owner OAuth client configuration and real-account acceptance, complete channel/community dashboard, resumable upload recovery across app/process death, fully tested publishing and moderation flows, competitor-channel analytics access and connectors for other social platforms. The Qwen analyst reports only the connected owner's channel; it does not invent competitor analytics and cannot publish, edit metadata or reply to comments.

## Cross-cutting release blockers

- Physical Infinix HOT 11S / Android 11 acceptance: Qwen load and inference, wake word/ASR/TTS, memory and thermal behavior, permissions, Accessibility, media codecs, Gallery import/export, rendering, process death and WorkManager recovery.
- Stable release signing identity and install-over-existing upgrade validation.
- End-to-end artifact provenance: source claims, media rights, exact preview/export hashes, packaging integrity and owner approval.
- The debug APK CI build is not a signed release and does not substitute for the device test.

## Evidence-oriented source map

- Live screen sharing: core/device/LiveScreenShareService.kt, core/device/LocalScreenOcrEngine.kt, core/superpowers/LocalScreenOcrMultimodalAnalyzer.kt, core/superpowers/SuperpowerSkillAdapter.kt, core/providers/GeminiInteractionsProvider.kt.

- Runtime composition and Qwen tool wiring: app/src/main/java/com/deadshot/ai/DeadshotRuntime.kt, core/brain/DeadshotBrain.kt, core/skills/SkillRegistry.kt.
- Action safety: core/domain/ActionRisk.kt, core/brain/PublicOnlySkillPolicy.kt.
- Engine registry: core/engines/EngineRegistry.kt.
- Photo processing: core/photo/LocalPhotoProcessingEngine.kt.
- Media timeline/frame/render path: core/media/CreatorTimelineProjectStore.kt, CreatorAndroidAssetFrameProvider.kt, CreatorTimelineMaterializerSkill.kt, CreatorVideoEditorSkill.kt.
- Voice: core/audio/BundledTtsAssets.kt, AndroidPlatformNarrationEngine.kt, OfflineAsrRuntime.kt.
- Creator workflow: CreatorShortsBatchSkill.kt, CreatorSoundDesignerSkill.kt, CreatorThumbnailSkill.kt, CreatorQualityControllerSkill.kt.
- YouTube: CreatorYouTubeApiClient.kt, CreatorYouTubeChannelManager.kt, YouTubeAnalyticsReadGateway.kt, YouTubeChannelAnalystSkill.kt.

Final status: the active candidate is Draft PR #73, not a production release. The complete requested scope is not finished. A prior Android CI attempt exposed an AGP SourceSet Provider configuration error in `app/build.gradle.kts`; the integration branch subsequently adopted a resolved directory File and retained the generated-assets task dependency. The latest consolidated source changes still require exact-head CI and device/account acceptance before this candidate can be called build-validated. Keep PR #73 in draft while the remaining release blockers are open.

## 2026-12-28 — Additional source reconciliation and reliability fixes

This entry records source changes only. It does not claim JVM tests, Android build, cloud-account verification or physical-device acceptance have passed.

- Entry 36 is **PARTIALLY_IMPLEMENTED**, not missing: `RealTimeEditingCopilotSkill` is registered and edits an encrypted, reversible timeline. Its current scope is GRAPHICS clips only; narration timing and live-playback editing are not supported.
- Entry 41 is **PARTIALLY_IMPLEMENTED**: `UniversalEventSchedulerSkill` can schedule/cancel an existing saved Creator workflow through WorkManager (one-time/daily/weekly). Timing is best-effort and does not provide exact alarms or a general calendar/event-trigger service.
- Board coroutine cancellation is propagated rather than converted into fallback text. WorkManager interruption now persists Board task state as resumable PAUSED unless the owner explicitly requested CANCEL; the Creator workflow worker similarly preserves its last encrypted checkpoint and avoids stale RUNNING state. Regression tests were added but remain unexecuted until CI.
- PUBLIC Board requests use the conservative request-sensitivity classifier and do not inherit stored agent memory or older personal task reports. Dark Board remains CONFIDENTIAL. This is a source-level boundary, not a substitute for target-device or cloud-provider acceptance.
- Board Meeting and Proactive Assistant suspend calls now propagate coroutine cancellation.
- Current provider policy permits a saved, verified Gemini key to receive PERSONAL and CONFIDENTIAL requests through AUTO fallback when local inference cannot complete, or through CLOUD_ONLY. The explicit LOCAL_ONLY route stays on-device. The Android Settings screen discloses that sensitive text context may be sent to Gemini. Live screen sharing is a separate local-only path: frames are OCR'd on-device and neither images nor OCR text are sent to a cloud provider. This is an external cloud-processing boundary for ordinary chat/provider routing: do not include passwords, API tokens or production credentials unless cloud transfer is deliberately intended.
- The Android workflow's PR target filter includes the active integration base. Feature pushes are excluded so a PR update runs one validation workflow rather than duplicate push and PR workflows.
- No CI run is started during source preparation. Hosted tests/build remain deferred until the consolidated source and tests are ready.

Release blockers remain: approved 1–27 Superpower source reconciliation, PDF/Office mixed-file intelligence, end-to-end Qwen-driven coding repair/PR workflow, full Engine Forge sandbox/build/attestation/rollback, cross-platform social adapters, final audio mastering/rights validation, broader photo restoration/generative editing, physical Android 11 acceptance and signed-release upgrade validation.


### Provider wiring and documentation alignment

- The actual Gemini provider guard is aligned with ModelRouter: CONFIDENTIAL requests can now pass the provider-level policy when the connected-key sensitive-cloud policy is enabled. Provider tests verify both allowed and disabled sensitive-cloud policy cases.
- ModelRouter tests assert Qwen-first AUTO fallback order for eligible text requests, explicit provider capability for sensitive text, and stricter image routing: cloud image analysis requires explicit CLOUD_ONLY and confidential images remain local. These source tests are pending the consolidated CI run.
- README, live screen-share guide, Android 11 device acceptance plan and runtime status now document local-only screen OCR. Gemini remains available for separately configured text/provider workflows, but the live screen-sharing path has no Gemini Vision adapter or cloud image transfer. The old explicit in-app screen-vision checkbox and explicit SpeechRecognizer consent-gate descriptions were removed.