# DEADSHOT AI — 22 Superpower Upgrade Roadmap

**Status:** Approved roadmap scope; implementation is incremental and evidence-gated.  
**Base:** `feature/hybrid-brain-creator-skills`  
**Working branch:** `feature/superpower-upgrade-roadmap`  
**Product:** The Cosmic Lens documentary production system  
**Device target:** Android 11, ARM64, 6 GB RAM, 128 GB storage; maximum export resolution 2K  
**Cost policy:** Prefer local execution and genuinely usable free tiers. No paid service, cloud inference, hosted rendering or recurring billing may become a required dependency without explicit owner approval.

## 1. Product and safety invariants

1. Preserve the existing Android app, Master Brain, skill registry, TaskOrchestrator, encrypted project history, Creator Media Engine and YouTube adapters. Extend existing contracts instead of creating parallel systems.
2. A Superpower is not Available merely because its profile or prompt exists. It must have a registered adapter, passing health check, tested execution path, persisted output where applicable, and truthful UI state.
3. Model output is an untrusted proposal. It cannot grant permissions, bypass policy, execute arbitrary code/shell, or mark its own output as verified.
4. External publishing, sensitive data transfer, destructive operations, licence exceptions and other high-risk actions require explicit owner approval.
5. Keep one consistent primary narrator throughout each documentary. A secondary voice is exceptional and must have a story justification.
6. Documentary output must use scene-specific meaningful visuals and motion, not a static-image slideshow with ordinary captions. Each narration unit must map to a visual beat.
7. Preview precedes final render. Publishing follows owner approval. Final export is 2K or lower.
8. Keep the app usable on the target phone: bounded memory, staged rendering, cancellable jobs, one heavyweight model at a time, storage preflight, thermal-aware scheduling and cleanup.
9. Never invent sources, audience metrics, asset rights, render completion or upload success.
10. Existing working behavior and stored user projects must remain backward-compatible; migrations need rollback and regression tests.

## 2. Selected Superpowers

### Phase A — Core orchestration and learning foundation

| Superpower | Required capability | Acceptance evidence |
|---|---|---|
| Autonomous Master Orchestrator | Convert owner intent into a dependency-aware job graph; select only healthy registered skills; track checkpoints, approvals, deadlines and artifacts; explain blockers. | Integration test executes a multi-skill workflow, resumes after interruption and never calls an unavailable skill. |
| AI Creative Debate | Run bounded specialist critiques (research, story, visual, audience, rights); expose evidence and disagreements; resolve using explicit criteria rather than majority vote. | Reproducible critique report with claim references, dissent and owner-visible final rationale. |
| Workflow Simulation Engine | Dry-run a proposed workflow against capability, storage, time, network, rights and approval constraints without producing or publishing artifacts. | Simulation report matches actual job graph; dry-run has no external side effects. |
| Infinite Project Memory | Version-aware retrieval of project decisions, channel style, narrator identity, sources, assets and past QA outcomes with provenance and user controls. | Retrieval tests show correct project isolation, version provenance, deletion propagation and no cross-project leakage. |
| Cross-Project Learning | Learn reusable production preferences and validated patterns across projects without copying private project content or unsupported claims. | Opt-in, provenance-aware learning tests; project deletion and opt-out prevent reuse. |

### Phase B — Research and predictive intelligence

| Superpower | Required capability | Acceptance evidence |
|---|---|---|
| Global Intelligence Researcher | Discover credible primary/secondary sources, preserve exact excerpts and dates, triangulate claims, flag contradictions and map evidence to script beats. | Claim ledger with source provenance, contradiction flags and owner review; unsupported claims remain unverified. |
| Predictive Topic Intelligence | Monitor permitted public trend and competitor signals, score topic opportunity, saturation, freshness, evidence availability and channel fit. | Scored topic report with timestamps, method, source links and uncertainty; no fabricated metrics. |
| Audience Intelligence | Analyze only authorized channel analytics and public audience signals; segment by topic/format and report retention/CTR patterns with denominators. | Report cites the imported/API source, date range and sample size; missing data is labelled unavailable. |
| Audience Simulator | Test title, hook, script and thumbnail concepts against explicit audience personas and likely confusion/retention risks. | Persona-based critique clearly labelled as simulation, never presented as real audience research or measured performance. |
| CTR Intelligence | Generate and compare title/thumbnail concepts using legibility, curiosity, relevance and channel identity; use real experiments only where supported. | Ranked concept report with criteria and human approval; no guaranteed CTR claim. |

### Phase C — Documentary creative intelligence

| Superpower | Required capability | Acceptance evidence |
|---|---|---|
| Intelligent Story Director | Build evidence-led narrative arcs, hooks, pacing, chapter transitions and emotional progression for the selected duration. | Versioned script and beat sheet with claim IDs, estimated timings and retention rationale. |
| Visual Intelligence Engine | Translate each narration beat into a visual treatment, motion plan, shot/asset requirements and source/rights references. | Every beat has a valid visual plan; missing media is clearly blocked or marked as a placeholder. |
| Adaptive Voice Intelligence | Maintain the channel's stable primary narrator identity; control pacing, emphasis, pronunciation and emotional delivery. | Voice profile consistency test and playable narration artifacts; second voice requires explicit story justification. |
| Narrative Continuity Guardian | Check names, dates, scale, geography, scientific concepts, chronology, visual motifs, narration and chapter continuity. | Defect report points to exact script/scene locations; approved corrections preserve source traceability. |
| Intelligent Asset Reuse | Search approved project/channel assets by content, rights, resolution, aspect ratio and visual fit; prevent duplicate or expired-rights use. | Asset match report with provenance, licence state and hash; blocked assets cannot enter final export. |
| Scene Regeneration | Regenerate a selected failed/weak scene and its dependent assets while preserving approved unaffected scenes and timeline identity. | Regression test proves only selected/dependent artifacts change; previous approved version remains recoverable. |

### Phase D — Production automation and quality

| Superpower | Required capability | Acceptance evidence |
|---|---|---|
| Autonomous Production Mode | Execute approved production stages automatically with progress, checkpoints and stop/approval gates; never publish without owner approval. | End-to-end run creates validated preview and awaits approval before final export/upload. |
| Autonomous Quality Inspector | Independently inspect script evidence, scene coverage, readability, audio, sync, codecs, resolution, duration, rights and metadata. | Machine-readable QA report with reproducible checks; failed critical gates block final export. |
| Self-Healing Engine | Detect recoverable failures, classify root causes, retry idempotent steps, restore checkpoints and preserve accepted artifacts. | Fault-injection tests cover cancellation, process death, low storage, unsupported codec, corrupt output and retry safety. |
| Production Cost Optimizer | Estimate time, storage, bandwidth, model usage and free-tier quota; select a lower-cost compliant workflow without silently lowering quality. | Estimate vs actual report; no paid dependency or billing activation without owner consent. |

### Phase E — YouTube growth and rights protection

| Superpower | Required capability | Acceptance evidence |
|---|---|---|
| Long-to-Shorts Intelligence | Select coherent moments from approved long-form content, create independent vertical edits, hooks, captions and metadata. | Three independently playable Shorts with correct framing, narration sync, rights and source linkage. |
| Copyright Guardian | Track source and asset provenance, licence, attribution, permitted use, expiry and restrictions from research through export/upload. | Rights audit blocks unknown/restricted assets and generates a complete attribution report. |

## 3. Shared platform contracts

Every Superpower must use the existing skill execution contract and provide:

- Stable skill ID and version, purpose, bounded input/output schema, supported modes and limitations.
- Permission, privacy, rights and risk classifications.
- Device/resource requirements and a runtime health check.
- Concrete adapter, durable job identity, progress, cancellation and safe retry semantics.
- Artifact IDs, SHA-256, provenance, parent/child relationships and validation receipt where it produces artifacts.
- UI states: Planned, Needs setup, Unavailable, Available, Queued, Running, Awaiting approval, Preview ready, Generated, Validated, Device Verified, Failed, Cancelled or Blocked.
- Contract/unit tests, integration tests and Android 11 acceptance tests appropriate to the capability.

The Master Brain must select capabilities from the live registry, not a static marketing catalogue. Unknown tools fail closed.

## 4. Integration with existing implementation

The following existing systems are the integration points, not replacement targets:

- FunctionGemma: bounded on-device action routing only; Gemini remains optional online reasoning/research when configured and explicitly permitted.
- TaskOrchestrator and skill registry: tool selection, approval policy, execution and real result reporting.
- Creator Research Evidence Ledger: source and claim provenance; expand it for claim-level triangulation and contradiction review.
- Creator Timeline Project / Materializer / Canvas Renderer: narration-beat-to-scene mapping and selective scene regeneration.
- Creator Trusted Asset Library: rights-aware asset reuse and Copyright Guardian.
- Creator Voiceover and Sound Designer: stable primary narrator and future full soundtrack work.
- Creator MP4 Preview/Export pipelines: QA gates, 2K maximum export and independent artifact validation.
- Creator History: versioned memory, rollback and deletion propagation.
- YouTube API/OAuth/publishing journal: audience analytics and long-to-shorts/publishing workflow; dashboard and durable upload recovery remain separate completion gates.

## 5. Implementation sequence and dependencies

1. **Baseline and contract audit:** verify current branch head, source composition root, registered skills, tests, CI status and open PR conflicts. Resolve documentation/source mismatches before extending contracts.
2. **Core foundation:** capability descriptors, policy-aware orchestration, durable workflow graph, simulation, audit events and memory boundaries.
3. **Research intelligence:** source retrieval, claim verification, contradiction handling, topic scoring and competitor monitoring.
4. **Creative intelligence:** story director, visual beat planner, narrator profile, continuity checks, asset retrieval and selective regeneration.
5. **Quality and recovery:** independent QA, fault injection, checkpoint recovery, resource estimator and thermal/storage guards.
6. **Growth and rights:** analytics ingestion, simulated audience critique, CTR concept scoring, Shorts pipeline and end-to-end rights gates.
7. **Integration acceptance:** complete documentary workflow, user preview/approval, 2K export, three Shorts, metadata/references and authorized YouTube upload.
8. **Physical device acceptance:** install and test on Android 11 / 6 GB RAM handset. CI success is not a substitute for device evidence.

Phases may be developed in parallel only when contracts and dependencies are stable. Each capability remains disabled until its own acceptance gates pass.

## 6. Non-goals and explicit restrictions

- No claim of photorealistic on-device AI video generation unless a real local engine passes measured device benchmarks.
- No fake live trend, competitor, analytics or audience data.
- No cloud upload of private scripts, voice, screen captures or project files without explicit opt-in.
- No paid API, subscription, billing setup or remote GPU requirement without separate owner approval.
- No automatic public upload, scheduling or destructive deletion without explicit owner approval.
- No 4K export; maximum 2K.
- No per-scene narrator switching by default.
- No replacement of existing working code merely to fit a new architecture.

## 7. Release gates

A milestone is complete only when:
1. Its scope and limitations are documented.
2. Unit/contract and negative tests pass.
3. Integration tests demonstrate real execution and artifacts.
4. Security, privacy, permission, approval and rights tests pass.
5. Current-head CI passes and artifacts are inspected.
6. Target-device tests pass for Android-dependent behavior.
7. Existing Creator History, timeline, preview/export and YouTube workflows pass regression tests.
8. The owner reviews the evidence before merge or release.

**Current status:** roadmap captured on the working branch. This document does not claim any of the 22 Superpowers are implemented or device-verified.


## 8. Meta-Intelligence extension — Superpowers 23–37

This extension adds 15 coordinated engines without replacing the original 22-power roadmap or introducing a parallel workflow runner. All engines are registered in one `SuperpowerEngineHub`; each returns a structured result and an honest readiness state.

| # | Superpower | Engine responsibility | Initial implementation state |
|---|---|---|---|
| 23 | Intent Prediction | Rule-scored next-intent suggestions; predictions never execute actions. | Local engine integrated |
| 24 | Digital Twin Simulator | Side-effect-free dependency, capability, resource and approval simulation. | Local engine integrated |
| 25 | Agent Swarm Intelligence | Bounded concurrent specialist adapters; dissenting findings are retained. | Engine integrated; agents need providers |
| 26 | Infinite Project Memory | Project-scoped encrypted notes, tags, search, pagination and deletion. | Android Keystore-backed storage integrated |
| 27 | Autonomous Cyber Guardian | Host policy checks for arbitrary code, private-data transfer, destructive actions and connector writes. | Local policy engine integrated |
| 28 | Predictive Failure Prevention | Failure classification; retry only when operation is retryable and idempotent. | Local policy engine integrated |
| 29 | Multimodal Understanding | Pluggable image/audio/video/screen analysis with remote private-data transfer gate. | Adapter contract integrated; analyzer needs provider |
| 30 | Universal Language Intelligence | Pluggable translation with private-data transfer gate and review warning. | Adapter contract integrated; translator needs provider |
| 31 | Scientific Discovery | Source-linked literature/search adapter; records remain evidence candidates. | Adapter contract integrated; provider needs setup |
| 32 | Strategic Decision Intelligence | Deterministic scoring of owner-supplied value, cost, risk, effort and confidence. | Local engine integrated |
| 33 | Universal Workflow Bridge | Capability-scoped connector dispatch; connector actions default to approval. | Connector contract integrated; app connectors need setup |
| 34 | Independent Truth Auditor | Corroboration/contest assessment from host-verified independent source records. | Local evidence evaluator integrated |
| 35 | Adaptive Resource Intelligence | Staged-local, lightweight, consented-remote or deferred policy from resource telemetry. | Decision engine integrated; live telemetry adapter needed |
| 36 | Long-Term Mission Executor | Uses existing WorkflowOrchestrator and exact per-step approval IDs. | Existing workflow integration wired |
| 37 | Controlled Self-Evolution | Validates paths, test/CI/security gates and approval before repository-adapter handoff. | Gate engine integrated; repository applier needs provider |

### Shared execution guarantees

- Provider-dependent engines report `NEEDS_PROVIDER` or `NEEDS_SETUP`; interfaces are not presented as live integrations.
- The hub bounds request sizes, evidence count, workflow steps, memory page size and duplicate active request IDs; cancellation propagates.
- Remote agents, translators, media analyzers, research providers, connectors and repository adapters cannot receive private project material without explicit transfer permission.
- External connector actions default to owner approval unless the trusted connector explicitly classifies an action as read-only.
- Destructive memory operations, external mutations and code changes require approval bound to the exact request/action ID.
- Self-evolution cannot invoke shell commands or arbitrary code. Repository patch application remains unavailable until a trusted adapter exists.
- Encrypted memory uses a separate Android Keystore AES-GCM alias and project-isolated directories; unreadable records are preserved rather than overwritten or silently deleted.
- CI success validates build and automated tests only. Live provider/account-connector and Android handset tests remain separate release gates.

This is a real engine foundation with local deterministic capabilities and encrypted persistence. It does not claim all 15 providers are connected or that all capabilities have been validated on the target phone.


## 9. Skill execution audit and trust hardening

Each runtime specialist now declares its concrete implementation kind. Application startup audits every profile against the registered adapter and fails fast if a required adapter is missing or mapped to the wrong engine. Text-only, partial, unverified and device-verified readiness states remain distinct.

- 17 profiles are covered: 11 bounded model-assisted text/planning roles and 6 dedicated adapters.
- The sound designer is partial: it creates a narration-only PCM mix, not a licensed music/ambience/SFX studio.
- The video editor is a 960p H.264/AAC owner-review preview engine, not the final 2K export pipeline.
- Voice generation, research, timeline materialization and YouTube operations still require target-handset/account acceptance evidence.
- Truth Auditor requires a trusted host-side evidence-ledger verifier; a model-supplied `hostVerified` boolean is not accepted.
- Self-Evolution requires host-verified unit-test, CI and security receipts bound to the exact diff SHA-256, safe repository paths, a trusted patch applier, exact owner approval and private-data transfer consent where applicable.
- Automated audit tests cover complete registration, missing adapters, incorrect engine types and explicitly blocked profiles.


## 12. Execution acceptance tests added after the runtime audit

- Voiceover now depends on a narrow narration-engine interface so the specialist wrapper can be exercised without an Android TextToSpeech service. Tests cover script-marker validation, channel/language/project propagation, narrator label and empty-audio rejection. The Android TTS engine itself still requires physical-device acceptance.
- Video-editor wrapper test proves the skill refuses to enter preview/codec work when a timeline is absent. MediaCodec H.264/AAC encoding and MP4 probing still require an Android handset.
- Meta-Intelligence execution tests now exercise bounded Agent Swarm, project-memory save/search/delete approval, private translation transfer policy, network-gated scientific lookup, deterministic strategy scoring and execution via the existing WorkflowOrchestrator.
