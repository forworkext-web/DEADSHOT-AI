# DEADSHOT AI

DEADSHOT AI is an Android-first AI assistant and documentary production system for **The Cosmic Lens**. It is being prepared through an audit-first workflow. A successful CI build is not the same as a production release or physical-device acceptance.

## Current candidate

- Working branch: `feature/superpower-upgrade-roadmap`.
- Base implementation branch: `feature/hybrid-brain-creator-skills`.
- Main branch is not modified by this upgrade work.
- The approved 22-Superpower scope is documented in [DEADSHOT AI — 22 Superpower Upgrade Roadmap](docs/DEADSHOT_AI_22_SUPERPOWER_UPGRADE_ROADMAP.md).
- The release test matrix is in [APK Testing Readiness & Acceptance](docs/APK_TESTING_READINESS_AND_22_SUPERPOWER_ACCEPTANCE.md).
- The target-device checklist is [Android 11 Device Acceptance Test](docs/ANDROID_11_DEVICE_ACCEPTANCE_TEST.md).

## Existing foundations

The reconstructed Android project contains a Master Brain, Gemini online provider, FunctionGemma offline action router, registered specialist adapters, encrypted memory/history, source evidence intake, editable timeline storage, procedural motion/kinetic typography renderer, local H.264/AAC preview/export pipelines, asset provenance/licence records, Android TTS WAV generation, narration PCM mixing and YouTube OAuth/API/publishing-job foundations.

These are different readiness levels. Some are operational adapters, some are partial engines, and some remain model-assisted text/planning profiles. The app must not present a text plan as a rendered video, a metadata record as source verification, or an API adapter as a completed YouTube Studio workflow.

## Channel and production requirements

- Channel: The Cosmic Lens; global English-speaking science/documentary audience.
- Use one consistent primary narrator throughout a documentary. Secondary voices are exceptional and need story justification.
- Each meaningful narration beat should have a matching scene-specific visual or purposeful animation; static-image slideshows are not an acceptable substitute.
- Preview and independent QA must precede final export.
- Maximum export resolution is 2K (2560×1440 landscape or 1440×2560 portrait); 4K is not required.
- Research claims and every media asset require traceable provenance and appropriate rights review.
- External account actions and public publishing require explicit owner approval.
- Normal product delivery is local project history followed by an approval-bound YouTube workflow. **A final ZIP is not required.**

## Remaining release gates

- Run CI against the current upgrade-branch head and inspect every job and artifact.
- Install the generated debug APK on the Infinix HOT 11S / Android 11 / 6 GB RAM device.
- Complete FunctionGemma download, hash, load, registered-tool routing and failure-recovery tests.
- Verify Gemini routing only when configured/allowed and test no-network, invalid-key and quota cases.
- Test Creator History, timeline editing, narration, preview, export, asset rights, media QA and all visible UI destinations.
- Complete the parts still marked partial/unavailable in the 22-Superpower acceptance matrix; do not treat them as passed simply because they appear in a catalogue.
- Complete the YouTube OAuth flow with the owner's account, private upload verification and resumable-upload recovery before relying on automatic publishing.

## CI baseline

The previous feature-branch CI run #72 passed on commit `1556518294557c0e5db405ad3e99c5525a43bbdb` and produced a debug APK artifact. That run predates the current upgrade-branch code changes and is baseline evidence only. The current branch requires its own CI result.

## Repository layout

- `app/`, root Gradle files and `gradle/`: reconstructed Android app.
- `migration/source-snapshot/` and `migration/source-snapshot-binary/`: preserved original source blobs and binary sidecars.
- `migration/SOURCE_SNAPSHOT_MANIFEST.json`: original source/blob manifest.
- `migration/restore_snapshot.py`: source restoration and integrity verification.
- `docs/`: architecture, audit, roadmap and test evidence.

**Status:** upgrade work in progress; not declared release-ready until current-head CI and owner device acceptance pass.
