# DEADSHOT AI — Execution and Release Status

Updated: 2026-12-22

## Target architecture

- **Gemini** is the optional online conversation/research provider. It is selected only when the app has a validated internet connection and a configured API key.
- **FunctionGemma 270M Q4_K_M** is the offline action router. It is not a general-purpose offline chat model and must not be described as one.
- The native llama.cpp runtime is shared, but only the selected model is loaded. Model weights are stored in app-private storage and are not embedded in the APK.

## Implemented on the feature branch

### FunctionGemma action path

- Added an explicit `FunctionCallableSkill` contract. A skill is not callable merely because it exists in the specialist catalogue.
- FunctionGemma receives a fresh list of only the registered callable skills at request time.
- The strict parser accepts one exact function call, rejects malformed/repeated calls, unknown IDs, unsupported fields, and unregistered skills.
- Risk category and approval requirements come from the host-side skill contract. The model cannot set its own permissions or approval state.
- `NEEDS_APPROVAL` tasks are added to the Chat Screen approval cards. Approval replays only the exact displayed task after a real owner button press.
- Current offline-callable skill adapters:
  - Local capability catalogue lookup (read-only).
  - Narration-only PCM mix and peak-master (requires a saved project, verified narration manifest, and owner approval).
  - Review MP4 generation (requires an existing saved timeline, verified narration, and owner approval).
- Full narration generation remains available through the creator workflow, not exposed as a short standalone FunctionGemma call because it requires a complete script and workflow context.
- Arbitrary shell commands, arbitrary file paths, unregistered tools, cloud-only skills, and model-generated permission changes are not callable.

### First-install model setup

- The FunctionGemma GGUF is downloaded on device; it is not bundled into the APK.
- The Local Model Core screen asks the owner to review the model card/licence and explicitly acknowledge it.
- After acknowledgement, the screen automatically downloads the pinned model, validates the GGUF header and SHA-256, then attempts to load it.
- Storage, network, integrity, and available-RAM failures are shown to the user; retry is available.
- Download-and-load behavior has not yet been verified on the target Android device.

### Qwen retirement

- Removed the active Qwen cloud provider/configuration, Qwen vision JNI wrapper, screen-vision UI/service, Qwen runtime/projector loader, and Qwen-specific native MTMD build dependency from the active Android application.
- Removed Qwen recovery references from the live runtime and settings UI.
- Removed Qwen model/projector bundling steps from the active Android workflow.
- Updated the restored CI validator and APK verifier so the retired screen-capture service and Qwen projector are no longer required. The APK verifier now rejects all embedded GGUF weights.
- On startup, the app attempts to delete legacy Qwen text/projector files and stale model-selection preferences from app-private storage.
- Historical migration source snapshots and archived provenance bundles may still contain old Qwen text. They are not active model code, are not bundled into the APK, and the Qwen-only archived helper tests are excluded from the current CI test loop. Do not use those archival files as the active Android source.

### Frontend

- Updated Chat Screen to a navy/cyan visual system with aligned user/assistant message cards, a clear provider-status chip, refined approval cards, rounded composer controls, and consistent panel borders/elevation.
- Updated Local Model Core messaging to distinguish offline action routing from general offline chat.
- Added first-setup model licence acknowledgement and automatic install state messages.

## Verification status

- GitHub Actions previously exposed two migration problems:
  1. The Android validator still required the retired screen-capture foreground service.
  2. The source-snapshot manifest used character counts rather than UTF-8 byte sizes for two edited Python files.
- Both issues have been corrected on this feature branch. The next CI run must still complete through unit tests, native build, debug APK assembly, and APK payload verification before a release APK is considered verified.
- GitHub Actions run 51031698233 (run #71) for exact head commit `42bf5ec061c68f3b96ffcd2e0d516144af06172c` completed successfully. Its single job passed the source snapshot restore, CI helper tests, Android project/knowledge JSON validation, unit tests, native build, debug APK assembly, APK payload/hash verification and artifact upload. Earlier run #69 failed at the combined unit-test/build step; the corrected later head passed. This is a CI build success, not physical-device or end-to-end creator workflow acceptance.
- No physical installation or live inference has been performed on the owner's Android 11 / Helio G88 / 6 GB device in this work session.

## Remaining release gates

1. Wait for a successful CI run on the exact latest commit, including Kotlin tests, CMake/NDK native build, APK assembly, and APK integrity checks.
2. Install and test on the target Android device: first-run download, SHA verification, load/unload, low-RAM behavior, Bengali/English voice command flow, registered tool calls, owner approval, and output verification.
3. Verify Gemini API-key setup and online routing on the target device; free quota is provider/account dependent and is not unlimited.
4. Complete and separately validate creator features that are still not production-complete: profile injection into every creator agent, live trend/competitor adapters, multi-agent deliberation, broad web research/source validation, licensed footage matching, multitrack music/ambience/SFX, Shorts exports and one-second end-card insertion, advanced image-generation thumbnails, durable YouTube upload recovery/Studio integration, Drive/Meta connectors, and final 2K export quality assurance.
5. See [COSMIC_LENS_AUTONOMOUS_PRODUCTION_SPEC.md](COSMIC_LENS_AUTONOMOUS_PRODUCTION_SPEC.md) for the complete acceptance contract. Keep this PR in Draft until these gates are satisfied. Do not merge into `main` without explicit owner approval.
