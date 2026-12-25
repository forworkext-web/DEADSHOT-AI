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
