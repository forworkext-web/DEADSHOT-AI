# DEADSHOT AI — Beast Mode Implementation Roadmap

A phase is not Ready merely because a screen, catalog entry, prompt, or plan exists. Ready requires an executable adapter, tests, independent output verification, and required owner/device acceptance.

## Architecture decisions
- One active local LLM: integrity-pinned Qwen3-1.7B Q4_K_M. The native llama.cpp singleton remains the only local LLM runtime. FunctionGemma source is retained for rollback/audit only and is no longer wired as the active provider.
- The mobile context starts at 4,096 tokens. A larger upstream context does not guarantee safe allocation on a 6 GB phone. Long conversations require local summaries, retrieval, and workflow handoff.
- Private data and media remain in app-private storage. API keys use Android Keystore-backed storage. No private project/media upload to cloud drives, GitHub, or build artifacts.
- Online providers remain optional, user-keyed and privacy-gated. Provider/model selection and any benchmark must be cached, never repeated for every prompt.
- Only the Android host executes tools. Model text is untrusted input; strict allowlists, approval gates, and verified receipts remain mandatory.
- Android background execution is best-effort under WorkManager/foreground-service rules. Force-stop, Doze, low-memory and OEM battery policy can suspend or stop work.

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
| 7 | 42 superpowers | Each capability linked to a tested real execution engine; no fake success states |
| 8 | GitHub repository intelligence | Search, license/security audit, compatibility checks, isolated porting |
| 9 | Autonomous coding agent | Sandboxed inspect/edit/build/test/repair/PR loop; no unrestricted production shell |
| 10 | Photo editing | Local crop/resize/color and verified AI adapters for semantic/generative editing |
| 11 | Video/animation | Timeline, native media render, animation, audio, preview, QA, rollback |
| 12 | Documentary production | Cosmic Lens workflow, source verification, rights gate, single narrator, 2K cap |
| 13 | Voice and vision | Wake word, ASR, Tiny-Swara/Mithi adapters, screen understanding, permission tests |
| 14 | Social connectors | Per-platform OAuth/scopes, policy-aware media upload and owner approval |
| 15 | Scheduler/automation | WorkManager queue, checkpoints, unique work, pause/resume, notifications |
| 16 | Security/performance | Keystore, least privilege, resource/thermal checks, dependency/license review |
| 17 | Triple verification | Unit, integration/CI, and device acceptance evidence |
| 18 | Final APK | Stable applicationId/signing/versioning and install-over-existing verification |
| 19 | Background intelligence | User-visible foreground work, persistent recovery, no hidden Android bypass |

## Status at this commit
- **In progress:** phase 0 branch isolation; phase 2 active local-provider migration and bounded 4K context.
- **Existing partial foundations:** encrypted project/history store, skill registry, strict workflow-plan parser, workflow checkpoints, Android screen-capture/accessibility declarations, voice capture/ASR assets, creator timeline/preview/export code, YouTube OAuth/publish job store.
- **Implemented in this update (CI pending):** Creator workflow queue via unique WorkManager requests; encrypted app-private checkpoint recovery; foreground progress notification; connectivity/battery/storage constraints.
- **Not yet Ready:** Qwen3 load/inference on Infinix HOT 11S; automatic provider benchmark; full workflow resume/approval UI; production photo/video generation; native Tiny-Swara/Mithi TTS; full social-platform coverage; Doze/thermal/permissions validation; stable release signing.
- Keep PR draft until CI passes and target-device acceptance is supplied. Do not merge or delete rollback source before acceptance.
