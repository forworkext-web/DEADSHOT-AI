# DEADSHOT AI — Specialist Agent Execution Gap Audit

Reviewed against `feature/superpower-upgrade-roadmap` on 2026-12-22.

## Executive result

The repository defines 15 specialist profiles in `ProfessionalSkillCatalog`. These profiles are not 15 completed production agents. Runtime registration currently provides a mixture of real, bounded adapters and model-assisted text/planning adapters. The workflow orchestrator blocks profiles without executable adapters and distinguishes text-only / partial output; this behaviour must be preserved.

This audit is a truthful implementation register, not a claim that the specialist system is complete or APK-ready.

## Current adapter evidence

| Specialist | Current repository evidence | Readiness / remaining work |
|---|---|---|
| Research & Evidence Verification | `OpenScholarlyResearchSkill`, Crossref + Europe PMC metadata repository, evidence ledger | Partial. Add general-web source retrieval, source extraction, corroboration, claim-level verification and reviewer workflow. Metadata discovery is not proof of a claim. |
| Documentary Story Architect | Profile + model-assisted text adapter | Text/planning only. Needs structured, versioned story-arc artifact, evidence-bound beat mapping and validation. |
| Professional Documentary Scriptwriter | Profile + model-assisted text adapter | Text/planning only. Needs schema-validated script artifact, claim references, timing and originality checks. |
| Cinematic Storyboard & Visual Director | Profile + model-assisted text adapter | Text/planning only. Needs typed scene/shot manifest and verified asset binding. |
| Motion Graphics & Kinetic Typography | Profile + model-assisted text adapter; timeline renderer exists | Partial platform support, not a complete independent specialist. Needs scene DSL generation, timing validation and rendered-artifact proof. |
| Voice Director & Narration Producer | `CreatorVoiceoverSkill` + Android platform TTS WAV generation | Real bounded adapter, not target-device verified. Validate voice availability, pronunciation, chunk continuity, offline behaviour and audio quality on Android 11. |
| Professional Sound Designer | `CreatorSoundDesignerSkill` + PCM narration mixer / peak master | Partial engine. Currently narration-only. Add trusted licensed music/ambience/SFX stems, decode, stem balance, ducking, noise processing, LUFS/true-peak analysis and rights validation. |
| Professional Video Editor | `CreatorVideoEditorSkill` + timeline preview/export pipeline | Integrated but not device verified. Validate complete 2K export, codecs, media decode, lifecycle, thermal behaviour and long renders on target phone. |
| Creator Timeline Materializer | `CreatorTimelineMaterializerSkill` + encrypted timeline store | Integrated but not device verified. Add/verify claim-to-beat coverage and real asset resolution; chart/map remain data-dependent. |
| Thumbnail, Title & Metadata Strategist | Profile + model-assisted text adapter | Text/planning only. Needs actual thumbnail image rendering/export, metadata validation and final-media checks. |
| Copyright & Asset Licensing Auditor | Profile + model-assisted text adapter; trusted asset records exist | Partial foundations only. Needs enforceable licence/territory/commercial-use checks, attribution generation and fail-closed release gate. |
| Independent Documentary QA & Fact Auditor | Profile + model-assisted text adapter; media probes and tests exist | Text/planning only as an agent. Needs independent deterministic claim/media/audio/rights report and release-blocking integration. |
| YouTube Channel & Analytics Strategist | YouTube API adapter and channel manager exist | Partial. Needs interactive dashboard, pagination UI, experiment store, public competitor metrics with source/freshness, and private analytics only after owner OAuth. |
| Project Memory & Version Archivist | Project history and encrypted stores exist | Partial. Needs end-to-end save/archive/restore/delete/version UI and tested recovery/deletion audit. |
| Production Workflow Orchestrator | `WorkflowOrchestrator`, dependency-aware plan and approval checks | Integrated orchestration foundation. Needs durable job execution/checkpoints, safe retries/idempotency and end-to-end recovery validation. |

## Required integration sequence

1. **Specialist contract and evidence:** every agent must accept a typed request and return a typed result containing agent ID, task ID, status, artifacts, evidence references, confidence, limitations, risks and required approvals. Model-authored prose must not be treated as a completed artifact.
2. **Real engine adapters:** replace text-only registrations only when a concrete local adapter exists. A missing adapter remains blocked; never report a planned skill as available.
3. **Artifact persistence:** each media or project output must be written to app-private project storage, hashed, linked to its parent inputs and independently validated.
4. **Review and debate:** specialists submit findings and objections; the Producer/Orchestrator records disagreements and reconciles them. A specialist cannot approve its own high-impact work.
5. **Approval gates:** owner selection is required before production; preview approval before final export; explicit fresh approval before public/scheduled publishing or destructive actions.
6. **Device acceptance:** run real workflows on Infinix HOT 11S / Android 11, including offline mode, memory/storage pressure, cancellation, process death, media decoding and sustained rendering.

## Release blockers

- The runtime source currently documents and wires Qwen as the local model in `DeadshotRuntime`; this must be reconciled with any branch/PR claiming FunctionGemma is the active action router before release.
- Most specialist roles are still model-assisted text/planning adapters, not production engines.
- Full cinematic soundtrack, real thumbnail exports and Shorts packaging remain incomplete.
- YouTube upload recovery across process death, complete publishing dashboard and real OAuth/device validation remain incomplete.
- Current-head CI and physical Android acceptance are not established by this audit.

## Completion rule

A specialist may be marked **Available** only when its real adapter health check passes; **Generated** only when its declared artifact exists; **Validated** only after independent validation; and **Device Verified** only after a successful physical-device test. No release status may be inferred from a profile, prompt, plan, older CI run or successful API construction alone.
