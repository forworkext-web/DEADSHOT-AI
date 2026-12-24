# DEADSHOT AI — Engine Completion Worklog

This document separates implemented code from remaining production and device acceptance. A registered skill, dependency or UI control is not proof that an engine is complete.

## Architecture guardrails
- Qwen3-1.7B Q4_K_M is the sole active local Master Brain. Gemini remains optional cloud-only.
- No FunctionGemma provider/runtime or second local conversational model is included.
- Main remains the release baseline; this work is staged in Draft PR #28 (`work/deadshot-unified-final-2026-12-24`).
- External account writes require fresh owner approval. The new YouTube uploader stages PRIVATE uploads only.
- Target acceptance remains Infinix HOT 11S / Android 11, without root.

## Current implementation

### Coding Engineer
- Existing GitHub Repository Intelligence is read-only. The Android build workflow is hosted CI validation.
- Engine Forge source intake validates an HTTPS GitHub repository, full pinned commit SHA, declared SPDX token and bounded source-size allowance.
- NOT COMPLETE: no app-connected disposable coding worker can inspect/edit an authorized checkout, execute untrusted builds in a sandbox, repair failures and submit an auditable patch. Arbitrary repository scripts must not execute in the Android app.

### Engine Forge
- Existing Versioned Engine Registry stores immutable candidate versions and separates activation from candidate registration.
- New Qwen-callable dependency audit accepts pinned Maven coordinates and queries OSV in bounded batches, mapping advisory IDs to exact versions.
- NOT COMPLETE: automatic resolved dependency/SBOM extraction, whole-tree licence review, disposable sandbox build, reproducible attestation, signed artifact installation, post-install health checks and end-to-end rollback are not integrated. OSV only scans coordinates supplied to it.

### Photo Studio
- Conventional local crop/rotate/colour/resize/export remains available.
- On-demand ML Kit subject segmentation extracts a transparent PNG foreground.
- Bounded local inpainting replaces small detected foreground masks using neighbouring colours and rejects masks covering more than 45% of the image.
- NOT COMPLETE: inpainting is not generative fill and may blur hidden texture. Brush-selected masks, layered editing, neural denoise/deblur and super-resolution are not integrated. Play services model availability and low-memory behaviour need device tests.

### Animation / Video
- Existing editable timeline, procedural Canvas motion, imported-asset hashing, scaled frame decode, H.264/AAC review preview and independent media QA remain.
- Narration can be mixed with optional owner-reviewed music, ambience and sound-effect WAV stems. Each stem must match a private project path, byte size and SHA-256 and include an owner-entered rights basis/reference. The master WAV receives a hash receipt and is used by the review renderer.
- NOT COMPLETE: no automatic licensed music/SFX acquisition, independent licence verification, professional LUFS/true-peak mastering, generative footage/advanced character animation or full chart/map data renderer is provided.

### Live Screen Sharing and Multimodal Vision
- Removed One Shot Vision Card and its single-frame capture service.
- Added an Android MediaProjection foreground service with an always-visible notification and Stop action, 2-second bounded frame cadence, JPEG size/dimension limits, in-memory-only retention and stop cleanup.
- Chat runs Bengali/English OCR locally. Qwen3 remains the sole Master Brain and receives OCR text; it does not receive raw images.
- The owner may enable Gemini visual analysis per screen-share session. Qwen can invoke the registered Multimodal Superpower, whose host adapter accepts only `deadshot://live-screen`, rechecks active session and explicit consent, sends a single current frame to Gemini in CLOUD_ONLY mode, and wipes the copied bytes.
- NOT COMPLETE: this is turn-based latest-frame visual analysis rather than continuous cloud video streaming. Gemini and the provider's personal-data setting must be configured; exact-head CI and Infinix HOT 11S MediaProjection, lifecycle, memory, battery and thermal acceptance are still required.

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
- Android GitHub Actions must pass on the exact current PR #28 head before code is treated as compile/test validated. The first inspected PR #28 build failed during Gradle configuration because `assets.srcDir` received a Gradle Provider; this was corrected on the integration branch by passing the resolved directory File and retaining the explicit `preBuild` dependency. A fresh exact-head CI pass is still required.
- JVM tests cover source intake, OSV coordinate parsing/result mapping, soundtrack rights/hash/path validation, mask alpha, bounded inpainting, YouTube Range offsets, encrypted resumable-job recovery and community request parsing.
- Hosted CI does not prove model execution on Android, real OAuth account acceptance, target-device codec behaviour, segmentation model availability, thermal/battery limits or release signing/install-over-existing.
- Do not merge PR #28 until exact-head CI is green and required owner/device acceptance is recorded.

## Status vocabulary
- Implemented / CI-pending: code and tests exist but exact-head CI has not passed.
- Partial: bounded functionality exists but does not satisfy the full production scope.
- Blocked on runtime/device/account: source may exist while the required native runtime, service, OAuth consent or handset proof is missing.