# DEADSHOT AI — Beast Mode Full Upgrade Execution Tracker

**Execution branch:** `beastmode/full-platform-upgrade`  
**Starting point:** `upgrade/master-blueprint-v3-qwen3-background`  
**Protected baseline:** `main` (no direct writes)  
**Rule:** Every capability is marked READY only after source implementation, automated tests, build verification, and the applicable runtime/device acceptance. A roadmap entry is not evidence of implementation.

## Owner requirements and non-negotiable constraints

- One Android app and one unified ChatGPT-inspired interface. The normal Chat surface is the command centre; History, Settings, Tools/Connections are supporting destinations. Creator Studio, photo/video editing, research, automation and agent skills are backend workflows, not separate apps or tool menus.
- Qwen3-1.7B is the selected offline Master Brain. Keep exactly one local LLM loaded at a time. Do not restore FunctionGemma as a concurrent model. Keep rollback source until Qwen passes target-device acceptance.
- Online providers are configured from the owner's API key. Discover compatible models/capabilities automatically; benchmark once after provider/model setup and cache the result. Re-evaluate only on key/provider/model/network changes, failure, or stale cache. Do not run a full benchmark for every prompt.
- Route each request to the fastest eligible provider that meets capability and privacy rules. Local-first for private/offline work; online models are optional and never receive confidential/local-only content.
- No artificial application-level conversation ceiling. Respect the selected model's real context window and phone memory; use encrypted local history, summaries, retrieval and explicit context handoff. Qwen3-1.7B's advertised context is not a guarantee that the HOT 11S can safely allocate it.
- No user media/project files in cloud storage, GitHub, or CI artifacts. Project files and memory remain app-private/local. GitHub is for source code only.
- External account actions, publishing, destructive changes, permissions and other consequential actions require explicit owner approval.
- No arbitrary model-generated shell execution. Tools must be registered, typed, permission-scoped and independently verified.
- Keep the stable application ID `com.deadshot.ai`; do not ship a repair/suffix package as the final upgrade. Do not break existing encrypted local data or signing/upgrade compatibility.
- Target device acceptance: Infinix HOT 11S, Android 11, Helio G88, 6 GB RAM, arm64, no root. Physical-device tests cannot be substituted by CI.
- Background execution must follow Android lifecycle, Doze, battery, foreground-service and force-stop rules. Never claim impossible always-on execution or bypass OS restrictions.

## Phase plan and acceptance gates

| Phase | Scope | Required exit evidence |
|---|---|---|
| 0 | Repository audit, backup, branch and migration integrity | Confirm base/head, PRs, source snapshot manifest and restore checks; preserve `main`; publish audit |
| 1 | Unified architecture and capability registry | One orchestrator, typed tool registry, dependency/readiness states, approval policy and architecture tests |
| 2 | Qwen3-1.7B Master Brain | Pinned model metadata/hash, resumable download, verified GGUF, one native runtime, bounded context, load/inference tests; HOT 11S acceptance |
| 3 | Automatic online-provider intelligence | API-key connection test, model discovery, capability matching, one-time benchmark cache, safe routing and fallback tests |
| 4 | Long-term local context and memory | Encrypted Room history, summaries, retrieval, context handoff, deletion/export lifecycle and privacy tests |
| 5 | Premium unified chat UI | Streaming, Markdown/code, edit/regenerate/stop, history continuation, adaptive composer, accessibility and responsive UI tests |
| 6 | Universal tools/plugins/connectors | Typed manifests, permissions, OAuth/API-key vault, health checks, approval gates, timeout/retry and execution receipts |
| 7 | Superpowers 1–42 | Each power mapped to a real engine, readiness state, input/output contract and isolated tests; no UI-only claims |
| 8 | GitHub Repository Intelligence | Search/review, license/security/dependency/device checks, provenance and safe code-port workflow |
| 9 | Autonomous coding agent | Context-aware edits, sandboxed build/test/repair loop, resource/network limits, branch/PR creation and rollback |
| 10 | Photo editing engine | Crop, transform, filters, color, masks/layers, retouch, background/object operations, batch processing and output QA |
| 11 | Video editing and animation | Timeline model, MediaCodec/Media3 pipeline, selective FFmpeg, GPU effects, animation, preview/render/cancel/resume and QA |
| 12 | Documentary production / Cosmic Lens | Verified research, claim-to-scene traceability, one narrator, visual/audio production, 2K cap, exactly 3 Shorts, 3 or 5 thumbnails, metadata/references and approval gate |
| 13 | Voice and vision | Wake word, speech recognition, Tiny-Swara/Mithi adapters only if runtime/weights validate, Android-native screen capture/accessibility and lifecycle tests |
| 14 | Social media command centre | Per-platform OAuth scopes, account health, media upload, metadata review, approval, upload recovery and platform-specific capability gaps |
| 15 | Scheduler and automation | User-defined schedules, triggers, idempotency, retries, pause/resume, audit history and approval-aware execution |
| 16 | Security and performance | Keystore, least privilege, encrypted local data, dependency/license audit, memory/thermal/battery profiling and attack-surface tests |
| 17 | Independent triple verification | Unit/integration/build checks plus artifact integrity and independent output validation; evidence attached to each release candidate |
| 18 | Final APK/release | Stable app identity, signing/upgrade compatibility, clean install + upgrade tests, APK hash, release notes and device acceptance |
| 19 | Autonomous background intelligence | WorkManager for deferrable work, foreground service for user-visible long work, checkpoints, recovery, notifications, constraints and force-stop/Doze tests |

## Background execution contract (Phase 19)

- Persist task identity, state, idempotency key, progress, retry count and checkpoint references in encrypted local storage. Worker input contains identifiers only; no scripts, credentials or media payloads.
- Use unique WorkManager work for deferrable/retryable tasks. Use a foreground service only for long-running work that is actively user-visible and meets current Android policy. Use coroutines for in-process concurrency; never create a second local LLM.
- Checkpoint after each safe stage. On app relaunch, reconcile interrupted tasks and offer resume/retry/stop. Never duplicate uploads, publishes, renders or destructive operations.
- Apply network, charging/battery, storage, thermal and memory constraints. Pause safely when the device is hot, low on battery/storage, offline, or memory constrained.
- Notify on start, progress, approval needed, completion and failure. User can pause/cancel where the underlying operation supports it.
- Android force-stop, Doze, OEM battery controls and foreground-service limits may defer or stop work. Recover only when Android permits and the app is next eligible; do not promise hidden 24/7 execution.

## First repository audit — 2026-12-24

- Repository: `forworkext-web/DEADSHOT-AI`; default branch `main`; repository is public and linked GitHub account has push/admin permission.
- Existing safety branches include source snapshot backups and the Qwen/WorkManager upgrade branch.
- PR #16 is a draft titled “Qwen3-1.7B Master Brain + resumable background workflows”. Its description states that the model and basic Creator workflow worker are wired, but CI and HOT 11S runtime tests are not yet proven; automatic provider benchmark/routing, general background jobs, approval/resume UX, editing engines, social coverage, signing and package identity remain open.
- PR #13 and #15 are older FunctionGemma-based proposals. Do not merge them over the selected Qwen3 direction.
- Current root README reports a reconstructed project, restored source snapshot and selected documentary pipeline foundations, but explicitly does not claim production readiness.
- The Qwen/background branch README describes Qwen3-1.7B Q4_K_M with a bounded 4K context and 512-token output budget. This differs from the earlier PR #16 description's Q8_0 wording; resolve model filename/quantization/hash consistently before release.
- The inspected Android manifest includes network, microphone, wake-lock, notifications and foreground-service permissions plus audio, screen capture and accessibility services. Each permission/service must be justified by a user-visible feature and verified against Android 11 and current target-SDK rules.
- The inspected Gradle file includes WorkManager 2.12.0. Debug builds append `.repair` to the application ID and label; this is not acceptable for the final upgrade APK. Preserve a non-destructive debug path while preparing a signed, upgrade-compatible release.
- The app is arm64-only, minSdk 30, compileSdk 36, package namespace/application ID `com.deadshot.ai`. Check targetSdk/foreground-service behavior and real device compatibility before release.
- The root README and PR audit report missing/partial sound design, three-Shorts batch orchestration, final delivery package, YouTube approval/upload UX, Tiny-Swara/Mithi adapters and physical-device acceptance.

## Execution status vocabulary

- **READY:** implementation exists and all relevant automated + runtime acceptance evidence passes.
- **PARTIAL:** some executable path exists, but required behavior or acceptance evidence is missing.
- **MISSING:** no working implementation found.
- **BLOCKED:** cannot proceed without external authorization, secret, device test, platform review, or unavailable build capability.

Never promote PARTIAL/MISSING/BLOCKED to READY based only on documentation, UI, a successful compile, or a CI run.

## Immediate next implementation sequence

1. Inspect the full Qwen/background branch diff against its base and map every existing engine to this phase matrix.
2. Resolve Qwen quantization/model-hash discrepancy and verify the download/load/error lifecycle.
3. Add tests for one-model-at-a-time enforcement, provider benchmark cache invalidation and privacy-safe routing.
4. Expand resumable task orchestration from Creator-only to a typed task registry without passing payloads/secrets through WorkManager input.
5. Fix the final application identity/signing strategy before producing an owner-upgrade APK.
6. Continue through UI, tool registry, media engines, connectors, verification and release gates in small auditable commits.

**Current truth:** this tracker is the first audit artifact on the execution branch. It is not a claim that the full plan or any unverified capability is complete.
