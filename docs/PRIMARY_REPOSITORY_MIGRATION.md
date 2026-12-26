# Primary Repository Migration Status

**Destination:** `forworkext-web/DEADSHOT-AI`  
**Source:** `deadshotm/DEADSHOT-AI-2`  
**Snapshot source branch:** `main`  
**Source main commit:** `c1936dd77cfa30a7b67c7d9933fd63fd96763f3e`  
**Source tree SHA:** `101b3fa3a0ddb20be9a0337fbcc006d315271faf`

## Verified file migration

- Imported the complete source `main` file tree into the destination `main`.
- The original source tree contained 446 files and 579 total tree entries.
- All 265 unique source Git blobs were copied and their Git blob SHA values matched.
- The destination initially had no project files. The imported tree SHA matched the source tree SHA exactly.
- The temporary transfer-staging file was removed in the imported tree.
- After repository hardening and CI repairs, all 446 source paths are present. 439 source files remain byte-for-byte identical; seven source files have intentional changes: `.github/workflows/android-build.yml`, both root and source-overlay copies of `CreatorTimelineMaterializerSkill.kt`, `CreatorMediaEngineTest.kt`, and `OpenScholarlyResearchSkillTest.kt`. Three destination-only files were added: `.github/dependabot.yml`, `SECURITY.md`, and `docs/PRIMARY_REPOSITORY_MIGRATION.md`.

## Destination hardening

- Android CI token scope was reduced from `contents: write` to `contents: read`.
- Added weekly Dependabot checks for Gradle and GitHub Actions dependencies.
- Added a security policy explaining private vulnerability reporting and secret hygiene.
- Dependabot's initial GitHub Actions and Gradle update checks completed successfully.

## CI verification

- Android workflow run: `50974129744`
- The workflow successfully restored and SHA-1-verified the 175-file legacy snapshot, ran CI helper tests, bundled the configured voice assets, installed Android SDK components, fetched the pinned llama.cpp source and validated the Android project and Knowledge Foundation JSON.
- The unit-test and debug-APK build stage was still running at the time this status file was written. Do not treat an APK as delivered until the workflow's APK verification and artifact-upload steps succeed.

## Items not transferred

This was a verified `main` file-tree migration, not a full Git mirror:

- The source commit graph and historical commit authorship were not imported. The destination has a new snapshot-import commit.
- The source's other 21 branches (22 total including `main`) and any tags were not recreated as equivalent refs.
- GitHub App secrets, repository variables, environments, webhooks, rulesets, branch-protection settings and other account-level integrations are not part of the file tree and were not copied by the available connection.
- Both repositories are public and use `main` as the default branch. Issue/project and merge-method settings match. The destination Wiki is enabled while the source Wiki is disabled.
- The source repository was left unchanged.

## Master Brain status

The active Android build now pins Qwen3-1.7B Q4_K_M as the sole local text Master Brain and Gemini as the optional online provider. The former Qwen3.5-2B path is retired; screen inspection uses Android on-device OCR plus accessibility text, with no Qwen vision projector. Gemma 3-1B is not yet a proven drop-in replacement: its 1B variant is text-only, has a 32K published context limit, and the Google mobile benchmark used a different LiteRT/AI Edge path with a 2K benchmark context on a Galaxy S24 Ultra. It does not establish stability or Bengali workflow quality on the Helio G88 device. Keep the current model recoverable until an alternative passes app build, Bengali workflow tests and real-device load/speed/crash tests.

## Next verification

1. Confirm the Android CI run and its uploaded APK artifact.
2. Compare any required branch snapshots before recreating non-main branches.
3. Align repository-level settings manually where the GitHub connection does not expose a write action.
4. Run a separate, non-destructive local-model replacement test before removing the current Master Brain.

## Follow-up CI repairs

The first Android CI run identified three unit-test failures:

1. The YouTube approval test used a 1970 approval timestamp and therefore correctly failed the fresh-approval expiry check. The fixture now uses the current time.
2. The timeline materializer built footage clips from trusted asset IDs but omitted the corresponding declared `CreatorTimelineAsset` records from the project manifest. The materializer now serializes the selected, host-verified asset records into the timeline.
3. Two research coroutine tests exposed expression-bodied `runBlocking` methods to JUnit as non-void test methods. They now use block-bodied JUnit methods.

The Android workflow path filters now include `source-overlay/**`, `source-overlay.b64.*`, and `source-overlay.zip`, so future overlay changes cannot silently bypass CI.

A new Android CI run (`50975538552`, head `7d889efbef82f7a5bbc8b3d86c9219242753c7dc`) was still in progress at the last verification. APK creation and upload remain unconfirmed until that run completes successfully. The current primary `main` HEAD is `3c33c6d58595c1cb961d1c559054ddc7d674954b` (migration documentation update).
