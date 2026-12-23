# DEADSHOT AI — Engine Forge and Photo Engine Implementation

## Added in this change

- A versioned engine candidate registry with source URL and commit, SPDX license identifier, artifact SHA-256, Android SDK/ABI requirements, dependency and permission declarations.
- Activation is fail-closed: excluded licenses, incompatible platform/SDK/ABI, artifact hash mismatch, missing dependencies/permissions, pending signature verification, failed security review or failed runtime health checks prevent activation.
- A public GitHub repository inspector that reads repository metadata and its default-branch source tree, estimates Android/Kotlin/Java/native compatibility, checks the declared SPDX identifier, flags archived/truncated repositories and returns a recommendation.
- A local Android photo-processing engine for crop, 90-degree rotation, brightness, contrast, saturation and bounded resize. Outputs remain in app-private storage and include a SHA-256 receipt.
- JVM tests for registry policy, repository audit policy and edit-plan validation.

## Deliberate limitations

- Repository inspection is read-only. It does not clone, compile, execute, copy or install arbitrary GitHub source.
- GitHub metadata's SPDX value is a signal, not a substitute for reading the full license file, dependency licenses, security advisories and source provenance.
- An Android candidate is not an integrated engine. The registry marks an engine READY only after exact artifact installation, hash/signature checks, security review, dependency/permission checks and a successful real health test.
- Photo editing here is conventional local image processing. AI object removal, generative fill, neural restoration, portrait segmentation and semantic layers still require separately verified model/provider adapters.
- Image decoding is downsampled to at most six million pixels to constrain mobile working memory. This is not a full-resolution RAW workflow.
- EXIF orientation and full metadata preservation are not yet handled.

## Verification required

- Android CI must pass unit tests and assembleDebug for this exact change.
- On the Infinix HOT 11S, test image-picker content URIs, portrait/landscape and large camera images, cancellation, low storage, output readability, memory pressure and thermal impact.
- CI success alone is not target-device acceptance.
