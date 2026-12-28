# Legacy branch and production-engine audit

Reviewed: 2026-12-20

## Baseline preservation

- Source repository: `Monirul12080/DEADSHOT-AI`
- Baseline branch: `main`
- Baseline Git tree: `c10bcaeb898e0c4b6e186af4b97cc3641ec914c0`
- Original blobs: 175
- All 175 original blobs are preserved in `migration/source-snapshot/` or `migration/source-snapshot-binary/`.
- `migration/SOURCE_SNAPSHOT_MANIFEST.json` records every original blob SHA and size.
- `migration/restore_snapshot.py` restores and verifies Git blob SHA-1 values, all four ZIP archives and the concatenated source-overlay bundle.
- The restore job completed successfully. The reconstructed Android project is committed at repository root.

## Reviewed source branches

These branches are still unmerged in the legacy source repository. Their useful code was reviewed and selectively integrated into the new repository; no PR was blindly merged.

| PR | Branch | Scope | CI at reviewed head | New-repo decision |
|---|---|---|---|---|
| #28 | `feature/creator-media-engine-current-main` | Timeline materializer, H.264/AAC MP4 preview/export, encrypted timeline store, preview approval | Passed | Integrated through the PR32 candidate source tree |
| #29 | `fix/motion-studio-renderer-build-audio-mixer` | Renderer compile fix and alternate PCM WAV mixer | Passed | Not copied as a duplicate implementation; PR32's cancellation-aware PCM mixer retained |
| #30 | `feat/studio-channel-memory-narrator-lock` | Channel profiles, The Cosmic Lens memory, stable per-channel narrator | Passed | Integrated through the PR32 candidate source tree |
| #31 | `fix/preview-vs-final-evidence-gates` | Allows owner-review preview with unresolved evidence/rights warnings while retaining final-export hold | No run found | Applied manually and regression tests added |
| #32 | `fix/audio-mixer-cancellation-recovery` | Trusted asset library, research evidence ledger, independent MP4 QA, sound-design foundation, YouTube API/OAuth | No successful run found for reviewed head | Selectively integrated; new-repo CI is the first full validation |

The PR32 integration copied every source/documentation file changed against legacy `main`, except its CI workflow replacement. The new repository keeps its own audited CI workflow. PR31's three preview blockers were changed to review warnings; final export still fails while any warning remains.

## Current integration state

The following source changes are committed in the new repository but are **not yet build-verified**:

1. **Research evidence intake:** Crossref/Europe PMC results are used to create pending evidence records only when the model's proposed excerpt is an exact substring of a retrieved abstract. Source title, URL and publication year come from the host record, not model-supplied metadata. Repeated intake preserves an already owner-verified record.
2. **Evidence-to-timeline mapping:** Research claim IDs are passed as a direct timeline dependency. The materializer may attach only host-generated IDs from the pending ledger to narration beats and clips. The IDs remain unverified until owner review.
3. **Trusted video assets:** Owners can import described MP4/WebM footage with provenance details. The materializer may select only exact IDs from the project's trusted asset library, and rechecks the asset hash before timeline creation. The preview and workflow renderers use the asset frame provider; source video frame time is clip-local.
4. **Rights and renderer gates:** Unreviewed asset rights allow an owner-review preview but block final export. Rejected assets cannot be selected. Chart/map placeholder treatments remain preview-visible warnings and block final export.
5. **Final MP4 persistence:** A final MP4 is written to a hash-addressed filename only after independent QA. An encrypted receipt binds the file hash to the exact timeline and approved preview hashes. Creator History can list and re-verify final MP4 artifacts.
6. **Permanent deletion:** A coordinated lifecycle manager removes text history/version snapshots, timeline versions, narration, evidence, imported assets, preview approvals and final MP4s. Deletion paths are constrained to the app-private files directory.
7. **Build workflow:** CI now selects the committed repository-root Android project, avoids cancellation of an in-progress run, runs unit tests plus APK assembly, verifies the APK and uploads the APK artifact. Run #4 is in progress; no successful build result is claimed yet.

## Remaining blockers

1. **Build and test:** Wait for the current CI run. Fix actual compiler/test failures before starting another build. The earlier legacy-source build attempt was cancelled before producing a reliable compile result.
2. **Sound design:** The real adapter still focuses on narration WAV mixing, fades, peak mastering and PCM measurement. Licensed music/ambience/SFX sourcing, multitrack cinematic design, LUFS mastering and listening QA remain incomplete.
3. **Three Shorts:** The current Shorts plan creates one Short per run. A dedicated three-project batch workflow with independent IDs, narration manifests, vertical timelines, render receipts and QA is still required.
4. **Delivery ZIP:** The packager class exists, but the app does not yet orchestrate the exact final package. It must contain one documentary MP4, exactly three Shorts MP4s, one metadata/references TXT and three or five validated thumbnail images—no extra project files.
5. **YouTube:** API/OAuth code is backend-only. The encrypted job journal now persists the server-issued resumable session URL and acknowledged byte offset; the WorkManager publisher resumes that same session after bounded transient I/O retries. Channel dashboard, least-privilege scopes, metadata review, exact-payload owner approval UX and end-to-end account/device validation remain incomplete. Source presence is not a verified upload.
6. **History UX:** Final MP4 receipts are surfaced in History, and permanent deletion purges associated media. Rework the top-level destinations to the approved Chat, History and Settings/Security experience; keep all production workflows backend-only and retain archive, restore, soft delete, permanent delete and version history.
7. **TTS:** Android offline system TTS is the active narration fallback. Tiny-Swara/Mithi model weights do not yet have complete native adapters. Keep those packs optional/on-demand rather than claiming they are active.
8. **Device acceptance:** Validate wake-word accuracy, offline speech, memory/thermal behavior, audio, AccessibilityService, screen capture, MediaCodec and 2K rendering on the target Android 11 device.

## Release rule

A source merge, successful workflow run, generated APK and target-device acceptance are separate milestones. Do not claim production readiness until all required tests pass, the exact delivery package is validated, and the target-device acceptance checklist is complete.


## Feature-branch hardening — 2026-12-28

- Agent Worker retries only when an exception chain contains `IOException`; invalid assignments, permission failures and other terminal exceptions fail without consuming retry attempts. The Boardroom now propagates retryable registered-skill I/O failures to this Worker instead of converting them into a terminal report. Tests cover the classification and handoff. Transient I/O failures from direct Master Brain model calls are also propagated to the same durable retry path; non-I/O provider errors remain terminal.
- Sound Designer now stages gate/mix/master WAVs in an isolated per-run directory, checks cancellation through digesting and before commit, atomically promotes only complete mix/master WAVs, and removes the staging directory in `finally`. Its success test verifies the final WAVs and absence of staging directories.
- The streaming noise gate checks cancellation again after syncing the completed temporary WAV and immediately before committing it; a test covers cancellation at that final boundary.


The following source changes were committed after the audit above; they are not yet build- or device-verified:

- YouTube background publishing classifies wrapped transport/file I/O failures and retries the same persisted resumable session up to three times with exponential backoff. API/permission/metadata validation failures remain terminal. Unit tests cover retry classification.
- The skill task result now preserves whether a failed registered skill has an I/O cause, allowing the WorkManager skill gateway to retry transient failures instead of losing the cause inside TaskOrchestrator. Unit tests cover wrapped I/O versus validation failures.
- Agent Boardroom assignment rejects empty and cross-board agent IDs instead of widening invalid requests to every agent. Runtime SYSTEM retry telemetry is excluded from agent-only report verification so a resumed task is not incorrectly blocked. Unit tests cover both boundaries.
- The narration PCM sound pipeline now propagates WorkManager cancellation through the level gate, mixer, peak master and analyzer; partial gate output is removed before cancellation returns. A focused cleanup test was added.
- Home now reports the actual Qwen 3 1.7B Master Brain state, and tapping the animated Orb no longer navigates into chat; the separate Talk control opens chat. The release checklist explicitly prohibits a user-facing Studio destination.

These changes have commit evidence on `feature/master-agent-boardroom-voice`; they do not replace the required Android build, unit-test run, OAuth account test, or physical-device acceptance.


- Added bounded OpenTimelineIO JSON export/import for DEADSHOT-authored projects: standard Timeline/Stack/Track/Clip/Gap structures, rational frame timing, and strict rejection of edited timing, unsupported effects/markers, or untrusted generic documents. Focused round-trip and tamper tests were added. This is not complete generic OTIO interchange.
- Added streaming 48 kHz mono/stereo EBU R128 integrated LUFS analysis (K-weighting, 400 ms blocks, 75% overlap, absolute/relative gates) and surfaced the measurement in Sound Designer receipts. True-peak oversampling and full loudness-range analysis remain open. Focused synthetic WAV tests were added.


- Integrated Xiph RNNoise 0b50c45 into the Sound Designer path: pinned upstream source revision, SHA-256-verified model archive in the manual Android workflow, RNNoise C static target, JNI frame bridge, 48 kHz resampling and look-ahead flush, exact-duration streaming WAV output, atomic commit/cancellation cleanup, and bundled BSD-3-Clause notices. Host JVM tests inject a deterministic engine and cover resampling, frame count and cancellation; they do not validate native acoustic quality.
- The RNNoise model's BSD-3-Clause distribution choice is supported by the upstream collaborator clarification in xiph/rnnoise issue #284. The native Android build has not yet been run.
- Added bounded DEADSHOT-authored OTIO JSON round-trip and EBU R128 integrated LUFS analysis; generic OTIO interchange and true-peak oversampling remain incomplete.


- Added a backend three-Short batch plan/runner, wired into `DeadshotRuntime`. It requires exactly three distinct angles, creates three independent vertical 1080x1920 workflows and executes them through the shared live registry; a failed Short does not discard the other two. An AES-GCM/Android Keystore journal and WorkManager worker now persist successful non-text-only steps, retry transient I/O failures and resume by opaque batch ID; these source paths remain unbuilt and unverified.


## Latest continuation delta — 2026-12-28

The following additional source work is committed on `feature/master-agent-boardroom-voice`; none of it has been build-, test-run-, or device-verified:

- **Tesseract OCR:** Added Tesseract4Android 4.9.0 (Tesseract 5.5.1, single-threaded), a bounded bitmap OCR engine, app-private traineddata store, official pinned `tessdata_fast` v4.1.0 English/Bengali downloads with Git blob integrity checks, and Apache-2.0 attribution notice. Other languages can be imported by an owner-selected URI.
- **Real skill/worker wiring:** Registered `tesseract_ocr` in the shared `DeadshotRuntime` SkillRegistry and Normal Board routing. The durable WorkManager OCR worker dispatches through the same `TaskOrchestrator`/SkillRegistry rather than bypassing the real adapter. OCR jobs are serialized to bound native memory use; transient I/O retries preserve staged input.
- **Chat integration:** Explicit Bengali/English image-text requests are routed to local OCR from the attachment flow. Images and recognized text are not sent to Gemini in this path. General visual analysis still requires the existing separate cloud-consent flow. Chat waits for the worker and reads a verified app-private cache result.
- **Qwen import identity:** A manually imported GGUF is identified as the sole Qwen 3 1.7B Master Brain only when its SHA-256 matches the pinned official model. Other GGUFs remain generic imports and cannot silently satisfy the Master Brain readiness check.
- **Native load diagnostics:** llama.cpp INFO metadata is captured only during model loading, alongside existing warnings/errors, so the next failed load can distinguish architecture metadata from file or allocation failures.
- **Existing production slices:** Three independent Shorts workflows, encrypted checkpoint journal and WorkManager resume path are now source-integrated; RNNoise is connected to Sound Designer; bounded DEADSHOT-authored OTIO and EBU R128 integrated LUFS analysis exist. These are not full substitutes for the missing production capabilities below.

### Still incomplete / externally blocked

- Natron toolchain image and official binary have not been built and persisted to GHCR; no registry push has been performed.
- OpenImageIO and VMAF engines are not integrated.
- Generic third-party OTIO interchange (effects, transitions and arbitrary metadata) is not implemented; current OTIO support is bounded to DEADSHOT-authored projects.
- Tiny-Swara and Mithi native Bengali TTS pipelines are incomplete; Android platform TTS is not a substitute.
- Sound Designer still lacks complete licensed music/ambience/SFX multistem production, true-peak oversampling and listening QA.
- Three Shorts batch execution exists, but real end-to-end source selection, production rendering, full QA and upload are not yet verified.
- The complete creator delivery package and end-to-end YouTube OAuth/upload/comment workflow have not been account-tested. The YouTube client includes read-only comment listing and the encrypted publisher stores resumable session/offset checkpoints, but neither has a real account/device acceptance run.
- Full dynamic multi-agent cross-review and every specialist's real engine adapter remain incomplete; text-only specialist profiles must not be counted as live execution.

No Gradle build, unit tests, native compilation, APK build, GitHub Actions run, GHCR push, OAuth account test or physical-device test was run during this continuation. The `main` branch was not modified or merged.
