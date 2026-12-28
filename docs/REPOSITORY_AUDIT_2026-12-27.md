# DEADSHOT AI — Repository Audit (2026-12-27)

## Scope and method
- Audited the complete recursive Git tree at the integration branch head after cleanup: 669 tracked files; GitHub reported the tree was not truncated.
- Compared file blob SHA-1 values to identify byte-identical duplicates.
- Reviewed the active Android entry/navigation and Orb implementation, current CI workflow, isolated Coding Engineer worker, README, and the historical branch audit.
- Compared the integration head with `main`. This audit was performed on the integration branch only; `main` was not modified.

## Findings and fixes
1. **Retired TTS build steps remained in CI.** The isolated validation workflow still fetched and built eSpeak NG and Sonic despite the approved migration to Android system TextToSpeech. Removed those obsolete build steps.
2. **Isolated worker required retired native speech sources.** Removed `.ci/espeak-ng`, `.ci/espeak-ng-native`, and `.ci/sonic` from its prepared-input allowlist.
3. **Stale audit wording.** Corrected the historical branch audit so it no longer points to an obsolete active PR or describes Tiny-Swara/Mithi Tiny as optional active packs.
4. **Unused Photo Studio screen.** The latest integration commit already removes `PhotoStudioScreen.kt`; no corresponding active root-app screen file remains.
5. **Primary navigation contract.** Active `MainActivity.kt` exposes Chat, History and Settings. The Orb is documented as animation-only; voice input is a separate Talk control.

## Duplicate-file analysis
- 94 identical-blob groups were found across the 669-file tree.
- Every duplicate group involves either `migration/source-snapshot/` or `source-overlay/`; there were **zero unexplained duplicate groups among unrelated active files**.
- These are intentional preservation/reconstruction copies: the migration snapshot is the verified rollback record, and `source-overlay/` is retained as a reconstruction input. Deleting them would damage recovery or project reconstruction, so they were not removed.
- Old Tiny-Swara/Mithi Tiny and Qwen Vision files remain only inside the historical source snapshot where applicable; they are not active app assets or active Android source files.

## Validation status
- Integration branch is ahead of `main`; no changes were pushed to `main`.
- Draft PR #66 remains unmerged.
- Exact-head Android CI was running when this audit was written. A successful lint/test/APK build is **not** claimed here.
- Infinix HOT 11S / Android 11 runtime checks, offline Bengali system-voice availability, Qwen/Gemini end-to-end chat, wake-word accuracy, and phone-control acceptance still require device validation.

## Cleanup policy
No source or backup was deleted solely because its filename looked old or duplicated. Active code deletion requires proof that it is unreferenced and not needed for reconstruction, tests, licensing, or rollback. This avoids removing working functionality or the only recoverable copy.
