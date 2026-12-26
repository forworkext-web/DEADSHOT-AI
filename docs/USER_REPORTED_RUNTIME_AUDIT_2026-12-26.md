# DEADSHOT AI — User-Reported Runtime Audit
Date: 2026-12-26
Target: Draft PR #54, `fix/chat-settings-navigation`
Target device: Infinix HOT 11S / Android 11 / arm64-v8a

## Screenshot-confirmed symptoms

1. Gemini key UI reported that the key was saved and encrypted, but the live connection test failed with provider ID `google-gemini-interactions`.
2. Chat reported `Qwen engine: Error` and `LOCAL MODEL NOT LOADED`.
3. The composer was crowded with per-message public/private, sensitive-only, remember and Android speech-fallback checkboxes.
4. The Orb appeared static in the captured frame and did not visibly communicate the local-engine error.

## Confirmed code findings

### Gemini
- `GeminiConfigurationStore.DEFAULT_MODEL` was `gemini-2.5-flash`.
- The provider uses the Gemini Interactions REST API. Google's December 2026 model transition information says Gemini 2.5 Flash is retired for new requests and recommends current 3.x models; the current Interactions API support information identifies `gemini-3.5-flash-lite` as supported.
- Provider readiness only means an API key can be decrypted; it does not prove that a request succeeds. The Chat status incorrectly labelled this as “Gemini READY”.
- `DeadshotBrain.generate` discarded the provider's underlying HTTP/API error and returned only the provider ID.

### Local Qwen
- The runtime verifies the pinned GGUF size, header and SHA-256, checks available RAM, waits for native llama.cpp initialization, loads the model and applies a system prompt.
- The chat UI displayed only the generic state name `Error`, hiding the native exception.
- The llama.cpp wrapper supports resetting recoverable model-operation Error states with `cleanUp()`, but the runtime previously called it only when `isModelLoaded` was true. An Error state is not considered loaded, so a retry could remain stuck.
- The exact cause of the owner's existing phone-side failure is not yet proven. The screenshot does not contain the native exception, device Logcat, installed model file hash or RAM snapshot. Initialization failure and GGUF load failure must be distinguished.

### Chat routing and interface
- The router already prefers the local provider because it is registered first, and filters providers by privacy permission.
- Normal messages default to `PERSONAL`; Gemini is eligible only when the owner has enabled personal-data transfer in Settings. Confidential requests remain local-only.
- The per-message checkboxes duplicated global routing/privacy policy and cluttered the composer. Encrypted conversation history is already persisted separately from opt-in long-term memory.
- The Android speech-service fallback control was an unnecessary per-message choice; offline ASR remains the default path.

### Orb
- `DeadshotOrb.kt` is already drawn with Compose Canvas and state-driven infinite animation; it is not a static bitmap.
- Its idle rotation took 22 seconds, making movement difficult to notice in a short observation.
- Chat Orb state did not include the local Qwen engine Error state.

## Changes started on the PR branch

- Migrate a stored `gemini-2.5-flash` selection to `gemini-3.5-flash-lite`; use that as the default for new installs.
- Preserve the underlying provider failure message in the user-visible error (without exposing API keys).
- Distinguish “Gemini key saved” from “Gemini connection verified” in Chat status.
- Remove the four per-message checkbox rows; normal chat uses AUTO routing, local-first, with existing Settings privacy consent and confidential-data restrictions preserved.
- Add recoverable Qwen model-error reset before retry; do not pretend a native-library initialization failure can be repaired without restart.
- Expose the native exception in Chat and preserve llama.cpp's nonzero model-load code in its diagnostic message.
- Make idle Orb movement more visible and reflect Qwen engine Error in Orb state.
- Add unit coverage for Gemini's current default model and Interactions response parsing.

## Verification status

- These source changes are on the existing Draft PR #54 head; they are not merged to `main`.
- Android CI run #1418 was observed in progress after the source changes. No build/test success is claimed until that exact head finishes.
- The owner's encrypted API key is stored only on the phone and is not accessible to this repository audit. A real live Gemini test must be run on the phone after installing the verified build.
- The exact Qwen failure cause and successful local inference require the updated diagnostic text or Android Logcat from the Infinix HOT 11S. Hosted CI cannot prove device inference.

## Remaining audit and acceptance plan

1. Finish exact-head CI and inspect the complete Kotlin/JUnit/build logs; fix and rerun any failures.
2. On the phone, run the Gemini public test prompt and record HTTP status/error category only; never collect or print the API key. Verify a real chat request and ensure provider fallback respects the same sensitivity boundary.
3. Install/download the pinned Qwen GGUF, verify the on-device SHA-256, capture available RAM and the native exception, then load and run a short Bengali and English inference test.
4. Verify Orb idle/listening/thinking/speaking/error transitions and battery cost after the faster idle motion.
5. Regression-test Chat/History persistence, continuation, cancellation, streaming, offline ASR, privacy routing, and screen capture's one-shot Android consent.
6. Continue the broader repository capability audit: native Tiny-Swara/Mithi TTS adapters, production sound design, end-to-end documentary render/export, YouTube OAuth/resumable uploads, specialist adapter readiness, permissions, process-death recovery, thermal/RAM/battery and release signing. Existing catalogue entries and successful CI structural checks are not device acceptance.

## Release boundary

Do not merge or call this release-ready until exact-head CI is green and the phone-side Gemini, Qwen, privacy, Orb, voice and history acceptance checks pass. Preserve Qwen3-1.7B as the only local Master Brain.

## Additional native lifecycle defect found and fixed — 2026-12-26

A deeper source trace found a concrete retry/resource bug in the bundled llama.cpp JNI wrapper:

- `InferenceEngineImpl.cleanUp()` previously handled `State.Error` by resetting only the Kotlin state to `Initialized`. It did not call native `unload()`.
- A failure after GGUF load or context/sampler preparation could therefore leave native model/context/sampler allocations alive while the Kotlin state claimed the engine was ready for a fresh load. Retrying could overwrite native global pointers and leak memory or fail again.
- Native `unload()` previously assumed a context existed and unconditionally called `reset_long_term_states()`, which accesses the context KV memory. That is unsafe if failure occurred after model load but before `prepare()` created a context.

Fix committed on this PR head:
- `InferenceEngineImpl.cleanUp()` now releases native partial resources before returning an ordinary recoverable Error state to Initialized.
- JNI `unload()` now checks each native handle, clears KV state only if a context exists, frees sampler/context/model independently, and nulls each pointer so retry cannot reuse stale handles.
- Native-library initialization failures remain non-recoverable in-process and still require an app restart; they are not masked as successful retries.

This is a source-confirmed defect and a targeted fix. Exact-head CI and physical-device Qwen load/inference are still required before claiming the user's Qwen issue is resolved.
