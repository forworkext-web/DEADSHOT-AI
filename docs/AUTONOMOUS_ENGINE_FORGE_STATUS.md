# DEADSHOT AI — Engine Forge, sandbox and restoration status

Candidate: `integration/pr16-pr17-consolidation` · Draft PR #20

## Engine Forge activation pipeline

The intended activation sequence is complete commit pinning, artifact SHA-256, exact dependency inventory, dependency hash/licence policy, OSV vulnerability query, trusted RSA signature verification, adapter staging, runtime health check, promotion and registry activation. Failures or cancellation after staging invoke rollback. The registry retains its previous active pointer unless activation succeeds.

The installer is deliberately an adapter interface. Implementations may stage only allowlisted app-owned engines or data packs. They must not execute arbitrary repositories or load untrusted downloaded native libraries. A key ID is trusted only when its public key is separately reviewed and pinned in the app's release-key manifest. No signing private key is stored in the app or repository.

## Coding Engineer

The manual Coding Engineer sandbox workflow is designed for an ephemeral GitHub-hosted runner with repository contents read-only, checkout credentials disabled after checkout, no application secrets, bounded time and an allowlisted Gradle task set. It can build, lint and test a selected repository ref. It is not yet an in-app autonomous patch/repair loop, and the existing read-only GitHub connector cannot dispatch Actions. Arbitrary-code repair is not claimed.

## Photo Studio neural restoration

Photo Studio includes a user-triggered EDSR x4 (Apache-2.0) super-resolution path, pinned to one model revision and SHA-256. CI bundles the model; the app verifies it again when copying to app-private storage; LiteRT CPU compiles it only on demand. Input is capped at 512px on the long edge, model input uses overlapping 128px tiles, and output is capped at 4,194,304 pixels. This is neural super-resolution/denoise, not generative fill or guaranteed reconstruction of hidden detail.

## Voice Intelligence

Tiny-Swara and Mithi Tiny assets remain pinned, packaged and integrity-checked, but their production-native inference adapters are not implemented in this candidate. Tiny-Swara still needs its eSpeak NG Bengali phonemizer, exact tiny-voca frontend and ONNX output decoding. Mithi Tiny still needs its multilingual text-normalization/tokenizer/phoneme frontends and a supported Android ONNX execution path for its multiple graphs. Android platform TTS remains the only live narration engine until each model independently synthesizes and passes Bengali/multilingual device tests. Asset presence is not native inference readiness.

## Acceptance boundary

Hosted JVM tests and APK builds do not prove performance on the Infinix HOT 11S / Android 11. Google Play services LiteRT availability, neural image quality, RAM/thermal behaviour, Tiny-Swara/Mithi audio output, trusted release-key configuration and device rollout require physical-device acceptance. Keep PR #20 in draft until all gates have reproducible evidence.


## Model license and target-device limits

The previous Qualcomm binary was replaced with the Apache-2.0 `litert-community/EDSR-x4-LiteRT` model. The model file is pinned to revision `553600dfb6945c8ca2ef108eaf3b802788c64ee4` and SHA-256 `77fdb8655436844e94187ce6675f5c8c73ed5bf3080327d8ebe96e15da829bde`. Its tensor contract is NCHW float32 RGB input `[1,3,128,128]` and output `[1,3,512,512]`. On-device inference is deliberately limited to a 192px input long edge and a single CPU worker until the Infinix HOT 11S performance/thermal profile is measured. This is super-resolution, not generative fill.
