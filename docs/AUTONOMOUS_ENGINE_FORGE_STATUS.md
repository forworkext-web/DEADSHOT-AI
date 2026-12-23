# DEADSHOT AI — Engine Forge, Repository Intelligence and Photo Studio

## Implemented foundation

- Versioned engine candidate registry with source URL/revision, SPDX signal, pinned SHA-256, Android SDK/ABI requirements, dependencies, permissions, signature, security and real health gates.
- Public GitHub repository audit is registered as a Master Brain skill. It reads metadata and the default source tree, reports declared SPDX information, Android/Kotlin/Java/native markers, archive state and truncated trees.
- Photo Studio is reachable from Home and Creator Studio. It performs local crop, rotation, brightness, contrast, saturation and bounded resize, then verifies the edited file and saves it through scoped Android MediaStore to Pictures/DEADSHOT AI.
- Assistant responses use structured CommonMark rendering with copyable fenced code blocks.
- Provider routing uses cached performance measurements; local-first order remains until eligible providers have real measurements.

## Deliberate limits

- GitHub audit is read-only. It does not clone, build, execute, copy or auto-integrate arbitrary repository source.
- SPDX metadata is not a legal opinion or complete dependency-license scan.
- Photo operations are conventional image processing. Generative fill, object removal, neural restoration, portrait segmentation and semantic layers need separate verified adapters.
- Photo decoding is downsampled for mobile memory limits. EXIF orientation and complete metadata preservation are not yet handled.
- No cloud storage is used for local photo output. Gallery export uses Android scoped MediaStore access.

## Still requiring verification

- CI and APK artifact verification for the latest commit.
- Infinix HOT 11S Android 11 tests for Qwen load/inference, memory/thermal performance, photo URI handling, Gallery export, voice services, MediaCodec and permissions.
- Physical device acceptance and release signing remain separate from hosted CI success.
