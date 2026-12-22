# DEADSHOT AI — Repository-wide Specialist Agent & Defect Audit

**Audit date:** 2026-12-22  
**Audited branch:** `feature/superpower-upgrade-roadmap`  
**Head:** `73ef9c2b7cd4d79252dc82532ba67686914f63d2`  
**Main branch:** unchanged by this audit  
**Scope:** tracked repository tree (594 entries), root Android project, runtime composition, specialist catalog/registrar, workflow plan factory/orchestrator, CI workflow and current-head Actions evidence.

## Executive verdict

**Not release-ready.** The repository has useful production foundations, but it does not yet provide a real, independently verifiable production engine for every specialist. Most of the 15 roles are still registered as model-assisted text/planning adapters. Calling all 15 “fully working agents” would be inaccurate.

The current-head commit has **no push-triggered GitHub Actions run**. This is consistent with the current workflow path filter: a documentation-only push does not match the listed push paths. The workflow also runs on pull requests targeting `main`, not pull requests targeting `feature/hybrid-brain-creator-skills`. Therefore the existing draft PR targeting the feature branch does not by itself provide the expected CI validation.

No APK build, unit-test execution, device test or successful release artifact is claimed by this audit.

## Verified architecture

- The root Android project uses `FunctionGemmaLocalProvider` as the bounded offline action router and optional Gemini as the online provider.
- FunctionGemma is not a general-purpose conversational model. It can expose only registered `FunctionCallableSkill` adapters; the current provider rejects image requests and unknown/unregistered tools.
- `ProfessionalSkillCatalog.runtimeProfiles()` sets four profiles to `INTEGRATED_NOT_DEVICE_VERIFIED` (research, voice, timeline materializer, video editor), sound design to `ENGINE_INTEGRATION_IN_PROGRESS`, and the remaining profiles to `MODEL_ASSISTED_TEXT_ONLY`.
- `ProfessionalSkillRegistrar` registers model-assisted adapters, not the named specialist's full production engine.
- Runtime explicitly registers voiceover, sound design, timeline materialization, video editing and scholarly research adapters.
- `WorkflowOrchestrator` checks adapter registration/readiness, dependency order and approval policy; missing adapters fail closed. This is a useful safety property and must not be weakened to make the dashboard appear complete.

## Specialist readiness — actual work still required

| Specialist | Current implementation evidence | Required real capability before “complete” |
|---|---|---|
| Research & Evidence Verification | Crossref / Europe PMC metadata and provisional evidence intake | General source discovery, source-text extraction, independent corroboration, contradiction handling, claim-level review and persistent evidence receipts |
| Documentary Story Architect | Model-assisted text adapter | Versioned story-arc/beat-sheet artifact grounded in reviewed evidence; deterministic structure and continuity validation |
| Documentary Scriptwriter | Model-assisted text adapter | Persisted script artifact, claim-to-line references, timing, originality checks and narration-block validation |
| Cinematic Storyboard & Visual Director | Model-assisted text adapter | Typed shot/scene manifest, actual trusted asset selection and per-beat visual coverage validation |
| Motion Graphics & Kinetic Typography | Model-assisted planning plus existing rendering foundations | Structured animation instructions consumed by renderer, frame/time validation and real rendered outputs |
| Voice Director | Android platform TTS WAV adapter | Target-device validation, voice lock, pronunciation checks, chunk continuity, audio-quality measurements and failure handling |
| Sound Designer | Local narration PCM mix and peak analysis | Trusted licensed music/ambience/SFX ingestion, multitrack mix, ducking, noise processing, LUFS/true-peak mastering and rights-aware report |
| Professional Video Editor | Local preview/render adapter | Real end-to-end 2K final render, preview approval binding, codec/decode QA, cancellation and process-death recovery on device |
| Timeline Materializer | Encrypted editable timeline adapter | Verified scene asset resolution, claim-to-beat mapping, complete moving-visual coverage and round-trip persistence validation |
| Thumbnail / Title / Metadata Strategist | Model-assisted text/concept adapter | Actual thumbnail image rendering/export, metadata schema validation and final-video consistency checks |
| Copyright & Licensing Auditor | Profile / text adapter and asset-record foundations | Machine-enforced licence scope/territory/commercial-use checks, attribution output and fail-closed export gate |
| Independent Documentary QA | Model-assisted text adapter plus media-QA foundations | Independent deterministic checks for evidence, visuals, audio, rights, file integrity and matching export receipt |
| YouTube Channel & Analytics Strategist | YouTube API/OAuth foundations | Working channel dashboard, pagination, provenance-bound competitor data, analytics experiments and verified live account tests |
| Project Memory & Version Archivist | Encrypted stores/history foundations | Complete UI and tested save/version/archive/restore/delete/permanent-delete lifecycle with integrity receipts |
| Production Workflow Orchestrator | Dependency-aware preflight and sequential workflow execution | Durable queue/checkpoints, verified idempotency, bounded recovery, specialist artifact contracts and end-to-end resume tests |

## Concrete repository findings

### 1. Current-head CI is not evidenced
- Current branch head: `73ef9c2b7cd4d79252dc82532ba67686914f63d2`.
- No push workflow run is returned for this exact SHA.
- `.github/workflows/android-build.yml` has a push path filter that excludes `docs/**`; this audit commit changed documentation only.
- Its `pull_request` trigger is restricted to PRs targeting `main`. PRs targeting the feature base do not run this workflow through that trigger.
- Action required: run the workflow against the exact candidate head using a supported dispatch or a CI-eligible PR. Do not use an older run as evidence for the current head.

### 2. Legacy source overlay has stale model architecture text
- `source-overlay/app/src/main/java/com/deadshot/ai/DeadshotRuntime.kt` still documents Qwen as the local Master Brain and wires the older LocalLlamaProvider path.
- The current root project `app/src/main/java/com/deadshot/ai/DeadshotRuntime.kt` wires FunctionGemma and Gemini.
- CI's project-selection step builds the reconstructed root project when present, so the stale overlay is not the selected current build source in this workflow. Nevertheless, the repository contains conflicting architecture snapshots. Label the overlay as legacy/recovery-only or reconcile it before future reconstruction, migration or manual builds.

### 3. Specialist status must remain truthful
- Runtime catalog reports 4 integrated-but-not-device-verified profiles, 1 partial engine, and 10 model-assisted text/planning profiles.
- Do not change readiness labels to “complete” merely because the skill is in the catalog or a text adapter is registered.
- FunctionGemma currently only routes callable skills; it does not make every specialist an offline callable production agent.

### 4. Creator plan requests more than current adapters can deliver
- The deterministic documentary/Shorts plan includes research, story, script, storyboard, motion, voice, timeline, sound, editing, rights, packaging, channel analytics, QA and archive steps.
- Several of these steps resolve to text-only adapters. The workflow correctly marks such outputs as text-only, but the resulting plan cannot yet be treated as a fully rendered, rights-cleared, fact-verified documentary pipeline.
- Some step instructions request artifacts or verification that their currently registered text adapters cannot produce. These instructions must be reconciled with typed adapter contracts and capability-aware planning before release.

### 5. Gradle/dependency upgrade coordination needs review
- Root `build.gradle.kts` pins Android Gradle Plugin 9.3.0 and Kotlin Compose plugin 2.4.21.
- Root `app/build.gradle.kts` pins Compose BOM 2025.05.00 and Commons Compress 1.27.1, while open Dependabot PRs propose newer versions (including AGP 9.5.3, Gradle 9.9.4, Compose BOM 2026.12.00 and Commons Compress 1.28.0).
- These are proposed updates, not proof that the current project is broken. Merge or apply them only after compatibility/build tests; do not mix dependency upgrades into the specialist implementation without a separate test result.

## Required bug-fix and completion order

1. Establish a single source of truth: root Android project is the current build source; mark legacy overlay as recovery-only or reconcile it.
2. Add a typed specialist execution contract: input schema, output schema, artifact references, provenance, validation receipts, failure states, cancellation and progress.
3. Replace each text-only profile with a real adapter only when its required engine exists. Otherwise the workflow must block the production step or clearly label the output as a draft.
4. Implement missing real engines: research/claim verification, visual asset resolution and generation, thumbnail rendering, soundscape, rights audit, independent QA, channel intelligence and archive lifecycle.
5. Add capability-aware workflow planning so a documentary plan cannot proceed to “final” when required specialist adapters are absent or return text-only results.
6. Add automated tests for every adapter, registry uniqueness, profile-to-adapter mapping, artifact persistence, failure/cancellation, approval boundaries and complete documentary/Shorts workflows.
7. Trigger CI on the exact candidate head; inspect unit-test results, APK artifact, dependency report and all failed job logs.
8. Complete physical Infinix HOT 11S / Android 11 tests: FunctionGemma model download/hash/load/routing, offline and Gemini routes, memory/storage pressure, voice, preview, 2K render, process death, permissions and YouTube OAuth/private upload.

## Release gate

A specialist is complete only when the real engine executes, creates its declared artifact, persists it, and passes independent validation. A workflow is complete only when all required steps pass and all release gates are satisfied. CI success is necessary but not sufficient; Android 11 device acceptance and owner OAuth/publishing tests remain separate gates.
