# DEADSHOT AI

DEADSHOT AI is being reconstructed and rewritten from the original repository with an audit-first workflow. The new repository is not declared production-ready until source integrity, Android builds, runtime behavior and target-device acceptance have been verified.

## Migration status

- Original source baseline: `Monirul12080/DEADSHOT-AI`, main tree `c10bcaeb898e0c4b6e186af4b97cc3641ec914c0`.
- All 175 original Git blobs are preserved in `migration/source-snapshot/` and `migration/source-snapshot-binary/`.
- `migration/SOURCE_SNAPSHOT_MANIFEST.json` records the original blob hashes and sizes.
- `migration/restore_snapshot.py` restores and verifies every original blob, checks the four ZIP archives and validates the concatenated source-overlay bundle.
- The reconstructed Android project has been restored to the repository root. Root source restoration passed.
- The Motion Studio/channel-memory source branch (PR32 candidate) is integrated into the root project, excluding its workflow replacement so the audited CI pipeline remains in control.
- The preview-gate correction from PR31 is applied: unresolved evidence and rights can be shown in owner-review previews, but continue to block final export.
- The current root-project Android CI run is in progress. No successful APK build or target-device acceptance is claimed yet.
- See [PR_BRANCH_AUDIT.md](docs/PR_BRANCH_AUDIT.md) for branch selection, exclusions and remaining defects.

## Implemented source paths (not yet build-verified)

- One Android APK candidate with Qwen3-1.7B Q4_K_M as the sole local conversational Master Brain. The model is downloaded on demand and integrity-checked; physical-device acceptance remains pending.
- Structured, sentence-level timeline projects with procedural motion treatments and hash-verified imported video assets.
- Owner-review preview and a separate final-export gate with independent MP4 QA.
- Crossref/Europe PMC research intake that stores exact source excerpts as pending evidence; owner review is required before verification.
- Research claim IDs are passed into timeline materialization and attached to narration beats/clips when supported.
- Imported video assets can be matched to narration by owner-provided descriptions; rejected or uncleared rights cannot pass final export.
- Chart/map placeholder treatments remain preview-visible but are blocked from final export.
- Final MP4 files are stored as immutable, hash-bound artifacts with encrypted QA receipts.
- Permanent project deletion is coordinated across text history, timeline versions, narration, evidence, imported assets, previews and final MP4s.

## Intended architecture and owner constraints

- One Android APK with a central Master Brain and expandable specialist skills.
- Qwen3-1.7B 1.7B is the sole local model for offline intent routing and bounded conversation; optional Gemini is a separately configured online provider.
- Sensitive phone actions and external account/publishing actions require explicit owner approval.
- Creator History supports save, archive, restore, delete, permanent delete and version history.
- 2K maximum export; one consistent primary narrator per channel; secondary voices only when justified.
- Final delivery target: one documentary, exactly three Shorts, one metadata/references TXT and three or five thumbnail options.

## Qwen3-1.7B runtime constraints

- The active local model is `ggml-org/Qwen3-1.7B-GGUF` Q4_K_M (`1,282,439,264` bytes), downloaded on demand and verified against a pinned SHA-256.
- The mobile runtime initially uses a bounded 4,096-token context and 512-token output budget. The model's advertised maximum context is not a promise that the target phone can safely allocate the full amount.
- Qwen3 is text-only in this local configuration. Image understanding and generative image work require a separately verified image-capable engine/provider.
- The target Infinix HOT 11S load/inference, Bengali/English quality, sustained RAM and thermal tests remain mandatory. CI success cannot prove physical-device stability.
- Previous FunctionGemma source is retained only as an audit/rollback artifact and is not wired as an active provider.

## Known work still required

- Run the complete CI workflow against the latest integration commit. Earlier PR/branch runs do not verify this branch.
- Complete the autonomous repository-to-engine pipeline: authenticated/public source intake, source and dependency audit, isolated build/test, artifact signing/attestation, safe install and runtime health checks.
- Build the repository-aware coding agent and isolated inspect/edit/build/test/repair workflow.
- Implement real production adapters for the specialist profiles still marked model-assisted text/planning only; 17 catalog profiles are not proof of 42 executable Superpowers.
- Complete advanced photo editing (segmentation, inpainting, restoration, layers and batch operations) using verified local or explicitly authorized online models.
- Complete soundtrack production (licensed music/ambience/SFX, provenance, multitrack mix, loudness/true-peak QA).
- Build three independently rendered Shorts, validated thumbnail variants, final metadata/references TXT and the exact delivery package.
- Complete YouTube owner/account acceptance and resumable upload recovery; integrate other social platforms only through supported OAuth APIs and owner-approved scopes.
- Add native Tiny-Swara and Mithi Tiny inference adapters; bundled model weights alone are not active TTS engines.
- Complete full chat UX acceptance, workflow approval/resume UI, and the requested Chat/History/Studio/Security navigation.
- Validate Qwen load/inference, Bengali/English quality, wake word, Whisper, TTS, photo, MediaCodec, Accessibility, permissions, RAM, thermal and battery behavior on the target Android 11 phone.
- Produce a stable production-signed APK and verify install-over-existing migration using the exact signing identity.

## Repository structure

- `app/`, root Gradle files and `gradle/`: reconstructed Android application.
- `migration/source-snapshot/`: preserved original source files.
- `migration/source-snapshot-binary/`: lossless Base64 sidecars for binary source assets.
- `migration/SOURCE_SNAPSHOT_MANIFEST.json`: original tree/blob inventory.
- `migration/restore_snapshot.py`: verified source restoration.
- `docs/`: audits, architecture decisions and implementation notes.

**Status:** reconstruction and integration in progress. No production APK, full autonomous video engine or device acceptance is claimed yet.


## Autonomous Engine Forge / Photo Engine foundation

The draft feature branch adds a read-only public GitHub repository inspector, a fail-closed versioned engine candidate registry, and local photo operations (crop, rotate, brightness, contrast, saturation and bounded resize). It also routes model requests using cached real Qwen response latency and Gemini live-probe latency; measurements older than 30 minutes are ignored.

These modules are integrated into the Android runtime composition root, but some workflow/UI surfaces are still pending. GitHub repository results are candidates only: no repository code is automatically downloaded, executed or inserted into the APK. Photo processing is conventional image processing, not generative editing. Neither module is marked target-device verified.

See [AUTONOMOUS_ENGINE_FORGE_STATUS.md](docs/AUTONOMOUS_ENGINE_FORGE_STATUS.md).
