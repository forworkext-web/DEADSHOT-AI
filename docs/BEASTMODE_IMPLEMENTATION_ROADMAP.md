# DEADSHOT AI — Beast Mode Implementation Roadmap

A phase is not Ready merely because a screen, catalog entry, prompt, or plan exists. Ready requires an executable adapter, tests, independent output verification, and required owner/device acceptance.

## Architecture decisions
- One active local LLM: integrity-pinned Qwen3-1.7B Q4_K_M. The native llama.cpp singleton remains the only local LLM runtime.
- The mobile context starts at 4,096 tokens. A larger upstream context does not guarantee safe allocation on a 6 GB phone. Long conversations require local summaries, retrieval, and workflow handoff.
- Private data and media remain in app-private storage. API keys use Android Keystore-backed storage. No private project/media upload to cloud drives, GitHub, or build artifacts.
- Online providers remain optional, user-keyed and privacy-gated. Provider/model selection and any benchmark must be cached, never repeated for every prompt.
- Only the Android host executes tools. Model text is untrusted input; strict allowlists, approval gates, and verified receipts remain mandatory.
- Android background execution is best-effort under WorkManager/foreground-service rules. Force-stop, Doze, low-memory and OEM battery policy can suspend or stop work. No hidden bypass is permitted.
- The runtime is resource-constrained: one local LLM at a time, model loading on demand, and media/resource-heavy engines loaded only when a requested task needs them.

## Phase gates

| Phase | Scope | Exit evidence |
|---|---|---|
| 0 | Audit, backup, branch hygiene | Live repository/PR audit, preserved baseline, isolated branch |
| 1 | Unified architecture | One app shell, one runtime composition root, versioned backend capability registry |
| 2 | Qwen3 Master Brain | Pinned model, verified resumable install, one-engine lifecycle, RAM/context checks, real device inference |
| 3 | Automatic online-provider intelligence | User key test, provider discovery where supported, one-time cached benchmark, privacy routing |
| 4 | Long context and persistent memory | Encrypted local history, summaries, retrieval, bounded context assembly |
| 5 | Premium unified chat | Streaming, history, edit/regenerate/stop, Markdown/code, adaptive composer, accessibility |
| 6 | Tools/plugins/connectors | Versioned registry, preflight, readiness and approval contracts |
| 7 | Existing capabilities | Every existing capability linked to a real tested execution engine; no fake success states |
| 8 | GitHub repository intelligence | Search, license/security audit, compatibility checks, isolated porting |
| 9 | Autonomous coding agent | Sandboxed inspect/edit/build/test/repair/PR loop; no unrestricted production shell |
| 10 | Photo editing | Local crop/resize/color and verified AI adapters for semantic/generative editing |
| 11 | Video/animation | Timeline, native media render, animation, audio, preview, QA, rollback |
| 12 | Documentary production | Cosmic Lens workflow, source verification, rights gate, single narrator, 2K cap |
| 13 | Voice and vision | Wake word, offline Whisper ASR, OpenUltron-style Android SpeechRecognizer fallback, Android system TTS, screen understanding, permission tests |
| 14 | Social connectors | Per-platform OAuth/scopes, policy-aware media upload and owner approval |
| 15 | Scheduler/automation | WorkManager queue, checkpoints, unique work, pause/resume, notifications |
| 16 | Security/performance | Keystore, least privilege, resource/thermal checks, dependency/license review |
| 17 | Triple verification | Unit, integration/CI, and device acceptance evidence |
| 18 | Final APK | Stable applicationId/signing/versioning and install-over-existing verification |
| 19 | Background intelligence | User-visible foreground work, persistent recovery, RAM/thermal/battery deferral, Wi-Fi-only constraints, notification and device acceptance |

## Phase 19 — Background execution contract

- Enqueue long creator/multi-step work as unique WorkManager work. Duplicate enqueue requests for the same project keep the existing work rather than creating a second active execution.
- Keep WorkManager input minimal: only a validated project ID. Plans and successful-step outputs stay in the encrypted app-private project history/checkpoint store; credentials, prompts, media bytes and OAuth tokens are never placed in WorkManager input Data.
- Network work can require connected network or unmetered network. Explicit user instructions such as "Wi-Fi only" are converted to WorkManager's UNMETERED constraint; mobile data must not be used for those jobs.
- Keep battery-not-low and storage-not-low constraints. Before execution and before each workflow step, evaluate available memory, Android's low-memory signal, thermal status and battery level. Defer when available memory is below 512 MiB, Android reports low memory, thermal status is moderate or higher, or battery is below 15% while not charging. These are conservative initial policy thresholds and require HOT 11S benchmarking.
- On resource deferral, write the latest successful-step checkpoint and visible pause reason to encrypted project history, return WorkManager retry, and allow its backoff/OS scheduling to resume when possible. Completed step outputs are checkpointed before checking for pressure at the next step to avoid re-running an already-completed step unnecessarily.
- Use foreground WorkManager notification for user-visible long work, progress, and failure/status reporting. Notification delivery is subject to Android notification permission/channel settings.
- Cancellation is explicit through unique-work cancellation. Process death can be recovered by WorkManager when Android permits; force-stop, Doze, OEM power managers and OS quotas can still delay or stop work. Force-stop recovery is not promised until the owner launches the app again.
- No battery-optimization bypass, hidden service, persistent microphone restart, or unrestricted background execution is allowed.

## Status at this commit

- **Integration branch:** `integration/deadshot-openultron-superpowers-2026-12-27`, proposed through draft PR #66. `main` remains unchanged.
- **Implemented in source:** Qwen3-1.7B pinned local provider; cached Gemini probe; privacy-aware local-first routing; WorkManager checkpoint/resource policy; GitHub read-only audit; versioned/persisted Engine Registry; basic local Photo Studio; procedural timeline/MP4 preview/export; explicit Gemini personal-data consent control. These do not imply all features are production-ready.
- **Existing partial foundations:** encrypted project/history store, skill registry, strict workflow-plan parser, workflow checkpoints, Android screen-capture/accessibility declarations, voice capture/ASR assets, creator timeline/preview/export code, YouTube OAuth/publish job store.
- **Still not Ready:** exact latest integration-head CI; Qwen3 HOT 11S load/inference and sustained performance; physical Chat UX acceptance (streaming, edit/regenerate/stop and Markdown are implemented in source); all existing production capability engines; autonomous sandboxed coding/build/repair; full repository-to-engine intake; advanced photo AI; full soundtrack/Shorts/thumbnail delivery; HOT 11S Bengali offline voice-data, native TTS latency and speech intelligibility acceptance; complete social connectors; device permissions/Doze/thermal acceptance; production signing and install-over-existing migration.
- **CI note:** run #357 was started for the initial integration commit; later commits add further Security-screen/status copy and API-key-consent reset and need a fresh exact-head CI run.
- **Release gate:** source presence, candidate registration and an older CI pass do not prove readiness. Keep the PR draft until the latest exact head passes CI, artifacts verify and required device/owner acceptance passes.
