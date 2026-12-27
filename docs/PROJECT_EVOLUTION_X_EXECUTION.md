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

## Execution rule
Implement and test code in small coherent batches on this branch. Update this record only when evidence exists. Do not mark all five phases complete until the final CI build and the device acceptance gate have passed.
