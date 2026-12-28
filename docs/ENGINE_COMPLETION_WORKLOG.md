# DEADSHOT AI — Engine Completion Worklog

This document separates implemented code from remaining production and device acceptance. A registered skill, dependency or UI control is not proof that an engine is complete.

## Architecture guardrails
- Qwen3-1.7B Q4_K_M is the sole active local Master Brain. Gemini remains optional cloud-only.
- No FunctionGemma provider/runtime or second local conversational model is included.
- Main remains the release baseline; the eight-phase implementation is isolated on `feature/eight-phase-final-implementation-2026-12-28` with no PR opened while work is in progress.
- External account writes require fresh owner approval. The new YouTube uploader stages PRIVATE uploads only.
- Target acceptance remains Infinix HOT 11S / Android 11, without root.

## Current implementation

### Coding Engineer
- Existing GitHub Repository Intelligence is read-only. The Android build workflow is hosted CI validation.
- NOT COMPLETE: no app-connected disposable coding worker can inspect/edit an authorized checkout, execute untrusted builds in a sandbox, repair failures and submit an auditable patch. Arbitrary repository scripts must not execute in the Android app.

### Dependency Security Audit
- The Qwen-callable dependency audit reads the Gradle-resolved Android runtime dependency inventory packaged by CI and queries OSV in bounded batches, mapping advisory IDs to exact versions.
- This is a read-only audit capability. Dynamic third-party engine acquisition, production signing, installation and rollback are intentionally not part of DEADSHOT.

### Photo Studio
- Conventional local crop/rotate/colour/resize/export remains available.
- On-demand ML Kit subject segmentation extracts a transparent PNG foreground.
- Bounded local inpainting replaces small detected foreground masks using neighbouring colours and rejects masks covering more than 45% of the image.
- NOT COMPLETE: inpainting is not generative fill and may blur hidden texture. Brush-selected masks, layered editing, neural denoise/deblur and super-resolution are not integrated. Play services model availability and low-memory behaviour need device tests.

### Animation / Video
- Existing editable timeline, procedural Canvas motion, imported-asset hashing, scaled frame decode, H.264/AAC review preview and independent media QA remain.
- Narration can be mixed with optional owner-reviewed music, ambience and sound-effect WAV stems. Each stem must match a private project path, byte size and SHA-256 and include an owner-entered rights basis/reference. The master WAV receives a hash receipt and is used by the review renderer.
- NOT COMPLETE: no automatic licensed music/SFX acquisition, independent licence verification, professional LUFS/true-peak mastering, generative footage/advanced character animation or full chart/map data renderer is provided.

### Live Screen Sharing and Changed-frame Intelligence
- Removed the obsolete background Gemini Vision screen-share analyzer and its stale test. Gemini is not a screen-analysis fallback.
- Added an Android MediaProjection foreground service with an always-visible notification and Stop action, two-second bounded capture cadence, JPEG size/dimension limits, in-memory-only retention and stop cleanup.
- A 64-bit difference-hash gate suppresses similar frames. A bounded latest-frame-wins coordinator serializes local Bengali/English Tesseract OCR and discards stale OCR results when a newer changed frame arrives.
- Voice screen questions use completed OCR from the active share and local-only Qwen reasoning. Chat screen analysis uses the same local OCR engine and LOCAL_ONLY text reasoning. Raw screen pixels and OCR text are not sent to Gemini or another cloud provider.
- NOT COMPLETE: OCR is text-centric and does not identify arbitrary icons, photographs or non-text visuals. Infinix HOT 11S MediaProjection lifecycle, OCR accuracy/latency, permission denial, process death, memory, battery and thermal acceptance remain required.

### Voice Intelligence
- CI restores pinned Tiny-Swara and Mithi Tiny model assets and writes an integrity manifest; gzip asset names are kept AAPT-safe.
- Existing Android platform TTS and offline ASR/wake-word adapters remain.
- NOT COMPLETE: native Tiny-Swara phonemizer/inference and Mithi Tiny preprocessing/inference adapters are not integrated or accepted on HOT 11S. Bundled weights alone are not native TTS readiness.

### Creator Studio
- Existing research intake, pending evidence ledger, script/story planning, narrator identity, editable timeline, voiceover, thumbnails, preview render, independent QA, approval gate and strict delivery packager remain.
- Owner-reviewed soundtrack stems now pass through the PCM mixer and video review renderer.
- NOT COMPLETE: general-web triangulation and independent claim verification, fully licensed media acquisition, automatic final documentary plus exactly-three-Shorts orchestration, final owner-reviewed render and final delivery ZIP are not yet demonstrated end-to-end. Research evidence remains pending until verified.

### Social Intelligence
- Existing Google Identity OAuth, YouTube Data API and Analytics read adapter remain.
- A Qwen-callable read-only YouTube comment inbox bounds pagination and treats viewer text as untrusted content.
- Private upload jobs bind approval to exact MP4 SHA-256, metadata SHA-256 and PRIVATE visibility. Upload uses resumable sessions, 4 MiB chunks, status queries and only server-confirmed Range offsets; session URI and progress live in the encrypted job journal.
- Security UI can create a draft only from a final MP4 with persisted independent-QA evidence. The owner explicitly approves exact content before the WorkManager private upload starts.
- NOT COMPLETE: public/unlisted publishing schedule, owner-facing reply/moderation UI, real-account OAuth acceptance, target-device process-death/network tests and other social-platform connectors remain outstanding. A private upload is not a public publish.

### Workflow
- Existing dependency-aware runner validates specialist IDs, dependencies, order, checkpoints and approval gates; Qwen tools are derived from the Android SkillRegistry.
- Workflow bridge approval routing now asks the registered host connector to classify the exact action. Explicit read-only actions can execute without an unnecessary write approval; unknown/unclassified actions remain approval-required by default. Unit coverage was added for both paths and adapter-level approval routing.
- Existing encrypted Creator History stores workflow state and versions.
- YouTube private upload runs as unique network-constrained WorkManager work, persists server-confirmed progress and can resume after process death when Google Identity silently reacquires previously granted scopes.
- NOT COMPLETE: general durable workflow resume/cancel UI, idempotent retries for every skill, process-death tests across all stages and HOT 11S Doze/lifecycle acceptance remain outstanding.

## Validation status
- No CLI, Android build or new GitHub Actions run is permitted on the eight-phase working branch until all eight phases, integration, audit and bug-fixes are complete. After that gate, run a limited exact-head CI pass and record the resulting SHA.
- JVM tests cover source intake, OSV coordinate parsing/result mapping, soundtrack rights/hash/path validation, mask alpha, bounded inpainting, YouTube Range offsets, encrypted resumable-job recovery and community request parsing.
- Hosted CI does not prove model execution on Android, real OAuth account acceptance, target-device codec behaviour, segmentation model availability, thermal/battery limits or release signing/install-over-existing.
- Do not open or merge a release PR until the eight-phase implementation is complete; exact-head CI and required owner/device acceptance remain release gates.

## Status vocabulary
- Implemented / unvalidated: source and tests exist, but no build or CI validation has been run on the current eight-phase branch.
- Partial: bounded functionality exists but does not satisfy the full production scope.
- Blocked on runtime/device/account: source may exist while the required native runtime, service, OAuth consent or handset proof is missing.

## 2026-12-28 — Fast routing, unified execution and proof hardening

- Fast STOP/PAUSE/RESUME now match only explicit normalized command phrases. Generic prose and task-scoped phrases (for example, “stop using…”, “cancel task”, “pause current task”, “resume work…”) are left to the planner/task parser and cannot trigger a global Board operation.
- Foreground navigation, UI interaction and scrolling share the same exclusive action mutex. Scroll operations can no longer overlap a navigation/action in the same foreground WebView/accessibility surface.
- TaskOrchestrator derives an effective action classification from both the task and the registered skill and applies the stricter risk. A low-risk planner label cannot downgrade a skill that declares UNKNOWN or a higher risk.
- Conditional skill proof policies can add proof requirements for mixed-capability skills, but cannot waive centrally required proof for sensitive, destructive or unknown action kinds.
- Arbitrary MCP tool execution now declares UNKNOWN risk, requires per-call owner approval and returns a host-generated receipt only after a non-error MCP protocol response. The receipt proves the server returned a successful tool-call response, not the truth of arbitrary remote content or completion of downstream asynchronous work.
- Added regression tests for stop-like prose, task-scoped command routing, scroll serialization, task/skill risk mismatch, conditional-proof bypass and fail-closed action results. Tests are not executed because the no-build/no-CLI gate remains in force.
- No CLI, Gradle build, Android build or new CI run was started.


## 2026-12-28 — Network destination policy hardening

- Public-network classification now accepts IPv6 only from global-unicast space (2000::/3) and rejects IPv6 special-purpose 2001::/23, documentation prefixes, deprecated 6to4, documentation 3fff::/20 and non-global transition ranges. IPv4 192.88.99.0/24 relay-anycast space is also rejected.
- Regression cases were added for those special-purpose ranges. They remain source-only and unexecuted under the no-CLI/no-build gate.
- Residual release blocker: endpoint DNS answers are re-resolved before MCP requests and browser resource checks, but the current HttpURLConnection/WebView transports do not pin the validated address to the actual socket. DNS-rebinding TOCTOU is therefore not fully closed. Do not describe the current URL policy as complete SSRF protection until connection-level pinning or equivalent is implemented and tested.
- No CLI, build or CI run was started.


## 2026-12-28 — Creator upload idempotency

- The private YouTube publish skill now detects a journal state of UPLOADED_PRIVATE and returns the already-confirmed YouTube video ID as a read-only host proof instead of queueing a redundant WorkManager upload. It does not require a still-live upload approval to report a previously completed upload; no new side effect is performed in that branch.
- New or pending uploads still require a fresh approval bound to the exact video and metadata. The worker independently hashes the MP4 before transfer and resumes only server-confirmed byte offsets.
- No build or tests were run.


## 2026-12-28 — Legacy numeric IP parsing hardening

- Shared network address validation now rejects non-canonical dotted IPv4, octal/leading-zero, single-integer and hexadecimal IPv4 host spellings, including mixed hexadecimal dotted forms. Browser URL and MCP endpoint validation both use this shared check before DNS resolution.
- Added regression coverage for decimal-integer, hex, mixed-hex, octal, leading-zero and out-of-range forms. Not executed under the no-build/no-CLI gate.
- DNS answer-to-socket pinning remains an explicit release blocker; this change only closes parser differential bypasses.


## 2026-12-28 — MCP endpoint credential hygiene

- MCP endpoint registration now rejects URL query strings in addition to userinfo/fragments, preventing common API-key/access-token query parameters from being persisted in plaintext endpoint metadata. Remote bearer credentials must use the separately encrypted host field.
- Added a regression case for query-string credential rejection. No build or tests were run.


## 2026-12-28 — Superpower proof integration

- SuperpowerSkillAdapter now implements conditional host proof. Mutating/unknown Workflow Bridge actions, mission steps requiring approval, code self-evolution proposals and project-memory SAVE/DELETE operations require a valid receipt before TaskOrchestrator can report success. Host-classified read-only connector actions remain proof-exempt.
- The receipt is bound to the exact task ID, engine ID and COMPLETED status. Project-memory SAVE additionally requires a returned memory ID; DELETE requires the host journal's `deleted: true`, so a missing record is no longer reported as a verified deletion.
- Regression tests cover connector read/write proof classification and confirmed versus unconfirmed memory deletion. They remain unexecuted under the no-build/no-CLI gate.


## 2026-12-28 — MCP to Universal Workflow Bridge integration

- Added a live MCP connector to the Universal Workflow Bridge. It resolves endpoints and bearer credentials only from the encrypted host registry, discovers the selected tool, validates JSON arguments against the advertised schema, rejects remote errors and emits a host-generated response digest receipt.
- Every bridged MCP invocation requires owner approval; the bridge remains blocked for personal data unless the existing explicit personal-data transfer setting permits remote transfer. No model-supplied endpoint or token is accepted.
- Workflow Bridge readiness is now computed dynamically, so adding/removing an MCP server after runtime startup updates readiness without recreating the hub.
- Added source tests for dynamic readiness. Tests/build remain unexecuted.


## 2026-12-28 — Workflow task ID bounds

- Workflow preflight and execution now derive the same stable 128-bit SHA-256 prefix task ID from the validated plan/step pair. Valid 64-character plan and step IDs no longer concatenate beyond BrainTask/ActionExecutionController's 96-character limit, and retries still reuse the same idempotency key.
- Added a maximum-length plan/step regression test. Not executed under the source-only gate.
