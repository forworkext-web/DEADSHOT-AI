# Creator Media Engine — implementation status

Reviewed: 2026-12-28

This status describes the implementation present in the Creator Media Engine feature branch. It does not imply that the latest branch has passed CI or that hardware behavior has been verified on the target handset.

## Implemented

- `CreatorTimelineProjectCodec`: bounded version-1 timeline JSON encode/decode.
- `CreatorTimelineProjectStore`: encrypted current timeline and version snapshots, with atomic writes and fail-closed recovery.
- `CreatorTimelineMaterializerSkill`: compiles approved storyboard and motion notes plus SHA-256-verified narration WAV manifests into sentence/phrase-level editable timelines. It requires one generated motion scene per narration unit and does not invent media assets or research claim IDs.
- `CreatorTimelineCanvasRenderer`: deterministic Canvas rendering for animated graphics, scientific-orbit illustrations, kinetic typography and split-screen comparisons. Still footage requires an owner-backed decoded asset provider; chart/map treatments remain explicit data-required placeholders.
- `CreatorMp4PreviewPipeline` and `CreatorMp4ExportPipeline`: real AVC/AAC MP4 pipelines, proxy preview, preview/timeline hash binding, explicit owner approval, storage preflight, cancellation, media-probe QC and atomic output commit.
- `CreatorTimelinePreviewScreen`: persisted project preview, playback/review, approval and final export surface. Preview approval is tied to the rendered preview and timeline hashes.
- `CreatorPcmWavReader` and `CreatorPcmAudioMixer`: streaming PCM WAV decode, sample-rate conversion, mono/stereo mapping, gain, offsets, fades and narration-aware music ducking.
- `CreatorSoundDesignerSkill`: real local 48 kHz stereo narration-master WAV generation from the verified narration manifest. Its worker now runs Xiph RNNoise 0b50c45 through JNI on each narration chunk, resamples input to 48 kHz mono, preserves duration across RNNoise look-ahead, and atomically stages output. The model archive is SHA-256 pinned and its BSD-3-Clause notice is bundled. It does not claim a complete soundtrack when no licensed music, ambience or SFX stems are supplied.
- `CreatorResearchEvidenceLedger` and `CreatorResearchEvidenceScreen`: durable per-project claim/source records with an owner-facing review screen. New records require bounded, credential-free HTTPS source URLs and supporting excerpts; only reviewed records with valid source metadata enter the trusted claim set.
- `OpenScholarlyResearchRepository`: key-free Crossref and Europe PMC metadata search with bounded responses and provider errors. This is bibliographic discovery, not general-web verification or automatic proof that a claim is true.
- `CreatorOpenTimelineIo`: bounded OTIO JSON export/import for DEADSHOT-authored projects, with rational frame rates, explicit gaps, asset identifiers, and strict timing/track/media-reference validation. Generic third-party OTIO import, effects, transitions and full metadata mapping are not yet supported.
- `CreatorShortsBatchRunner`: backend-only factory/runner now creates and executes exactly three independent vertical 1080x1920 Shorts workflows through the shared live skill registry. Each project reports separately, and one failure does not discard the others. An AES-GCM/Android Keystore journal and WorkManager batch worker now provide source-level background execution, successful-step checkpoints, bounded transient I/O retries and resume. Build/device verification remains outstanding.
- `CreatorPcmAudioAnalyzer`: streaming 48 kHz mono/stereo EBU R128 / BS.1770 integrated LUFS measurement with K-weighting, 400 ms blocks, 75% overlap and absolute/relative gating. True-peak oversampling and loudness range remain incomplete.
- Unit tests cover the above contracts, timeline materialisation, preview/export behavior, RNNoise processor resampling/cancellation, integrated loudness and evidence review gates. Latest CI coverage must still be checked against the current PR head.
- Added a PCM mixer cancellation regression test on 2026-12-20: cancellation during chunked WAV mixing must not publish a partial destination and must remove temporary `.part` output. The test is committed but has not been executed because GitHub Actions minutes are exhausted.

## Remaining integration work

1. **Asset-library hardening and QA:** the private asset registry, SHA-256/provenance checks, owner-recorded licence status, still-image decoding and on-demand video-frame provider are implemented and wired into preview/export. Validate large-file imports, corrupt media, decoder lifecycle, seek accuracy and sustained performance on the target phone.
2. **Structured chart/map payloads:** add typed, source-linked datasets and deterministic chart/map rendering; current treatments intentionally show data-required placeholders.
3. **Research mapping QA:** the owner can inspect and review source-backed claims, then map verified claim IDs to narration beats and their associated visual clips in the preview screen. Add focused mapping regression tests and validate the workflow with real project evidence.
4. **Full soundtrack:** add trusted licensed music/ambience/SFX acquisition, provenance/licence checks, compressed-audio decode, stem balancing, noise processing and final loudness QA. The current Sound Designer applies RNNoise to verified narration WAV chunks, mixes the resulting stereo 48 kHz PCM WAV, peak-normalizes to a configurable dBFS ceiling, measures sample peak/RMS/clipped samples and integrated LUFS, and records a SHA-256 digest. This is a narration stem, not true-peak mastering or a complete soundtrack.
5. **Device acceptance:** verify codec availability, sustained 1080p/2K rendering, playback, thermal/battery behavior, cancellation and storage recovery on the Infinix HOT 11S / Android 11. CI compilation alone cannot establish this.
6. **Release validation:** run the complete test/build workflow against the latest feature-branch commit and resolve every failure before treating the feature as ready.

## Honest limitations

- Scene timing is proportionally estimated within verified narration chunks; word-level forced alignment is not claimed.
- Procedural animation is real rendered motion, but it is not generative video footage. External footage/images need the trusted asset provider.
- Chart/map treatments remain placeholders until structured verified data is attached.
- Audio inputs currently require 16-bit PCM WAV files. The full cinematic soundtrack and automated SFX/music sourcing are not implemented. Peak mastering is sample-peak normalization only; true-peak oversampling is not yet available.
- The YouTube Data API adapter, Google Identity Android OAuth connection control, runtime channel-manager binding and encrypted publishing-job journal are implemented in the feature branch. The interactive channel dashboard, WorkManager orchestration, resumable upload-session recovery is source-wired to the encrypted job journal and bounded WorkManager retry; real-account/device acceptance remains incomplete; see `YOUTUBE_AUTONOMOUS_PUBLISHING.md`.
- No claim is made that the latest PR has passed CI or that the target-device APK has been accepted.


## Native RNNoise dependency lock — 2026-12-28

- Source revision: `xiph/rnnoise@904a876dce1f9ab8860c0a5000ed151f9f6eef58`.
- Model archive: `rnnoise_data-0b50c45.tar.gz`, SHA-256 `4ac81c5c0884ec4bd5907026aaae16209b7b76cd9d7f71af582094a2f98f4b43`.
- Upstream collaborator clarified in RNNoise issue #284 that the model data may be used under CC0 or BSD-3-Clause; DEADSHOT elects BSD-3-Clause and includes the copyright notice in app assets.
- The manual Android workflow fetches the pinned source, downloads and verifies the model archive, then prepares `.ci/rnnoise` for the CMake build. The workflow has not been run; native compilation and handset DSP behavior are therefore still unverified.


## Tesseract OCR adapter — source integrated, not device verified

- Added the single-threaded Tesseract4Android 4.9.0 dependency (Tesseract 5.5.1) for the Android arm64 application.
- Added a bounded bitmap decoder, app-private traineddata store, language-code validation, local OCR engine, SHA-256 input identity and UTF-8 result output.
- Added `CreatorTesseractOcrWorker` for durable background OCR; it dispatches through the same `DeadshotRuntime` and shared `SkillRegistry` as agent/chat work. WorkManager serializes OCR jobs to bound native memory use, and the skill is routed by the Normal Board capability matcher.
- Added runtime APIs to import an owner-selected traineddata document and queue an owner-selected image for OCR. The queued image is copied to private cache and deleted by the worker after completion/failure. The Chat attachment flow also routes explicit Bengali/English OCR requests through the shared local skill, stages images under app-private storage, and does not send image bytes or OCR output to a cloud provider.
- English and Bengali traineddata are not bundled: the adapter downloads the pinned official tessdata_fast v4.1.0 `eng` and `ben` packs on demand and verifies their immutable Git blob SHA-1 before installation. Other languages can be imported from an owner-selected URI. No image or OCR text is sent to a cloud provider.
- Source tests cover accepted/rejected language identifiers and explicit English/Bengali chat routing. Build, dependency resolution, native library load, actual OCR accuracy, Bengali traineddata, WorkManager execution and target-device memory/performance remain unverified.
