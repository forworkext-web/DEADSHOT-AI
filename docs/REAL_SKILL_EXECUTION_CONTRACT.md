# DEADSHOT AI — Real Skill Execution Contract

**Status:** Required implementation contract; not a claim that all listed engines are already integrated.  
**Applies to:** Every backend skill exposed through the DEADSHOT Master Brain, skill registry, workflow planner or user-facing skill menu.

## 1. Product promise

A skill is usable only when selecting it causes a real, observable operation and produces its declared output. A model-generated plan, prompt, recommendation or textual description is not a media file and must never be presented as one.

The skill menu must be generated from runtime capability registration, not from the design catalogue alone. Planned capabilities may be inspected, but must be marked **Planned / Not available** and cannot be launched as if operational.

## 2. Required execution layers

Every executable skill has all of the following:

1. **Skill profile:** stable ID, display name, purpose, input/output schema, permission and privacy class, resource needs, supported modes, limitations and quality gates.
2. **Engine adapter:** a concrete local Android implementation (Kotlin/native library, Android OS media API or a verified on-device model). Text-only model assistance is not a media engine.
3. **Capability/health check:** reports whether the local adapter, model pack, required codec and device capability are installed and able to execute the requested operation now.
4. **Job runner:** validates inputs, creates a durable local job, reports progress, supports cancellation and retries only when idempotency is proven.
5. **Artifact writer:** writes actual output files to app-managed project storage and records MIME type, byte size, duration/dimensions/codec where relevant, content hash, provenance, parent artifacts and licence/attribution.
6. **Independent validator:** opens/probes the actual artifact and checks the declared output contract. An engine success response alone is not enough.
7. **Master Brain integration:** the task planner discovers the skill's real capabilities, passes structured inputs, receives artifact IDs and routes outputs to the next skill.
8. **User interface:** shows real state, progress, preview, file location, warnings and errors. Preview and owner approval precede final render/export.

A skill is **Available** only when its adapter is registered and its health check passes. It is **Generated** only when an actual output artifact exists. It is **Validated** only after independent validation. It is **Device Verified** only after testing on the target physical device.

## 3. Capability state machine

Use distinct states; do not collapse them into one green “ready” badge:

- **Planned:** catalogue/profile exists; no executable adapter.
- **Text-only:** can generate text/plans/prompts; cannot produce the declared media.
- **Needs setup:** local adapter exists but requires an on-device model pack, local dependency or Android permission.
- **Unavailable:** health check fails, dependency/model pack is absent, codec is unsupported, resources are insufficient or a licence disallows the task.
- **Available:** health check passes and the requested capability is supported on this device.
- **Queued / Running / Cancelling:** a real local job exists and is being processed.
- **Preview ready:** an actual preview artifact has passed basic validation.
- **Awaiting approval:** owner approval is required before final render, destructive deletion or any separately authorized sensitive action.
- **Generated:** the actual final output file exists.
- **Validated:** independent quality gates passed.
- **Failed / Cancelled / Blocked:** terminal result with a clear reason and recovery guidance.

Do not show an adapter as Available when its health check has not run.

## 4. Real artifact contract

Every successful job returns one or more persisted artifacts, not just a text message.

Minimum fields:
- stable `artifact_id`, `project_id`, `job_id`;
- `kind`, `mime_type`, `file_uri` within app-managed storage;
- `byte_size`, `sha256`, `created_at`;
- `duration_ms`, `width`, `height`, `frame_rate`, `video_codec`, `audio_codec`, `sample_rate`, `channels` where relevant;
- `engine_id`, `engine_version` and configuration reference (never secrets);
- `parent_artifact_ids`, `source_asset_ids`, `prompt/settings reference`;
- rights/licence/attribution record and restrictions;
- validation report and preview relationship.

Files are first written to a temporary/quarantine location. They become accepted project artifacts only after hash and format validation. Failed outputs must not overwrite accepted versions.

## 5. Skill-to-real-engine mapping

| User-facing capability | Required local execution | Output proving it worked |
|---|---|---|
| Documentary Research | Approved source retrieval and a claim-level evidence ledger; source retrieval may use internet, but no hosted AI inference is required | Source records, retrieved passages/URLs, dated claim ledger |
| Scriptwriter / Story Architect | Local Master Brain with project research inputs | Versioned script, timing and claim references |
| Storyboard / Visual Director | Scene DSL plus local vector renderer and/or owner-imported licensed assets | Actual rendered scene assets plus shot manifest |
| AI Video Generation | Not a first-release promise; only a compact on-device model after measured device acceptance | Decodable generated moving video, model metadata and hash |
| Motion Graphics / Kinetic Typography | Kotlin/Canvas/OpenGL ES renderer | Timed rendered frames/overlay or timeline composition and preview |
| 3D Environment / Animation | Optional Filament-based local module after benchmark | Saved scene specification plus rendered preview/video |
| Sound Designer | Local multitrack PCM audio graph and Android audio codecs | Separate narration/music/SFX stems and final mix |
| Voice Director / Voiceover | Actual offline Android TTS adapter and voice profile | Playable WAV files, manifest and stable primary narrator identity |
| Professional Video Editor | Editable local timeline and MediaCodec/MediaMuxer export | Timeline, preview MP4 and final MP4 |
| VFX / Compositing | Local 2D compositing graph; advanced effects are staged and capability-gated | Rendered composite and editable effect graph |
| Thumbnail Designer | Local graphics renderer or owner-provided source assets | Actual PNG/JPEG thumbnail files |
| Copyright Auditor | Asset provenance and local rights-policy checker | Asset-rights register, attribution and blocking report |
| Documentary QA | Independent source/media/audio/video validation | Reproducible QA report with evidence references |
| YouTube Analytics | Not available offline without an explicitly authorized data import; no simulated metrics | Imported/verified metrics with period, source and denominator |
| Project Archivist | Existing encrypted history/version store | Persisted versions, restore test and deletion audit |
| Workflow Orchestrator | Durable local dependency-aware job scheduler | Job graph, task states, checkpoint and recovery log |

## 6. Current repository reality (feature-branch audit)

The current feature branch has progressed beyond the original baseline. The following distinctions must remain visible:

- `CreatorVoiceoverSkill` calls `AndroidPlatformNarrationEngine` and writes actual offline WAV narration chunks plus a manifest. Target-device voice quality and lifecycle still require physical-device verification.
- `research_verification` has a live Crossref/Europe PMC scholarly metadata connector and a reviewed evidence ledger. It is not full general-web research or automatic proof that a claim is true.
- `CreatorTimelineMaterializerSkill`, `CreatorTimelineCanvasRenderer`, `CreatorMp4PreviewPipeline` and `CreatorMp4ExportPipeline` now provide editable timeline generation, procedural animated graphics/kinetic typography, review MP4, and approval-gated H.264/AAC export. They do not generate photorealistic footage.
- `CreatorTrustedAssetLibrary` and the Android frame provider support owner-imported assets with hash/provenance and licence records. Chart/map clips remain data-required placeholders until structured verified datasets are added.
- `CreatorSoundDesignerSkill` applies the pinned Xiph RNNoise 0b50c45 model through an Android JNI frame adapter, then produces a peak-mastered 48 kHz stereo narration PCM WAV and records gated EBU R128 integrated LUFS. The model/source are pinned and SHA-256 checked during the manual Android build; BSD-3-Clause notices are included. This native path is source-integrated but not yet compiled or device-verified. Licensed music/ambience/SFX acquisition, full multistem soundtrack mixing, true-peak oversampling and associated rights automation are not complete.
- The YouTube Data API v3 / Analytics API v2 adapter covers channel/video/comment reads, replies/moderation, metadata, visibility/scheduling, playlists, resumable upload, thumbnails and analytics. Google Identity Android OAuth is wired to the Security screen; the session and encrypted publish-job journal are bound into the runtime. The encrypted journal persists the server-issued resumable session URL and acknowledged offset, and the WorkManager publisher has bounded retries only when the same session is recoverable (or when an existing video's visibility update is idempotent). This is source-level recovery, not an end-to-end validated upload. The interactive channel/comment/publish dashboard, full owner approval UX and real-account/device validation remain incomplete.
- Most other specialist profiles are still registered through `ModelAssistedSpecialistSkill`, which is text/planning assistance and not a substitute for each named production engine. The workflow orchestrator correctly blocks missing or blueprint-only adapters.
- The final ZIP packager packages files that already exist; it does not generate them.

Never mark a text-only specialist as an operational production engine, and never describe an API adapter as a completed user workflow until its dashboard, approval path, persistence and real-account tests are connected.

## 7. Local-only dependency and model-pack policy

All production computation and rendering covered by this contract must happen on the Android device. Do not add a remote GPU worker, hosted rendering endpoint, cloud AI inference, desktop process, companion server or paid API as a required dependency.

Before enabling a local module, show:
- exact local library/model/codec and version;
- download size and storage required, if it is an optional model pack;
- measured RAM/thermal/battery requirements and current device readiness;
- whether the operation needs an Android permission;
- licence and attribution obligations;
- cancellation, cleanup, cache and recovery policy.

Model packs are on-demand, hash-verified and removable. Do not bundle large weights in the APK. Do not attempt to load desktop GPU models into phone RAM. If a requested capability cannot run locally within device budgets, show **Unavailable on this device**; do not route it to a cloud service or invent a completion.

Source-material retrieval may use internet only when the owner enables it. It is not permission to upload project scripts, private files, screen captures, voice recordings or generated media to a third-party AI service.

## 8. End-to-end acceptance scenarios

### Scenario A — voiceover

Input: an approved narration script.  
Expected: actual WAV chunks and manifest, fixed primary narrator for the run, non-zero file size, correct language metadata and successful playback. Invalid/empty audio fails.

### Scenario B — motion graphics

Input: validated scene specification, narration phrase timing and a style preset.  
Expected: actual rendered frames/video with legible typography, correct alpha/timing where applicable and a playable preview. A storyboard paragraph is not a rendered graphic.

### Scenario C — optional 3D

Input: scene specification, asset references and camera path.  
Expected: saved editable scene specification plus a rendered preview/video on a device that passes the module's capability benchmark. A generated scene description is not a 3D environment.

### Scenario D — sound design

Input: narration stem, owner-imported or otherwise locally available licensed music and SFX.  
Expected: separate stems, actual multitrack mix, measured loudness/peak, no clipping and sync check. A suggested music list is not a mix.

### Scenario E — final edit

Input: validated shots, audio stems, graphics and an editable timeline.  
Expected: owner preview, approval, 2K-or-lower final MP4, valid video/audio streams, duration and sync checks, QC report and delivery manifest.

### Scenario F — failure and recovery

Simulate insufficient RAM/storage, unsupported encoder, thermal pressure, cancellation, corrupt output and app/process restart. The job must fail or pause truthfully, retain previous accepted artifacts, offer retry only when safe and resume from a verified checkpoint.

## 9. Release acceptance gate

A skill is enabled for ordinary use only after:
1. A real local adapter is registered in the production composition root.
2. Its requested capability health check passes on the target device.
3. Unit/contract tests cover valid, invalid, cancellation and failure paths.
4. An integration test produces a real artifact.
5. Independent validation checks the artifact and writes evidence.
6. The workflow orchestrator can consume its artifact output.
7. Privacy, rights, local model-pack and owner-approval behavior is tested.
8. The UI shows the true readiness state and lets the owner preview the output.
9. The relevant Android 11 / target-device test passes for device-side behavior.

A planned capability may be visible in the catalogue, but must be disabled with a truthful reason until all required gates pass. No mock output, placeholder file, fabricated progress, fake provider response or model self-rating may satisfy this contract.


## Additional feature-branch reliability work — 2026-12-28

- Generic registered-skill execution preserves transient I/O retryability through `TaskOrchestrator` so `SkillExecutionWorker` can retry rather than treating every failed domain result as terminal. Validation/permission errors are not marked retryable. The Agent Boardroom also propagates retryable specialist failures to `AgentTaskWorker`, which persists `RETRYING` and replays the same task while retaining completed agent reports; terminal validation/permission failures do not trigger WorkManager retry.
- Normal/Dark Board task assignment now rejects empty or cross-board agent IDs. Runtime-only SYSTEM retry telemetry is excluded from agent-contribution verification after resume.
- The narration PCM sound pipeline propagates WorkManager cancellation through the streaming level gate, mixer, peak master and analyzer. Partial gate output is deleted on cancellation before it can be mistaken for a completed stem. The Sound Designer stages all intermediate WAVs in a per-run private directory and promotes only completed mix/master files; cancellation/failure removes the staging directory.

All listed changes have source commits and focused unit tests, but none are claimed as passing until the Android unit-test/build workflow is actually run.


## New media implementation slice — 2026-12-28

- `CreatorOpenTimelineIo` now exports DEADSHOT timelines as OTIO JSON `Timeline.1` / `Stack.1` / `Track.1` / `Clip.2` / `Gap.1` structures with rational frame-rate timing, asset identifier references, and DEADSHOT evidence/narrator metadata. Its import path accepts this DEADSHOT-authored interchange, checks track/clip/gap timing against the embedded project contract, and rejects unsupported effects/markers or generic OTIO lacking trusted DEADSHOT metadata. This is a bounded round-trip interchange slice, **not** a complete generic OTIO implementation.
- PCM analysis now calculates streaming K-weighted EBU R128 / BS.1770 integrated loudness for 48 kHz mono/stereo sources using 400 ms blocks, 75% overlap, absolute and relative gating. The Sound Designer report includes the LUFS measurement when a full block exists. It still does not implement true-peak oversampling, loudness-range analysis, RNNoise, or licensed music/ambience/SFX stem ingestion.
- Added focused OTIO round-trip/tamper tests and LUFS sample-rate/duration tests. These tests are committed but have not been executed in this session.


## Native RNNoise and OTIO integration slice — 2026-12-28

- RNNoise uses Xiph source revision `904a876dce1f9ab8860c0a5000ed151f9f6eef58` and the `0b50c45` model archive, verified against SHA-256 `4ac81c5c0884ec4bd5907026aaae16209b7b76cd9d7f71af582094a2f98f4b43`. The upstream collaborator clarified in issue #284 that the model data may be used under CC0 or BSD-3-Clause; DEADSHOT uses BSD-3-Clause and ships the corresponding notice.
- The native Android build now compiles the RNNoise C sources and JNI bridge into `ai-chat`. `CreatorRnnoiseProcessor` streams 16-bit mono/stereo WAV input through 48 kHz mono RNNoise frames, resamples safely, flushes the one-frame look-ahead without losing the final frame, preserves exact duration, and atomically commits only complete output.
- The Sound Designer's production default is the JNI RNNoise processor. Host JVM tests inject a deterministic PCM test engine; this verifies Kotlin framing/resampling/cancellation logic, not the compiled native model's acoustic quality.
- `CreatorOpenTimelineIo` exports/imports DEADSHOT-authored OTIO JSON using standard Timeline/Stack/Track/Clip/Gap structures and rational frame timing. Generic third-party OTIO import, effects/transitions and arbitrary source relinking remain unsupported.
- Integrated LUFS is measured for 48 kHz mono/stereo PCM. True-peak oversampling remains outstanding.


## Three-Short batch orchestration — 2026-12-28

- `CreatorWorkflowPlanFactory.createThreeShortsBatch` accepts exactly three distinct story angles and creates three independent YouTube Shorts workflow/project IDs, each with its own vertical 1080x1920 timeline, narration, preview and QA plan.
- `CreatorShortsBatchRunner` executes the three plans sequentially through the live `WorkflowOrchestrator` and shared `SkillRegistry`. One Short's failure does not discard the other Shorts' results. The host receives a completion callback after each Short and may supply verified successful-step results when resuming.
- The batch runner is now exposed by `DeadshotRuntime`; it is backend-only and creates no Studio UI. The batch plan and successful-step results are now stored in an AES-GCM/Android Keystore journal, and `CreatorShortsBatchWorker` executes the batch through WorkManager using only the opaque batch ID as input. It checkpoints after each successful non-text-only step, retries transient I/O failures and retains recoverable state after blocked/failed runs. This is source-integrated but not yet build/device-verified. Full media completion still depends on actual skill readiness, final QA and owner approvals.


## Tesseract OCR implementation note

The `tesseract_ocr` capability is backed by the single-threaded Tesseract4Android 4.9.0 / Tesseract 5.5.1 adapter, an app-private traineddata store, a bounded bitmap decoder, and a WorkManager worker. The skill accepts only app-private image paths; the runtime import/queue gateway accepts owner-selected Android document URIs. English and Bengali v4 language packs are downloaded on demand from a pinned official tessdata_fast commit and checked against immutable Git blob IDs; other languages require owner import of a compatible v4 traineddata file. The adapter is source-integrated but must remain **Integrated / Not device verified** until dependency resolution, native loading, real image recognition, Bengali language-pack handling, WorkManager recovery and target-device memory use pass tests.
