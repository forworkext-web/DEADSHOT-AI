# DEADSHOT AI — APK Testing Readiness & 22 Superpower Acceptance

**Candidate:** `feature/superpower-upgrade-roadmap`  
**Target:** Infinix HOT 11S, Android 11, ARM64, 6 GB RAM, 128 GB storage.  
**Purpose:** One consolidated checklist for the old application foundations and all 22 newly approved Superpowers.  
**Important:** This document is an honest readiness matrix. A feature name in a roadmap or skill catalogue does not prove it is implemented.

## 1. Readiness vocabulary

- **Integrated — CI pending:** source implementation exists, but the current upgrade-branch build/tests have not yet passed.
- **Partial engine:** a bounded subset works; advanced behavior is still missing.
- **Text/planning only:** the model can draft or critique text, but there is no independent production engine.
- **Not implemented:** no supported end-to-end capability can be accepted in this APK.
- **Device test required:** source/CI evidence may exist, but Android 11 physical behavior is unknown.
- **Owner setup required:** needs the owner's model terms, API key/quota, OAuth client, account or permission.

No feature may be represented as Available, Generated, Validated or Device Verified without evidence for that exact state.

## 2. Existing application foundations to test

| Existing foundation | Repository evidence / actual boundary | Required test |
|---|---|---|
| Master Brain / task routing | Registered skills and TaskOrchestrator use fail-closed allowlists and approval policy. Workflow plan execution is dependency-aware and checkpoint-aware. | Test valid/invalid tasks, unknown skill rejection, prompt size limits, approvals, provider failures and checkpoint resume. |
| Gemini online provider | Optional Interactions API provider with encrypted key store; internet validation, privacy routing and account quota matter. | Test configured key, invalid key, quota error, offline mode and personal-data opt-out. |
| FunctionGemma offline provider | FunctionGemma 270M is a text-only action router, not general offline chat. Four callable adapter families are documented. | Download, checksum, load/unload and only registered tool calls; reject arbitrary/unknown calls and general Q&A. |
| Wake word / microphone / ASR | Sherpa wake/VAD/Whisper assets and Android microphone service are in CI/build sources. | 20 positive/20 negative wake phrase trials, permissions, Bengali/English capture, silence, interruption and no unrequested recording. |
| Voice output | Android TTS narration adapter writes WAV chunks and a manifest; target-device voice quality is unverified. | Play actual WAV, inspect manifest/hash, voice consistency, pronunciation and long-run stability. |
| Encrypted memory / Creator History | Encrypted memory/history and version lifecycle implementations exist. | Save, search, version, archive, restore, soft delete, permanent delete and project isolation. |
| Research evidence | Crossref/Europe PMC metadata intake and reviewed claim ledger exist. This is not full web research or automatic verification. | Confirm real bibliographic metadata, source excerpt, dates, claim linkage, review state and unsupported-claim warnings. |
| Script/story/visual specialists | Specialist profiles and model-assisted text/planning adapters exist. | Ensure all text-only results are labelled correctly and never treated as rendered assets or fact verification. |
| Timeline / motion / typography | Editable sentence/phrase timeline and procedural Canvas treatments exist. | Confirm every narration beat maps to a treatment; check legibility, timing, movement, preview playback and continuity. |
| Video preview/export | H.264/AAC preview/export pipelines and independent media QA exist in source. | Decode output, inspect codec, dimensions, duration, FPS, A/V sync, cancellation, atomic commit and 2K ceiling. |
| Sound Designer | Real narration-only stereo 48 kHz PCM WAV mix with peak/RMS/clipping measurement. | Check actual WAV and metrics. Full music/SFX soundtrack is not yet available. |
| Trusted Asset Library | Owner-imported assets with hashing/provenance/licence state and render integration. | Import permitted media; test corrupted, missing, unknown-rights and denied-rights assets. |
| YouTube API/OAuth | OAuth connection and API/publish-journal foundations exist. Full Studio UI and upload-session recovery are incomplete. | Verify channel identity/scopes, private upload and returned video ID; do not rely on publish/recovery until end-to-end tested. |
| Premium UI / navigation | Home/Chat, History, Studio and Security structure exists; deeper polish/accessibility needs device review. | Test every destination, touch target, text scaling, dark UI, loading/error states and Android back behavior. |

## 3. The 22 approved Superpowers — current acceptance state

| # | Superpower | Current honest state | What must pass before it can be called ready |
|---:|---|---|---|
| 1 | Autonomous Master Orchestrator | Partial foundation: TaskOrchestrator + WorkflowOrchestrator; not full autonomous agent planning/execution. | Multi-step graph, dependency handling, registered adapter checks, durable progress, recovery and approval boundary tests. |
| 2 | Global Intelligence Researcher | Partial engine: Crossref/Europe PMC metadata + evidence ledger only. | General source discovery, primary-source triangulation, dated citations, contradiction handling and claim-level owner review. |
| 3 | Predictive Topic Intelligence | Text/planning profile only; no validated live trend/competitor signal pipeline. | Timestamped source-backed trend inputs, competitor data provenance, scoring tests and no invented metrics. |
| 4 | AI Creative Debate | No independent multi-agent debate runtime verified. | Separate specialist critiques with evidence, dissent, bounded debate rounds and an auditable synthesis decision. |
| 5 | Workflow Simulation Engine | Backend dry-run preflight code has been added on this branch and its report is shown automatically in Creator Chat before a workflow runs. It is not yet a separate interactive dry-run-only mode; CI and UI/device acceptance remain pending. | CI tests prove zero side effects; UI presents step readiness, missing adapters and approval gates accurately. |
| 6 | Intelligent Story Director | Text/planning profiles only; story architect/scriptwriter are not independent deterministic production engines. | Evidence-linked beat sheet, hook/payoff, pacing and approved narration script version. |
| 7 | Visual Intelligence Engine | Partial: storyboard planning + procedural timeline renderer; footage generation and structured charts/maps are limited. | Narration-beat visual coverage, real decoded assets with rights, meaningful motion, chart/map data and preview QC. |
| 8 | Adaptive Voice Intelligence | Partial: Android TTS voiceover WAV adapter; advanced style controls and target-device quality unverified. | One stable primary narrator, pronunciation tests, pacing/emotion controls and playable artifact validation. |
| 9 | Scene Regeneration | Not implemented as a verified selective regeneration pipeline. | Regenerate one scene and dependent assets only; preserve approved unaffected clips and rollback cleanly. |
| 10 | Narrative Continuity Guardian | Text/planning assistance only; no dedicated deterministic continuity engine verified. | Name/date/scale/science/chronology/visual continuity checks with defect locations and regression tests. |
| 11 | Autonomous Quality Inspector | Partial: independent media probe and quality gates exist; full editorial/audience/copyright QA remains incomplete. | Script/evidence/visual/audio/sync/rights/export checks with reproducible evidence and blocking critical defects. |
| 12 | Self-Healing Engine | Not implemented as safe automated retries; current workflow runner intentionally avoids retry until idempotency is proven. | Fault injection, idempotent retry, checkpoint restoration, cleanup, bounded attempts and no duplicate external side effects. |
| 13 | Autonomous Production Mode | Partial: sequential workflow and checkpoints; full unattended documentary-to-upload operation is not ready. | Full workflow with visible progress, pause/resume, review preview and explicit approvals before final export/publishing. |
| 14 | Intelligent Asset Reuse | Partial: trusted owner-imported asset library; no broad automatic stock/media discovery. | Semantic match, duplicate/hash handling, licence compatibility, resolution fit and provenance before reuse. |
| 15 | Cross-Project Learning | Not implemented as opt-in, privacy-safe cross-project learning. | Explicit opt-in, project isolation, provenance, deletion propagation and no leakage between projects. |
| 16 | CTR Intelligence | Text/planning profile only; no verified CTR experiment/forecast pipeline. | Actual authorized impressions/CTR data, time range/denominator, hypothesis log and real A/B experiment support where available. |
| 17 | Long-to-Shorts Intelligence | Not implemented as complete Shorts rendering workflow. | Generate 3 distinct vertical shorts from approved long-form media with hook, captions, sync, metadata and QA. |
| 18 | Audience Intelligence | Partial API foundation; no complete analytics dashboard or validated real-account data flow. | OAuth-authorized metrics, time range, denominator, format context, privacy and reproducible insight report. |
| 19 | Audience Simulator | Text/planning simulation only; not measured audience behavior. | Persona-based review labelled as simulation, validated against real feedback and never presented as measured performance. |
| 20 | Copyright Guardian | Partial: provenance/rights metadata and export blockers; not an automatic legal/copyright clearance service. | Asset-by-asset rights, attribution, commercial use, expiry/restriction and unresolved-rights blocking. |
| 21 | Infinite Project Memory | Partial: encrypted memory and Creator History; not literally infinite or unrestricted cross-project recall. | Project scope, relevance, version provenance, owner controls, deletion and bounded context retrieval tests. |
| 22 | Production Cost Optimizer | Not implemented as a measured resource/cost optimizer. | Actual storage/time/quota estimates, free-tier boundaries, device resource checks and no paid route without consent. |

## 4. Required end-to-end acceptance scenario

Use a disposable project titled “APK Acceptance — Test Project”.

1. Create a project and choose a fresh owner-selected science topic.
2. Run workflow simulation first. Save the preflight report; confirm it creates no project media or external calls.
3. Run the research intake and inspect every source/claim. Keep provisional items unverified until owner review.
4. Generate a script draft and check story structure, originality, claim references and narrator instructions.
5. Generate a scene/visual plan. Check narration-beat coverage and visual continuity.
6. Generate WAV narration with one primary narrator.
7. Build and save the editable timeline; inspect the project history/version.
8. Import only a rights-cleared sample asset. Verify unknown-rights media is blocked.
9. Create and play a real MP4 preview. Record codec, dimensions, duration, FPS and audio sync.
10. Run the existing sound designer and record that its output is narration-only.
11. Attempt final export only after required research/rights/preview approvals are satisfied.
12. Test a failed/cancelled render and confirm old accepted output remains untouched.
13. Test project archive/restore and permanent deletion using only this disposable project.
14. Connect YouTube only after configuring the owner's OAuth client. Prepare metadata, then test a Private upload. Do not make it public.
15. For unavailable powers, record NOT AVAILABLE instead of fabricating a result.

## 5. APK and release artifact gate

The CI pipeline must run on this exact branch head and show:
- Source snapshot restoration and hash validation passed.
- CI helper scripts and JSON asset checks passed.
- Android unit tests passed, including the new workflow simulation tests.
- Debug APK assembled and payload/hash validation passed.
- APK artifact uploaded and its artifact ID, size, commit SHA and run URL recorded.

The prior CI run #72 is only baseline evidence for parent commit `1556518294557c0e5db405ad3e99c5525a43bbdb`; it does not validate this branch's added code or tests.

## 6. Physical-device acceptance gate

After downloading the fresh CI artifact, follow [ANDROID_11_DEVICE_ACCEPTANCE_TEST.md](ANDROID_11_DEVICE_ACCEPTANCE_TEST.md). Do not replace the physical test with a GitHub green check.

The APK is **ready for owner testing** only after current-head CI creates a verified APK. It is **release-ready** only after critical Android 11, privacy, model, project-history, creator-preview/export and YouTube approval tests pass. All 22 Superpowers are individually labelled according to the table above; not all are promised to be operational in the initial test APK.

## 7. Evidence log

| Evidence | Value |
|---|---|
| Working branch | `feature/superpower-upgrade-roadmap` |
| Current commit SHA | Fill from latest branch head after CI |
| CI run URL / run number | |
| CI conclusion | |
| APK artifact ID / size | |
| SHA-256 of downloaded APK | |
| Android install result | |
| Device acceptance report | |
| Blockers / defects | |
| Owner decision | |

**Never mark a feature or release gate PASS without its corresponding test evidence.**
