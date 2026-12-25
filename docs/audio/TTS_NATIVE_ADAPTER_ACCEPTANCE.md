# Tiny-Swara and Mithi Tiny — native adapter acceptance

The APK asset bundler downloads immutable model revisions and BundledTtsAssets
verifies exact manifest sizes and SHA-256 before copying selected assets to
private storage. Asset presence is not native inference readiness.

## Current implementation increment

- TinySwaraOnnxRuntime implements the published six-input ONNX tensor
  contract, CPU session limits, 24 kHz mono PCM16 WAV output, SHA-256 and
  MediaPlayer playback. It now validates both graph outputs (audio and token
  durations), stress range, token/duration alignment and finite waveform
  samples. It deliberately receives a Bengali phonemizer through an interface;
  the real Android eSpeak NG frontend is not yet wired.
- The ONNX session is now protected by a read/write lifecycle gate: active
  inference copies native output tensors before releasing the read lock, and
  shutdown marks the runtime unavailable before waiting for active readers and
  closing the native session. Regression tests cover concurrent close,
  rejection of new inference and idempotent shutdown.
- Verified model installation now stages and hashes the complete asset before
  replacing the previous file. It uses an atomic same-directory move where
  supported and a rollback-preserving fallback otherwise; tests cover successful
  replacement and rejection of cross-directory staged files.
- MithiTinyAssetPolicy and the bundler manifest explicitly mark Safetensors
  as native weights, run.py/config/chars as native reference inputs, and
  every published Mithi ONNX graph as browser-demo-only. No Mithi native
  model execution is implemented yet.
- These pieces are incremental integration work, not a production-ready
  TTS engine.

## Tiny-Swara requirements

The upstream inference path requires Bengali phonemization (eSpeak NG using
the Bengali IPA mode), text normalization, lexicon/inventory handling,
phoneme/stress token construction and the ONNX model invocation. The current
APK contains the ONNX model and supporting data, but the app does not yet ship
a verified Android eSpeak NG frontend or the Kotlin/JNI ONNX adapter. Therefore
Tiny-Swara remains not production-ready.

## Mithi Tiny requirements

Mithi Tiny's published ONNX files are a collection of browser/demo graphs,
not a single drop-in TTS model. The upstream run.py source has now been
inspected: its native execution path is not a generic Safetensors-to-ONNX
loader. It builds a Kokoro text encoder/iSTFTNet decoder, a prosody writer,
a word encoder, and per-voice style packs from decoder.safetensors,
writer.safetensors, word_encoder.safetensors, and voices.safetensors.
For each utterance it normalizes text, runs language-specific misaki/eSpeak G2P,
constructs phoneme IDs and word-to-token alignment, obtains word vectors,
runs the writer read/sample stages, decodes duration/F0/energy prosody, aligns
the phoneme sequence to frame durations, then runs the Kokoro text encoder and
waveform decoder. The published onnx/ folder is separately documented as
browser-demo material. The Android app does not yet implement those native
stages or execute the Safetensors weights. A policy prevents browser-demo ONNX
graphs from being selected as native model weights. Therefore Mithi Tiny
remains not production-ready.

## Release gate

Do not route Creator Studio narration to either model until:
1. The exact upstream preprocessing/runtime pipeline is ported and reviewed.
2. Android JNI/native dependencies and their licenses are approved for APK
   distribution.
3. Golden text/audio fixtures pass deterministic phoneme, tensor-shape,
   duration and audio-decoding checks.
4. Bengali and code-mixed samples pass listening/quality checks.
5. Peak memory, latency, cancellation and repeated-run cleanup are measured
   on the Infinix HOT 11S (Android 11, 6 GB RAM).

The existing Android system TTS route remains a fallback only; it must not be
reported as Tiny-Swara or Mithi Tiny synthesis. The two model adapters must be
registered with Creator narration only after their full native text-to-WAV
paths pass these gates; merely having an ONNX Runtime dependency or model files
in the APK is not acceptance.

## License-safe Bengali G2P investigation (2026-12-25)

Two Apache-2.0 candidates were reviewed, but neither is accepted as a Tiny-Swara
frontend yet:

- `Bindkushal/indic-g2p` declares Apache-2.0 and exposes a Bengali G2P API,
  but its own README labels Bengali as beta. Its documented OOV fallback is
  eSpeak NG; the project therefore cannot be treated as a complete, verified
  GPL-free Bengali frontend. Its IPA output has not been proven equivalent to
  Tiny-Swara's pinned 77-token inventory, stress labels, BOS/EOS and punctuation
  rules.
- `uccharan` declares an Apache-2.0 core, but its optional transliteration
  and Wiktionary data packs are CC BY-SA 4.0 and are separate assets. Its public
  compatibility claims target Piper/Kokoro/Kitten/Matcha, not Tiny-Swara's
  custom token inventory. It is therefore a research candidate only; do not
  bundle the optional CC BY-SA packs or map its output directly into Tiny-Swara.

Acceptance work required before either candidate can be selected:
1. Pin exact source commit and inspect all transitive/runtime licences.
2. Produce a Bengali golden corpus covering conjuncts, inherent-vowel cases,
   punctuation, numerals, English loanwords and code-mixed text.
3. Compare phoneme sequences against the exact upstream Tiny-Swara frontend
   and validate every symbol/stress mapping against its inventory and model
   tokenizer. A high-level IPA match alone is insufficient.
4. Run deterministic Android tests for BOS/EOS, token IDs, stress alignment,
   unknown symbols, empty input and maximum sequence length.
5. Obtain native Bengali-speaker listening review before enabling production
   narration.

Decision: retain the injected `TinySwaraBengaliPhonemizer` boundary and keep
Tiny-Swara disabled for production narration until a candidate passes the
above checks. Do not silently fall back to Android system TTS and label it
Tiny-Swara. Do not add GPL dependencies or change the project licence without
explicit owner approval.

## Mithi Tiny native Android implementation gate (2026-12-25)

Upstream model-card inspection confirms that the 24.6 MB repository contains
four Safetensors files plus `run.py`, `config.json`, and `chars.json`; the
`onnx/` directory is explicitly for the browser demo. Upstream demonstrates
CPU inference through PyTorch, not a ready-to-use Android native runtime.
The model card also documents two voices (Satvik and Charvi), sentence-wise
synthesis, and no published automated or human listening evaluation.

Therefore the present Android asset classifier is only a safety boundary; it
is not an inference adapter. A real port must reproduce the upstream reference
pipeline and tensor semantics, including text normalization, Bengali language
front-end, phoneme/character mapping, word encoder, writer/prosody stages,
Kokoro encoder/decoder and voice style selection. It must not feed browser-demo
ONNX files to the Safetensors path or claim that a model asset policy is TTS.

Before implementation can be marked complete:
1. Audit every direct and transitive dependency and its licence, especially
   `espeakng-loader`, `phonemizer-fork`, `misaki`, and model/tokenizer assets.
2. Extract and document all tensor names, shapes, dtypes and operation order
   from the pinned `run.py` and Safetensors headers.
3. Select an Android-capable execution backend that supports the actual graph
   operators and memory footprint; prove it with a minimal end-to-end Bengali
   inference fixture, not a mocked tensor test.
4. Compare generated audio against pinned upstream CPU reference WAVs for both
   voices; validate sample rate, duration, finite samples, and audible quality.
5. Measure peak RAM, cold-start, synthesis latency, cancellation and thermal
   behavior on the target Infinix HOT 11S before enabling automatic routing.

Decision: Mithi Tiny remains bundled as reference assets only. Android system
TTS is not a substitute for Mithi and must not be reported as Mithi output.

## Mithi phonemizer dependency licence audit (2026-12-25)

The upstream `misaki` project is Apache-2.0, but its optional `[en]` extra
lists both `phonemizer-fork` and `espeakng-loader`. The latter's project
repository declares MIT for its loader code, but the package is specifically
designed to load a bundled eSpeak NG shared library; that native library has
its own GPL-3.0-or-later licensing. The `phonemizer-fork` package explicitly
declares GPL-3.0-or-later. Therefore the upstream Python environment cannot
be copied into DEADSHOT as an assumed all-Apache/MIT runtime.

This audit concerns the upstream optional dependency path. The current Android
APK bundler downloads Mithi model/reference assets only; it does not currently
bundle those Python wheels or the eSpeak shared library. Any future native
port must either obtain owner approval for a GPL-compatible distribution, or
replace the frontend with a separately licensed implementation whose Bengali
phoneme output is proven compatible with the model. Merely avoiding the Python
package while embedding its GPL native payload is not a licence-safe workaround.

## Bengali frontend implementation increment (2026-12-25)

The Android Tiny-Swara path now performs a deterministic pre-G2P text
normalization step before invoking the injected `TinySwaraBengaliPhonemizer`:
Unicode NFC, boundary trimming, whitespace-run collapse, control-character
rejection, and an 8,192-code-point input bound. Regression tests preserve
Bengali join controls, combining marks, punctuation and Bengali numerals.
This is a safe first frontend stage only; it does not generate IPA, resolve
pronunciation, map the exact 77-token vocabulary, assign stress, or replace
the missing Bengali G2P implementation. Tiny-Swara must remain unavailable
for production narration until those exact model-specific steps are verified.

## Mithi Tiny Safetensors schema inspection increment (2026-12-25)

A bounded Android/JVM Safetensors header reader has been added as the first
native-weight inspection primitive. It reads only the length-prefixed JSON
header, exposes tensor names/dtypes/shapes/data ranges, validates rank and
tensor-count limits, checks payload bounds and rejects overlapping ranges.
It does not load or dequantize weight payloads and does not execute inference.
The next native-port step is to run this against the four pinned Mithi weight
files and compare every tensor descriptor with the exact upstream reference
pipeline before selecting a graph/execution backend.

A third research candidate was reviewed: `neurlang/goruut` declares an MIT
repository licence and includes Bengali, Bengali Dhaka and Bengali Rahr
phonemizer data. Its core is a Go service/library with a trained transformer
and embedded dictionary assets, not a ready-made Android/Kotlin dependency.
Its repository-level MIT declaration does not by itself settle provenance
and redistribution terms for every embedded language-data artifact. Its IPA
output, word segmentation and stress conventions have not been compared with
Tiny-Swara's exact 77-token training vocabulary. Do not vendor or enable it
until the data/licence audit, Android packaging/footprint study and golden
corpus comparison pass.
