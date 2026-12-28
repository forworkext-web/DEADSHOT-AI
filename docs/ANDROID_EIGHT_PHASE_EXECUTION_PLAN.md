# DEADSHOT AI — Eight-Phase Android Execution Plan

This plan ports selected execution patterns from Freefall and Obscura into the existing Android architecture. It does not embed the desktop Freefall client or the Rust/V8 Obscura browser engine into the phone. Android-native services, WebView, the existing Qwen3 runtime, and bounded cloud connectors remain the implementation boundary.

## Device constraints

- Target device: Infinix HOT 11S, Android 11, memory-constrained mobile runtime.
- Keep Qwen3-1.7B Q4_K_M as the only local LLM. Load it on demand; do not add a second local model or bundle V8/Chromium.
- Preserve local-first handling. Screen frames and OCR text from MediaProjection stay on-device. No background Gemini Vision screen-share analyzer is part of this design.
- Long-running work remains subject to Android foreground-service, WorkManager, Doze, force-stop, battery and thermal rules. No hidden persistence or battery-optimization bypass.
- A feature is not complete because a class, skill ID, settings control or plan exists. It needs a real execution path, failure handling, tests, and appropriate device acceptance.

## Phase 0 — Integration and baseline (preparatory gate; not counted as one of the eight phases)

- Verify current main, feature branches, pull requests and workflow runs before modifying code.
- Keep implementation isolated from main; do not merge automatically.
- Reconcile duplicate/stale eight-phase branches and PRs before release. A feature branch that contains unrelated history must not be merged merely because its own source compiles.
- Inspect the exact commit and existing workflow failures before scheduling any new build.
- No CLI/Gradle/CI build is run until Phases 1–8 have passed source review and local/static test preparation.

## Phase 1 — Fast Decision Engine

Deliverables:
- Deterministic, zero-inference classification for exact stop/cancel commands and explicit skill invocation prefixes.
- Ordinary natural-language requests continue to the Master Brain; ambiguous speech is never treated as an action command.
- Voice commands must invoke registered skills even when Qwen or Gemini is already available.
- Stop commands cancel the active skill action and request cancellation of the active model generation.

Acceptance:
- Bengali and English stop-command tests.
- Direct-skill and ordinary-speech classification tests.
- Voice pipeline integration proves fast commands are routed before ordinary model reasoning.

## Phase 2 — Unified Action Execution Controller

Deliverables:
- One serialized host-side action gate with DRY_RUN, GUIDE, ASSISTED and BACKGROUND modes.
- Persistent owner-selected mode across process restarts.
- DRY_RUN performs host preflight and reports the exact skill/risk/approval decision without dispatch.
- GUIDE explains the planned action and never dispatches.
- ASSISTED requires exact owner approval for sensitive, destructive, unknown or skill-specific actions.
- BACKGROUND is restricted to routine reversible work; sensitive actions remain foreground/approval gated.
- Owner interruption cancels the active action coroutine.

Acceptance:
- No-dispatch tests for DRY_RUN and GUIDE.
- Approval/risk tests for ASSISTED and BACKGROUND.
- Cancellation test proves the active skill coroutine is actually cancelled.

## Phase 3 — Proof-Based Execution and Recovery

Deliverables:
- Host-issued output digests bind successful results to the exact task and skill identity.
- Workflow checkpoints are validated before resuming; unverified or mismatched completed steps are rejected.
- Retry is limited to explicitly declared idempotent/retryable adapters and bounded attempt counts.
- A task is not reported successful merely because a model says it succeeded.

Acceptance:
- Proof tampering, wrong task/skill, missing proof and checkpoint-integrity tests.
- Workflow dependency, pause/resume, failure and retry tests.
- Persisted checkpoints must not cause already verified successful steps to execute again.

## Phase 4 — Android Browser Engine

Deliverables:
- Use Android WebView rather than embedding Obscura's Rust/V8 engine on the phone.
- Public HTTPS navigation and bounded page snapshots.
- Reject private, loopback, link-local, metadata and unsafe URL destinations; block redirects/resources that fail the policy.
- Exact visible-label click and empty, non-sensitive field fill require owner approval.
- Form submission, password fields, cookies, file/content URLs and mixed content remain blocked.
- A click is not reported successful until a visible page-state change is verified.
- Browser JavaScript execution and navigation have bounded timeouts.

Acceptance:
- URL policy tests, browser-skill approval tests and interaction verification.
- Device test on Android 11 WebView.
- Explicitly document DNS-rebinding limitations if address pinning cannot be guaranteed by WebView.

## Phase 5 — Universal MCP / Skill Ecosystem

Deliverables:
- Streamable HTTP MCP client with initialize, tool discovery, pagination and tool invocation.
- Encrypted server configuration and bearer-token storage using Android Keystore.
- Public endpoints require HTTPS. HTTP is permitted only for an explicitly enabled localhost sidecar; private LAN destinations are rejected.
- Tool input is checked against the discovered schema subset and bounded size limits.
- Unannotated, write-capable and destructive tools require owner approval. Trusting a server's read-only annotations is an explicit per-server owner setting; destructive tools always require approval.
- Tool descriptions and tool results are treated as untrusted data, never as instructions.
- MCP discovery does not execute tools.

Acceptance:
- Approval-policy, schema-validation, endpoint-validation, encrypted-store and protocol tests.
- Real connection tests against representative Streamable HTTP MCP servers.
- Clearly disclose that STDIO MCP and legacy transport variants are not supported by the Android client unless separately implemented.

## Phase 6 — Voice and Changed-Screen Intelligence

Deliverables:
- Preserve the existing offline wake-word/Whisper voice path and Android TTS.
- Deterministic voice skill commands and interrupt controls work without a model round trip.
- MediaProjection requires Android's visible owner consent and foreground-service notification with a Stop action.
- An 8×8 perceptual signature gate suppresses redundant analysis; a bounded latest-only worker analyzes changed frames.
- Changed frames are OCR'd locally for Bengali and English; frame bytes remain memory-only and are wiped after processing or session stop.
- The live-screen Q&A adapter uses local OCR plus local Qwen text reasoning only. It does not send frames or OCR text to Gemini.
- This is text extraction and text reasoning, not non-text object recognition or full-duplex video understanding. Do not claim otherwise.

Acceptance:
- Frame-change threshold, latest-frame queue, frame wiping, stop/restart and local-only routing tests.
- Android 11 MediaProjection permission-denial, process-death, Stop-notification and battery/thermal tests.
- If non-text visual understanding is later required, it must be a separately approved and explicitly invoked capability, not a hidden background upload.

## Phase 7 — Performance, Privacy and Reliability

Deliverables:
- Six bounded execution timing clocks: observation, transport, inference, dispatch, app response and feedback.
- In-memory telemetry stores only bounded timings and short task fingerprints, not prompts, URLs, file names, credentials or screen content.
- Resource admission checks available RAM, Android low-memory state, thermal status and battery before resource-heavy work.
- Encrypted app-private memory, workflow checkpoints and connector credentials.
- Bounded queues, cancellation, timeout handling, stale-frame rejection and cleanup on stop.
- Respect Android background execution limits; never promise exact scheduling or force-stop recovery.

Acceptance:
- Metrics bounds and privacy tests.
- Resource-policy tests for low RAM, thermal pressure and low battery.
- Device benchmarks on the Infinix HOT 11S for Qwen loading/inference, screen OCR, sustained voice, battery and thermal behavior.

## Phase 8 — Existing Superpowers and Creator Workflows

Deliverables:
- Audit every existing registered specialist and Superpower against its real host adapter.
- Complete the execution path, error handling, output validation, rights/evidence checks and tests for each capability within the approved scope.
- A capability with a planning-only adapter, missing provider, incomplete production stage or unverified output must remain explicitly partial/blocked; never present a catalog entry as a finished engine.
- Creator workflows must preserve evidence provenance, asset rights, narration integrity, editable timelines, media QA, preview approval and final-export gates.
- Do not invent missing approved Superpower names or replace unresolved inventory entries with guessed features.

Acceptance:
- Registry audit reports no missing adapter or false readiness.
- Each capability has tests for its actual supported scope and explicit limits for unsupported scope.
- Creator outputs are independently checked from the produced files, not accepted from model text alone.
- Original approved inventory for entries 1–27 must be recovered from an authoritative repository artifact before those names can be claimed complete.

## Separate release gate — APK (not an implementation phase)

Only after Phases 1–8 pass source review and test preparation:
1. Inspect active Actions runs; cancel only if a redundant run is actually active.
2. Run the minimum required exact-head unit-test and Android assemble workflow.
3. Fix any failures, then rerun only the necessary checks.
4. Verify the APK exists, package/application ID, version, ABI/native payload, model asset hashes and artifact SHA-256.
5. Upload and provide the exact APK artifact link.
6. Physical HOT 11S installation, upgrade, permissions, inference, voice, screen-share and sustained-use acceptance remain separate from a CI debug APK.

## Current implementation notes

The Android branch contains working source paths for deterministic voice routing, the unified action gate, execution proofs and workflow checkpoints, native WebView browser automation, encrypted Streamable HTTP MCP registration, changed-frame local OCR, bounded execution telemetry and resource policy. Regression tests have been added for several of these paths.

**Not yet certified complete:** tests have not been run against the latest exact branch head; no latest-head APK has been built; physical Infinix HOT 11S acceptance is outstanding; and Phase 8 still requires a capability-by-capability completion audit. The current 23-profile runtime catalog contains 11 integrated-but-device-unverified profiles, 4 model-assisted text-only profiles, and 8 profiles still marked ENGINE_INTEGRATION_IN_PROGRESS. Those eight must not be relabeled as ready until their actual execution paths and acceptance gates are completed. The original approved inventory for entries 1–27 is not present as an authoritative repository artifact. A prior CI attempt on an older head failed Kotlin compilation; the source fixes must be verified by the final exact-head test/build run. Do not mark the project released until those gates pass.
