# DEADSHOT — Lean media toolchain integration

## Architecture
The Android APK remains a controller, lightweight preview client and owner-approval surface. Heavy editing, VFX, analysis and final 2K rendering belong on an isolated remote worker. No separate user-facing editor or Studio screen is introduced.

The app-side catalog is metadata only. It adds no native binaries, Python runtimes, model weights, Maven dependencies or vendored third-party source.

## Selected tool roles

| Tool | Role | Initial execution |
|---|---|---|
| FFmpeg | Core media processing/encoding | Remote worker |
| OpenTimelineIO | Timeline interchange | Remote worker |
| Blender | 3D, animation, compositing | Remote worker |
| PySceneDetect | Scene/shot detection | Remote worker |
| OpenCV | Computer vision/tracking | Remote worker |
| whisper.cpp | Worker transcription | Remote worker; reuse Sherpa-ONNX on Android |
| RNNoise | Speech denoising | Optional worker filter |
| Audacity | Waveform authoring/repair | Desktop only; not embedded |
| Natron | Advanced node VFX | Optional worker, after Blender evaluation |
| Subtitle Edit | Subtitle authoring | Desktop only; no APK payload |
| Tesseract | OCR | Reuse existing Tesseract4Android dependency |
| MediaInfo | Stream/metadata QA | Remote worker |
| VMAF | Perceptual quality scoring | Optional final-render QA |
| OpenImageIO | VFX image/texture IO | Optional worker dependency |
| Celery + Redis | Remote worker queue | Preferred first queue for Python worker |
| Temporal | Durable workflow service | Deferred; do not run with Celery initially |
| Zotero | Research library | External/desktop integration |
| Crossref + OpenAlex | Publication metadata | API connectors only |

## Size and dependency rules
1. Do not vendor complete repositories into the Android app or APK.
2. Do not add FFmpeg, Blender, Natron, OpenCV, whisper.cpp, VMAF or OpenImageIO native payloads to the APK.
3. Reuse existing Android MediaCodec/MediaMuxer, Sherpa-ONNX ASR, Tesseract4Android, WorkManager and current PCM/timeline code wherever adequate.
4. Acquire worker source only at a pinned commit and use shallow/sparse checkout of required components. Build artifacts must be generated on the worker, not checked into Git.
5. Start with FFmpeg + OpenTimelineIO + Blender as the core worker trio. Add optional tools only after a real workflow demonstrates a missing capability.
6. Use Celery + Redis only when the Python worker exists. Keep current in-app WorkflowOrchestrator/WorkManager for Android-local scheduling. Temporal is deferred to avoid duplicate orchestration infrastructure.
7. Crossref/OpenAlex are API integrations, not cloned repositories. Zotero is a research-library connector/export workflow, not an APK dependency.

## Licensing and provenance gates
- FFmpeg: default to an LGPL-compatible build; avoid GPL/nonfree build flags until an explicit license review. Optional codecs/filters can change distribution obligations.
- OpenTimelineIO: Apache-2.0.
- Blender: GPL-3.0-or-later; keep it as an isolated worker executable and review distribution obligations before shipping worker images.
- Every downloaded source and build artifact must have a pinned commit/version, recorded license, SHA-256, source URL and build recipe.
- Do not mark a tool READY merely because it appears in this catalog. It needs source/license review, build provenance, health check and a passing end-to-end worker test.

## Current state
The Kotlin catalog and policy tests describe intended deployment boundaries. This commit does not claim that external tools have been cloned, built, deployed or functionally integrated. The next stage is a minimal remote-worker contract and pinned source acquisition for the core trio, after worker hosting/build capacity is confirmed.
