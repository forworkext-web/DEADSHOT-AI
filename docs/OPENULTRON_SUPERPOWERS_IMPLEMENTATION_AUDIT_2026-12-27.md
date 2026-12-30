# DEADSHOT AI — OpenUltron Superpowers Implementation Audit

Date: 2026-12-27

## Safety baseline

- Work branch: `work/openultron-superpowers-implementation-2026-12-27`
- Source parent: `main` at `1a5fc8c7aa4eb220881156234581c9fb0e513ba9`
- Main/master is not modified or merged.
- Existing source snapshot and migration manifest are retained.
- Qwen3-1.7B Q4_K_M remains the sole local conversational Master Brain on this branch.

## Existing work reused

- Qwen3 runtime, pinned model specification and SHA-256 validation.
- Local-first provider router, Gemini configuration/consent and provider health/latency tracking.
- Offline Whisper Tiny capture and Android SpeechRecognizer fallback behind an explicit consent dialog.
- Wake-word foreground service and shared audio pipeline.
- Encrypted chat history, project memory and WorkManager workflow scheduler.
- Existing Android AccessibilityService for foreground text inspection and global navigation.
- Existing AndroidDeviceOperatorSkill registered in the Master Brain.

The source baseline was taken from the already-open PR #63 candidate because it contains the Qwen3-1.7B runtime and the local-first failover/voice changes missing from the current main tree. The candidate was not merged; its source tree was carried onto this isolated branch for further review and fixes.

## Changes made on this branch

1. Added provider-specific deadlines in DeadshotBrain:
   - Qwen/local provider deadline: 110 seconds.
   - Cloud provider deadline: 75 seconds.
   - A timed-out provider receives cancelCurrentGeneration() before the next eligible provider is attempted.
   - External coroutine cancellation remains propagated.
2. Added a regression test proving a stalled Qwen request is cancelled and an eligible public request can complete through Gemini fallback.
3. Extended the overall chat guard from 180 to 210 seconds so the bounded local-plus-cloud failover window is not cut off prematurely.
4. Corrected README routing documentation to match the implemented consent-bounded AUTO policy.
5. Extended the existing Android device skill with:
   - scroll up/down using the active foreground accessibility scroll container;
   - media volume up/down using Android AudioManager;
   - battery status using Android BatteryManager;
   - exact English/Bengali command aliases, including post-wake aliases.
6. Added parser regression coverage for the new native commands.

## Privacy and safety boundaries

- AUTO tries Qwen first.
- Gemini fallback is permitted for PUBLIC requests; PERSONAL requests require the existing explicit personal-data consent; CONFIDENTIAL requests never go to cloud.
- Android SpeechRecognizer fallback is never silent: Whisper Tiny failure opens a consent dialog explaining that Android 11 may process audio online.
- Accessibility screen reading is owner-requested and foreground-only.
- Arbitrary UI taps, text entry, send/publish, purchase, delete and permission-grant actions are not enabled. They require a separate approval UI, action-specific risk policy and post-action verification before release.

## Verification status

- Source audit and branch creation: complete.
- Unit-test source added for provider timeout/failover and command parsing.
- GitHub Actions: pending creation of a PR validation run on this branch.
- Android debug APK: not yet verified on this branch.
- Physical Infinix HOT 11S / Android 11 validation: not performed from GitHub source access; remains mandatory.
- No production signing, install-over-existing or device acceptance is claimed.

## Remaining implementation gates

- Run the exact branch's Android unit tests, native payload checks and debug APK assembly; fix any failures.
- Inspect CI logs and confirm the produced APK artifact is available.
- Add and test action-specific approval for UI tap and text-entry flows before enabling them.
- Verify routine creation/voice triggers, task resume, memory continuity and stop/interruption behavior on device.
- Test microphone permission denial/revocation, Android SpeechRecognizer provider availability, Bengali/English recognition, TTS fallback and battery/thermal impact on the target phone.
