# DEADSHOT AI — Project Evolution X Execution Record

Status: implementation branch opened; baseline audit started. This file is an execution contract, not a claim that the five phases are complete.

## Non-negotiable architecture
- Qwen 3 1.7B remains the Local Master Brain. Any alternative is isolated to a non-destructive experiment until it passes physical-device acceptance.
- Dual-Brain means Gemini/local-Qwen provider routing. Dual Character means Normal/Dark identity and presentation. They must remain independent.
- Target: Infinix HOT 11S, Android 11, 6 GB RAM, no root. Do not keep all speech/model runtimes resident at once.
- Offline-first for local chat, wake-word standby, basic commands and local memory. Cloud features are optional and require a validated network.
- Sensitive or consequential actions remain approval-gated. No hidden remote pairing or unapproved publishing.
- Front navigation remains Chat, History, Settings. Studio/creator workflows remain chat/voice-driven backend capabilities.

## Phase 1 — Core performance
Audit baseline already located: adaptive ModelRouter, ProviderPerformanceStore, LocalModelMemoryBudget and Qwen3LoadGate exist. Work still requires end-to-end measurement and regression verification.
Acceptance:
- time-to-first-token and end-to-end latency are measured separately for Qwen and Gemini;
- streaming, cancellation, bounded retries and offline fallback are verified;
- memory admission accounts for concurrent audio/UI workloads, not only model file size;
- cold-start, warm-start and model-load failure diagnostics are actionable;
- no unbounded queue, duplicate inference or stale result can block chat.

## Phase 2 — Offline and online intelligence
Existing baseline includes Qwen/Gemini providers, local knowledge, wake-word/ASR/TTS components and an adaptive router.
Acceptance:
- local Qwen chat works without network and remains the master;
- Gemini connection is explicitly verified and never silently receives confidential requests;
- wake-word standby starts only after permission/consent and reports detector readiness truthfully;
- wake-word detection, Voice Mode On/Off, Whisper ASR and Bengali TTS are validated on the target phone;
- audio models load on demand and are released when no longer needed;
- offline requests queue safely only when the action is safe to defer.

## Phase 3 — Autonomy engine
Existing baseline includes TaskOrchestrator, approval-aware skills, WorkManager scheduling and creator project history.
Acceptance:
- tasks have durable IDs, checkpoints, bounded retries, cancellation and resume;
- dependencies and required permissions are checked before execution;
- destructive, financial, publishing, account and external communication actions require explicit owner approval;
- execution status reflects real tool results, never model-generated claims;
- background jobs survive process death and expose useful failure reasons.

## Phase 4 — Visual evolution
Existing baseline includes a native Compose Orb, Normal/Dark palettes and state-driven animation.
Acceptance:
- Normal and Dark remain separate visual/personality skins, not provider selectors;
- Orb has truthful idle/listening/thinking/speaking/error/offline states;
- reduced-motion and battery-saver behavior avoid unnecessary continuous animation;
- chat remains responsive with keyboard, streaming, markdown/code, stop/regenerate/edit and history flows;
- front navigation remains Chat, History, Settings.

## Phase 5 — Integration and verification
Acceptance:
- unit tests and Android build pass on the exact final commit;
- APK artifact is uploaded and checksum/manifest verified;
- Android 11 permission, audio, model-load, offline/online and UI smoke tests pass;
- target-device testing is recorded separately from emulator/CI tests;
- unresolved limitations are listed explicitly; no phase is marked complete on registry presence alone.

## Current verified facts
- Source branch at start: `fix/adaptive-dual-brain-runtime-2026-12-27`, commit `d32955710fc9c5f5a21734f159570625f771bbdf`.
- Existing PR #60 is Draft and remains unmerged.
- The latest known Android CI attempt was cancelled during Gradle setup before project tests/build; it did not produce an APK.
- The source already contains adaptive routing, Qwen memory budgeting, task orchestration, a Compose Orb, character-mode separation, audio runtimes and creator-media components. Presence in source is not proof of end-to-end operation.
- No physical Infinix HOT 11S verification is available from this execution environment.


## Owner-confirmed five-phase scope (2026-12-27)

The owner explicitly requires all five phases as one coordinated upgrade. The following items are mandatory implementation scope, not optional suggestions.

### Phase 1 — Core Performance
- [ ] Smart provider/model router with measured latency and eligibility-aware fallback.
- [ ] Token streaming and responsive cancellation.
- [ ] Runtime memory optimization for the 6 GB target, including concurrent audio/UI pressure.
- [ ] Stable model loading/unloading, duplicate-load prevention and actionable diagnostics.
- [ ] Bounded cache with model/config fingerprints and invalidation.
- [ ] Resource scheduler aware of available RAM, thermal state, battery and foreground priority.

### Phase 2 — Offline & Online Intelligence
- [ ] Offline Qwen chat, local memory and safe local commands.
- [ ] Online Gemini integration with explicit connection validation.
- [ ] DEADSHOT wake-word standby, command ASR and Bengali/English TTS.
- [ ] Dual-Brain provider routing; keep it independent from Normal/Dark character selection.
- [ ] Network-loss fallback to local Qwen, with clear user-visible state.
- [ ] Background processing with durable work, constraints and cancellation/resume.

### Phase 3 — Autonomous Engine
- [ ] Task planner that turns an approved request into validated steps.
- [ ] Agent coordinator with dependency-aware execution and bounded concurrency.
- [ ] Durable checkpoints, retry policy, pause/resume/stop and error recovery.
- [ ] Permission-aware execution and least-privilege access.
- [ ] Explicit owner approval for sensitive, destructive, external-communication and publishing actions.
- [ ] Status derived from actual tool results, never generated claims.

### Phase 4 — Visual Evolution
- [ ] Distinct Normal and Dark skins, independent from provider routing.
- [ ] State-driven Orb animation and micro-interactions.
- [ ] Listening/thinking/speaking/offline/error indicators.
- [ ] Battery-aware animation and reduced-motion support.
- [ ] Chat UI streaming, markdown/code, edit/regenerate/stop and keyboard-safe composer.
- [ ] Complete Settings experience while preserving Chat, History, Settings navigation.

### Phase 5 — Full Integration & Testing
- [ ] Integration tests across router, audio, task engine, UI and persistence.
- [ ] Unit tests and Android build on the final commit.
- [ ] APK artifact, package/signature/manifest and SHA-256 verification.
- [ ] CI smoke tests and artifact retrieval verification.
- [ ] Physical Infinix HOT 11S Android 11 checks: install/launch, permissions, Qwen load, offline chat, online fallback, wake-word, ASR/TTS, chat UI and thermal/battery behavior.
- [ ] Record physical-device evidence. Emulator/CI cannot substitute for phone testing.

## Status correction
As of this commit, none of the owner-confirmed implementation checkboxes above is being claimed complete by this execution record. Existing source components are baseline assets only. The branch currently contains this scope record; code implementation, CI and physical-device acceptance remain outstanding. A phase may be marked complete only when its acceptance evidence is linked here.

## Execution rule
Implement and test code in small coherent batches on this branch. Update this record only when evidence exists. Do not mark all five phases complete until the final CI build and the device acceptance gate have passed.


## Implementation batch — 2026-12-27 (PR #61; validation pending)

The following concrete code changes are committed on this branch:
- `AudioFrameBus.kt`: per-consumer serial workers with bounded queues, isolated PCM frame copies, drop-oldest overload behavior, and dropped/failed frame counters. Capture no longer waits for a slow ASR/VAD/wake-word processor.
- `Qwen3Runtime.kt` + `LocalModelMemoryBudget.kt`: model admission now reserves foreground UI RAM and scales additional reserve by the active audio processor count. Added pure admission tests.
- `DeadshotOrb.kt`: battery-saver and Android animator-scale checks select a static reduced-motion profile. Added profile regression coverage.
- `NarrationEmotion.kt`, `AndroidPlatformNarrationEngine.kt`, `BundledTtsNarrationEngine.kt`, `CreatorVoiceoverSkill.kt`: added cinematic/warm/curious/suspenseful/inspiring/somber/urgent/calm delivery profiles; Tiny-Swara receives speed and pitch controls, Android offline TTS receives speed and pitch, and Mithi Tiny receives bounded emotional pacing. The selected emotion/prosody is written to the narration manifest; narrator identity lock remains unchanged.
- Added/updated unit tests for audio fan-out, RAM admission, Orb reduced motion and emotion profiles.

Validation boundary:
- These changes are source-committed; no Android Gradle test/build result is claimed yet.
- Draft PR: https://github.com/forworkext-web/DEADSHOT-AI/pull/61
- CI run: https://github.com/forworkext-web/DEADSHOT-AI/actions/runs/52067354464 (queued at time of this note).
- No physical Infinix HOT 11S run has been performed. The above items must not be marked accepted until CI and device evidence are available.
