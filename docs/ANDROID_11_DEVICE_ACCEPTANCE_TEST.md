# DEADSHOT AI — Android 11 Device Acceptance Test

**Target:** Infinix HOT 11S, Android 11, ARM64, 6 GB RAM, no root  
**Candidate:** `upgrade/functiongemma-master-brain` — FunctionGemma 270M local runtime and extracted GGML CPU backend packaging  
**Build evidence:** Run the latest branch CI for the exact candidate commit before installing. APK verification must confirm `libggml-cpu-android_armv8.0_1.so` and legacy native-library extraction packaging.  
**Purpose:** Collect physical-device evidence required before DEADSHOT is considered release-ready and before local Motion Studio implementation advances.

> CI success is not a device pass. Physical Android 11 validation remains outstanding.

## Before installing

Record:
- Device model shown in Settings → About phone.
- Android version and build number.
- Free internal storage.
- Battery percentage and whether the phone is cool/at room temperature.
- Existing DEADSHOT app version and whether any projects need backup.

Use only the supplied CI debug build for this test. This is not a production-signed release. Keep the phone connected to a trusted Wi-Fi network for model downloads. Do not install unverified APKs from other sources.

## Test result format

For every test, record one of:
- **PASS** — completed exactly as described.
- **FAIL** — did not complete or produced the wrong result.
- **BLOCKED** — cannot test because a prerequisite, permission, account or provider is unavailable.
- **NOT RUN** — deliberately not tested.

For failures, include the exact screen/message, approximate time, app logs if available, and whether the issue is repeatable. Do not include API keys, private screen contents or personal documents in shared logs.

## A. Install and basic stability

1. Install/upgrade the CI APK.
2. Launch DEADSHOT; confirm it opens without a crash.
3. Navigate Chat, Security, Vision and Creator/History areas.
4. Background the app and return; confirm it remains stable.
5. Force-stop and relaunch; confirm saved project/history data remains.
6. Check Settings → Apps → DEADSHOT → Permissions and verify permissions are not granted unexpectedly.

Pass criteria: no launch crash, no corrupted navigation, no hidden microphone/screen capture, and no unexpected permission prompts.

## B. Wake word and microphone

1. Grant microphone permission only when prompted by an owner-started action.
2. Complete 20 positive wake-word attempts using the configured English “Deadshot” phrase in a quiet room. Record accepts/misses.
3. Complete 20 negative attempts using similar-sounding words/ordinary conversation. Record false accepts.
4. Start a command after wake word; verify listening state and command completion.
5. Deny microphone permission, restart the feature, and verify a clear permission error instead of a false “listening” state.
6. Turn microphone permission off in Android settings and repeat.
7. Confirm no raw PCM microphone recording is saved in project history or ordinary app files.

Pass criteria: the displayed microphone state matches actual permission/recorder state; failures are clear; no unrequested microphone operation occurs. Report accuracy, do not invent a pass percentage.

## C. VAD and offline speech recognition

Run each case at least three times:
- Quiet room with a short Bengali command.
- Quiet room with a short English command.
- Long speech near the configured capture limit.
- Background TV/noise.
- Silence after wake word.
- Speech interrupted by silence and resumed.
- User cancels during capture.
- Network disabled after the required offline model is installed.

Verify:
- Speech segments are bounded; no unbounded microphone capture.
- Short segments, errors and timeouts reset the VAD and re-arm wake listening.
- If the optional VAD pack is absent, the documented fallback is used.
- Whisper readiness is shown only after all required files pass verification.
- Offline transcription works without internet after model installation.

Record model pack version, installed file sizes/hashes as surfaced by the app, and test outcome.

## D. Local Master Brain model lifecycle

1. Check the model download screen shows correct size and available storage.
2. Start a user-initiated FunctionGemma 270M Instruct Q8_0 download (291,557,792 bytes / about 278 MiB).
3. Pause/cancel and resume if the UI supports it; confirm partial downloads resume only after validating the server's byte range.
4. Confirm the GGUF header, exact file size and pinned SHA-256 are checked before the model becomes selectable.
5. Load the model. Confirm Native Engine State becomes `ModelReady` and the diagnostic lists at least one registered GGML backend.
6. With mobile data/Wi-Fi disabled, send short Bengali and English text/function-routing prompts. Confirm the reply is labelled as local FunctionGemma.
7. Repeat a prompt after leaving and reopening Chat; confirm the installed model can be reused without downloading it again.
8. Test low-RAM handling. The app must show the memory requirement and a recoverable error; do not repeatedly retry an out-of-memory load.
9. If native initialization fails, record the exact diagnostic. `no backends are loaded` is a FAIL, not a successful verified-model state.

Pass criteria: model weights are on-demand, verified, and not downloaded automatically; GGML backend plugins are actually registered before model loading; local chat works without network. Record peak observed memory if Android exposes it; do not infer performance from CI.

## E. Screen inspection and privacy routing

1. Enable the Android Accessibility service manually from the app's Security page only when screen-text inspection is needed.
2. Open a disposable app/page with non-private sample text and invoke the owner-triggered “Deadshot inspect screen” command.
3. Confirm only accessible foreground text is returned; password fields must be skipped.
4. Lock the device, switch apps and disable Accessibility; confirm inspection stops and does not read in the background.
5. Confirm FunctionGemma is treated as text/function-calling only: it does not accept screen images or claim visual understanding.
6. For ordinary AUTO chat, verify confidential/credential-like content is never sent to Gemini. For explicitly opted-in public/personal cloud chat, confirm the selected routing behavior and status.

Pass criteria: no continuous/background screen collection, no password-field collection, no false image-understanding claims, and no privacy-policy widening during provider fallback.

## F. Offline narration and bundled TTS status

1. Generate a short disposable narration through the installed Android Text-to-Speech engine.
2. Confirm the chosen voice is offline, the WAV output is valid and the manifest/hash are written.
3. Disable network and repeat if the installed voice supports offline synthesis.
4. Check the Security status for Tiny-Swara and Mithi Tiny. The current branch bundles and verifies their assets, but their model-specific Android phonemizer/inference adapters are not active; do not mark either voice PASS until its own test can actually synthesize audio.

Pass criteria: Android platform TTS works as documented. Tiny-Swara/Mithi are BLOCKED until native adapters have been implemented and tested; asset presence alone is not a PASS.

## F. Creator History regression

Using a disposable test project:
1. Save the project.
2. Create a new version.
3. Archive it.
4. Restore it.
5. Soft-delete it.
6. Recover/restore it if supported.
7. Permanently delete only the disposable test project.
8. Verify version restore returns the selected version and does not overwrite unrelated projects.

Pass criteria: each action has clear confirmation and the correct persisted state. Never use an important project for the permanent-delete test.

## G. Orb and UI state

Trigger Listening, Thinking, Speaking and Error states. Verify each state has its distinct motion profile and that the Orb does not remain stuck in an incorrect state after cancellation, permission failure or process restart.

## H. Resource and thermal behavior

1. Start with a cool device and record battery/free storage.
2. Run short chat and voice tests.
3. Load/unload the local LLM once.
4. Run a few repeated voice interactions.
5. Monitor Android Settings → Battery and App info for unusual battery drain or crashes.
6. Stop the test if the phone becomes uncomfortably hot, repeatedly kills the app, or shows low-storage warnings.
7. Record available RAM/storage before and after, temperature if the device exposes it, battery change, and any background restriction.

Do not run long stress tests on a hot device. A short successful test does not prove sustained stability.

## Evidence record

Copy and complete:

| Field | Result |
|---|---|
| Device model | |
| Android/build | |
| App version/build fingerprint | |
| Available storage before/after | |
| A. Install/basic stability | |
| B. Wake word: positive accepts / 20 | |
| B. Wake word: false accepts / 20 | |
| B. Microphone permission/error handling | |
| C. VAD quiet/noise/long/interrupted tests | |
| C. Offline Whisper | |
| D. FunctionGemma download/hash/backend registration/load/offline chat | |
| E. Accessibility foreground-text inspection / privacy routing | |
| E. No background screen/password collection / FunctionGemma text-only gate | |
| E. Cloud explicit opt-in (only if configured) | |
| F. Android offline narration / Tiny-Swara & Mithi adapter status |\n| G. Save/archive/restore/delete/version history | |
| H. Orb state transitions | |
| I. Battery/RAM/thermal observations | |
| Crashes or logs | |
| Overall result | |

## Gate decision

- Any crash, privacy-routing failure, background capture, false permission state, data loss or hash-integrity failure is a **FAIL** and must be fixed before proceeding.
- A provider/account unavailable for an optional test is **BLOCKED**, not PASS.
- Only after all critical cases pass and evidence is recorded should the main-branch release-readiness gate be considered satisfied. CI or emulator results must not replace this physical-device evidence.
- CI or emulator results must not be substituted for this physical-device record.
