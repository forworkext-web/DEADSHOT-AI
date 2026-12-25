# DEADSHOT AI

DEADSHOT AI is an Android-first, local-first AI assistant. Documentary and creator production are backend capabilities invoked through the single Master Brain in chat; there is no Content Studio front-end. The current implementation is staged on integration/pr16-pr17-consolidation and proposed through Draft PR #20 into main. This draft has not changed main.

## Architecture

- Local Master Brain: Qwen3-1.7B Q4_K_M through the pinned llama.cpp Android runtime. Qwen3 is the only active local model. Gemini is an optional, user-keyed cloud provider; it is not a second local brain.
- Tool execution: the Android host owns the allowlisted SkillRegistry. Qwen can request only registered tools. The host validates tool ID, readiness, input bounds, privacy, action risk and approval before execution.
- Private data: local conversations, project state and media remain in app-private storage; secrets use Android Keystore-backed storage. Public-source connectors do not receive personal content.
- Background work: WorkManager checkpoints long jobs. Android/OEM scheduling, force-stop, Doze and low-memory behavior remain best-effort and require device validation.

## Implemented foundations

- Local chat/provider routing, encrypted history/project-memory foundations and a strict Qwen-to-host tool bridge.
- Read-only GitHub repository inspection and a Qwen-callable dependency security audit over the app's Gradle-resolved runtime inventory.
- Local image-processing engine (backend capability): crop, rotate, brightness, contrast, saturation, bounded resize, output hashing and Gallery export.
- Research metadata intake from Crossref/Europe PMC into a pending-evidence ledger; this is not general-web fact verification.
- Creator timeline materialization, procedural Canvas motion, trusted imported-asset references, bounded image/video frame decoding and H.264/AAC owner-review previews.
- Android platform TTS WAV narration, narration-only PCM mixing, procedural thumbnail PNG output, media QA and project-history foundations.
- Sequential three-Short review workflows for Cosmic Lens, including vertical timelines, narration masters, review previews, metadata and procedural thumbnail sets.
- YouTube OAuth/Data API/Analytics API foundations with owner-approval gates for mutations, plus a Qwen-callable read-only connected-channel analytics adapter.

## Not production-complete

- Autonomous repository coding still lacks an isolated inspect/edit/build/test/repair worker. GitHub intelligence is read-only.
- Dynamic third-party engine installation and Engine Forge production signing are intentionally excluded; dependency vulnerability auditing remains a separate read-only capability.
- Generative photo editing, object removal, segmentation, neural denoise/deblur/super-resolution and layered editing are not integrated.
- Procedural animation and imported-media editing do not provide autonomous generative footage, full character/3D animation or complete structured chart/map rendering.
- Tiny-Swara and Mithi Tiny weights are bundled and hash-verified, but native Android inference adapters are not integrated. Android platform TTS is the active narration adapter.
- Licensed music/ambience/SFX sourcing, full cinematic soundtrack mixing, final mastered delivery packaging and complete three-Short promotion through final QA remain incomplete.
- YouTube account acceptance requires the owner's OAuth client and consent. A complete channel/community dashboard, durable resumable-upload recovery and broad multi-platform social connectors are not integrated.
- Physical Infinix HOT 11S / Android 11 validation, stable release signing and install-over-existing acceptance remain outstanding.

## Verification

The Android GitHub Actions workflow restores and checks the archived source snapshot, verifies bundled offline speech assets, runs CI helper tests, validates the Android project, runs JVM unit tests and assembles a debug APK. Every CI result applies only to the exact commit SHA shown in that run; an older green run does not validate later commits.

See docs/CAPABILITY_READINESS_AUDIT.md, docs/CREATOR_MEDIA_ENGINE_STATUS.md, docs/ENGINE_RUNTIME_STATUS.md and docs/ANDROID_11_DEVICE_ACCEPTANCE_TEST.md.

## Build

The CI workflow is the canonical build environment. For a local build, use the repository Gradle wrapper with JDK 17 and the Android SDK/NDK versions declared by the project:

~~~bash
./gradlew testDebugUnitTest assembleDebug
~~~

Do not treat a debug APK as a production-signed release or as proof of physical-device acceptance.
