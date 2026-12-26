# Tiny-Swara and Mithi Tiny — Android native TTS implementation

> **Release status: validation pending.** The runtime code supports language-based engine selection and explicit engine selection; this is not yet a release acceptance claim. A runtime initialization, graph-contract, phoneme-vocabulary or synthesis failure must remain a hard failure rather than silently substituting Android TTS. Release readiness still requires exact-head CI, model-graph and licence review, and physical Infinix HOT 11S / Android 11 audio, memory, latency and cancellation acceptance.
>
> The latest implementation also validates every Mithi phoneme against the pinned vocabulary (unknown symbols are rejected, never dropped), checks ONNX input/output tensor types against the tensors actually fed by the Kotlin runtime, and restores the current CI tools after legacy snapshot verification so asset checks run against the active bundler.

## Runtime architecture

Both bundled engines now have Android-side inference paths and are connected to
the backend Creator narration service. No separate Content Studio screen is
added.

- **Tiny-Swara:** pinned 77-token Bengali frontend (NFKC normalization,
  punctuation segmentation, English lexicon/code-mix routing, eSpeak IPA
  parsing, fallback-phone mapping, stress alignment and vocabulary IDs) feeds
  the pinned INT8 ONNX model through ONNX Runtime CPU.
- **Mithi Tiny:** a multilingual eSpeak/Misaki frontend with pinned US gold/silver
  English G2P lexicons, neural POS tagging and number normalization feeds the five modular ONNX
  graphs through a dynamic reader/writer-memory/writer-KV/decoder loop.
  The quantized depth/prosody decoder reproduces the duration, pitch and energy
  sampling path; the graph KV cache and sentence/alignment dimensions are
  checked for dynamic axes before the engine is enabled.
- **Shared phonemizer:** eSpeak NG 1.52.0 is built from its pinned source commit
  for Android arm64. Bengali, English and the ten additional Mithi language
  data sets are pinned by upstream Git blob IDs and SHA-256 values in the APK
  asset manifest. The native JNI bridge serializes eSpeak calls and bounds
  input/output sizes.
- **Asset lifecycle:** all source assets are size/SHA-256 checked before
  materialization. Mithi gzip graphs and G2P assets are expanded into
  app-private storage using temporary files, output hashes and atomic
  replacement. ONNX sessions have bounded CPU threads and explicit
  close/cancellation lifecycle. eSpeak NG uses a reference-counted native lease;
  the last TTS runtime closing calls `espeak_Terminate`, releasing voice data.
  Lexicon, POS-tagging and depth tensors are dereferenced on runtime close.
- **Narration integration:** language bn automatically selects Tiny-Swara;
  the other Mithi Tiny languages select Mithi Tiny. Mithi can also be selected
  explicitly for Bengali. Unsupported languages use the existing Android
  offline TTS route. Each channel persists its exact engine, voice and locale;
  a missing engine/voice never causes a silent narrator substitution.
- **Audio outputs:** both bundled engines produce verified 24 kHz mono PCM16
  WAV chunks and a SHA-256 indexed narration manifest. Tiny-Swara uses BF;
  Mithi Tiny uses Charvi by default, with Satvik available through the runtime.
- **Artifact/identity gates:** the bundled path checks RIFF/data sizes, PCM
  format, mono channel count, 24 kHz sample rate, 16-bit alignment and
  non-empty sample data. A channel's new bundled or Android-platform narrator
  identity is committed only after all audio chunks and the manifest are
  generated; failed/cancelled runs do not permanently lock the channel.

## Tiny-Swara implementation

The Kotlin frontend is a port of the pinned Apache-2.0 Tiny-Swara frontend
source and loads the model-matched config.json, inventory.json and
lexicon.json from the signed APK asset bundle. Initialization rejects a
vocabulary other than 77 entries or a mismatched frontend fingerprint.
The frontend preserves Bengali join controls, handles numerals and punctuation,
uses the Bengali lexicon for known English loanwords and routes unknown Latin
runs through the English eSpeak voice. Every emitted token is resolved against
the pinned vocabulary; unknown phones use the model's explicit <unk> token.
Stress values remain aligned with token IDs.

The ONNX adapter validates input/output names, tensor dtypes and dynamic token
axes. Long scripts are split into bounded text segments and joined into one WAV
without exceeding the output-duration safety limit.

## Mithi Tiny implementation

Mithi Tiny is not treated as one drop-in ONNX model. The Android runtime
installs and orchestrates the five pinned graphs:

1. word_encoder.onnx produces word vectors and word masks.
2. reader.onnx creates token-aligned hidden states.
3. writer_mem.onnx builds memory keys and values.
4. writer_kv.onnx performs autoregressive token-by-token prosody writing
   with dynamic past-key/value caches and breath/pause handling.
5. decoder.onnx receives phoneme IDs, frame alignment, F0, energy and the
   selected 128-value speaker style vector to produce waveform samples.

The Kotlin depth decoder validates every quantized/floating tensor range in
depth.bin against depth.json before sampling. The separate
MithiTinySafetensorsHeaderReader remains a bounded inspection tool for the
four original reference weight files; those Safetensors payloads are not
misrepresented as direct ONNX Runtime inputs.

The graph execution, prosody pipeline, Misaki US English dictionaries and
number normalization and the spaCy-style English POS tagger are adapted from
the MIT-licensed NekoSpeak Android implementation. The APK includes its MIT notice and the compressed lexicon
files are SHA-256 verified before installation.

## Licensing and source availability

- Tiny-Swara model/frontend: Apache-2.0.
- Mithi Tiny model: Apache-2.0.
- Adapted Mithi graph/depth code: MIT; see
  app/src/main/assets/licenses/NEKOSPEAK-MIT.txt.
- eSpeak NG source, native phonemizer and voice data: GPL-3.0-or-later. The
  Android build fetches exact source commit
  4870adfa25b1a32b4361592f1be8a40337c58d6c, builds
  libdeadshot_espeak.so, packages the full GPL notice and includes the
  corresponding-source URL. No opaque prebuilt eSpeak library is used.
- Each eSpeak data asset is pinned to the immutable NekoSpeak data snapshot
  758a327e60f99e5849eeaf5910432c73e964a1fc by Git blob SHA-1; the bundler
  independently calculates SHA-256 for the signed APK manifest.

The project owner explicitly authorized completing the TTS work without
additional permission requests. Copyleft notices and corresponding-source
information must remain in every redistributed APK and source handover.

## Verification and remaining release gates

The repository now includes JVM regression tests for Bengali normalization,
77-token frontend mapping, lexicon/code-mix routing, stress alignment, unknown
phones, punctuation, Mithi multilingual phoneme mapping, Safetensors header
bounds and lifecycle behavior. Android instrumentation smoke tests exercise
actual Tiny-Swara Bengali inference and Mithi Bengali/English dynamic inference.
CI compiles the instrumentation test APK and verifies the final APK contains
the arm64 JNI library, GPL/source notices, SHA-256 indexed language data,
Tiny-Swara frontend assets and all five Mithi graphs.

The remaining release gates are empirical rather than missing architecture:
1. A successful combined CI run must pass lint, all JVM tests, Android test APK
   compilation, debug APK assembly and the native TTS payload verifier.
2. Run the instrumentation smoke tests on an Android 11 arm64 device and verify
   audible Bengali and English output.
3. Measure peak memory, cold-start time, synthesis latency, thermal behavior,
   repeated-run cleanup and STOP/cancellation on the Infinix HOT 11S-class
   6 GB device.
4. Complete Bengali-speaker listening review for pronunciation, conjuncts,
   code-mixed words, prosody and narrator consistency before a production
   release.

Until those device and listening gates pass, CI/build success alone must not be
described as proof of real-device audio quality. No release APK is signed or
published by this implementation branch.

## Follow-up hardening — native signal validation and Qwen diagnostics

The completion branch adds two verification safeguards:

- The shared bundled WAV validator now checks PCM16 sample content, RMS energy and active-sample ratio in addition to RIFF metadata. Silent or degenerate WAV containers are rejected.
- Android instrumentation smoke tests assert non-silent waveform metrics for Tiny-Swara Bengali and Mithi Bengali/English inference. These tests must be compiled and then executed on a physical Android 11 arm64 device; CI compilation is not an audible-quality result.
- The Qwen3 model settings now provide an owner-triggered, local-only diagnostic copy action. It records Android/device/ABI details, available and total RAM, process PSS, app storage, selected model size and SHA-256 status, native engine state/error and the last visible load operation. It deliberately excludes prompts, chat history, API keys and absolute private paths.
- The diagnostic report is evidence collection only. It does not infer a root cause; a Qwen load diagnosis remains open until a report from the target Infinix HOT 11S is reviewed.

### Required physical acceptance

1. Install the exact CI APK on the Infinix HOT 11S (Android 11, arm64).
2. Run the bundled neural TTS Android instrumentation tests and capture test output.
3. Listen to generated Bengali Tiny-Swara BF, Mithi Charvi and Mithi English audio; record pronunciation, intelligibility, pauses, clipping and voice consistency.
4. Record cold-start and repeat synthesis latency, peak RAM/PSS, thermal behavior, cancellation and cleanup.
5. If Qwen3 fails to load, use **COPY QWEN3 DEVICE DIAGNOSTICS** in Local Model settings and review the copied report. Do not attribute the failure to RAM, JNI, GGUF or a backend until the captured evidence supports it.


## Conversational voice and Wake Word acceptance

- App startup enters local DEADSHOT Wake Word standby after explicit microphone consent.
- Saying DEADSHOT starts a continuous hands-free conversation; the shared 16 kHz stream routes subsequent turns through Silero VAD and local Whisper Tiny without requiring the wake phrase before each turn.
- Voice Mode Off (voice command or typed chat command) stops continuous conversation and returns the same microphone service to local Wake Word standby. It does not silently stop the Wake Word service.
- Voice Mode Start (voice or typed command) enables continuous conversation directly.
- TTS playback is excluded from the local microphone router to prevent the assistant from transcribing its own voice. Tap the Orb to interrupt active speech.
- Wake Word, VAD and ASR must remain on-device. Raw standby audio is not persisted or uploaded.
- Background overlay appears only after the owner grants Android Display Over Other Apps permission. The draggable bubble contains no transcript or audio data; tap returns to the full chat.
- On Android 11, validate foreground microphone notification, screen-off behavior, app background/foreground transitions, overlay lifecycle, Doze/battery behavior, and microphone permission revocation/regrant.
