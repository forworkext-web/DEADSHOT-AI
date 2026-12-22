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
- Android CI run 50975538552 completed successfully: unit tests, debug APK assembly, APK payload/hash verification and artifact upload all passed. This verifies the CI build only, not physical-device acceptance or every production workflow.
- The current The Cosmic Lens autonomous production and publishing requirements are recorded in [COSMIC_LENS_AUTONOMOUS_PRODUCTION_SPEC.md](docs/COSMIC_LENS_AUTONOMOUS_PRODUCTION_SPEC.md).
- See [PR_BRANCH_AUDIT.md](docs/PR_BRANCH_AUDIT.md) for branch selection, exclusions and remaining defects.

## Implemented source paths (not yet build-verified)

- One Android APK with a central Master Brain and registered specialist skills.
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
- Online-first for research and advanced creator workflows; offline-first for local chat, device operations and available local models.
- Sensitive phone actions and external account/publishing actions require explicit owner approval.
- Creator History supports save, archive, restore, delete, permanent delete and version history.
- 2K maximum export; one consistent primary narrator per channel; secondary voices only when justified.
- Normal video delivery uses app-managed project storage and approval-bound direct publishing; a final ZIP is not required. A diagnostic/export archive may be optional, never the default delivery.

## Known work still required

- Finish the interactive YouTube dashboard, durable scheduled publishing orchestration and upload-session recovery; validate with a real authorised channel.
- Implement persistent The Cosmic Lens profile injection, Google Trends/YouTube competitor intelligence and multi-agent council decisions.
- Complete full sound design beyond narration mixing/peak normalization, including licensed music, ambience, SFX and loudness QA.
- Complete the visual engine integrations, including decoded asset handling and structured chart/map rendering.
- Integrate a real thumbnail image-generation provider and validate generated image artifacts.
- Add Google Drive and official Meta Instagram/Facebook Page connectors with OAuth, permission and platform-policy checks.
- Build three independent Shorts projects and connect them to per-video metadata/thumbnail/publishing workflows.
- Rework primary navigation to Chat, History, Studio and Security.
- Validate model memory, thermal behavior, audio, accessibility and MediaCodec on the target Android 11 device.

## Repository structure

- `app/`, root Gradle files and `gradle/`: reconstructed Android application.
- `migration/source-snapshot/`: preserved original source files.
- `migration/source-snapshot-binary/`: lossless Base64 sidecars for binary source assets.
- `migration/SOURCE_SNAPSHOT_MANIFEST.json`: original tree/blob inventory.
- `migration/restore_snapshot.py`: verified source restoration.
- `docs/`: audits, architecture decisions and implementation notes.

**Status:** Android CI build passed. Full autonomous video production, connector integration, real-account publishing and target-device acceptance remain unverified.
