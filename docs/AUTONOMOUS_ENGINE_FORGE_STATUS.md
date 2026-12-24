# DEADSHOT AI — Engine Forge, Repository Intelligence and Photo Studio

**Reviewed:** 2026-12-24  
**Status:** Foundation implementation; not an autonomous repository-to-engine pipeline.

## Implemented foundation

- Versioned engine candidate registry with source URL/revision, SPDX signal, pinned SHA-256, Android SDK/ABI requirements, dependencies, permissions, signature, security and runtime health gates.
- Immutable candidate versions are staged separately from the active-version pointer. A candidate upgrade does not replace the active version until every activation gate passes.
- Candidate manifests and active-version pointers persist in app-private SharedPreferences through a bounded schema-1 snapshot. Failed persistence rolls back candidate/activation changes; malformed snapshots fail closed and expose a warning.
- Public GitHub repository audit is registered as a Master Brain skill. It reads repository metadata and the default source tree, reports declared SPDX information, Android/Kotlin/Java/native markers, archive state and truncated trees.
- License handling automatically allowlists only a narrow permissive set. Copyleft, source-available, commercial and unknown license identifiers require explicit review; they are neither automatically accepted nor treated as a legal opinion.
- Photo Studio is reachable from Home and Creator Studio. It performs local crop, rotation, brightness, contrast, saturation and bounded resize, verifies the edited file and saves it through scoped Android MediaStore to Pictures/DEADSHOT AI.
- Assistant responses use structured CommonMark rendering with copyable fenced code blocks.
- Provider routing uses privacy/capability filters and cached real performance measurements. Qwen's first successful inference timing is now stored locally against the pinned Qwen model SHA-256 for 30 minutes; stale or mismatched measurements are ignored.
- Gemini personal-data routing defaults off. A dedicated Security-screen control is required to opt in; confidential requests remain local-only.

## Deliberate limits

- GitHub audit is read-only. It does not clone, build, execute, copy or auto-integrate arbitrary repository source.
- Declared SPDX metadata is not a complete dependency-license scan, a security audit or legal advice.
- The Engine Registry stores candidate metadata only. It does not yet download untrusted source, resolve dependencies, run sandbox builds, attest binaries or automatically integrate code into the APK.
- Photo operations are conventional image processing. Generative fill, object removal, neural restoration, portrait segmentation and semantic layers need separate verified adapters.
- Photo decoding is downsampled for mobile memory limits. EXIF orientation and complete metadata preservation are not yet handled.
- No cloud storage is used for local photo output. Gallery export uses Android scoped MediaStore.
- A persisted candidate is not an active engine. Activation still requires verified installation bytes, license disposition, dependencies, permissions, security review, signature and a successful engine health check.

## Still requiring verification

- CI for the exact integration commit, including all unit tests and APK assembly.
- Infinix HOT 11S Android 11 tests for Qwen load/inference, memory/thermal performance, photo URI handling, Gallery export, voice services, MediaCodec and permissions.
- Real isolated repository build/test/repair workflow and safe dependency intake.
- Physical-device acceptance and release signing remain separate from hosted CI success.
